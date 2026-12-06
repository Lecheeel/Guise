package io.github.lecheeel.guise.hook.hooker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvertisingIdentifierTargetsTest {
    @Test
    fun identifiesGoogleAndManufacturerAdvertisingSdkMethods() {
        assertEquals(
            AdvertisingIdentifierKind.GAID,
            AdvertisingIdentifierTargets.kind("com.google.android.gms.ads.identifier.AdvertisingIdClient\$Info", "getId"),
        )
        assertEquals(
            AdvertisingIdentifierKind.OAID,
            AdvertisingIdentifierTargets.kind("com.huawei.hms.ads.identifier.AdvertisingIdClient\$Info", "getId"),
        )
        assertEquals(
            AdvertisingIdentifierKind.OAID,
            AdvertisingIdentifierTargets.kind("com.bun.provider.IdSupplier", "getOAID"),
        )
        assertEquals(
            AdvertisingIdentifierKind.MSA_AAID,
            AdvertisingIdentifierTargets.kind("com.bun.provider.IdSupplier", "getAAID"),
        )
        assertEquals(
            AdvertisingIdentifierKind.OAID,
            AdvertisingIdentifierTargets.kind("com.heytap.openid.sdk.OpenIDSDK", "getSerID"),
        )
    }

    @Test
    fun observesOnlyKnownIdentifierSdkPackagesAndOaidRequests() {
        assertTrue(AdvertisingIdentifierTargets.isSdkClass("com.bun.provider.Identifier"))
        assertTrue(AdvertisingIdentifierTargets.isSdkClass("com.android.id.impl.IdProviderImpl"))
        assertFalse(AdvertisingIdentifierTargets.isSdkClass("com.example.analytics.Identifier"))
        assertTrue(AdvertisingIdentifierTargets.needsOuidArgument("getSerID"))
        assertTrue(AdvertisingIdentifierTargets.requestsOaid(listOf(null, "OUID", "pkg")))
        assertFalse(AdvertisingIdentifierTargets.requestsOaid(listOf(null, "DUID", "pkg")))
    }
}
