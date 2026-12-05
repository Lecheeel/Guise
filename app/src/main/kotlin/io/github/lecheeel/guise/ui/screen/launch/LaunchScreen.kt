package io.github.lecheeel.guise.ui.screen.launch

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppOverridesDestination
import io.github.lecheeel.guise.ui.AppScopeDestination
import io.github.lecheeel.guise.ui.DashboardDestination
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.DeviceProfileDestination
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.EnvironmentDetailDestination
import io.github.lecheeel.guise.ui.EnvironmentImportDestination
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileBackupDestination
import io.github.lecheeel.guise.ui.SettingsDestination
import io.github.lecheeel.guise.ui.VirtualCameraDestination
import io.github.lecheeel.guise.ui.screen.environment.EnvironmentCaptureScreen
import org.koin.compose.koinInject

@Composable
fun MainScreen() {
    val store = koinInject<ModuleStore.Hooker>()
    val config by store.configuration.collectAsStateWithLifecycle()
    val active by ModuleStatus.active.collectAsStateWithLifecycle()
    val nav = LocalNavHostController.current
    LaunchScaffold(LaunchTab.PROFILES) { content, wide ->
        val device = @Composable { DeviceProfileCard(config.device.enabled) { nav.navigate(DeviceProfileDestination) } }
        val framework = @Composable { FrameworkCard(active) { nav.navigate(FrameworkDiagnosticsDestination) } }
        Column(
            modifier = content.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (config.environmentReplay != null) {
                SettingGroup {
                    SettingLink(
                        Icons.Outlined.Sensors,
                        stringResource(R.string.environment_replay_active),
                        stringResource(R.string.environment_replay_locked),
                    ) { nav.navigate(EnvironmentDestination) }
                }
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        device()
                        framework()
                    }
                    DashboardAppProfiles(config, Modifier.weight(1f))
                }
            } else {
                device()
                DashboardAppProfiles(config)
                framework()
            }
        }
    }
}

@Composable
private fun DashboardAppProfiles(config: ModuleConfiguration, modifier: Modifier = Modifier) {
    val nav = LocalNavHostController.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.dashboard_app_profiles),
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        SettingGroup {
            val replaying = config.environmentReplay != null
            SettingLink(
                Icons.Outlined.Tune,
                stringResource(R.string.dashboard_shared_profile),
                stringResource(when {
                    replaying -> R.string.environment_replay_paused
                    config.profile.isAvailable -> R.string.settings_profile_configured
                    else -> R.string.dashboard_system_values
                }),
            ) { nav.navigate(DefaultProfileDestination) }
            SettingDivider()
            val scopeSummary = if (config.scope.mode == ScopeMode.ALLOWLIST) {
                stringResource(R.string.scope_allow_summary, config.allowedPackages.size)
            } else {
                stringResource(R.string.scope_block_summary, config.scope.blocklist.size)
            }
            SettingLink(Icons.Outlined.FilterList, stringResource(R.string.settings_scope), scopeSummary) {
                nav.navigate(AppScopeDestination)
            }
            SettingDivider()
            SettingLink(
                Icons.Outlined.Apps,
                stringResource(R.string.settings_overrides),
                if (replaying) stringResource(R.string.environment_replay_paused)
                else stringResource(R.string.overrides_summary, config.overrides.size),
            ) { nav.navigate(AppOverridesDestination) }
            SettingDivider()
            SettingLink(
                Icons.Outlined.CameraAlt,
                stringResource(R.string.virtual_camera_title),
                stringResource(if (config.virtualCamera == null) R.string.virtual_camera_stopped else R.string.virtual_camera_running),
            ) { nav.navigate(VirtualCameraDestination) }
            SettingDivider()
            SettingLink(
                Icons.Outlined.FolderCopy,
                stringResource(R.string.backup_title),
                stringResource(R.string.backup_dashboard_detail),
            ) { nav.navigate(ProfileBackupDestination) }
        }
    }
}

@Composable
private fun FrameworkCard(active: Boolean, open: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        SettingLink(
            if (active) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
            stringResource(R.string.framework_diagnostics_title),
            stringResource(if (active) R.string.dashboard_framework_connected else R.string.dashboard_framework_disconnected),
            open = open,
        )
    }
}

@Composable
private fun DeviceProfileCard(enabled: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = open,
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = MaterialTheme.shapes.medium, color = colors.primary, contentColor = colors.onPrimary) {
                Icon(Icons.Outlined.PhoneAndroid, null, Modifier.padding(10.dp).size(24.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.device_profile_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.dashboard_device_fields), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(if (enabled) R.string.dashboard_device_enabled else R.string.dashboard_device_disabled),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
internal fun EnvironmentRoute() {
    val nav = LocalNavHostController.current
    LaunchScaffold(LaunchTab.ENVIRONMENT) { content, wide ->
        EnvironmentCaptureScreen(
            onOpenRecord = { nav.navigate(EnvironmentDetailDestination(it)) },
            onImportRecord = { nav.navigate(EnvironmentImportDestination(it.toString())) { launchSingleTop = true } },
            wide = wide,
            modifier = content,
        )
    }
}

private enum class LaunchTab(@param:StringRes val label: Int, val icon: ImageVector) {
    PROFILES(R.string.settings_tab, Icons.Outlined.Tune),
    ENVIRONMENT(R.string.environment_title, Icons.Outlined.Sensors),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LaunchScaffold(selectedTab: LaunchTab, content: @Composable (Modifier, Boolean) -> Unit) {
    val nav = LocalNavHostController.current
    fun select(tab: LaunchTab) {
        if (tab == selectedTab) return
        when (tab) {
            LaunchTab.PROFILES -> nav.popBackStack<DashboardDestination>(inclusive = false)
            LaunchTab.ENVIRONMENT -> nav.navigate(EnvironmentDestination) { launchSingleTop = true }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (selectedTab == LaunchTab.PROFILES) R.string.app_name else selectedTab.label)) },
                    actions = {
                        IconButton(onClick = { nav.navigate(SettingsDestination) { launchSingleTop = true } }) {
                            Icon(Icons.Outlined.Settings, stringResource(R.string.app_settings_title))
                        }
                    },
                )
            },
            bottomBar = {
                if (!wide) {
                    NavigationBar {
                        LaunchTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = tab == selectedTab,
                                onClick = { select(tab) },
                                icon = { Icon(tab.icon, null) },
                                label = { Text(stringResource(tab.label)) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
                if (wide) {
                    NavigationRail(Modifier.width(112.dp), windowInsets = WindowInsets(0)) {
                        LaunchTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = tab == selectedTab,
                                onClick = { select(tab) },
                                icon = { Icon(tab.icon, null) },
                                label = { Text(stringResource(tab.label)) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    content(Modifier.widthIn(max = if (wide) 1120.dp else 680.dp).fillMaxWidth(), wide)
                }
            }
        }
    }
}
