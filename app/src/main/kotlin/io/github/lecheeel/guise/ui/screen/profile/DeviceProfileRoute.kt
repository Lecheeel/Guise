package io.github.lecheeel.guise.ui.screen.profile

import android.os.Build
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.client.deviceScopePackages
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.compontent.rememberDraftEditor
import io.github.lecheeel.guise.ui.screen.profile.components.DeviceCellProfileItems
import io.github.lecheeel.guise.ui.screen.profile.components.DeviceProfileItems
import io.github.lecheeel.guise.ui.screen.profile.components.DeviceSystemProfileItems
import io.github.lecheeel.guise.ui.screen.profile.components.ProfileRevise
import io.github.lecheeel.guise.ui.screen.profile.components.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.components.rememberProfileReviseState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceProfileRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val pendingScope = koinInject<PendingScopeRequests>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val framework by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val state = rememberProfileReviseState(configuration.device.profile)
    val profile by state.profilesState
    var enabled by rememberSaveable { mutableStateOf(configuration.device.enabled) }
    val scope = rememberCoroutineScope()
    val packageManager = LocalContext.current.packageManager
    val draft = DeviceProfile(enabled, profile)
    val systemSupported = Build.VERSION.SDK_INT >= 31
    val groups = remember {
        buildList {
            addAll(DeviceProfileItems)
            if (Build.VERSION.SDK_INT >= 30) addAll(DeviceCellProfileItems)
            if (systemSupported) addAll(DeviceSystemProfileItems)
        }
    }
    val devicePackages = remember(packageManager) { packageManager.deviceScopePackages() }
    val missing = approved?.let { devicePackages - it }.orEmpty()
    val changed = draft != configuration.device
    val editor = rememberDraftEditor(changed, state.editor != ProfileReviseEditor.None) {
        val wasEnabled = store.configuration.value.device.enabled
        val result = FrameworkClient.saveAppSettings(store, packageManager) { store.setDeviceProfile(draft) }
        pendingScope.onDeviceProfileSaved(wasEnabled)
        if (result == ProfileApplyStatus.WAITING_FOR_FRAMEWORK) result.message else R.string.device_profile_saved
    }
    LaunchedEffect(framework) { withContext(Dispatchers.IO) { FrameworkClient.refreshScope() } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) { FrameworkClient.refreshScope() }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.device_profile_title)) },
            navigationIcon = { ArrowBackButton(onBack = editor.back) },
            actions = {
                if (profile.isAvailable) {
                    IconButton(onClick = { state.update(HookProfiles.Empty) }, enabled = !editor.saving) {
                        Icon(Icons.Outlined.ClearAll, stringResource(R.string.settings_reset_all))
                    }
                }
                TextButton(enabled = changed && !editor.saving, onClick = editor.save) {
                    Text(stringResource(R.string.settings_save))
                }
            },
        )
    }) { padding ->
        ProfileRevise(
            state = state,
            enabled = !editor.saving,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            groups = groups,
            simulateSimPresence = false,
            templateKind = ProfileTemplateKind.DEVICE,
            headerContent = {
                ListItem(
                    content = { Text(stringResource(R.string.device_profile_enable)) },
                    supportingContent = { Text(stringResource(R.string.device_profile_detail)) },
                    trailingContent = { Switch(checked = enabled, onCheckedChange = null, enabled = !editor.saving) },
                    modifier = Modifier.toggleable(enabled, enabled = !editor.saving, role = Role.Switch) { enabled = it },
                )
                if (framework == null || approved == null || missing.isNotEmpty()) {
                    val detail = when {
                        framework == null -> stringResource(R.string.device_profile_scope_offline)
                        approved == null -> stringResource(R.string.scope_framework_loading)
                        else -> stringResource(R.string.device_profile_scope_detail, missing.joinToString())
                    }
                    ListItem(
                        content = { Text(stringResource(R.string.device_profile_scope_title)) },
                        supportingContent = { Text(detail) },
                    )
                    if (framework != null && missing.isNotEmpty()) {
                        TextButton(
                            enabled = !editor.saving,
                            onClick = { scope.launch(Dispatchers.IO) { FrameworkClient.requestDeviceScopes(devicePackages) } },
                        ) {
                            Text(stringResource(R.string.device_profile_request_scope))
                        }
                    }
                }
            },
        )
    }
}
