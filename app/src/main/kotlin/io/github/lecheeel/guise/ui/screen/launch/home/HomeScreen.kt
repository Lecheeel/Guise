package io.github.lecheeel.guise.ui.screen.launch.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.compontent.AppListItem
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.launch.AppListLayout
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
    val nav = LocalNavHostController.current
    val appState by appsStore.appState.collectAsStateWithLifecycle()
    val order by appsStore.sortOrder(AppListScreen.OVERRIDES).collectAsStateWithLifecycle()
    val config by store.configuration.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appsStore.refreshIfStale() }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var overridesOnly by rememberSaveable { mutableStateOf(false) }
    val installed = appState.catalog?.ordered(order).orEmpty()
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val overrides = config.overrides.keys
    // Keep the name groups stable while editing a profile or returning from the template library.
    var groupedPackages by rememberSaveable { mutableStateOf(overrides.toTypedArray()) }
    val grouped = remember(groupedPackages) { groupedPackages.toSet() }
    val query = state.appQuery.trim()
    val ranked = remember(installed, order, grouped) {
        if (order == AppSortOrder.NAME && grouped.isNotEmpty()) {
            val (configured, unconfigured) = installed.partition { it.packageName in grouped }
            configured + unconfigured
        } else installed
    }
    val candidates = remember(ranked, overrides, showSystem, overridesOnly) {
        ranked.filter { app ->
            val configured = app.packageName in overrides
            AppScope.supports(app.packageName) && (showSystem || !app.isSystemApp || configured) &&
                (!overridesOnly || configured)
        }
    }
    val visible = remember(candidates, query) {
        candidates.filter { it.name.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_overrides)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                IconButton(onClick = {
                    focus.clearFocus()
                    nav.navigate(ProfileTemplatesDestination(device = false, standalone = true)) { launchSingleTop = true }
                }) { Icon(Icons.Outlined.Bookmarks, stringResource(R.string.templates_title)) }
                AppListRefreshButton(appState.isLoading) {
                    groupedPackages = store.configuredPackages.toTypedArray()
                    appsStore.refresh(force = true)
                }
            },
        )
    }) { padding ->
        AppListLayout(
            state = listState,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding).imePadding(),
            search = {
                AppSearch(state.appQuery) {
                    listState.requestScrollToItem(0)
                    actions.onAppQueryChange(it)
                }
            },
            controls = {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(showSystem, {
                            listState.requestScrollToItem(0)
                            showSystem = !showSystem
                        }, { Text(stringResource(R.string.settings_system_apps)) })
                        FilterChip(overridesOnly, {
                            listState.requestScrollToItem(0)
                            overridesOnly = !overridesOnly
                        }, { Text(stringResource(R.string.overrides_only)) })
                        AppSortMenu(order) {
                            listState.requestScrollToItem(0)
                            if (it == AppSortOrder.NAME) groupedPackages = store.configuredPackages.toTypedArray()
                            appsStore.setSortOrder(AppListScreen.OVERRIDES, it)
                        }
                    }
                    Text(
                        stringResource(R.string.overrides_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        ) {
            if (appState.isLoading) {
                item(key = "list:loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            if (visible.isEmpty() && !appState.isLoading) {
                item(key = "list:empty") {
                    Text(
                        stringResource(if (installed.isEmpty()) R.string.settings_no_apps_access else R.string.settings_no_results),
                        Modifier.padding(16.dp)
                    )
                }
            }
            items(visible, key = { it.packageName }) { app ->
                val inScope = config.matches(app.packageName)
                val isOverride = app.packageName in overrides
                val status = when {
                    isOverride && !inScope -> R.string.override_out_of_scope
                    isOverride -> R.string.override_is_set
                    inScope && config.profile.isAvailable -> R.string.override_uses_shared
                    else -> R.string.override_no_profile
                }
                AppListItem(
                    app = app,
                    onClick = {
                        focus.clearFocus()
                        actions.onAppClick(it)
                    },
                    status = stringResource(status),
                    emphasizeStatus = status == R.string.override_is_set,
                )
            }
        }
    }
}
