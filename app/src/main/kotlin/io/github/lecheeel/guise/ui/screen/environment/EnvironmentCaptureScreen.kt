package io.github.lecheeel.guise.ui.screen.environment

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.environment.EnvironmentCollector
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.data.environment.EnvironmentRecord
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.data.environment.environmentPermissions
import io.github.lecheeel.guise.data.environment.hasPermission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date

@Composable
internal fun EnvironmentCaptureScreen(
    onOpenRecord: (String) -> Unit,
    onImportRecord: (Uri) -> Unit,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val store = koinInject<EnvironmentStore>()
    val playback = koinInject<EnvironmentPlayback>()
    val configuration by playback.configuration.collectAsStateWithLifecycle()
    val replayActions = rememberEnvironmentReplayActions(playback)
    val collector = remember(context) { EnvironmentCollector(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val permissions = remember { environmentPermissions() }
    // Android requests coarse and fine together, but only fine is needed for capture.
    val requiredPermissions = remember(permissions) {
        permissions.filterNot { it == Manifest.permission.ACCESS_COARSE_LOCATION }
    }
    fun permissionsMissing() = requiredPermissions.any { !context.hasPermission(it) }
    var askedForPermissions by rememberSaveable { mutableStateOf(false) }
    var captureAfterPermission by rememberSaveable { mutableStateOf(false) }
    var missingPermissions by remember { mutableStateOf(permissionsMissing()) }
    var records by remember { mutableStateOf<List<EnvironmentRecord>?>(null) }
    var captureJob by remember { mutableStateOf<Job?>(null) }
    var failed by remember { mutableStateOf(false) }

    fun capture() {
        if (captureJob != null || playback.configuration.value.environmentReplay != null) return
        failed = false
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val record = store.save(collector.capture())
                records = listOf(record) + records.orEmpty()
                onOpenRecord(record.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                captureJob = null
            }
        }
        captureJob = job
        job.start()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        missingPermissions = permissionsMissing()
        if (captureAfterPermission) {
            captureAfterPermission = false
            capture()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onImportRecord)
    }
    LaunchedEffect(store) { records = store.list() }
    LifecycleResumeEffect(store) {
        missingPermissions = permissionsMissing()
        val load = scope.launch { records = store.list() }
        onPauseOrDispose { load.cancel() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { captureJob?.cancel() }
    val replay = configuration.environmentReplay
    LaunchedEffect(replay) { if (replay != null) captureJob?.cancel() }

    val capturePanel = @Composable {
        if (replay != null) EnvironmentReplayPanel(
            title = stringResource(R.string.environment_replay_active),
            detail = observationDate(replay.recordedAt) + "\n" + stringResource(R.string.environment_replay_locked),
            action = stringResource(R.string.environment_replay_stop),
            enabled = !replayActions.busy,
            active = true,
            onAction = { replayActions.stop(replay.recordId) },
        ) else CapturePanel(
            capturing = captureJob != null,
            failed = failed,
            onStart = {
                if (missingPermissions && !askedForPermissions) {
                    askedForPermissions = true
                    captureAfterPermission = true
                    permissionLauncher.launch(permissions)
                } else capture()
            },
            onCancel = { captureJob?.cancel() },
            onPermissions = if (missingPermissions && askedForPermissions) {
                {
                    context.startActivity(Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ))
                }
            } else null,
        )
    }
    val listState = rememberLazyListState()
    Row(
        modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (wide) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                capturePanel()
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            state = listState,
            contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!wide) item(key = "capture") { capturePanel() }
            item(key = "record-title") {
                Row(Modifier.fillMaxWidth().padding(top = if (wide) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.environment_records),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
                    )
                    TextButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                        enabled = captureJob == null,
                    ) { Text(stringResource(R.string.environment_import)) }
                }
            }
            if (records?.isEmpty() == true) item(key = "record-empty") {
                Text(
                    stringResource(R.string.environment_empty_records),
                    modifier = Modifier.padding(horizontal = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(records.orEmpty(), key = { it.id }) { record ->
                ListItem(
                    content = { Text(observationDate(record.timestamp)) },
                    leadingContent = { Icon(Icons.Outlined.History, null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    modifier = Modifier.clickable(enabled = captureJob == null, role = Role.Button) { onOpenRecord(record.id) },
                )
            }
        }
    }
}

@Composable
private fun CapturePanel(
    capturing: Boolean,
    failed: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onPermissions: (() -> Unit)?,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Sensors, null, tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.environment_capture),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.environment_capture_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (capturing) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.environment_running),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onStart) { Text(stringResource(R.string.environment_start)) }
                    if (onPermissions != null) {
                        TextButton(onClick = onPermissions) { Text(stringResource(R.string.environment_permissions)) }
                    }
                }
            }
            if (failed) Text(
                stringResource(R.string.environment_capture_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

internal fun observationDate(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(timestamp))
