package io.github.lecheeel.guise.ui.screen.profile

import io.github.lecheeel.guise.client.FrameworkWork
import io.github.lecheeel.guise.client.ProfileSyncPhase
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration

internal enum class AppProfileApplyState {
    OUT_OF_SCOPE, OFFLINE, SYNCING, SYNC_FAILED, APPROVAL_UNKNOWN, NEEDS_APPROVAL, APPROVAL_REQUESTED, APPROVAL_INCOMPLETE,
    RELOAD_PENDING, SYNCED,
}

internal fun appProfileApplyState(
    configuration: ModuleConfiguration,
    packageName: String,
    work: FrameworkWork,
    approved: Set<String>?,
    requested: Set<String> = emptySet(),
): AppProfileApplyState? {
    val reloadPending = packageName in work.reloadPackages
    val hasProfile = configuration.hasConfiguredProfile(packageName)
    if (!reloadPending && !hasProfile && !configuration.overrideFor(packageName).isAvailable) return null
    if (!reloadPending && !configuration.matches(packageName)) return AppProfileApplyState.OUT_OF_SCOPE

    return when (work.sync) {
        ProfileSyncPhase.DISCONNECTED -> AppProfileApplyState.OFFLINE
        ProfileSyncPhase.SYNCING -> AppProfileApplyState.SYNCING
        ProfileSyncPhase.FAILED -> AppProfileApplyState.SYNC_FAILED
        ProfileSyncPhase.READY -> when {
            approved == null -> AppProfileApplyState.APPROVAL_UNKNOWN
            packageName in approved -> if (reloadPending) AppProfileApplyState.RELOAD_PENDING else AppProfileApplyState.SYNCED
            !hasProfile -> null
            packageName in requested -> AppProfileApplyState.APPROVAL_REQUESTED
            packageName in work.unapprovedScopePackages -> AppProfileApplyState.APPROVAL_INCOMPLETE
            packageName in work.submittedScopePackages -> AppProfileApplyState.APPROVAL_REQUESTED
            else -> AppProfileApplyState.NEEDS_APPROVAL
        }
    }
}
