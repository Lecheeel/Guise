package io.github.lecheeel.guise

import android.os.Build
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.update.GithubRelease
import io.github.lecheeel.guise.update.GithubUpdates
import io.github.lecheeel.guise.update.RELEASE_PACKAGE
import io.github.lecheeel.guise.update.RELEASES_API
import io.github.lecheeel.guise.update.ReleaseApkVerifier
import io.github.lecheeel.guise.update.ReleaseManifest
import io.github.lecheeel.guise.update.UpdateCheck
import io.github.lecheeel.guise.update.UpdateOffer
import io.github.lecheeel.guise.update.copyVerifiedUpdate
import io.github.lecheeel.guise.update.readGithubDocument
import io.github.lecheeel.guise.update.releaseJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException

class PublishedUpdateTest {
    @Test
    fun publishedArchivePassesAndroidPackageInspection() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("publishedUpdateFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.cacheDir, "published-update-test")
        val manifest = releaseJson.decodeFromString<ReleaseManifest>(File(fixture, "release-manifest.json").readText())
        val release = releaseJson.decodeFromString<List<GithubRelease>>(File(fixture, "releases.json").readText())
            .single { it.version == manifest.version }
        val pin = BuildConfig.RELEASE_CERTIFICATE_SHA256
        manifest.verifyAgainst(release, pin)
        val apk = checkNotNull(manifest.selectApk(Build.SUPPORTED_ABIS.toList(), null))
        val offer = UpdateOffer(manifest.version, manifest.versionCode, apk)
        // The first published release used the original application ID and omitted it from the manifest.
        val packageName = manifest.packageName ?: "com.houvven.guise"
        val verifier = ReleaseApkVerifier(context.packageManager, pin)
        val staged = File(fixture, "staged.apk")
        try {
            runBlocking {
                File(fixture, apk.file).inputStream().use { input ->
                    staged.outputStream().use { output -> input.copyVerifiedUpdate(output, apk) }
                }
            }
            verifier.verifyArchive(staged, packageName, offer, offer.versionCode - 1)
            if (packageName != RELEASE_PACKAGE) {
                assertThrows(IllegalArgumentException::class.java) {
                    verifier.verifyArchive(staged, RELEASE_PACKAGE, offer, offer.versionCode - 1)
                }
            }
            assertThrows(IllegalArgumentException::class.java) {
                verifier.verifyArchive(staged, packageName, offer, offer.versionCode)
            }
            assertThrows(IllegalArgumentException::class.java) {
                verifier.verifyArchive(staged, context.packageName, offer, offer.versionCode - 1)
            }
            assertThrows(IllegalArgumentException::class.java) {
                ReleaseApkVerifier(context.packageManager, "0".repeat(64))
                    .verifyArchive(staged, packageName, offer, offer.versionCode - 1)
            }
            assertThrows(IllegalArgumentException::class.java) { verifier.installedCode(context.packageName) }
        } finally {
            staged.delete()
        }
    }

    @Test
    fun officialReleaseCheckUsesRealGithubMetadata() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveUpdateCheck") == "true")
        val result = runBlocking {
            GithubUpdates(BuildConfig.RELEASE_CERTIFICATE_SHA256).check(
                allowPrereleases = true,
                installedCode = BuildConfig.VERSION_CODE.toLong(),
                supportedAbis = Build.SUPPORTED_ABIS.toList(),
                installedAbi = null,
            )
        }
        assertTrue(result != UpdateCheck.NoPublishedRelease)
        val status = Bundle().apply { putString("official_update_result", result.toString()) }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, status)
    }

    @Test
    fun officialWebsiteRecoversWhenTheApiIsUnavailable() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveWebsiteUpdateCheck") == "true")
        val source = GithubUpdates(BuildConfig.RELEASE_CERTIFICATE_SHA256) { url, limit ->
            if (url.startsWith(RELEASES_API)) throw SocketTimeoutException("simulated API timeout")
            readGithubDocument(url, limit)
        }
        val result = runBlocking {
            source.check(true, BuildConfig.VERSION_CODE.toLong(), Build.SUPPORTED_ABIS.toList(), null)
        }
        assertTrue(result != UpdateCheck.NoPublishedRelease)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("website_update_result", result.toString())
        })
    }
}
