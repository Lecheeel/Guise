package io.github.lecheeel.guise

import android.util.AtomicFile
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.update.DownloadState
import io.github.lecheeel.guise.update.ReleaseApk
import io.github.lecheeel.guise.update.ReleaseApkVerifier
import io.github.lecheeel.guise.update.ReleaseManifest
import io.github.lecheeel.guise.update.UpdateDownloadQueue
import io.github.lecheeel.guise.update.UpdateDownloadTransport
import io.github.lecheeel.guise.update.UpdateOffer
import io.github.lecheeel.guise.update.UpdateSource
import io.github.lecheeel.guise.update.releaseJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

class UpdateDownloadQueueTest {
    @get:Rule val files = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private val payload = "verified update".encodeToByteArray()
    private val pin = "a".repeat(64)
    private val offer = UpdateOffer("2.0.0", 23, ReleaseApk(
        "arm64-v8a", payload.size.toLong(), MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) },
        pin, "Guise-2.0.0-arm64-v8a.apk", listOf("https://downloads.example.com/guise.apk"),
    ), githubAssetId = 99)

    @Test
    fun resumesAfterFailureAndRejectsWrongBytesBeforeHandingOutAnArchive() = runBlocking {
        val transport = FakeTransport()
        var inspections = 0
        val verify: (File, UpdateOffer) -> Unit = { _, _ -> inspections++ }
        assertEquals(1, queue(transport, verify = verify).start(offer) { 22 }.sourceNumber)
        transport.attempts.getValue(1L).state = DownloadState.Failed

        // A completion for a different download must leave the failed attempt in place.
        queue(transport, verify = verify).completed(438)
        assertEquals(1, transport.started.size)
        queue(transport, verify = verify).completed(1)
        assertEquals(2, transport.started.size)
        queue(transport, verify = verify).completed(1)
        assertEquals(2, transport.started.size)

        transport.finish(2L) { ByteArray(payload.size).inputStream() }
        queue(transport, verify = verify).completed(2)
        assertEquals(0, inspections)
        assertEquals(3, queue(transport, verify = verify).state()?.sourceNumber)
        assertFalse(readyFile().exists())

        transport.finish(3L) { payload.inputStream() }
        queue(transport, verify = verify).completed(3)
        val final = queue(transport, verify = verify)
        assertEquals(DownloadState.Ready, final.state()?.state)
        assertEquals(payload.toList(), final.readyArchive { 22 }.readBytes().toList())
        assertEquals(1, inspections)
        assertEquals(offer.sources, transport.started)
        final.cancel()
        assertFalse(readyFile().exists())
        assertNull(queue(transport).state())
        assertEquals(emptyMap<Long, Attempt>(), transport.attempts)
    }

    @Test
    fun recoversTheEnqueuedAttemptWhenTheIdHasNotBeenWrittenAndRetriesAnExhaustedPlan() = runBlocking {
        val transport = FakeTransport()
        val noMirror = offer.copy(apk = offer.apk.copy(downloadUrls = emptyList()), githubAssetId = null)
        queue(transport).start(noMirror) { 22 }
        val recorded = releaseJson.parseToJsonElement(journalFile().readText()).jsonObject
        journalFile().writeText(JsonObject(recorded - "id").toString())
        assertEquals(DownloadState.InProgress(0, false), queue(transport).state()?.state)
        assertEquals(1, transport.started.size)

        transport.attempts.clear()
        assertEquals(DownloadState.Failed, queue(transport).state()?.state)
        assertEquals(1, transport.started.size)
        assertEquals(DownloadState.InProgress(0, false), queue(transport).retry { 22 }.state)
        assertEquals(2, transport.started.size)
    }

    @Test
    fun readsTheLegacyJournalAndRevalidatesTheDownloadedFileAfterCacheEviction() = runBlocking {
        val transport = FakeTransport()
        val oldOffer = offer.copy(apk = offer.apk.copy(downloadUrls = emptyList()), githubAssetId = null)
        transport.enqueue(oldOffer.sources.single(), oldOffer.apk.file, "${oldOffer.apk.file}.download")
        transport.finish(1) { payload.inputStream() }
        journalFile().writeText(buildJsonObject {
            put("offer", releaseJson.parseToJsonElement(releaseJson.encodeToString(oldOffer)))
            put("id", 1)
        }.toString())
        assertEquals(DownloadState.Ready, queue(transport).state()?.state)
        readyFile().delete()
        assertEquals(DownloadState.Ready, queue(transport).state()?.state)
        assertEquals(1, transport.started.size)
        assertNull(queue(transport, installed = 23).state())
        assertFalse(readyFile().exists())
        assertEquals(emptyMap<Long, Attempt>(), transport.attempts)
    }

    @Test
    fun stagesTheRealSignedArchiveAndChecksThePackageBeforeReady() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("publishedUpdateFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = File(context.cacheDir, "published-update-test")
        val manifest = releaseJson.decodeFromString<ReleaseManifest>(File(fixture, "release-manifest.json").readText())
        val apk = checkNotNull(manifest.selectApk(android.os.Build.SUPPORTED_ABIS.toList(), null))
        val published = UpdateOffer(manifest.version, manifest.versionCode, apk)
        val verifier = ReleaseApkVerifier(context.packageManager, BuildConfig.RELEASE_CERTIFICATE_SHA256)
        val transport = FakeTransport()
        val verify: (File, UpdateOffer) -> Unit = { file, value ->
            verifier.verifyArchive(file, manifest.packageName ?: "com.houvven.guise", value, published.versionCode - 1)
        }
        queue(transport, installed = published.versionCode - 1, verify = verify).start(published) { published.versionCode - 1 }
        transport.finish(1) { File(fixture, apk.file).inputStream() }
        val resumed = queue(transport, installed = published.versionCode - 1, verify = verify)
        resumed.completed(1)
        assertEquals(DownloadState.Ready, resumed.state()?.state)
        assertEquals(apk.bytes, resumed.readyArchive { published.versionCode - 1 }.length())
    }

    private fun queue(transport: FakeTransport, installed: Long = 22, verify: (File, UpdateOffer) -> Unit = { _, _ -> }) =
        UpdateDownloadQueue(transport, AtomicFile(journalFile()), files.root, installed, verify)

    private fun journalFile() = File(files.root, "update-download.json")
    private fun readyFile() = File(files.root, "verified-updates/update-${offer.versionCode}.apk")

    private data class Attempt(
        val source: UpdateSource,
        val destination: String,
        var state: DownloadState = DownloadState.InProgress(0, false),
        var open: (() -> InputStream)? = null,
    )

    private class FakeTransport : UpdateDownloadTransport {
        val attempts = linkedMapOf<Long, Attempt>()
        val started = mutableListOf<UpdateSource>()

        fun finish(id: Long, content: () -> InputStream) {
            attempts.getValue(id).apply {
                open = content
                state = DownloadState.Ready
            }
        }

        override fun enqueue(source: UpdateSource, title: String, destination: String): Long {
            started += source
            return started.size.toLong().also { attempts[it] = Attempt(source, destination) }
        }

        override fun findId(source: UpdateSource, title: String, destination: String): Long? =
            attempts.entries.firstOrNull { it.value.source == source && it.value.destination == destination }?.key

        override fun state(id: Long) = attempts[id]?.state ?: DownloadState.Failed

        override fun open(id: Long) = checkNotNull(attempts.getValue(id).open).invoke()

        override fun remove(id: Long) { attempts.remove(id) }
    }
}
