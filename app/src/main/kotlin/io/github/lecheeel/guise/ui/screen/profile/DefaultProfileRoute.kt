package io.github.lecheeel.guise.ui.screen.profile

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ramcosta.composedestinations.annotation.Destination
import com.ramcosta.composedestinations.annotation.RootGraph
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.LocalSnackBarHostState
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.screen.profile.components.ProfileRevise
import io.github.lecheeel.guise.ui.screen.profile.components.rememberProfileReviseState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Destination<RootGraph>
@Composable
fun DefaultProfileRoute() {
    val store = koinInject<ModuleStore.Hooker>()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val state = rememberProfileReviseState(configuration.profile)
    val profile by state.profilesState
    val coroutineScope = rememberCoroutineScope()
    val snackbar = LocalSnackBarHostState.current
    val resources = LocalResources.current
    var saving by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_profile)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                if (profile.isAvailable) {
                    TextButton(onClick = { state.update(HookProfiles.Empty) }, enabled = !saving) {
                        Text(stringResource(R.string.settings_reset_all))
                    }
                }
                TextButton(
                    enabled = !saving && profile != configuration.profile,
                    onClick = {
                        val draft = profile
                        saving = true
                        coroutineScope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { store.setDefaultProfile(draft) } }
                            saving = false
                            snackbar.showSnackbar(resources.getString(if (result.isSuccess) R.string.settings_saved else R.string.profile_save_failed))
                        }
                    }
                ) { Text(stringResource(R.string.settings_save)) }
            }
        )
    }) { padding ->
        ProfileRevise(
            state = state,
            description = stringResource(R.string.settings_profile_detail),
            modifier = Modifier.padding(padding)
        )
    }
}
