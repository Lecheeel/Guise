package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppTemplateReviewDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileTemplatePreviewDestination
import io.github.lecheeel.guise.ui.compontent.AppListItem
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.launch.AppListLayout
import io.github.lecheeel.guise.ui.screen.launch.AppListRefreshButton
import io.github.lecheeel.guise.ui.screen.launch.AppSearch
import io.github.lecheeel.guise.ui.screen.profile.ReplayLockedProfileRoute
import io.github.lecheeel.guise.util.app.AppSortOrder
import kotlinx.coroutines.flow.update
import org.koin.compose.koinInject

internal const val APP_TEMPLATE_BATCH_PROFILE = "appTemplateBatchProfile"
private const val APP_TEMPLATE_BATCH_TARGETS = "appTemplateBatchTargets"

internal fun templateTargetSelection(preview: SavedStateHandle, targets: SavedStateHandle) =
    preview.getMutableStateFlow(
        APP_TEMPLATE_BATCH_TARGETS,
        targets.get<ArrayList<String>>(APP_TEMPLATE_BATCH_TARGETS) ?: arrayListOf(),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppTemplateTargetsRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val focus = LocalFocusManager.current
    val store = koinInject<ModuleStore.Hooker>()
    val apps = koinInject<AppsStore>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val state by apps.appState.collectAsStateWithLifecycle()
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val selectionState = remember(entry) {
        val preview = nav.getBackStackEntry<ProfileTemplatePreviewDestination>()
        templateTargetSelection(preview.savedStateHandle, entry.savedStateHandle)
    }
    val selection by selectionState.collectAsStateWithLifecycle()
    val selected = remember(selection) { selection.toSet() }
    val listState = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apps.refreshIfStale() }

    if (configuration.environmentReplay != null) {
        ReplayLockedProfileRoute(R.string.template_choose_apps)
        return
    }

    val catalog = state.catalog
    val installed = remember(catalog) { catalog?.ordered(AppSortOrder.NAME).orEmpty().filter { AppScope.supports(it.packageName) } }
    val queryText = query.trim()
    val matching = remember(installed, queryText) {
        if (queryText.isEmpty()) installed else installed.filter { app ->
            app.name.contains(queryText, ignoreCase = true) || app.packageName.contains(queryText, ignoreCase = true)
        }
    }
    val visible = remember(matching, showSystem, selectedOnly, selected) {
        matching.filter { app ->
            val checked = app.packageName in selected
            (!app.isSystemApp || showSystem || checked) && (!selectedOnly || checked)
        }
    }
    val installedNames = remember(installed) { installed.mapTo(mutableSetOf()) { it.packageName } }
    val unavailable = remember(catalog, installedNames, selected, queryText) {
        if (catalog == null) emptyList() else (selected - installedNames)
            .filter { it.contains(queryText, ignoreCase = true) }.sorted()
    }
    val canReview = selected.any { it in installedNames && configuration.acceptsAppTemplate(it) }

    fun select(packageName: String, checked: Boolean) {
        selectionState.update { current ->
            if (checked && packageName !in current) ArrayList(current + packageName)
            else if (!checked) ArrayList(current - packageName)
            else current
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.template_choose_apps)) },
            navigationIcon = { ArrowBackButton() },
            actions = { AppListRefreshButton(state.isLoading) { apps.refresh(force = true) } },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            AppListLayout(listState, modifier = Modifier.weight(1f), search = {
                AppSearch(query) {
                    listState.requestScrollToItem(0)
                    query = it
                }
            }, controls = {
                FlowRow(
                    Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(showSystem, {
                        listState.requestScrollToItem(0)
                        showSystem = !showSystem
                    }, { Text(stringResource(R.string.settings_system_apps)) })
                    FilterChip(selectedOnly, {
                        listState.requestScrollToItem(0)
                        selectedOnly = !selectedOnly
                    }, { Text(stringResource(R.string.scope_selected_only)) })
                }
            }) {
                if (state.isLoading) item(key = "list:loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (visible.isEmpty() && unavailable.isEmpty()) item(key = "list:empty") {
                    Text(
                        stringResource(if (installed.isEmpty()) R.string.settings_no_apps_access else R.string.settings_no_results),
                        Modifier.padding(16.dp),
                    )
                }
                items(visible, key = { it.packageName }) { app ->
                    val name = app.packageName
                    val checked = name in selected
                    val eligible = configuration.acceptsAppTemplate(name)
                    val status = when {
                        !eligible -> R.string.scope_excluded
                        !configuration.matches(name) -> R.string.template_batch_enters_scope
                        name in approved.orEmpty() -> R.string.scope_authorized
                        approved != null -> R.string.scope_needs_approval
                        else -> R.string.scope_approval_unknown
                    }
                    AppListItem(
                        app = app,
                        modifier = Modifier.toggleable(checked, enabled = eligible || checked, role = Role.Checkbox) {
                            select(name, it)
                        },
                        status = stringResource(status),
                        trailing = { Checkbox(checked, onCheckedChange = null, enabled = eligible || checked) },
                    )
                }
                items(unavailable, key = { it }) { packageName ->
                    ListItem(
                        content = { Text(packageName) },
                        supportingContent = { Text(stringResource(R.string.scope_app_uninstalled)) },
                        trailingContent = { Checkbox(true, onCheckedChange = null) },
                        modifier = Modifier.toggleable(true, role = Role.Checkbox) { select(packageName, it) },
                    )
                }
            }
            Button(
                onClick = {
                    focus.clearFocus()
                    nav.navigate(AppTemplateReviewDestination) { launchSingleTop = true }
                },
                enabled = canReview,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) { Text(pluralStringResource(R.plurals.template_review_apps, selected.size, selected.size)) }
        }
    }
}
