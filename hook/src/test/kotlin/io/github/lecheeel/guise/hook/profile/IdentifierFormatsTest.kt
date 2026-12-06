package io.github.lecheeel.guise.hook.profile

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentifierFormatsTest {
    @Test
    fun validatesTelephonyAndNetworkIdentifierFormats() {
        assertTrue(IdentifierFormats.isImei("490154203237518"))
        assertFalse(IdentifierFormats.isImei("490154203237519"))
        assertTrue(IdentifierFormats.isMeid("A0000001234567"))
        assertTrue(IdentifierFormats.isMeid("000000000000000001"))
        assertFalse(IdentifierFormats.isMeid("A000000123456"))
        assertTrue(IdentifierFormats.isImsi("310260123456789"))
        assertFalse(IdentifierFormats.isImsi("310260"))
        assertTrue(IdentifierFormats.isIccid("89014103211118510720"))
        assertFalse(IdentifierFormats.isIccid("89014103211118510A20"))
        assertTrue(IdentifierFormats.isMacAddress("02:11:22:33:44:55"))
        assertFalse(IdentifierFormats.isMacAddress("01:11:22:33:44:55"))
        assertFalse(IdentifierFormats.isMacAddress("00:00:00:00:00:00"))
    }

    @Test
    fun acceptsAdvertisingIdentifiersAndPrintableSerialValues() {
        assertTrue(IdentifierFormats.isAdvertisingIdentifier("38400000-8cf0-11bd-b23e-10b96e4ef00d"))
        assertFalse(IdentifierFormats.isAdvertisingIdentifier("contains whitespace"))
        assertTrue(IdentifierFormats.isSerialNumber("SN-1234_ABCD"))
        assertFalse(IdentifierFormats.isSerialNumber("serial\nnumber"))
    }
}
