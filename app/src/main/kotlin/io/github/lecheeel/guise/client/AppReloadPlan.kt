package io.github.lecheeel.guise.client

import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode

internal fun newlyEffectiveAllowlistedApps(before: ModuleConfiguration, after: ModuleConfiguration): Set<String> {
    if (after.scope.mode != ScopeMode.ALLOWLIST) return emptySet()
    val previousAllowlist = if (before.scope.mode == ScopeMode.ALLOWLIST) before.allowedPackages else emptySet()
    return after.allowedPackages.filterTo(mutableSetOf()) { packageName ->
        after.effectiveProfile(packageName).isAvailable &&
            (packageName !in previousAllowlist || !before.effectiveProfile(packageName).isAvailable)
    }
}

internal fun shouldReloadApp(
    processName: String,
    uid: Int,
    approved: Set<String>,
    before: ModuleConfiguration,
    after: ModuleConfiguration,
    packageUid: (String) -> Int?,
): Boolean {
    val packageName = processName.substringBefore(':')
    return packageName in approved && AppScope.supports(packageName) &&
        before.effectiveProfile(packageName) != after.effectiveProfile(packageName) &&
        packageUid(packageName) == uid
}
