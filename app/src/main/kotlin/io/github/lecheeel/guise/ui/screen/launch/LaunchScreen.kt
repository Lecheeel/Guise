package io.github.lecheeel.guise.ui.screen.launch

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import com.ramcosta.composedestinations.generated.destinations.AppScopeRouteDestination
import com.ramcosta.composedestinations.generated.destinations.DefaultProfileRouteDestination
import com.ramcosta.composedestinations.generated.destinations.DeviceProfileRouteDestination
import com.ramcosta.composedestinations.generated.destinations.EnvironmentDetailRouteDestination
import com.ramcosta.composedestinations.generated.destinations.HomeRouteDestination
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.screen.environment.EnvironmentCaptureScreen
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
    var environmentSelected by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = environmentSelected) { environmentSelected = false }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text(stringResource(if (environmentSelected) R.string.environment_title else R.string.app_name))
            })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = !environmentSelected,
                    onClick = { environmentSelected = false },
                    icon = { Icon(Icons.Outlined.Tune, null) },
                    label = { Text(stringResource(R.string.settings_tab)) },
                )
                NavigationBarItem(
                    selected = environmentSelected,
                    onClick = { environmentSelected = true },
                    icon = { Icon(Icons.Outlined.Sensors, null) },
                    label = { Text(stringResource(R.string.environment_title)) },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val content = Modifier.widthIn(max = 680.dp).fillMaxWidth()
            if (environmentSelected) {
                EnvironmentCaptureScreen(
                    onOpenRecord = { nav.navigateDirection(EnvironmentDetailRouteDestination(it)) },
                    modifier = content,
                )
            } else Column(
                modifier = content.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ListItem(
                        content = { Text(stringResource(if (active) R.string.settings_module_active else R.string.module_inactive)) },
                        supportingContent = {
                            Text(stringResource(if (active) R.string.settings_module_active_detail else R.string.module_inactive_desc))
                        },
                        leadingContent = { Icon(if (active) Icons.Outlined.CheckCircle else Icons.Outlined.Info, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        SettingLink(
                            Icons.Outlined.Settings,
                            stringResource(R.string.device_profile_title),
                            stringResource(if (config.device.enabled) R.string.turn_on else R.string.turn_off)
                        ) { nav.navigateDirection(DeviceProfileRouteDestination) }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SettingLink(
                            Icons.Outlined.Tune,
                            stringResource(R.string.settings_profile),
                            stringResource(if (config.profile.isAvailable) R.string.settings_profile_configured else R.string.settings_profile_empty)
                        ) { nav.navigateDirection(DefaultProfileRouteDestination) }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        val scopeSummary = if (config.scope.mode == ScopeMode.ALLOWLIST) {
                            stringResource(R.string.scope_allow_summary, config.allowedPackages.size)
                        } else {
                            stringResource(R.string.scope_block_summary, config.scope.blocklist.size)
                        }
                        SettingLink(Icons.Outlined.Settings, stringResource(R.string.settings_scope), scopeSummary) {
                            nav.navigateDirection(AppScopeRouteDestination)
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SettingLink(
                            Icons.Outlined.Apps, stringResource(R.string.settings_overrides),
                            stringResource(R.string.overrides_summary, config.overrides.size)
                        ) { nav.navigateDirection(HomeRouteDestination) }
                    }
                }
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
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = open)
    )
}
