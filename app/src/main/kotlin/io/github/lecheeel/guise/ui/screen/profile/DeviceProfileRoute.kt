package io.github.lecheeel.guise.ui.screen.profile

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.LocalSnackBarHostState
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.profile.components.DeviceCellProfileItems
import io.github.lecheeel.guise.ui.screen.profile.components.DeviceProfileItems
import io.github.lecheeel.guise.ui.screen.profile.components.DeviceSystemProfileItems
import io.github.lecheeel.guise.ui.screen.profile.components.ProfileRevise
import io.github.lecheeel.guise.ui.screen.profile.components.rememberProfileReviseState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>
@Composable
fun DeviceProfileRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val state = rememberProfileReviseState(configuration.device.profile)
    val profile by state.profilesState
    var enabled by rememberSaveable { mutableStateOf(configuration.device.enabled) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackBarHostState.current
    val resources = LocalResources.current
    val packageManager = LocalContext.current.packageManager
    val draft = DeviceProfile(enabled, profile)
    val phoneApproved = DeviceServiceScope.PHONE in approved.orEmpty()
    val systemSupported = Build.VERSION.SDK_INT >= 31
    val systemApproved = approved.orEmpty().any { it == DeviceServiceScope.SYSTEM || it == "system" }
    val separateFusedPackages = remember(packageManager) {
        if (systemSupported) findSeparateFusedPackages(packageManager) else emptySet()
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { FrameworkClient.refreshScope() } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.device_profile_title)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                if (profile.isAvailable) {
                    TextButton(onClick = { state.update(HookProfiles.Empty) }, enabled = !saving) {
                        Text(stringResource(R.string.settings_reset_all))
                    }
                }
                TextButton(enabled = !saving && draft != configuration.device, onClick = {
                    saving = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { store.setDeviceProfile(draft) } }
                        saving = false
                        snackbar.showSnackbar(resources.getString(
                            if (result.isSuccess) R.string.device_profile_saved else R.string.profile_save_failed
                        ))
                    }
                }) { Text(stringResource(R.string.settings_save)) }
            },
        )
    }) { padding ->
        ProfileRevise(
            state = state,
            modifier = Modifier.padding(padding),
            groups = buildList {
                addAll(DeviceProfileItems)
                if (Build.VERSION.SDK_INT >= 30) addAll(DeviceCellProfileItems)
                if (systemSupported) addAll(DeviceSystemProfileItems)
            },
            simulateSimPresence = false,
            headerContent = {
                ListItem(
                    content = { Text(stringResource(R.string.device_profile_enable)) },
                    supportingContent = { Text(stringResource(R.string.device_profile_detail)) },
                    trailingContent = { Switch(checked = enabled, onCheckedChange = { enabled = it }, enabled = !saving) },
                )
                if (!phoneApproved) {
                    ListItem(
                        content = { Text(stringResource(R.string.device_profile_phone_scope)) },
                        supportingContent = { Text(stringResource(R.string.device_profile_phone_scope_detail)) },
                    )
                    TextButton(onClick = { scope.launch(Dispatchers.IO) { FrameworkClient.requestDeviceScope(DeviceServiceScope.PHONE) } }) {
                        Text(stringResource(R.string.device_profile_request_scope))
                    }
                }
                if (systemSupported && !systemApproved) {
                    ListItem(
                        content = { Text(stringResource(R.string.device_profile_system_scope)) },
                        supportingContent = { Text(stringResource(R.string.device_profile_system_scope_detail)) },
                    )
                    TextButton(onClick = { scope.launch(Dispatchers.IO) { FrameworkClient.requestDeviceScope(DeviceServiceScope.SYSTEM) } }) {
                        Text(stringResource(R.string.device_profile_request_system_scope))
                    }
                }
                for (packageName in separateFusedPackages - approved.orEmpty()) {
                    ListItem(
                        content = { Text(stringResource(R.string.device_profile_fused_scope)) },
                        supportingContent = { Text(stringResource(R.string.device_profile_fused_scope_detail, packageName)) },
                    )
                    TextButton(onClick = { scope.launch(Dispatchers.IO) { FrameworkClient.requestDeviceScope(packageName) } }) {
                        Text(stringResource(R.string.device_profile_request_fused_scope))
                    }
                }
            },
        )
    }
}

@Suppress("DEPRECATION")
private fun findSeparateFusedPackages(packageManager: PackageManager): Set<String> =
    packageManager.queryIntentServices(
        Intent("com.android.location.service.FusedLocationProvider"),
        PackageManager.MATCH_SYSTEM_ONLY,
    ).asSequence().map { it.serviceInfo }.filter {
        it.packageName in DeviceServiceScope.fusedPackages && it.processName !in setOf("system", "system_server")
    }.map { it.packageName }.toSet()
