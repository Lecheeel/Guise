package io.github.lecheeel.guise.hook.profile

import org.junit.Assert.assertEquals
import org.junit.Test

class IdentifierValueOverridesTest {
    @Test
    fun identifierConfigurationRoundTripsAndReadsOlderProfiles() {
        val profile = HookProfiles(
            imei = "490154203237518",
            meid = "A0000001234567",
            imsi = "310260123456789",
            iccid = "89014103211118510720",
            ssaid = "0123456789abcdef",
            gaid = "38400000-8cf0-11bd-b23e-10b96e4ef00d",
            oaid = "38400000-8cf0-11bd-b23e-10b96e4ef00d",
            msaAaid = "test-msa-aaid",
            serialNumber = "DEVICE-1234",
            bluetoothMac = "02:11:22:33:44:55",
        )
        assertEquals(profile, HookProfiles.fromJsonStr(profile.toJsonStr()))
        assertEquals("legacy", HookProfiles.fromJsonStr("""{"versionName":"legacy"}""").versionName)
    }

    @Test
    fun mapsPublicAndLegacyTelephonyMethodsToConfiguredValues() {
        val profile = HookProfiles(
            imei = "490154203237518",
            meid = "A0000001234567",
            imsi = "310260123456789",
            iccid = "89014103211118510720",
        )
        assertEquals(profile.imei, profile.telephonyIdentifierFor("getImei"))
        assertEquals(profile.meid, profile.telephonyIdentifierFor("getMeid"))
        assertEquals(profile.imsi, profile.telephonyIdentifierFor("getSubscriberId"))
        assertEquals(profile.iccid, profile.telephonyIdentifierFor("getSimSerialNumber"))
        assertEquals(profile.meid, profile.telephonyIdentifierFor("getDeviceId", profile.meid))
        assertEquals(profile.imei, profile.telephonyIdentifierFor("getDeviceId", profile.imei))
        assertEquals(profile.imei?.take(8), profile.telephonyIdentifierFor("getTypeAllocationCode"))
        assertEquals(profile.meid?.take(8), profile.telephonyIdentifierFor("getManufacturerCode"))
    }
}
