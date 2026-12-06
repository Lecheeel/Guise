package io.github.lecheeel.guise

import io.github.lecheeel.guise.client.newlyEffectiveAllowlistedApps
import io.github.lecheeel.guise.client.shouldReloadApp
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.profile.changedApprovedAppProfiles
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
    fun missingMirrorOnlyReloadsAuthorizedAppProcesses() {
        assertEquals(setOf("com.example.app", "com.example.override"), changedApprovedAppProfiles(approved, null, before))
    }

    @Test
    fun deviceOnlyChangesDoNotScheduleAppReloads() {
        val after = before.copy(device = DeviceProfile(enabled = true, profile = HookProfiles(wifiSsid = "test")))
        assertEquals(emptySet<String>(), changedApprovedAppProfiles(approved, before, after))
    }

    @Test
    fun deviceIdentifiersReloadEveryApprovedApplicationProfile() {
        val after = before.copy(
            device = DeviceProfile(
                enabled = true,
                profile = HookProfiles(gaid = "38400000-8cf0-11bd-b23e-10b96e4ef00d"),
            ),
        )
        assertEquals(
            setOf("com.example.app", "com.example.override"),
            changedApprovedAppProfiles(approved, before, after),
        )
        val empty = ModuleConfiguration(scope = AppScope(allowlist = setOf("com.example.new")))
        val added = empty.copy(device = DeviceProfile(enabled = true, profile = HookProfiles(oaid = "device-oaid")))
        assertEquals(setOf("com.example.new"), newlyEffectiveAllowlistedApps(empty, added))
    }

    @Test
    fun virtualCameraReloadsOnlyTheApprovedTargetOnStartAndStop() {
        val target = "com.example.app"
        val stopped = before.copy(scope = AppScope(allowlist = emptySet()))
        val started = stopped.copy(virtualCamera = VirtualCameraSession(target))
        assertEquals(setOf(target), changedApprovedAppProfiles(approved, stopped, started))
        assertEquals(setOf(target), changedApprovedAppProfiles(approved, started, stopped))
        assertEquals(emptySet<String>(), changedApprovedAppProfiles(approved - target, stopped, started))
        assertEquals(stopped.effectiveProfile(target), started.effectiveProfile(target))
    }

    @Test
    fun screenshotPolicyChangesReloadOnlyProfilesThatUseTheSharedSettings() {
        val after = before.copy(profile = before.profile.copy(allowScreenshots = false))
        assertEquals(setOf("com.example.app"), changedApprovedAppProfiles(approved, before, after))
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
        shouldReloadApp(process, uid, changedApprovedAppProfiles(approved, before, after)) { 10_001 }
}
