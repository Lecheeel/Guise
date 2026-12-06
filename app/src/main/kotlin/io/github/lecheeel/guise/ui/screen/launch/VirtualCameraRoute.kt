package io.github.lecheeel.guise.ui.screen.launch

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkReloadDetail
import io.github.lecheeel.guise.data.camera.VirtualCameraSettings
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.profile.AppScope
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.util.app.App
import io.github.lecheeel.guise.util.app.AppScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
internal fun VirtualCameraRoute() {
    val settings = koinInject<VirtualCameraSettings>()
    val store = koinInject<ModuleStore.Hooker>()
    val selection by settings.selection.collectAsStateWithLifecycle()
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val service by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val system by settings.systemStatus.collectAsStateWithLifecycle()
    val session = system?.session ?: configuration.virtualCamera
    val systemBackend = settings.systemBackendAvailable && configuration.virtualCamera == null
    val target = selection.packageName
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    var busy by remember { mutableStateOf(false) }
    var choosingTarget by rememberSaveable { mutableStateOf(false) }
    var outputs by remember(session, target) { mutableStateOf<List<FrameworkReloadDetail>?>(null) }

    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.virtual_camera_error)
            } finally {
                busy = false
            }
        }
    }

    val images = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runAction { settings.selectMedia(uri, CameraMediaType.IMAGE) }
    }
    val videos = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runAction { settings.selectMedia(uri, CameraMediaType.VIDEO) }
    }
    LaunchedEffect(service) { FrameworkClient.refreshScope() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { FrameworkClient.refreshScope() }
    if (choosingTarget) {
        VirtualCameraTargets(
            dismiss = { choosingTarget = false },
            select = { app ->
                choosingTarget = false
                runAction { settings.selectTarget(app.packageName) }
            },
        )
    }

    InformationScaffold(stringResource(R.string.virtual_camera_title)) { modifier ->
        InformationColumn(modifier) {
            Text(
                stringResource(if (session != null) R.string.virtual_camera_running else R.string.virtual_camera_stopped),
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                style = MaterialTheme.typography.titleLarge,
            )
            SettingGroup {
                if (session != null) {
                    ListItem(
                        supportingContent = { Text(session.packageName) },
                    ) { Text(stringResource(R.string.virtual_camera_target)) }
                } else {
                    SettingLink(
                        Icons.Outlined.Apps, stringResource(R.string.virtual_camera_target),
                        target ?: stringResource(R.string.virtual_camera_choose_target),
                    ) { if (!busy) choosingTarget = true }
                }
                SettingDivider()
                ListItem(
                    supportingContent = {
                        val source = when {
                            selection.mediaId == null -> R.string.virtual_camera_pattern
                            selection.mediaType == CameraMediaType.VIDEO -> R.string.virtual_camera_video
                            else -> R.string.virtual_camera_image
                        }
                        Text(selection.mediaName ?: stringResource(source))
                    },
                ) { Text(stringResource(R.string.virtual_camera_source)) }
                if (session == null) {
                    FlowRow(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(enabled = !busy, onClick = { images.launch(arrayOf("image/*")) }) {
                            Text(stringResource(R.string.virtual_camera_choose_image))
                        }
                        OutlinedButton(enabled = !busy, onClick = { videos.launch(arrayOf("video/*")) }) {
                            Text(stringResource(R.string.virtual_camera_choose_video))
                        }
                        if (selection.mediaId != null) {
                            TextButton(enabled = !busy, onClick = { runAction { settings.useTestPattern() } }) {
                                Text(stringResource(R.string.virtual_camera_pattern))
                            }
                        }
                    }
                }
            }
            when {
                session != null -> Button(enabled = !busy, onClick = { runAction {
                    val result = settings.stop()
                    showMessage(if (system != null) R.string.virtual_camera_stopped else result.message)
                } }) {
                    Text(stringResource(R.string.virtual_camera_stop))
                }
                systemBackend -> Button(enabled = !busy && target != null, onClick = { runAction {
                    settings.start()
                    showMessage(R.string.virtual_camera_running)
                } }) { Text(stringResource(R.string.virtual_camera_start)) }
                service != null && target != null && approved != null && target !in approved.orEmpty() -> Button(
                    enabled = !busy, onClick = { FrameworkClient.requestScope(setOf(target)) },
                ) { Text(stringResource(R.string.virtual_camera_approve_target)) }
                else -> Button(
                    enabled = !busy && service != null && target != null && target in approved.orEmpty(),
                    onClick = { runAction { showMessage(settings.start().message) } },
                ) { Text(stringResource(R.string.virtual_camera_start)) }
            }
            if (systemBackend) {
                Text(stringResource(R.string.virtual_camera_system), style = MaterialTheme.typography.bodyMedium)
            } else if (service == null) {
                Text(stringResource(R.string.framework_unavailable), style = MaterialTheme.typography.bodyMedium)
            }
            if (!systemBackend && service != null && (session?.packageName ?: target) in approved.orEmpty()) {
                OutlinedButton(enabled = !busy, onClick = { runAction { outputs = settings.inspectOutputs() } }) {
                    Text(stringResource(R.string.virtual_camera_inspect))
                }
                outputs?.let { CameraOutputStatus(it) }
            }
            if (!systemBackend) Text(stringResource(R.string.virtual_camera_outputs), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CameraOutputStatus(outputs: List<FrameworkReloadDetail>) {
    if (outputs.isEmpty()) {
        Text(stringResource(R.string.virtual_camera_no_process), style = MaterialTheme.typography.bodyMedium)
        return
    }
    SettingGroup {
        outputs.forEachIndexed { index, output ->
            if (index > 0) SettingDivider()
            val report = output.installation?.camera
            ListItem(
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (report == null) {
                            Text(stringResource(R.string.virtual_camera_no_report))
                        } else {
                            val previewStatus = when {
                                report.routedPreview > 0 && report.previewAgeMs != null -> R.string.virtual_camera_synthetic_preview
                                report.routedPreview > 0 && report.realPreviewAgeMs != null -> R.string.virtual_camera_real_preview
                                else -> R.string.virtual_camera_preview_waiting
                            }
                            Text(stringResource(previewStatus))
                            if (report.unroutedPreview > 0) Text(stringResource(R.string.virtual_camera_reopen_preview))
                            if (report.previewError) Text(stringResource(R.string.virtual_camera_preview_error))
                            if (report.sourceError) Text(stringResource(R.string.virtual_camera_source_error))
                            val delivered = listOf(
                                report.analysisAgeMs to R.string.virtual_camera_analysis_output,
                                report.jpegAgeMs to R.string.virtual_camera_jpeg_output,
                                report.camera1PreviewAgeMs to R.string.virtual_camera_legacy_preview_output,
                                report.camera1JpegAgeMs to R.string.virtual_camera_legacy_jpeg_output,
                            ).filter { it.first != null }.map { (_, label) -> stringResource(label) }
                            if (delivered.isNotEmpty()) {
                                Text(stringResource(R.string.virtual_camera_other_delivered, delivered.joinToString(
                                    separator = stringResource(R.string.virtual_camera_output_separator),
                                )))
                            }
                        }
                    }
                },
            ) { Text(stringResource(R.string.virtual_camera_process, output.processName, output.pid)) }
        }
    }
}

@Composable
private fun VirtualCameraTargets(dismiss: () -> Unit, select: (App) -> Unit) {
    val scanner = koinInject<AppScanner>()
    val applications by produceState<List<App>>(emptyList(), scanner) {
        value = scanner.scanAppsAsUser().filter { AppScope.supports(it.packageName) }.sortedBy { it.name.lowercase() }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(applications, query) {
        applications.filter { it.name.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.virtual_camera_choose_target)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text(stringResource(R.string.virtual_camera_search)) }, modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(matches, key = App::packageName) { app ->
                        ListItem(
                            supportingContent = { Text(app.packageName) },
                            modifier = Modifier.clickable(role = Role.Button) { select(app) },
                        ) { Text(app.name) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
