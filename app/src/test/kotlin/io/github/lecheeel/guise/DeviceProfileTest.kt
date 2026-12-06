package io.github.lecheeel.guise

import io.github.lecheeel.guise.hook.hooker.device.CarrierPropertyEntry
import io.github.lecheeel.guise.hook.hooker.device.CarrierPropertyOverlay
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileTest {
    @Test
    fun deviceProfileIsIndependentOfAppScopeAndMigratesDisabled() {
        val legacy = Json.decodeFromString<ModuleConfiguration>("""{"profile":{"simOperator":"46000"}}""")
        assertEquals(HookProfiles.Empty, legacy.device.active)
        val profile = HookProfiles(simOperator = "310260")
        val device = DeviceProfile(enabled = true, profile = profile)
        val configuration = legacy.copy(scope = AppScope(allowlist = emptySet()), device = device)
        assertEquals(profile, configuration.device.active)
        assertFalse(configuration.effectiveProfile("com.example.test").isAvailable)
        val restored = Json.decodeFromString<ModuleConfiguration>(Json.encodeToString(configuration))
        assertEquals(device, restored.device)
        assertEquals(HookProfiles.Empty, restored.device.copy(enabled = false).active)
    }

    @Test
    fun deviceIdentityDefaultsFollowAppScopeAndAppOverridesWin() {
        val packageName = "com.example.target"
        val sharedTarget = "com.example.shared"
        val deviceIdentifiers = HookProfiles(
            imei = "490154203237518",
            gaid = "38400000-8cf0-11bd-b23e-10b96e4ef00d",
            serialNumber = "DEVICE-1234",
        )
        val appOverride = HookProfiles(gaid = "app-override")
        val configuration = ModuleConfiguration(
            scope = AppScope(allowlist = setOf(packageName, sharedTarget)),
            overrides = mapOf(packageName to appOverride),
            device = DeviceProfile(enabled = true, profile = deviceIdentifiers),
        )

        assertFalse(configuration.effectiveProfile("com.example.other").isAvailable)
        assertFalse(configuration.hasConfiguredProfile("com.example.other"))
        val shared = configuration.effectiveProfile(sharedTarget)
        assertEquals(deviceIdentifiers.imei, shared.imei)
        assertEquals(deviceIdentifiers.gaid, shared.gaid)
        assertTrue(configuration.hasEffectiveProfile(sharedTarget))

        val overridden = configuration.effectiveProfile(packageName)
        assertEquals(deviceIdentifiers.imei, overridden.imei)
        assertEquals("app-override", overridden.gaid)
        assertEquals(deviceIdentifiers.serialNumber, overridden.serialNumber)
    }

    @Test
    fun propertyRestorePreservesModemUpdatesAndSecondarySlot() {
        val owned = CarrierPropertyOverlay.create(listOf("46000", "46011"), "310260")
        assertEquals(listOf("46000", "45008"), owned.restore(listOf("310260", "45008")))
        assertEquals(listOf("46001", "45008"), owned.restore(listOf("46001", "45008")))
        val missing = CarrierPropertyOverlay.create(emptyList(), "310260")
        assertEquals(emptyList<String>(), missing.restore(listOf("310260")))
        assertEquals(listOf(null, "45008"), missing.restore(listOf("310260", "45008")))
    }

    @Test
    fun interruptedPropertyWriteRetainsTheOriginalAcrossBothOutcomes() {
        val original = listOf("46000")
        val committed = CarrierPropertyOverlay.create(original, "310260")
        val pending = CarrierPropertyOverlay.create(original, "44010")
        val entry = CarrierPropertyEntry(committed, pending)
        assertEquals(original, entry.owner(listOf("310260"))?.restore(listOf("310260")))
        assertEquals(original, entry.owner(listOf("44010"))?.restore(listOf("44010")))
    }
}
