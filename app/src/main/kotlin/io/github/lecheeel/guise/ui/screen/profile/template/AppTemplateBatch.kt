package io.github.lecheeel.guise.ui.screen.profile.template

import android.content.pm.PackageManager
import com.highcapable.betterandroid.system.extension.component.getPackageInfoOrNull
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfilesReviseItemsDef
import io.github.lecheeel.guise.ui.screen.profile.editor.applyTemplate

internal data class TemplateAppChange(
    val packageName: String,
    val before: HookProfiles,
    val after: HookProfiles,
    val entersScope: Boolean,
)

internal data class AppTemplatePlan(
    val changes: List<TemplateAppChange>,
    val unavailable: Set<String>,
)

internal class AppTemplateReviewChanged : IllegalStateException()

internal val appTemplateEditors = ProfilesReviseItemsDef.flatten().filterIsInstance<ProfileReviseEditor.Editor<*>>()

internal fun ModuleConfiguration.acceptsAppTemplate(packageName: String): Boolean =
    AppScope.supports(packageName) && (matches(packageName) || (scope.mode == ScopeMode.ALLOWLIST && scope.allowlist == null))

internal fun planAppTemplate(
    configuration: ModuleConfiguration,
    template: HookProfiles,
    packages: Set<String>,
    installed: Set<String>,
): AppTemplatePlan {
    val eligible = packages.filterTo(mutableSetOf()) { it in installed && configuration.acceptsAppTemplate(it) }
    val supported = appTemplateEditors.applyTemplate(HookProfiles.Empty, template)
    val changes = if (supported.isAvailable) eligible.sorted().mapNotNull { packageName ->
        val base = configuration.overrides[packageName] ?: configuration.profile
        val merged = appTemplateEditors.applyTemplate(base, supported).copy(packageName = null)
        val entersScope = !configuration.matches(packageName)
        if (base == merged && !entersScope) null else TemplateAppChange(packageName, base, merged, entersScope)
    } else emptyList()
    return AppTemplatePlan(changes, packages - eligible)
}

internal suspend fun applyAppTemplate(
    store: ModuleStore.Hooker,
    packageManager: PackageManager,
    scopeRequests: PendingScopeRequests,
    template: HookProfiles,
    packages: Set<String>,
    reviewed: AppTemplatePlan,
) = FrameworkClient.saveAppSettings(
    store,
    packageManager,
    scopeRequests,
    editedPackages = reviewed.changes.mapTo(mutableSetOf(), TemplateAppChange::packageName),
) {
    check(reviewed.changes.isNotEmpty())
    val installed = packages.filterTo(mutableSetOf()) { packageManager.getPackageInfoOrNull(it) != null }
    store.updateConfiguration { current ->
        val actual = planAppTemplate(current, template, packages, installed)
        if (actual != reviewed || current.environmentReplay != null) throw AppTemplateReviewChanged()
        current.copy(overrides = current.overrides + actual.changes.associate { it.packageName to it.after })
    }
}
