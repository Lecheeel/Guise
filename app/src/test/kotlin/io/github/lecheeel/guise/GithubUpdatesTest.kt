package io.github.lecheeel.guise

import io.github.lecheeel.guise.update.GithubAsset
import io.github.lecheeel.guise.update.GithubRelease
import io.github.lecheeel.guise.update.GithubUpdates
import io.github.lecheeel.guise.update.RELEASE_PACKAGE
import io.github.lecheeel.guise.update.RELEASES_API
import io.github.lecheeel.guise.update.ReleaseApk
import io.github.lecheeel.guise.update.ReleaseManifest
import io.github.lecheeel.guise.update.STABLE_MANIFEST_URL
import io.github.lecheeel.guise.update.UpdateCheck
import io.github.lecheeel.guise.update.copyVerifiedUpdate
import io.github.lecheeel.guise.update.releaseJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import javax.net.ssl.SSLHandshakeException

class GithubUpdatesTest {
    private val pin = "a".repeat(64)
    private val platform = listOf("arm64-v8a", "armeabi-v7a")

    @Test
    fun previewChoosesTheHighestVersionCodeAndKeepsTheInstalledAbi() = runBlocking {
        val stable = release("2.0.0", 23)
        val preview = release("2.1.0-beta.1", 25)
        val source = GithubUpdates(pin) { url, _ ->
            when {
                url.endsWith("/releases?per_page=20") -> releaseJson.encodeToString(listOf(stable.first, preview.first))
                url == stable.first.manifestUrl() -> releaseJson.encodeToString(stable.second)
                url == preview.first.manifestUrl() -> releaseJson.encodeToString(preview.second)
                else -> error(url)
            }
        }
        val available = source.check(true, 20, platform, "armeabi-v7a") as UpdateCheck.Available
        assertEquals(25L, available.offer.versionCode)
        assertEquals("armeabi-v7a", available.offer.apk.abi)
        assertEquals(UpdateCheck.Current("2.1.0-beta.1"), source.check(true, 25, platform, null))
    }

    @Test
    fun stableReadsTheStableEndpointAndRejectsAnUnsupportedArchitecture() = runBlocking {
        val stable = release("2.0.0", 23)
        val seen = mutableListOf<String>()
        val source = GithubUpdates(pin) { url, _ ->
            seen.add(url)
            when {
                url.endsWith("/releases/latest") -> releaseJson.encodeToString(stable.first)
                url == stable.first.manifestUrl() -> releaseJson.encodeToString(stable.second)
                else -> error(url)
            }
        }
        assertEquals(UpdateCheck.UnsupportedDevice("2.0.0"), source.check(false, 22, listOf("x86_64"), null))
        assertEquals(2, seen.size)
        assertTrue(seen.first().endsWith("/releases/latest"))
        val missing = GithubUpdates(pin) { _, _ -> null }
        assertEquals(UpdateCheck.NoPublishedRelease, missing.check(false, 22, platform, null))
    }

    @Test
    fun stableUsesTheOfficialWebsiteWhenTheApiTimesOut() = runBlocking {
        val (_, manifest) = release("2.0.0", 23)
        val seen = mutableListOf<String>()
        val source = GithubUpdates(pin) { url, _ ->
            seen += url
            when (url) {
                "$RELEASES_API/latest" -> throw SocketTimeoutException()
                STABLE_MANIFEST_URL -> releaseJson.encodeToString(manifest)
                else -> error(url)
            }
        }

        val offer = (source.check(false, 22, platform, "armeabi-v7a") as UpdateCheck.Available).offer
        assertEquals(listOf("$RELEASES_API/latest", STABLE_MANIFEST_URL), seen)
        assertEquals(23L, offer.versionCode)
        assertEquals("armeabi-v7a", offer.apk.abi)
        assertEquals(null, offer.githubAssetId)
    }

    @Test
    fun stableWebsiteRejectsPreviewOrUnpinnedMetadata() {
        val (_, stable) = release("2.0.0", 23)
        val (_, preview) = release("2.1.0-beta.1", 25)
        for (manifest in listOf(preview, stable.copy(certificate = "b".repeat(64)))) {
            val source = GithubUpdates(pin) { url, _ ->
                if (url == "$RELEASES_API/latest") throw SocketTimeoutException()
                check(url == STABLE_MANIFEST_URL)
                releaseJson.encodeToString(manifest)
            }
            assertThrows(IOException::class.java) { runBlocking { source.check(false, 22, platform, null) } }
        }
    }

    @Test
    fun invalidApiResponsesAndTlsFailuresDoNotUseTheWebsite() {
        val malformed = GithubUpdates(pin) { url, _ ->
            check(url == "$RELEASES_API/latest")
            "not json"
        }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { malformed.check(false, 22, platform, null) } }
        val invalidTls = GithubUpdates(pin) { url, _ ->
            check(url == "$RELEASES_API/latest")
            throw SSLHandshakeException("test TLS failure")
        }
        assertThrows(SSLHandshakeException::class.java) { runBlocking { invalidTls.check(false, 22, platform, null) } }
    }

    @Test
    fun incompleteChannelFetchCannotClaimThatTheInstalledBuildIsCurrent() {
        val stable = release("2.0.0", 22)
        val preview = release("2.1.0-alpha.3", 25)
        val source = GithubUpdates(pin) { url, _ ->
            when {
                url.endsWith("?per_page=20") -> releaseJson.encodeToString(listOf(preview.first, stable.first))
                url == stable.first.manifestUrl() -> releaseJson.encodeToString(stable.second)
                else -> null
            }
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { source.check(true, 22, platform, null) } }
    }

    @Test
    fun missingOrDifferentPackageNamesRequireManualInstall() = runBlocking {
        val (release, manifest) = release("2.0.0", 23)
        for (packageName in listOf(null, "com.houvven.guise")) {
            val source = GithubUpdates(pin) { url, _ ->
                if (url == release.manifestUrl()) releaseJson.encodeToString(manifest.copy(packageName = packageName))
                else releaseJson.encodeToString(release)
            }
            assertEquals(UpdateCheck.ManualRelease(manifest.version), source.check(false, 22, platform, null))
            assertEquals(UpdateCheck.Current(manifest.version), source.check(false, 23, platform, null))
        }
    }

    @Test
    fun manifestMustMatchThePublishedAssetAndThePinnedSigner() {
        val (release, manifest) = release("2.0.0", 23)
        manifest.verifyAgainst(release, pin)
        assertThrows(IllegalArgumentException::class.java) { manifest.verifyAgainst(release, "b".repeat(64)) }
        assertThrows(IllegalArgumentException::class.java) {
            manifest.verifyAgainst(release.copy(assets = release.assets.map { it.copy(size = it.size + 1) }), pin)
        }
        assertThrows(IllegalArgumentException::class.java) {
            manifest.copy(apks = listOf(manifest.apks.first().copy(file = "../different.apk"))).verifyAgainst(release, pin)
        }
    }

    @Test
    fun manifestAddsHttpsSourcesAndGithubProvidesAnIndependentAssetEndpoint() = runBlocking {
        val (release, manifest) = release("2.0.0", 23)
        val apk = manifest.apks.first()
        val mirror = "https://downloads.example.com/${apk.file}"
        val withMirror = manifest.copy(apks = listOf(apk.copy(downloadUrls = listOf(mirror))))
        val withAssetId = release.copy(assets = release.assets.map { if (it.name == apk.file) it.copy(id = 377) else it })
        val source = GithubUpdates(pin) { url, _ ->
            if (url == release.manifestUrl()) releaseJson.encodeToString(withMirror)
            else releaseJson.encodeToString(withAssetId)
        }
        val offer = (source.check(false, 22, platform, null) as UpdateCheck.Available).offer
        assertEquals(listOf(offer.downloadUrl, mirror, "$RELEASES_API/assets/377"), offer.sources.map { it.url })
        assertEquals(listOf(false, false, true), offer.sources.map { it.binaryResponse })
    }

    @Test
    fun manifestRejectsCleartextAndCredentialBearingMirrors() {
        val (release, manifest) = release("2.0.0", 23)
        val apk = manifest.apks.first()
        for (url in listOf("http://downloads.example.com/update.apk", "https://owner@downloads.example.com/update.apk")) {
            val altered = manifest.copy(apks = listOf(apk.copy(downloadUrls = listOf(url))))
            assertThrows(IllegalArgumentException::class.java) { altered.verifyAgainst(release, pin) }
        }
    }

    @Test
    fun checksTheExactDownloadLengthAndHashBeforeInstallation() {
        val contents = "APK bytes".encodeToByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(contents).joinToString("") { "%02x".format(it) }
        val expected = ReleaseApk("arm64-v8a", contents.size.toLong(), digest, pin, "update.apk")
        val output = ByteArrayOutputStream()
        runBlocking { contents.inputStream().copyVerifiedUpdate(output, expected) }
        assertArrayEquals(contents, output.toByteArray())
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { contents.inputStream().copyVerifiedUpdate(ByteArrayOutputStream(), expected.copy(sha256 = pin)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { contents.inputStream().copyVerifiedUpdate(ByteArrayOutputStream(), expected.copy(bytes = 2)) }
        }
    }

    private fun release(version: String, code: Long): Pair<GithubRelease, ReleaseManifest> {
        val apks = platform.map { abi -> ReleaseApk(abi, 1024L, "b".repeat(64), pin, "Guise-$version-$abi.apk") }
        val assets = listOf(GithubAsset("release-manifest.json", 1000)) + apks.map { GithubAsset(it.file, it.bytes) }
        return GithubRelease("v$version", draft = false, prerelease = '-' in version, assets) to
            ReleaseManifest(version, code, pin, apks, packageName = RELEASE_PACKAGE)
    }
}
