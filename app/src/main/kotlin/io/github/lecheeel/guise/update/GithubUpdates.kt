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
import java.net.URI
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
        val available = if (allowPrereleases) {
            val response = checkNotNull(fetch("$RELEASES_API?per_page=20", MAX_RELEASE_LIST_BYTES))
            releaseJson.decodeFromString<List<GithubRelease>>(response)
                .filter(GithubRelease::providesManifest)
                .distinctBy(GithubRelease::prerelease)
        } else {
            listOfNotNull(fetch("$RELEASES_API/latest", MAX_RELEASE_LIST_BYTES)?.let { releaseJson.decodeFromString<GithubRelease>(it) })
                .filter { !it.prerelease && it.providesManifest() }
        }
        if (available.isEmpty()) return@coroutineScope UpdateCheck.NoPublishedRelease

        val manifests = available.map { release ->
            async {
                try {
                    val response = checkNotNull(fetch(release.manifestUrl(), MAX_MANIFEST_BYTES))
                    val manifest = releaseJson.decodeFromString<ReleaseManifest>(response)
                    manifest.verifyAgainst(release, certificatePin)
                    Result.success(release to manifest)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Result.failure(error)
                }
            }
        }.awaitAll()
        val verified = manifests.mapNotNull { it.getOrNull() }
        val latest = verified.maxByOrNull { it.second.versionCode }?.second
            ?: throw IOException("Could not read any published release manifest", manifests.first().exceptionOrNull())
        val installable = verified.filter { it.second.packageName == RELEASE_PACKAGE }.maxByOrNull { it.second.versionCode }
        if (installable != null && installable.second.versionCode > installedCode) {
            val (release, manifest) = installable
            val apk = manifest.selectApk(supportedAbis, installedAbi)
                ?: return@coroutineScope UpdateCheck.UnsupportedDevice(manifest.version)
            val assetId = release.assets.single { it.name == apk.file }.id
            return@coroutineScope UpdateCheck.Available(UpdateOffer(manifest.version, manifest.versionCode, apk, assetId))
        }
        manifests.forEach { it.getOrThrow() }
        if (latest.versionCode > installedCode) UpdateCheck.ManualRelease(latest.version) else UpdateCheck.Current(latest.version)
    }

    private companion object {
        const val MAX_RELEASE_LIST_BYTES = 2 * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 64 * 1024
    }
}

private val githubHosts = setOf("api.github.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

private suspend fun readGithubDocument(url: String, maxBytes: Int): String? = withContext(Dispatchers.IO) {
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
            setRequestProperty("Accept", "application/json")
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
                404 -> if (uri.host == "api.github.com" && uri.path.endsWith("/releases/latest")) return@withContext null
                    else throw IOException("Release asset not found")
                else -> throw IOException("GitHub returned HTTP $code")
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many release redirects")
}
