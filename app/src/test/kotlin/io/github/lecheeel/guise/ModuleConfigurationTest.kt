package io.github.lecheeel.guise

import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleConfigurationTest {
    private val first = "test.probe.first"
    private val second = "test.probe.second"
    private val shared = HookProfiles(properties = PropertiesProfile(model = "shared"), timezone = "UTC")
    private val legacy = HookProfiles(properties = PropertiesProfile(model = "legacy"))

    @Test
    fun legacyProfilesRemainEnabledWithoutAnExplicitAllowlist() {
        val configuration = ModuleConfiguration(overrides = mapOf(first to legacy))
        assertEquals(setOf(first), configuration.allowedPackages)
        assertEquals(legacy.copy(packageName = first), configuration.effectiveProfile(first))
        assertFalse(configuration.effectiveProfile(second).isAvailable)
    }

    @Test
    fun explicitAllowlistCanExcludeALegacyProfile() {
        val configuration = ModuleConfiguration(
            profile = shared,
            scope = AppScope(allowlist = setOf(second)),
            overrides = mapOf(first to legacy)
        )
        assertEquals(legacy.copy(packageName = first), configuration.overrideFor(first))
        assertFalse(configuration.effectiveProfile(first).isAvailable)
        assertEquals(shared.copy(packageName = second), configuration.effectiveProfile(second))
        assertFalse(configuration.copy(scope = AppScope(allowlist = emptySet())).matches(second))
    }

    @Test
    fun blocklistKeepsOverridesAndExcludesFrameworkPackages() {
        val configuration = ModuleConfiguration(
            profile = shared,
            scope = AppScope(ScopeMode.BLOCKLIST, setOf(second), setOf(second)),
            overrides = mapOf(first to legacy)
        )
        val restored = Json.decodeFromString<ModuleConfiguration>(Json.encodeToString(configuration))
        assertTrue(restored.matches(first))
        assertFalse(restored.matches(second))
        assertFalse(restored.matches("android"))
        assertFalse(restored.matches("com.android.phone"))
        assertFalse(restored.matches("io.github.lecheeel.guise"))
        assertEquals(legacy.copy(packageName = first), restored.effectiveProfile(first))
        assertEquals(shared.copy(packageName = first), restored.copy(overrides = emptyMap()).effectiveProfile(first))
        assertEquals(setOf(second), restored.allowedPackages)
    }

    @Test
    fun availabilityMatchesEffectiveProfilesAcrossScopeModesAndOverrides() {
        val overrides = mapOf(first to legacy, second to HookProfiles.Empty.copy(packageName = second))
        val configurations = listOf(
            ModuleConfiguration(overrides = overrides),
            ModuleConfiguration(profile = shared, scope = AppScope(allowlist = setOf(second, "test.other")), overrides = overrides),
            ModuleConfiguration(profile = shared, scope = AppScope(mode = ScopeMode.BLOCKLIST, blocklist = setOf(first)), overrides = overrides),
        )
        for (configuration in configurations) {
            for (pkg in listOf(first, second, "test.other", "com.android.phone")) {
                assertEquals(pkg, configuration.effectiveProfile(pkg).isAvailable, configuration.hasEffectiveProfile(pkg))
            }
        }
    }
}
