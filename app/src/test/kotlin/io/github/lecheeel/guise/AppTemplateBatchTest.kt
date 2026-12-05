package io.github.lecheeel.guise

import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.ui.screen.profile.template.planAppTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTemplateBatchTest {
    private val first = "com.test.first"
    private val second = "com.test.second"
    private val third = "com.test.third"

    @Test
    fun mergesEachAppFromItsOwnOverrideOrSharedProfile() {
        val common = HookProfiles(timezone = "America/Toronto", fontScale = 1.3f)
        val individual = HookProfiles(wifiSsid = "Keep this", fontScale = 1.1f)
        val current = ModuleConfiguration(
            profile = common,
            scope = AppScope(allowlist = setOf(first, second)),
            overrides = mapOf(first to individual),
        )
        val chosen = setOf(first, second, third)
        val plan = planAppTemplate(current, HookProfiles(fontScale = 1.5f), chosen, chosen)

        assertEquals(setOf(third), plan.unavailable)
        assertEquals(mapOf(first to individual.copy(fontScale = 1.5f), second to common.copy(fontScale = 1.5f)),
            plan.changes.associate { it.packageName to it.after })
        assertTrue(plan.changes.none { it.entersScope })
    }

    @Test
    fun implicitScopeMayAdmitNewAppAndMatchingValuesKeepInheritance() {
        val shared = HookProfiles(fontScale = 1.5f)
        val current = ModuleConfiguration(profile = shared, overrides = mapOf(first to shared))
        val chosen = setOf(first, second)
        val plan = planAppTemplate(current, shared, chosen, chosen)

        assertEquals(second, plan.changes.single().packageName)
        assertTrue(plan.changes.single().entersScope)
        assertEquals(shared, plan.changes.single().after)
        assertTrue(planAppTemplate(current.copy(scope = AppScope(allowlist = chosen)), shared, chosen, chosen).changes.isEmpty())
    }

    @Test
    fun checksBlocklistInstalledAppsAndTemplateValidation() {
        val current = ModuleConfiguration(scope = AppScope(mode = ScopeMode.BLOCKLIST, blocklist = setOf(first)))
        val packages = setOf(first, second, third, "android")
        val installed = packages - third
        val plan = planAppTemplate(current, HookProfiles(versionCode = Long.MAX_VALUE, densityDpi = -10), packages, installed)

        assertEquals(setOf(first, third, "android"), plan.unavailable)
        assertEquals(second, plan.changes.single().packageName)
        assertEquals(HookProfiles(versionCode = Long.MAX_VALUE), plan.changes.single().after)
    }
}
