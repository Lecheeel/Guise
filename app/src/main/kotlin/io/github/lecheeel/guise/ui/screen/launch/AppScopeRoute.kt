package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.AppListScreen
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.AppListItem
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.compontent.rememberDraftEditor
import io.github.lecheeel.guise.util.app.AppSortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScopeRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val appsStore = koinInject<AppsStore>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val appState by appsStore.appState.collectAsStateWithLifecycle()
    val order by appsStore.sortOrder(AppListScreen.SCOPE).collectAsStateWithLifecycle()
    val service by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val requested by FrameworkClient.requestedPackages.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    val currentScope = configuration.scope.copy(allowlist = configuration.allowedPackages)
    var draftJson by rememberSaveable { mutableStateOf<String?>(null) }
    val draft = remember(draftJson, currentScope) {
        draftJson?.let { Json.decodeFromString<AppScope>(it) } ?: currentScope
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var rulesExpanded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val changed = draft != currentScope
    val pm = LocalContext.current.packageManager
    val scopeRequests = koinInject<PendingScopeRequests>()
    val editor = rememberDraftEditor(changed, onSaved = { draftJson = null }) {
        FrameworkClient.saveAppSettings(store, pm, scopeRequests) { store.setAppScope(draft) }.message
    }
    val selected = if (draft.mode == ScopeMode.ALLOWLIST) draft.allowlist.orEmpty() else draft.blocklist
    val catalog = appState.catalog
    val installed = remember(catalog) {
        catalog?.ordered(AppSortOrder.NAME).orEmpty().filter { AppScope.supports(it.packageName) }
    }
    val installedNames = remember(installed) { installed.mapTo(mutableSetOf()) { it.packageName } }
    val missing = remember(installedNames, configuration, approved) {
        val granted = approved ?: return@remember emptySet()
        installedNames.filterTo(mutableSetOf()) {
            it !in granted && configuration.hasEffectiveProfile(it)
        }
    }
    val queryText = query.trim()
    val visible = remember(catalog, order, installedNames, showSystem, selectedOnly, selected, queryText) {
        catalog?.ordered(order).orEmpty().filter { app ->
            app.packageName in installedNames && (!app.isSystemApp || showSystem || app.packageName in selected) &&
                (!selectedOnly || app.packageName in selected) &&
                (app.name.contains(queryText, ignoreCase = true) || app.packageName.contains(queryText, ignoreCase = true))
        }
    }
    val uninstalled = remember(selected, installedNames, queryText) {
        (selected - installedNames).filter { it.contains(queryText, ignoreCase = true) }.sorted()
    }

    fun edit(scope: AppScope) {
        if (!editor.saving) draftJson = if (scope == currentScope) null else Json.encodeToString(scope)
    }
    fun toggle(packageName: String) {
        val updated = if (packageName in selected) selected - packageName else selected + packageName
        edit(if (draft.mode == ScopeMode.ALLOWLIST) draft.copy(allowlist = updated) else draft.copy(blocklist = updated))
    }

    LaunchedEffect(service) {
        withContext(Dispatchers.IO) { FrameworkClient.refreshScope() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        appsStore.refresh()
        coroutineScope.launch(Dispatchers.IO) { FrameworkClient.refreshScope() }
    }

    Scaffold(
        modifier = editor.backMotion,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_scope)) },
                navigationIcon = { ArrowBackButton(onBack = editor.back) },
                actions = {
                    AppListRefreshButton(appState.isLoading) { appsStore.refresh(force = true) }
                    TextButton(enabled = changed && !editor.saving, onClick = editor.save) {
                        Text(stringResource(R.string.settings_save))
                    }
                }
            )
        }
    ) { padding ->
        AppListLayout(
            state = listState,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
            search = {
                AppSearch(query) {
                    listState.requestScrollToItem(0)
                    query = it
                }
            },
            controls = {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(showSystem, {
                            listState.requestScrollToItem(0)
                            showSystem = !showSystem
                        }, { Text(stringResource(R.string.settings_system_apps)) })
                        FilterChip(selectedOnly, {
                            listState.requestScrollToItem(0)
                            selectedOnly = !selectedOnly
                        }, {
                            Text(stringResource(if (draft.mode == ScopeMode.ALLOWLIST) {
                                R.string.scope_selected_only
                            } else {
                                R.string.scope_excluded_only
                            }))
                        })
                        AppSortMenu(order) {
                            listState.requestScrollToItem(0)
                            appsStore.setSortOrder(AppListScreen.SCOPE, it)
                        }
                    }
                    ScopeRules(
                        mode = draft.mode,
                        expanded = rulesExpanded,
                        selectedCount = selected.size,
                        framework = when {
                            service == null -> stringResource(R.string.scope_framework_offline)
                            approved == null -> stringResource(R.string.scope_framework_loading)
                            else -> stringResource(R.string.scope_framework_summary, missing.size)
                        },
                        canRequest = approved != null && (missing - requested).isNotEmpty() && !changed && !editor.saving,
                        canEdit = !editor.saving,
                        onToggle = { rulesExpanded = !rulesExpanded },
                        onSelectMode = { edit(draft.copy(mode = it)) },
                        onRequest = { coroutineScope.launch(Dispatchers.IO) { FrameworkClient.requestScope(missing) } },
                    )
                }
            },
        ) {
            if (appState.isLoading) {
                item(key = "list:loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else if (installed.isEmpty() || (visible.isEmpty() && uninstalled.isEmpty())) {
                item(key = "list:empty") {
                    Text(
                        stringResource(if (installed.isEmpty()) R.string.settings_no_apps_access else R.string.settings_no_results),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            items(visible, key = { it.packageName }) { app ->
                val checked = app.packageName in selected
                val inScope = if (draft.mode == ScopeMode.ALLOWLIST) checked else !checked
                val status = when {
                    !inScope -> R.string.scope_excluded
                    app.packageName in approved.orEmpty() -> R.string.scope_authorized
                    app.packageName in requested -> R.string.scope_request_sent
                    approved != null -> R.string.scope_needs_approval
                    else -> R.string.scope_approval_unknown
                }
                AppListItem(
                    app = app,
                    modifier = Modifier.toggleable(checked, enabled = !editor.saving, role = Role.Checkbox) { toggle(app.packageName) },
                    status = stringResource(status),
                    emphasizeStatus = status == R.string.scope_authorized,
                    trailing = { Checkbox(checked, onCheckedChange = null, enabled = !editor.saving) },
                )
            }
            items(uninstalled, key = { it }) { packageName ->
                ListItem(
                    content = { Text(packageName) },
                    supportingContent = { Text(stringResource(R.string.scope_app_uninstalled)) },
                    trailingContent = { Checkbox(true, onCheckedChange = null, enabled = !editor.saving) },
                    modifier = Modifier.toggleable(true, enabled = !editor.saving, role = Role.Checkbox) { toggle(packageName) },
                )
            }
        }
    }
}

@Composable
private fun ScopeRules(
    mode: ScopeMode,
    expanded: Boolean,
    selectedCount: Int,
    framework: String,
    canEdit: Boolean,
    canRequest: Boolean,
    onToggle: () -> Unit,
    onSelectMode: (ScopeMode) -> Unit,
    onRequest: () -> Unit,
) {
    val allowlist = mode == ScopeMode.ALLOWLIST
    val summary = stringResource(if (allowlist) R.string.scope_allow_summary else R.string.scope_block_summary, selectedCount)
    val expansionState = stringResource(if (expanded) R.string.scope_rules_expanded else R.string.scope_rules_collapsed)
    val action = stringResource(if (expanded) R.string.scope_rules_hide else R.string.scope_rules_show)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            ListItem(
                content = { Text(summary, style = MaterialTheme.typography.titleSmall) },
                supportingContent = { Text(framework) },
                trailingContent = { Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.semantics { stateDescription = expansionState }
                    .clickable(onClickLabel = action, role = Role.Button, onClick = onToggle),
            )
            if (expanded) {
                Column(Modifier.selectableGroup()) {
                    ScopeModeOption(allowlist, canEdit, R.string.scope_allow, R.string.scope_allow_detail) {
                        onSelectMode(ScopeMode.ALLOWLIST)
                    }
                    ScopeModeOption(!allowlist, canEdit, R.string.scope_block, R.string.scope_block_detail) {
                        onSelectMode(ScopeMode.BLOCKLIST)
                    }
                }
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) {
                    val detail = if (allowlist) R.string.scope_framework_automatic_detail else R.string.scope_framework_detail
                    Text(stringResource(detail), style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onRequest, enabled = canRequest, modifier = Modifier.padding(top = 6.dp)) {
                        Text(stringResource(R.string.scope_request))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScopeModeOption(selected: Boolean, enabled: Boolean, title: Int, description: Int, select: () -> Unit) {
    ListItem(
        content = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(description)) },
        leadingContent = { RadioButton(selected, onClick = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = select)
    )
}
