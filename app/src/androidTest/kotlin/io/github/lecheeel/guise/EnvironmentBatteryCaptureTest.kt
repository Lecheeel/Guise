package io.github.lecheeel.guise

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.environment.ReadingStatus
import io.github.lecheeel.guise.data.environment.captureBattery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentBatteryCaptureTest {
    @Test
    fun capturesPlatformBatteryLevel() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val reading = captureBattery(instrumentation.targetContext)
        val expected = InstrumentationRegistry.getArguments().getString("expectedBattery")?.toInt()
        val level = reading.data
        if (level == null) {
            assertEquals(ReadingStatus.UNAVAILABLE, reading.status)
        } else {
            assertEquals(ReadingStatus.CAPTURED, reading.status)
            assertTrue(level in 0..100)
            instrumentation.sendStatus(1, Bundle().apply { putInt("batteryPercent", level) })
        }
        if (expected != null) assertEquals(expected, level)
    }
}
