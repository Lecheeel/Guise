package io.github.lecheeel.guise.ui.screen.launch.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.AppListItem
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.launch.AppSearch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeState,
    actions: HomeActions,
    appsStore: AppsStore = koinInject(),
    store: ModuleStore.Hooker = koinInject(),
) {
    val userApps by appsStore.userAppState.collectAsStateWithLifecycle()
    val systemApps by appsStore.sysAppState.collectAsStateWithLifecycle()
    val config by store.configuration.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { appsStore.refresh() }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var overridesOnly by rememberSaveable { mutableStateOf(false) }
    val installed = userApps.apps + systemApps.apps
    val query = state.appQuery.trim()
    val visible = installed.filter { app ->
        AppScope.supports(app.packageName) &&
            (showSystem || !app.isSystemApp || app.packageName in config.overrides) &&
            (!overridesOnly || app.packageName in config.overrides) &&
            (app.name.contains(query, ignoreCase = true) || app.packageName.contains(query, ignoreCase = true))
    }.sortedBy { it.packageName !in config.overrides }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_overrides)) },
            navigationIcon = { ArrowBackButton() }
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.overrides_detail))
                AppSearch(state.appQuery, actions.onAppQueryChange)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(showSystem, { showSystem = !showSystem }, { Text(stringResource(R.string.settings_system_apps)) })
                    FilterChip(overridesOnly, { overridesOnly = !overridesOnly }, { Text(stringResource(R.string.overrides_only)) })
                }
            }
            if (userApps.isLoading || systemApps.isLoading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (visible.isEmpty() && !userApps.isLoading && !systemApps.isLoading) {
                Text(
                    stringResource(if (installed.isEmpty()) R.string.settings_no_apps_access else R.string.settings_no_results),
                    Modifier.padding(16.dp)
                )
            }
            LazyColumn {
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
