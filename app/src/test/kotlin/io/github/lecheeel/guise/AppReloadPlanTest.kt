package io.github.lecheeel.guise

import io.github.lecheeel.guise.client.newlyEffectiveAllowlistedApps
import io.github.lecheeel.guise.client.shouldReloadApp
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppReloadPlanTest {
    private val approved = setOf("com.example.app", "com.example.override", "system", "com.android.phone")
    private val before = ModuleConfiguration(
        scope = AppScope(allowlist = approved),
        profile = HookProfiles(versionCode = 1),
        overrides = mapOf("com.example.override" to HookProfiles(versionCode = 50)),
    )

    @Test
    fun changesOnlyReloadAffectedApprovedProcessesForThisUser() {
        val after = before.copy(profile = HookProfiles(versionCode = 2))
        assertTrue(shouldReload("com.example.app", 10_001, after))
        assertTrue(shouldReload("com.example.app:remote", 10_001, after))
        assertFalse(shouldReload("com.example.app", 1_010_001, after))
        assertFalse(shouldReload("com.example.override", 10_001, after))
        assertFalse(shouldReload("com.example.other", 10_001, after))
        assertFalse(shouldReload("system", 1000, after))
        assertFalse(shouldReload("com.android.phone", 1001, after))
    }

    @Test
    fun leavingTheAllowlistReloadsTheOldProcessToRetireItsHooks() {
        val after = before.copy(scope = AppScope(allowlist = emptySet()))
        assertTrue(shouldReload("com.example.app", 10_001, after))
        assertTrue(shouldReload("com.example.override", 10_001, after))
        assertFalse(shouldReload("com.example.app", 10_001, before))
    }

    @Test
    fun savingAnAllowlistRequestsOnlyAppsThatNewlyHaveAProfile() {
        val added = before.copy(scope = AppScope(allowlist = approved + "com.example.new"))
        assertEquals(setOf("com.example.new"), newlyEffectiveAllowlistedApps(before, added))
        assertEquals(emptySet<String>(), newlyEffectiveAllowlistedApps(added, added))

        val noSharedProfile = added.copy(profile = HookProfiles.Empty)
        assertEquals(setOf("com.example.app", "com.example.new"), newlyEffectiveAllowlistedApps(noSharedProfile, added))

        val blocklist = added.copy(scope = AppScope(mode = ScopeMode.BLOCKLIST))
        assertEquals(emptySet<String>(), newlyEffectiveAllowlistedApps(added, blocklist))
        assertEquals(
            setOf("com.example.app", "com.example.override", "com.example.new"),
            newlyEffectiveAllowlistedApps(blocklist, added),
        )
    }

    private fun shouldReload(process: String, uid: Int, after: ModuleConfiguration) =
        shouldReloadApp(process, uid, approved, before, after) { 10_001 }
}
