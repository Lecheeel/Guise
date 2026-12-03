package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.AppScopeRouteDestination
import com.ramcosta.composedestinations.generated.destinations.DefaultProfileRouteDestination
import com.ramcosta.composedestinations.generated.destinations.HomeRouteDestination
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.util.navigateDirection
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>(start = true)
@Composable
fun MainScreen() {
    val store = koinInject<ModuleStore.Hooker>()
    val config by store.configuration.collectAsStateWithLifecycle()
    val active by ModuleStatus.active.collectAsStateWithLifecycle()
    val nav = LocalNavHostController.current

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(if (active) R.string.settings_module_active else R.string.module_inactive),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        stringResource(if (active) R.string.settings_module_active_detail else R.string.module_inactive_desc),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Column {
                SettingLink(
                    Icons.Outlined.Tune,
                    stringResource(R.string.settings_profile),
                    stringResource(if (config.profile.isAvailable) R.string.settings_profile_configured else R.string.settings_profile_empty)
                ) { nav.navigateDirection(DefaultProfileRouteDestination) }
                val scopeSummary = if (config.scope.mode == ScopeMode.ALLOWLIST) {
                    stringResource(R.string.scope_allow_summary, config.allowedPackages.size)
                } else {
                    stringResource(R.string.scope_block_summary, config.scope.blocklist.size)
                }
                SettingLink(Icons.Outlined.Settings, stringResource(R.string.settings_scope), scopeSummary) {
                    nav.navigateDirection(AppScopeRouteDestination)
                }
                SettingLink(
                    Icons.Outlined.Apps, stringResource(R.string.settings_overrides),
                    stringResource(R.string.overrides_summary, config.overrides.size)
                ) { nav.navigateDirection(HomeRouteDestination) }
            }
        }
    }
}

@Composable
private fun SettingLink(icon: ImageVector, title: String, detail: String, open: () -> Unit) {
    ListItem(
        content = { Text(title) },
        supportingContent = { Text(detail) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = open)
    )
}
