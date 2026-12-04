package io.github.lecheeel.guise.hook.profile

fun changedApprovedAppProfiles(
    approved: Set<String>,
    previous: ModuleConfiguration?,
    current: ModuleConfiguration,
): Set<String> = approved.filterTo(mutableSetOf()) { packageName ->
    AppScope.supports(packageName) &&
        (previous == null || previous.effectiveProfile(packageName) != current.effectiveProfile(packageName) ||
            previous.cameraFor(packageName) != current.cameraFor(packageName))
}
