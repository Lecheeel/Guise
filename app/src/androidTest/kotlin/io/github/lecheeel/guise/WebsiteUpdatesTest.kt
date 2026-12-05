package io.github.lecheeel.guise

import io.github.lecheeel.guise.update.GithubUpdates
import io.github.lecheeel.guise.update.RELEASES_API
import io.github.lecheeel.guise.update.RELEASES_FEED
import io.github.lecheeel.guise.update.RELEASES_URL
import io.github.lecheeel.guise.update.RELEASE_PACKAGE
import io.github.lecheeel.guise.update.ReleaseApk
import io.github.lecheeel.guise.update.ReleaseManifest
import io.github.lecheeel.guise.update.STABLE_MANIFEST_URL
import io.github.lecheeel.guise.update.UpdateCheck
import io.github.lecheeel.guise.update.readReleaseFeed
import io.github.lecheeel.guise.update.releaseJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue

class WebsiteUpdatesTest {
    private val pin = "a".repeat(64)
    private val abi = "arm64-v8a"

    @Test
    fun previewFallsBackToOfficialTagsAndComparesVersionCodesWithStable() = runBlocking {
        val stable = manifest("2.1.0", 30)
        val preview = manifest("2.2.0-beta.1", 25)
        val seen = ConcurrentLinkedQueue<String>()
        val source = GithubUpdates(pin) { url, _ ->
            seen.add(url)
            when (url) {
                "$RELEASES_API?per_page=20" -> throw SocketTimeoutException()
                STABLE_MANIFEST_URL -> releaseJson.encodeToString(stable)
                RELEASES_FEED -> feed("$RELEASES_URL/tag/v2.3.0-alpha.1", "$RELEASES_URL/tag/v${preview.version}")
                "$RELEASES_URL/download/v2.3.0-alpha.1/release-manifest.json" -> null
                "$RELEASES_URL/download/v${preview.version}/release-manifest.json" -> releaseJson.encodeToString(preview)
                else -> error(url)
            }
        }

        val offer = (source.check(true, 22, listOf(abi), null) as UpdateCheck.Available).offer
        assertEquals(stable.version, offer.version)
        assertEquals(30L, offer.versionCode)
        assertEquals(5, seen.size)
    }

    @Test
    fun feedAcceptsOnlyVersionLinksForGuiseAndRejectsDocumentTypes() {
        val good = "2.2.0-beta.1"
        assertEquals(setOf(good), readReleaseFeed(feed(
            "https://github.com/other/Guise/releases/tag/v99.0.0-alpha.1",
            "$RELEASES_URL/tag/v2.2.0-beta.1/extra",
            "$RELEASES_URL/tag/v2.2.0-beta.1?x=1",
            "$RELEASES_URL/tag/guise-test-v2.2.0-beta.1",
            "$RELEASES_URL/tag/v$good",
            "$RELEASES_URL/tag/v$good",
        )))
        val withDocType = "<!DOCTYPE feed [<!ENTITY revision 'v99.0.0'>]>" + feed("$RELEASES_URL/tag/&revision;")
        assertThrows(IllegalStateException::class.java) { readReleaseFeed(withDocType) }
    }

    @Test
    fun aPreviewManifestMustMatchTheOfficialTag() {
        val source = GithubUpdates(pin) { url, _ ->
            when (url) {
                "$RELEASES_API?per_page=20" -> throw SocketTimeoutException()
                STABLE_MANIFEST_URL -> null
                RELEASES_FEED -> feed("$RELEASES_URL/tag/v2.2.0-beta.1")
                "$RELEASES_URL/download/v2.2.0-beta.1/release-manifest.json" ->
                    releaseJson.encodeToString(manifest("2.2.0-beta.2", 24))
                else -> error(url)
            }
        }
        assertThrows(java.io.IOException::class.java) { runBlocking { source.check(true, 22, listOf(abi), null) } }
    }

    private fun feed(vararg links: String) = links.joinToString("", "<feed xmlns=\"http://www.w3.org/2005/Atom\">", "</feed>") {
        "<entry><link rel=\"alternate\" href=\"$it\"/></entry>"
    }

    private fun manifest(version: String, code: Long) = ReleaseManifest(
        version, code, pin, listOf(ReleaseApk(abi, 1024L, "b".repeat(64), pin, "Guise-$version-$abi.apk")), RELEASE_PACKAGE,
    )
}
