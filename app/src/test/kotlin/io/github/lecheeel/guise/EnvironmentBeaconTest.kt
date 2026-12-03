package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.environment.decodeBeacon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnvironmentBeaconTest {
    @Test
    fun decodesIBeaconUnsignedFieldsAndSignedCalibration() {
        val payload = "0215e2c56db5dffb48d2b060d0f5a71096e0f0120314c5".hexToByteArray()
        val beacon = requireNotNull(decodeBeacon(mapOf(0x004c to payload), emptyMap()))

        assertEquals("e2c56db5-dffb-48d2-b060-d0f5a71096e0", beacon.identifier)
        assertEquals(0xf012, beacon.major)
        assertEquals(0x0314, beacon.minor)
        assertEquals(-59, beacon.calibratedPowerDbm)
    }

    @Test
    fun doesNotClassifyTruncatedOrUnrelatedAdvertisementsAsBeacons() {
        assertNull(decodeBeacon(mapOf(0x004c to byteArrayOf(0x02, 0x15)), emptyMap()))
        assertNull(decodeBeacon(emptyMap(), mapOf("0000feaa-0000-1000-8000-00805f9b34fb" to byteArrayOf(0x00))))
    }
}
