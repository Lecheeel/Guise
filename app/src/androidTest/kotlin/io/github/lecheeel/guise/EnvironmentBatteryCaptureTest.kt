package io.github.lecheeel.guise

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.data.environment.ReadingStatus
import io.github.lecheeel.guise.data.environment.captureBattery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentBatteryCaptureTest {
    @Test
    fun capturesPlatformBatteryLevel() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val reading = captureBattery(instrumentation.targetContext)
        val arguments = InstrumentationRegistry.getArguments()
        val expected = arguments.getString("expectedBattery")?.toInt()
        val level = reading.data
        if (level == null) {
            assertEquals(ReadingStatus.UNAVAILABLE, reading.status)
        } else {
            assertEquals(ReadingStatus.CAPTURED, reading.status)
            assertTrue(level in 0..100)
            instrumentation.sendStatus(1, Bundle().apply { putInt("batteryPercent", level) })
        }
        if (expected != null) assertEquals(expected, level)
        arguments.getString("importCaptureAt")?.toLong()?.let { time ->
            val store = EnvironmentStore(instrumentation.targetContext)
            val document = captureDocument(time = time, batteryPercent = requireNotNull(level))
            val record = store.save(store.readImport { document.byteInputStream() })
            instrumentation.sendStatus(1, Bundle().apply { putString("importedCaptureId", record.id) })
        }
    }
}
