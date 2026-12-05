package io.github.lecheeel.guise.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection

internal class GithubUpdates(
    private val certificatePin: String,
    private val fetch: suspend (String, Int) -> String? = ::readGithubDocument,
) {
    suspend fun check(
        allowPrereleases: Boolean,
        installedCode: Long,
        supportedAbis: List<String>,
        installedAbi: String?,
    ): UpdateCheck = coroutineScope {
        val url = if (allowPrereleases) "$RELEASES_API?per_page=20" else "$RELEASES_API/latest"
        val response = try {
            fetch(url, MAX_RELEASE_LIST_BYTES)
        } catch (error: IOException) {
            if (!error.allowsWebsiteFallback()) throw error
            return@coroutineScope selectUpdate(websiteReleases(allowPrereleases), installedCode, supportedAbis, installedAbi)
        }
        val available = if (allowPrereleases) {
            releaseJson.decodeFromString<List<GithubRelease>>(checkNotNull(response))
                .filter(GithubRelease::providesManifest).distinctBy(GithubRelease::prerelease)
        } else {
            listOfNotNull(response?.let { releaseJson.decodeFromString<GithubRelease>(it) })
                .filter { !it.prerelease && it.providesManifest() }
        }
        val checked = available.map { release ->
            async {
                releaseResult {
                    val manifest = checkNotNull(readManifest(release.manifestUrl()))
                    manifest.verifyAgainst(release, certificatePin)
                    CheckedRelease(manifest, release.assets)
                }
            }
        }.awaitAll()
        selectUpdate(checked, installedCode, supportedAbis, installedAbi)
    }

    private suspend fun websiteReleases(allowPrereleases: Boolean): List<Result<CheckedRelease?>> = coroutineScope {
        val stable = async {
            releaseResult {
                readManifest(STABLE_MANIFEST_URL)?.let { manifest ->
                    require('-' !in manifest.version)
                    manifest.verifyMetadata(certificatePin)
                    CheckedRelease(manifest)
                }
            }
        }
        val preview = if (allowPrereleases) async { releaseResult { websitePreview() } } else null
        listOfNotNull(stable.await(), preview?.await())
    }

    private suspend fun websitePreview(): CheckedRelease? {
        val feed = checkNotNull(fetch(RELEASES_FEED, MAX_RELEASE_LIST_BYTES))
        for (version in readReleaseFeed(feed).asSequence().filter { '-' in it }.take(20)) {
            val manifest = readManifest("$RELEASES_URL/download/v$version/$MANIFEST_FILE") ?: continue
            require(manifest.version == version)
            manifest.verifyMetadata(certificatePin)
            return CheckedRelease(manifest)
        }
        return null
    }

    private suspend fun readManifest(url: String): ReleaseManifest? =
        fetch(url, MAX_MANIFEST_BYTES)?.let { releaseJson.decodeFromString<ReleaseManifest>(it) }

    private fun selectUpdate(
        candidates: List<Result<CheckedRelease?>>,
        installedCode: Long,
        supportedAbis: List<String>,
        installedAbi: String?,
    ): UpdateCheck {
        val verified = candidates.mapNotNull { it.getOrNull() }
        val latest = verified.maxByOrNull { it.manifest.versionCode }?.manifest
        if (latest == null) {
            candidates.firstNotNullOfOrNull { it.exceptionOrNull() }?.let {
                throw IOException("Could not read any published release manifest", it)
            }
            return UpdateCheck.NoPublishedRelease
        }
        val installable = verified.filter { it.manifest.packageName == RELEASE_PACKAGE }.maxByOrNull { it.manifest.versionCode }
        if (installable != null && installable.manifest.versionCode > installedCode) {
            val (manifest, assets) = installable
            val apk = manifest.selectApk(supportedAbis, installedAbi)
                ?: return UpdateCheck.UnsupportedDevice(manifest.version)
            val assetId = assets.firstOrNull { it.name == apk.file }?.id
            return UpdateCheck.Available(UpdateOffer(manifest.version, manifest.versionCode, apk, assetId))
        }
        candidates.forEach { it.getOrThrow() }
        return if (latest.versionCode > installedCode) UpdateCheck.ManualRelease(latest.version) else UpdateCheck.Current(latest.version)
    }

    private companion object {
        const val MAX_RELEASE_LIST_BYTES = 2 * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 64 * 1024
    }
}

private data class CheckedRelease(val manifest: ReleaseManifest, val assets: List<GithubAsset> = emptyList())

private inline fun <T> releaseResult(load: () -> T): Result<T> = try {
    Result.success(load())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

private class GithubHttpFailure(val status: Int) : IOException("GitHub returned HTTP $status")

private fun IOException.allowsWebsiteFallback(): Boolean = when (this) {
    is GithubHttpFailure -> status == 403 || status == 408 || status == 429 || status in 500..599
    is UnknownHostException, is SocketTimeoutException, is SocketException -> true
    else -> false
}

internal const val RELEASES_FEED = "$RELEASES_URL.atom"
internal const val STABLE_MANIFEST_URL = "$RELEASES_URL/latest/download/$MANIFEST_FILE"
private val githubHosts = setOf("api.github.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

internal suspend fun readGithubDocument(url: String, maxBytes: Int): String? = withContext(Dispatchers.IO) {
    val coroutineContext = currentCoroutineContext()
    var uri = URI.create(url)
    repeat(5) {
        coroutineContext.ensureActive()
        require(uri.scheme == "https" && uri.host in githubHosts && uri.rawUserInfo == null && uri.port in setOf(-1, 443))
        val connection = (uri.toURL().openConnection() as HttpsURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Guise")
            setRequestProperty("Accept", if (url == RELEASES_FEED) "application/atom+xml" else "application/json")
        }
        try {
            when (val code = connection.responseCode) {
                200 -> return@withContext connection.inputStream.use { stream ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    val output = ByteArrayOutputStream()
                    while (true) {
                        coroutineContext.ensureActive()
                        val length = stream.read(buffer)
                        if (length == -1) break
                        require(output.size() + length <= maxBytes) { "Release metadata is too large" }
                        output.write(buffer, 0, length)
                    }
                    output.toString(Charsets.UTF_8.name())
                }
                301, 302, 303, 307, 308 -> uri = uri.resolve(checkNotNull(connection.getHeaderField("Location")))
                404 -> if (url == "$RELEASES_API/latest" || url.endsWith("/$MANIFEST_FILE")) return@withContext null
                    else throw GithubHttpFailure(code)
                else -> throw GithubHttpFailure(code)
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many release redirects")
}
