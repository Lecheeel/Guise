package io.github.lecheeel.guise.ui.screen.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.compontent.rememberDraftEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.rememberProfileReviseState
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
fun AppProfileReviseRoute(
    packageName: String,
    appScanner: AppScanner = koinInject(),
    moduleStore: ModuleStore.Hooker = koinInject()
) {
    val result by produceState<Result<App?>?>(null, appScanner, packageName) {
        value = withContext(Dispatchers.IO) { runCatching { appScanner.getAppAsUser(packageName) } }
    }
    val app = result?.getOrNull()
    if (app == null) {
        AppProfileUnavailable(loading = result == null)
        return
    }

    val configuration by moduleStore.configuration.collectAsStateWithLifecycle()
    val saved = configuration.overrideFor(packageName)
    val reviseState = rememberProfileReviseState(saved)
    if (configuration.environmentReplay != null) {
        ReplayLockedProfileRoute(R.string.settings_overrides)
        return
    }
    val profile by reviseState.profilesState
    val changed = profile != saved
    val pm = LocalContext.current.packageManager
    val scopeRequests = koinInject<PendingScopeRequests>()
    val draft = rememberDraftEditor(changed, reviseState.editor != ProfileReviseEditor.None) {
        FrameworkClient.saveProfile(moduleStore, profile, pm, scopeRequests).message
    }
    val coordinator = rememberAppProfileReviseCoordinator(reviseState = reviseState, app = app)
    val actions = rememberAppProfileReviseActions(coordinator)

    AppProfileReviseScreen(
        actions = actions,
        app = app,
        reviseState = reviseState,
        changed = changed,
        draft = draft,
        header = { AppProfileApplyStatus(packageName, configuration, moduleStore, enabled = !changed && !draft.saving) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppProfileUnavailable(loading: Boolean) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_overrides)) },
            navigationIcon = { ArrowBackButton() },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator()
            else Text(stringResource(R.string.profile_app_unavailable))
        }
    }
}


@Composable
fun rememberAppProfileReviseActions(coordinator: AppProfileReviseCoordinator): AppProfileReviseActions {
    return remember(coordinator) {
        AppProfileReviseActions(
            onClearAll = coordinator::onClearAll,
            onRestart = coordinator::onRestart,
            onStop = coordinator::onStop,
            onClearData = coordinator::onClearData,
            onCopyToClipboard = coordinator::onCopyToClipboard,
            onImportFromClipboard = coordinator::onImportFromClipboard,
        )
    }
}
