package io.github.lecheeel.guise.ui.screen.environment

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.data.environment.EnvironmentSnapshot
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalSnackBarHostState
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnvironmentDetailRoute(recordId: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val store = koinInject<EnvironmentStore>()
    val playback = koinInject<EnvironmentPlayback>()
    val configuration by playback.configuration.collectAsStateWithLifecycle()
    val actions = rememberEnvironmentReplayActions(playback)
    val nav = LocalNavHostController.current
    val snackbar = LocalSnackBarHostState.current
    val scope = rememberCoroutineScope()
    var snapshot by remember(recordId) { mutableStateOf<EnvironmentSnapshot?>(null) }
    var failed by remember(recordId) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmReplay by rememberSaveable { mutableStateOf(false) }
    val preview = remember(snapshot, recordId) { snapshot?.let { playback.preview(recordId, it) } }
    val active = configuration.environmentReplay?.recordId == recordId
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                store.writeExport(recordId) { context.contentResolver.openOutputStream(uri, "wt") }
                snackbar.showSnackbar(resources.getString(R.string.environment_exported))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                snackbar.showSnackbar(resources.getString(R.string.environment_export_failed))
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(store, recordId) {
        try {
            snapshot = store.read(recordId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.environment_result)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                IconButton(
                    onClick = { export.launch("guise-environment-${snapshot?.startedAtMillis}.json") },
                    enabled = snapshot != null && !busy && !actions.busy,
                ) { Icon(Icons.Outlined.FileDownload, stringResource(R.string.environment_export)) }
                IconButton(
                    onClick = { confirmDelete = true },
                    enabled = snapshot != null && !active && !busy && !actions.busy,
                ) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.environment_delete)) }
            },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val data = snapshot
            when {
                data != null -> EnvironmentReadings(data, Modifier.widthIn(max = 680.dp)) {
                    val coverage = preview?.let { environmentReplayCoverage(it) }
                    EnvironmentReplayPanel(
                        title = stringResource(if (active) R.string.environment_replay_active else R.string.environment_replay_title),
                        detail = coverage ?: stringResource(R.string.environment_replay_unavailable),
                        action = when {
                            active -> stringResource(R.string.environment_replay_stop)
                            preview != null -> stringResource(R.string.environment_replay_start)
                            else -> null
                        },
                        enabled = !busy && !actions.busy,
                        active = active,
                        onAction = { if (active) actions.stop(recordId) else confirmReplay = true },
                    )
                }
                failed -> Text(stringResource(R.string.environment_read_failed), Modifier.padding(20.dp))
                else -> CircularProgressIndicator(Modifier.padding(20.dp))
            }
        }
    }
    if (confirmReplay && preview != null) AlertDialog(
        onDismissRequest = { confirmReplay = false },
        title = { Text(stringResource(R.string.environment_replay_start)) },
        text = { Text(stringResource(R.string.environment_replay_confirm)) },
        dismissButton = { TextButton(onClick = { confirmReplay = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = {
                confirmReplay = false
                actions.start(recordId)
            }) { Text(stringResource(R.string.confirm)) }
        },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.environment_delete)) },
        text = { Text(stringResource(R.string.environment_delete_prompt)) },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                busy = true
                scope.launch {
                    try {
                        playback.delete(recordId)
                        nav.popBackStack()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        snackbar.showSnackbar(resources.getString(R.string.environment_delete_failed))
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.confirm)) }
        },
    )
}
