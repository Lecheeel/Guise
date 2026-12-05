package io.github.lecheeel.guise.ui.screen.profile

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.compontent.rememberDraftEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileRevise
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.rememberProfileReviseState
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DefaultProfileRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val state = rememberProfileReviseState(configuration.profile)
    if (configuration.environmentReplay != null) {
        ReplayLockedProfileRoute(R.string.settings_profile)
        return
    }
    val profile by state.profilesState
    val changed = profile != configuration.profile
    val pm = LocalContext.current.packageManager
    val scopeRequests = koinInject<PendingScopeRequests>()
    val editor = rememberDraftEditor(changed, state.editor != ProfileReviseEditor.None) {
        FrameworkClient.saveAppSettings(store, pm, scopeRequests) { store.setDefaultProfile(profile) }.message
    }

    Scaffold(modifier = editor.backMotion, topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_profile)) },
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
            }
        )
    }) { padding ->
        ProfileRevise(
            state = state,
            enabled = !editor.saving,
            description = stringResource(R.string.settings_profile_detail),
            modifier = Modifier.padding(padding).consumeWindowInsets(padding)
        )
    }
}
