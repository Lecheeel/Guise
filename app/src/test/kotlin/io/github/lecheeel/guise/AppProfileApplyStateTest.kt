package io.github.lecheeel.guise

import io.github.lecheeel.guise.client.FrameworkWork
import io.github.lecheeel.guise.client.ProfileSyncPhase
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.ui.screen.profile.AppProfileApplyState
import io.github.lecheeel.guise.ui.screen.profile.appProfileApplyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppProfileApplyStateTest {
    private val target = "com.example.target"
    private val configuration = ModuleConfiguration(
        profile = HookProfiles(fontScale = 1.3f),
        scope = AppScope(allowlist = setOf(target)),
    )
    private val ready = FrameworkWork(sync = ProfileSyncPhase.READY)

    @Test
    fun showsPhaseAndApprovalOfSavedEffectiveValues() {
        assertEquals(AppProfileApplyState.OFFLINE, appProfileApplyState(configuration, target, FrameworkWork(), null))
        assertEquals(AppProfileApplyState.SYNC_FAILED, appProfileApplyState(
            configuration, target, ready.copy(sync = ProfileSyncPhase.FAILED), setOf(target),
        ))
        assertEquals(AppProfileApplyState.APPROVAL_UNKNOWN, appProfileApplyState(configuration, target, ready, null))
        assertEquals(AppProfileApplyState.NEEDS_APPROVAL, appProfileApplyState(configuration, target, ready, emptySet()))
        assertEquals(AppProfileApplyState.APPROVAL_REQUESTED, appProfileApplyState(
            configuration, target, ready.copy(submittedScopePackages = listOf(target)), emptySet(),
        ))
        assertEquals(AppProfileApplyState.APPROVAL_REQUESTED, appProfileApplyState(
            configuration, target, ready, emptySet(), requested = setOf(target),
        ))
        assertEquals(AppProfileApplyState.SYNCED, appProfileApplyState(configuration, target, ready, setOf(target)))
    }

    @Test
    fun pendingRetirementRemainsVisibleWhenTheOverrideWasCleared() {
        val empty = ModuleConfiguration()
        val excluded = empty.copy(overrides = mapOf(target to HookProfiles(fontScale = 1.3f)), scope = AppScope(allowlist = emptySet()))
        assertNull(appProfileApplyState(empty, target, ready, setOf(target)))
        assertEquals(AppProfileApplyState.OUT_OF_SCOPE, appProfileApplyState(excluded, target, ready, setOf(target)))
        val pending = ready.copy(reloadPackages = listOf(target))
        assertEquals(AppProfileApplyState.RELOAD_PENDING, appProfileApplyState(empty, target, pending, setOf(target)))
        assertNull(appProfileApplyState(empty, target, pending, emptySet()))
    }

    @Test
    fun anUnapprovedRequestChangesStateWhenRetriedOrApproved() {
        val work = ready.copy(submittedScopePackages = listOf(target), unapprovedScopePackages = listOf(target))
        assertEquals(AppProfileApplyState.APPROVAL_INCOMPLETE, appProfileApplyState(configuration, target, work, emptySet()))
        assertEquals(AppProfileApplyState.APPROVAL_REQUESTED,
            appProfileApplyState(configuration, target, work, emptySet(), requested = setOf(target)))
        assertEquals(AppProfileApplyState.SYNCED, appProfileApplyState(configuration, target, work, setOf(target)))
    }
}
