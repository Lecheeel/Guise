package io.github.lecheeel.guise.ui.screen.launch

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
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
import io.github.lecheeel.guise.data.camera.CameraBackend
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

private enum class CameraAction(val label: Int, val running: Boolean, val pending: Boolean = false) {
    START(R.string.virtual_camera_start, false),
    STARTING(R.string.virtual_camera_starting, false, true),
    STOP(R.string.virtual_camera_stop, true),
    STOPPING(R.string.virtual_camera_stopping, true, true),
}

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
    val systemBackend = system != null || (configuration.virtualCamera == null &&
        settings.systemBackendAvailable && selection.backend != CameraBackend.FRAMEWORK)
    val target = selection.packageName
    val options = selection.systemOptions
    val global = systemBackend && options.global
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    var busy by remember { mutableStateOf(false) }
    var transition by remember { mutableStateOf<CameraAction?>(null) }
    var choosingTarget by rememberSaveable { mutableStateOf(false) }
    var outputs by remember(session, target) { mutableStateOf<List<FrameworkReloadDetail>?>(null) }

    fun runAction(pending: CameraAction? = null, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        transition = pending
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.virtual_camera_error)
            } finally {
                transition = null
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

    LaunchScaffold(LaunchTab.CAMERA) { modifier, _ ->
        InformationColumn(modifier) {
            Text(
                stringResource(if (session != null) R.string.virtual_camera_running else R.string.virtual_camera_stopped),
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
                style = MaterialTheme.typography.titleLarge,
            )
            if (transition == null && session == null && !systemBackend &&
                service != null && target != null && approved != null && target !in approved.orEmpty()
            ) {
                Button(
                    enabled = !busy, onClick = { FrameworkClient.requestScope(setOf(target)) },
                ) { Text(stringResource(R.string.virtual_camera_approve_target)) }
            } else {
                val canStart = if (systemBackend) global || target != null
                else selection.backend != CameraBackend.SYSTEM && service != null && target != null && target in approved.orEmpty()
                CameraSessionButton(
                    action = transition ?: if (session != null) CameraAction.STOP else CameraAction.START,
                    enabled = !busy && (session != null || canStart),
                    onClick = {
                        if (session != null) {
                            runAction(CameraAction.STOPPING) {
                                val result = settings.stop()
                                showMessage(if (system != null) R.string.virtual_camera_stopped else result.message)
                            }
                        } else {
                            runAction(CameraAction.STARTING) {
                                val result = settings.start()
                                showMessage(if (systemBackend) R.string.virtual_camera_running else result.message)
                            }
                        }
                    },
                )
            }
            SettingGroup {
                if (systemBackend) {
                    CameraToggle(stringResource(R.string.virtual_camera_global), global, !busy && session == null) {
                        runAction { settings.updateSystemOptions { it.copy(global = !global) } }
                    }
                    SettingDivider()
                }
                if (global || session != null) {
                    ListItem(
                        supportingContent = {
                            Text(if (global) stringResource(R.string.virtual_camera_all_apps) else session?.packageName.orEmpty())
                        },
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
            if (systemBackend) {
                Text(
                    stringResource(R.string.virtual_camera_picture_settings),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                val editable = !busy && session == null && selection.mediaId != null
                if (selection.mediaId == null) {
                    Text(stringResource(R.string.virtual_camera_geometry_media), style = MaterialTheme.typography.bodyMedium)
                }
                SettingGroup {
                    CameraToggle(stringResource(R.string.virtual_camera_mirror), options.mirror, editable) {
                        runAction { settings.updateSystemOptions { it.copy(mirror = !it.mirror) } }
                    }
                    SettingDivider()
                    CameraToggle(stringResource(R.string.virtual_camera_flip_vertical), options.flipVertical, editable) {
                        runAction { settings.updateSystemOptions { it.copy(flipVertical = !it.flipVertical) } }
                    }
                    SettingDivider()
                    CameraChoices(
                        stringResource(R.string.virtual_camera_rotation),
                        (0..3).map { "${it * 90}°" },
                        options.quarterTurns,
                        editable,
                    ) { index -> runAction { settings.updateSystemOptions { it.copy(quarterTurns = index) } } }
                }
                val resolutions = listOf(640, 960, 1280)
                SettingGroup {
                    CameraChoices(
                        stringResource(R.string.virtual_camera_framing),
                        listOf(stringResource(R.string.virtual_camera_fill), stringResource(R.string.virtual_camera_fit)),
                        if (options.fit) 1 else 0, editable,
                    ) { index -> runAction { settings.updateSystemOptions { it.copy(fit = index == 1) } } }
                    SettingDivider()
                    CameraChoices(
                        stringResource(R.string.virtual_camera_resolution),
                        resolutions.map { it.toString() }, resolutions.indexOf(options.videoSize),
                        !busy && session == null,
                    ) { index -> runAction { settings.updateSystemOptions { it.copy(videoSize = resolutions[index]) } } }
                }
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.virtual_camera_advanced),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            val backends = if (settings.systemBackendAvailable) CameraBackend.entries
                else CameraBackend.entries.filter { it != CameraBackend.SYSTEM }
            SettingGroup {
                CameraChoices(
                    stringResource(R.string.virtual_camera_backend),
                    backends.map {
                        stringResource(when (it) {
                            CameraBackend.AUTO -> R.string.virtual_camera_backend_auto
                            CameraBackend.SYSTEM -> R.string.virtual_camera_system
                            CameraBackend.FRAMEWORK -> R.string.virtual_camera_backend_framework
                        })
                    },
                    backends.indexOf(selection.backend), !busy && session == null,
                ) { index -> runAction { settings.selectBackend(backends[index]) } }
                SettingDivider()
                ListItem(
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(Build.FINGERPRINT)
                            Text(stringResource(
                                if (settings.systemBackendAvailable) R.string.virtual_camera_firmware_supported
                                else R.string.virtual_camera_firmware_unsupported,
                            ))
                        }
                    },
                ) { Text(stringResource(R.string.virtual_camera_firmware)) }
            }
            if (selection.backend == CameraBackend.AUTO) {
                Text(
                    stringResource(
                        R.string.virtual_camera_backend_auto_detail,
                        stringResource(if (systemBackend) R.string.virtual_camera_system else R.string.virtual_camera_backend_framework),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (systemBackend) {
                Text(
                    stringResource(
                        when {
                            !settings.systemUsesMediaTekIsp -> R.string.virtual_camera_capabilities_star
                            global || target == "com.android.camera" -> R.string.virtual_camera_capabilities_miui
                            else -> R.string.virtual_camera_capabilities_system
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (!systemBackend && service == null) {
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
private fun CameraSessionButton(action: CameraAction, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        when {
            action.pending -> scheme.primaryContainer
            action.running -> scheme.secondaryContainer
            else -> scheme.primary
        },
        label = "Camera button container",
    )
    val content by animateColorAsState(
        when {
            action.pending -> scheme.onPrimaryContainer
            action.running -> scheme.onSecondaryContainer
            else -> scheme.onPrimary
        },
        label = "Camera button content",
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 58.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = if (action.pending) container else ButtonDefaults.buttonColors().disabledContainerColor,
            disabledContentColor = if (action.pending) content else ButtonDefaults.buttonColors().disabledContentColor,
        ),
    ) {
        Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 32.dp), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = action,
                transitionSpec = {
                    (fadeIn(tween(160)) + slideInVertically(tween(200)) { it / 4 }) togetherWith
                        (fadeOut(tween(110)) + slideOutVertically(tween(160)) { -it / 4 })
                },
                label = "Camera button label",
            ) { state ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (state.running) Icons.Outlined.StopCircle else Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(stringResource(state.label))
                }
            }
            if (action.pending) {
                LinearProgressIndicator(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(.32f).height(3.dp),
                    color = scheme.primary,
                    trackColor = scheme.primary.copy(alpha = .18f),
                )
            }
        }
    }
}

@Composable
private fun CameraToggle(label: String, checked: Boolean, enabled: Boolean, change: () -> Unit) {
    ListItem(
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch) { change() },
        trailingContent = { Switch(checked, onCheckedChange = null, enabled = enabled) },
    ) { Text(label) }
}

@Composable
private fun CameraChoices(label: String, choices: List<String>, selected: Int, enabled: Boolean, select: (Int) -> Unit) {
    ListItem(
        supportingContent = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEachIndexed { index, value ->
                    FilterChip(
                        selected = index == selected, enabled = enabled,
                        onClick = { select(index) }, label = { Text(value) },
                    )
                }
            }
        },
    ) { Text(label) }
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
