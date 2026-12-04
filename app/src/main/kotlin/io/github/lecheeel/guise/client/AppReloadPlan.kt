package io.github.lecheeel.guise.client

import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration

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
