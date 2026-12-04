package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.ScopeMode
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppearanceDestination
import io.github.lecheeel.guise.ui.AppOverridesDestination
import io.github.lecheeel.guise.ui.AppScopeDestination
import io.github.lecheeel.guise.ui.DashboardDestination
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.DeviceProfileDestination
import io.github.lecheeel.guise.ui.EnvironmentDestination
import io.github.lecheeel.guise.ui.EnvironmentDetailDestination
import io.github.lecheeel.guise.ui.FrameworkDiagnosticsDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileBackupDestination
import io.github.lecheeel.guise.ui.UpdatesDestination
import io.github.lecheeel.guise.ui.screen.environment.EnvironmentCaptureScreen
import org.koin.compose.koinInject

@Composable
fun MainScreen() {
    val store = koinInject<ModuleStore.Hooker>()
    val config by store.configuration.collectAsStateWithLifecycle()
    val active by ModuleStatus.active.collectAsStateWithLifecycle()
    val nav = LocalNavHostController.current
    LaunchScaffold(environmentSelected = false) { content ->
        Column(
            modifier = content.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            DeviceProfileCard(config.device.enabled) { nav.navigate(DeviceProfileDestination) }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.dashboard_app_profiles),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column {
                        SettingLink(
                            Icons.Outlined.Tune,
                            stringResource(R.string.dashboard_shared_profile),
                            stringResource(if (config.profile.isAvailable) R.string.settings_profile_configured else R.string.dashboard_system_values),
                        ) { nav.navigate(DefaultProfileDestination) }
                        HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))
                        val scopeSummary = if (config.scope.mode == ScopeMode.ALLOWLIST) {
                            stringResource(R.string.scope_allow_summary, config.allowedPackages.size)
                        } else {
                            stringResource(R.string.scope_block_summary, config.scope.blocklist.size)
                        }
                        SettingLink(Icons.Outlined.FilterList, stringResource(R.string.settings_scope), scopeSummary) {
                            nav.navigate(AppScopeDestination)
                        }
                        HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))
                        SettingLink(
                            Icons.Outlined.Apps, stringResource(R.string.settings_overrides),
                            stringResource(R.string.overrides_summary, config.overrides.size),
                        ) { nav.navigate(AppOverridesDestination) }
                        HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))
                        SettingLink(
                            Icons.Outlined.FolderCopy,
                            stringResource(R.string.backup_title),
                            stringResource(R.string.backup_dashboard_detail),
                        ) { nav.navigate(ProfileBackupDestination) }
                    }
                }
            }
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    SettingLink(
                        if (active) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                        stringResource(R.string.framework_diagnostics_title),
                        stringResource(if (active) R.string.dashboard_framework_connected else R.string.dashboard_framework_disconnected),
                    ) { nav.navigate(FrameworkDiagnosticsDestination) }
                    HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))
                    SettingLink(
                        Icons.Outlined.SystemUpdateAlt,
                        stringResource(R.string.updates_title),
                        stringResource(R.string.update_installed_version, BuildConfig.VERSION_NAME),
                    ) { nav.navigate(UpdatesDestination) }
                }
            }
        }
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
    LaunchScaffold(environmentSelected = true) { content ->
        EnvironmentCaptureScreen(
            onOpenRecord = { nav.navigate(EnvironmentDetailDestination(it)) },
            modifier = content,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LaunchScaffold(environmentSelected: Boolean, content: @Composable (Modifier) -> Unit) {
    val nav = LocalNavHostController.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (environmentSelected) R.string.environment_title else R.string.app_name)) },
                actions = {
                    IconButton(onClick = { nav.navigate(AppearanceDestination) }) {
                        Icon(Icons.Outlined.Palette, stringResource(R.string.appearance_title))
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = !environmentSelected,
                    onClick = { if (environmentSelected) nav.popBackStack<DashboardDestination>(inclusive = false) },
                    icon = { Icon(Icons.Outlined.Tune, null) },
                    label = { Text(stringResource(R.string.settings_tab)) },
                )
                NavigationBarItem(
                    selected = environmentSelected,
                    onClick = {
                        if (!environmentSelected) nav.navigate(EnvironmentDestination) { launchSingleTop = true }
                    },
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
            content(Modifier.widthIn(max = 680.dp).fillMaxWidth())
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
