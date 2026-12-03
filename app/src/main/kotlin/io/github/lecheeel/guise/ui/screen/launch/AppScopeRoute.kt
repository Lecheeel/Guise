package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.AppListItem
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>
@Composable
fun AppScopeRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val appsStore = koinInject<AppsStore>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val userApps by appsStore.userAppState.collectAsStateWithLifecycle()
    val systemApps by appsStore.sysAppState.collectAsStateWithLifecycle()
    val service by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    val currentScope = configuration.scope.copy(allowlist = configuration.allowedPackages)
    var draftJson by rememberSaveable { mutableStateOf<String?>(null) }
    val draft = remember(draftJson, currentScope) {
        draftJson?.let { Json.decodeFromString<AppScope>(it) } ?: currentScope
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveStatus by remember { mutableStateOf<Int?>(null) }
    val changed = draft != currentScope
    val selected = if (draft.mode == ScopeMode.ALLOWLIST) draft.allowlist.orEmpty() else draft.blocklist
    val installed = remember(userApps.apps, systemApps.apps) {
        (userApps.apps + systemApps.apps).filter { AppScope.supports(it.packageName) }
    }
    val installedNames = remember(installed) { installed.mapTo(mutableSetOf()) { it.packageName } }
    val missing = remember(installedNames, configuration, approved) {
        installedNames.filterTo(mutableSetOf()) {
            it !in approved.orEmpty() && configuration.effectiveProfile(it).isAvailable
        }
    }
    val queryText = query.trim()
    val visible = installed.filter { app ->
        (!app.isSystemApp || showSystem || app.packageName in selected) &&
            (!selectedOnly || app.packageName in selected) &&
            (app.name.contains(queryText, ignoreCase = true) || app.packageName.contains(queryText, ignoreCase = true))
    }
    val uninstalled = (selected - installedNames).filter { it.contains(queryText, ignoreCase = true) }.sorted()

    fun edit(scope: AppScope) {
        draftJson = Json.encodeToString(scope)
        saveStatus = null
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
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_scope)) },
                navigationIcon = { ArrowBackButton() },
                actions = {
                    TextButton(
                        enabled = changed && !saving,
                        onClick = {
                            saving = true
                            coroutineScope.launch {
                                val result = withContext(Dispatchers.IO) { runCatching { store.setAppScope(draft) } }
                                if (result.isSuccess) draftJson = null
                                saveStatus = if (result.isSuccess) R.string.settings_saved else R.string.profile_save_failed
                                saving = false
                            }
                        }
                    ) { Text(stringResource(R.string.settings_save)) }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            item {
                Column(Modifier.selectableGroup()) {
                    ScopeModeOption(draft.mode == ScopeMode.ALLOWLIST, R.string.scope_allow, R.string.scope_allow_detail) {
                        edit(draft.copy(mode = ScopeMode.ALLOWLIST))
                    }
                    ScopeModeOption(draft.mode == ScopeMode.BLOCKLIST, R.string.scope_block, R.string.scope_block_detail) {
                        edit(draft.copy(mode = ScopeMode.BLOCKLIST))
                    }
                }
            }
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            when {
                                service == null -> stringResource(R.string.scope_framework_offline)
                                approved == null -> stringResource(R.string.scope_framework_loading)
                                else -> stringResource(R.string.scope_framework_summary, missing.size)
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(stringResource(R.string.scope_framework_detail), style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = { coroutineScope.launch(Dispatchers.IO) { FrameworkClient.requestScope(missing) } },
                            enabled = approved != null && missing.isNotEmpty() && !changed && !saving
                        ) { Text(stringResource(R.string.scope_request)) }
                        saveStatus?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    AppSearch(query, { query = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(showSystem, { showSystem = !showSystem }, { Text(stringResource(R.string.settings_system_apps)) })
                        FilterChip(selectedOnly, { selectedOnly = !selectedOnly }, { Text(stringResource(R.string.scope_selected_only)) })
                    }
                }
            }
            if (userApps.isLoading || systemApps.isLoading) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else if (installed.isEmpty() || (visible.isEmpty() && uninstalled.isEmpty())) {
                item {
                    Text(
                        stringResource(if (installed.isEmpty()) R.string.settings_no_apps_access else R.string.settings_no_results),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            items(visible, key = { it.packageName }) { app ->
                val inScope = if (draft.mode == ScopeMode.ALLOWLIST) app.packageName in selected else app.packageName !in selected
                val status = when {
                    !inScope -> R.string.scope_excluded
                    app.packageName in approved.orEmpty() -> R.string.scope_authorized
                    approved != null -> R.string.scope_needs_approval
                    else -> R.string.scope_approval_unknown
                }
                AppListItem(
                    app = app,
                    onClick = { toggle(it.packageName) },
                    detail = stringResource(R.string.scope_app_detail, app.packageName, stringResource(status)),
                    trailing = { Checkbox(app.packageName in selected, onCheckedChange = { toggle(app.packageName) }) }
                )
            }
            items(uninstalled, key = { it }) { packageName ->
                ListItem(
                    content = { Text(packageName) },
                    supportingContent = { Text(stringResource(R.string.scope_app_uninstalled)) },
                    trailingContent = { Checkbox(true, onCheckedChange = { toggle(packageName) }) }
                )
            }
        }
    }
}

@Composable
internal fun AppSearch(query: String, setQuery: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = setQuery,
        label = { Text(stringResource(R.string.settings_search_apps)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ScopeModeOption(selected: Boolean, title: Int, description: Int, select: () -> Unit) {
    ListItem(
        content = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(description)) },
        leadingContent = { RadioButton(selected, onClick = null) },
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = select)
    )
}
