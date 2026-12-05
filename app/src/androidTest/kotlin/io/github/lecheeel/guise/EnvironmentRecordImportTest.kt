package io.github.lecheeel.guise

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files

class EnvironmentRecordImportTest {
    @Test
    fun exportedCapturesCanBePreviewedAndSavedWithTheirOriginalReadings() = withStores { original, destination ->
        val snapshot = original.readImport { captureDocument().byteInputStream() }
        val source = original.save(snapshot)
        val exported = ByteArrayOutputStream().also { stream -> original.writeExport(source.id) { stream } }.toByteArray()
        val preview = destination.readImport { exported.inputStream() }
        assertEquals(snapshot, preview)
        assertEquals(61, preview.batteryPercent)
        assertTrue(destination.list().isEmpty())

        val saved = destination.save(preview)
        assertNotEquals(source.id, saved.id)
        assertEquals(source.timestamp, saved.timestamp)
        assertEquals(preview, destination.read(saved.id))

        val legacy = destination.readImport { ("\uFEFF" + captureDocument(battery = false)).byteInputStream() }
        assertNull(legacy.batteryPercent)
        assertEquals(listOf(saved), destination.list())
    }

    @Test
    fun invalidRecordsLeaveTheDestinationUnchanged() = withStores { _, destination ->
        val tooManySignals = List(129) {
            """{"ssid":null,"bssid":"0A:00:00:00:00:01","frequencyMhz":2412,"rssiDbm":-50,"capabilities":null,"elapsedRealtimeMicros":0}"""
        }.joinToString(",")
        val tooMany = captureDocument().replace("\"wifi\":{\"status\":\"UNAVAILABLE\"}",
            "\"wifi\":{\"status\":\"CAPTURED\",\"data\":[$tooManySignals]}")
        val invalid = listOf(
            "{}".toByteArray(),
            captureDocument().replace("\"startedAtMillis\":1700030000001", "\"startedAtMillis\":-1").toByteArray(),
            captureDocument().replaceFirst("{", "{\"schemaVersion\":99,").toByteArray(),
            tooMany.toByteArray(),
            byteArrayOf(0xC3.toByte(), 0x28),
            ByteArray(8 * 1024 * 1024 + 1) { ' '.code.toByte() },
        )
        for ((index, bytes) in invalid.withIndex()) {
            val failure = runCatching { destination.readImport { bytes.inputStream() } }.exceptionOrNull()
            assertTrue("Invalid record $index must fail before saving", failure is Exception)
        }
        assertTrue(destination.list().isEmpty())
    }

    private fun withStores(block: suspend (EnvironmentStore, EnvironmentStore) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "guise-capture-import").toFile()
        fun store(name: String) = EnvironmentStore(object : ContextWrapper(context) {
            override fun getNoBackupFilesDir() = directory.resolve(name)
        })
        try {
            block(store("source"), store("destination"))
        } finally {
            directory.deleteRecursively()
        }
        Unit
    }
}

internal fun captureDocument(battery: Boolean = true, time: Long = 1700030000001L, batteryPercent: Int = 61): String {
    val readings = listOf("wifi", "gps", "satellites", "gnssMeasurements", "bluetooth", "cells", "carriers")
        .joinToString(",") { "\"$it\":{\"status\":\"UNAVAILABLE\"}" }
    val recordedBattery = if (battery) ",\"battery\":{\"status\":\"CAPTURED\",\"data\":$batteryPercent}" else ""
    return """{"startedAtMillis":$time,"finishedAtMillis":${time + 99L},$readings$recordedBattery}"""
}
