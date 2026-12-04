package io.github.lecheeel.guise.ui.screen.launch.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.AppListScreen
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.AppListItem
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.launch.AppListRefreshButton
import io.github.lecheeel.guise.ui.screen.launch.AppSearch
import io.github.lecheeel.guise.ui.screen.launch.AppSortMenu
import io.github.lecheeel.guise.util.app.AppSortOrder
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeState,
    actions: HomeActions,
    appsStore: AppsStore = koinInject(),
    store: ModuleStore.Hooker = koinInject(),
) {
    val appState by appsStore.appState.collectAsStateWithLifecycle()
    val order by appsStore.sortOrder(AppListScreen.OVERRIDES).collectAsStateWithLifecycle()
    val config by store.configuration.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appsStore.refresh() }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var overridesOnly by rememberSaveable { mutableStateOf(false) }
    val installed = appState.catalog?.ordered(order).orEmpty()
    val listState = rememberLazyListState()
    val overrides = config.overrides.keys
    val query = state.appQuery.trim()
    val candidates = remember(installed, order, overrides, showSystem, overridesOnly) {
        val filtered = installed.filter { app ->
            val configured = app.packageName in overrides
            AppScope.supports(app.packageName) && (showSystem || !app.isSystemApp || configured) &&
                (!overridesOnly || configured)
        }
        if (order == AppSortOrder.NAME) {
            val (configured, unconfigured) = filtered.partition { it.packageName in overrides }
            configured + unconfigured
        } else filtered
    }
    val visible = remember(candidates, query) {
        candidates.filter { it.name.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_overrides)) },
            navigationIcon = { ArrowBackButton() },
            actions = { AppListRefreshButton(appState.isLoading) { appsStore.refresh(force = true) } },
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.overrides_detail))
                AppSearch(state.appQuery, actions.onAppQueryChange)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(showSystem, { showSystem = !showSystem }, { Text(stringResource(R.string.settings_system_apps)) })
                    FilterChip(overridesOnly, { overridesOnly = !overridesOnly }, { Text(stringResource(R.string.overrides_only)) })
                    AppSortMenu(order) {
                        listState.requestScrollToItem(0)
                        appsStore.setSortOrder(AppListScreen.OVERRIDES, it)
                    }
                }
            }
            if (appState.isLoading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (visible.isEmpty() && !appState.isLoading) {
                Text(
                    stringResource(if (installed.isEmpty()) R.string.settings_no_apps_access else R.string.settings_no_results),
                    Modifier.padding(16.dp)
                )
            }
            LazyColumn(state = listState) {
                items(visible, key = { it.packageName }) { app ->
                    val status = when {
                        app.packageName in config.overrides && !config.matches(app.packageName) -> R.string.override_out_of_scope
                        app.packageName in config.overrides -> R.string.override_is_set
                        config.matches(app.packageName) && config.profile.isAvailable -> R.string.override_uses_shared
                        else -> R.string.override_no_profile
                    }
                    AppListItem(
                        app = app,
                        onClick = actions.onAppClick,
                        detail = stringResource(R.string.scope_app_detail, app.packageName, stringResource(status))
                    )
                }
            }
        }
    }
}
