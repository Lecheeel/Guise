package io.github.lecheeel.guise.ui.screen.profile.template

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.DifferentTemplateQr
import io.github.lecheeel.guise.data.repository.profile.TemplateQrResult
import io.github.lecheeel.guise.data.repository.profile.assembleTemplateQr
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileTemplateImportReviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplateScannerDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.launch.InformationColumn
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ProfileTemplateScannerRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val libraryEntry = remember(entry) { nav.getBackStackEntry<ProfileTemplatesDestination>() }
    val model = templateLibrary(libraryEntry)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle by entry.lifecycle.currentStateAsState()
    val cameraAvailable = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA) }
    var allowed by remember(context) { mutableStateOf(context.canUseCamera()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var cameraFailed by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<Int?>(null) }
    var lastCode by remember { mutableStateOf<String?>(null) }
    var processing by remember { mutableStateOf(false) }
    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        if (granted) cameraFailed = false
    }
    LifecycleResumeEffect(context) {
        allowed = context.canUseCamera()
        onPauseOrDispose {}
    }

    fun accept(code: String) {
        if (code == lastCode || processing || nav.currentBackStackEntry != entry ||
            entry.lifecycle.currentState != Lifecycle.State.RESUMED) return
        lastCode = code
        val previous = model.qrParts
        processing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.Default) { assembleTemplateQr(sequenceOf(code), previous) }
                if (nav.currentBackStackEntry != entry || entry.lifecycle.currentState != Lifecycle.State.RESUMED) {
                    lastCode = null
                    return@launch
                }
                issue = null
                when (result) {
                    is TemplateQrResult.Complete -> {
                        if (result.template.kind != model.kind) {
                            issue = R.string.template_import_kind_empty
                        } else {
                            model.qrParts = null
                            model.pendingImport = listOf(result.template)
                            nav.navigate(ProfileTemplateImportReviewDestination) {
                                popUpTo<ProfileTemplateScannerDestination> { inclusive = true }
                            }
                        }
                    }
                    is TemplateQrResult.Incomplete -> model.qrParts = result.parts
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: DifferentTemplateQr) {
                issue = R.string.template_qr_mixed
            } catch (_: Exception) {
                issue = R.string.template_qr_unknown_code
            } finally {
                processing = false
            }
        }
    }

    InformationScaffold(stringResource(R.string.template_qr_scan)) { modifier ->
        if (cameraAvailable && allowed && !cameraFailed) {
            Column(modifier.fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val cameraModifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black)
                if (lifecycle == Lifecycle.State.RESUMED) {
                    TemplateQrCamera(cameraModifier, onCode = ::accept, onFailure = { cameraFailed = true })
                } else {
                    Box(cameraModifier)
                }
                Text(stringResource(R.string.template_qr_scan_detail))
                model.qrParts?.let { parts ->
                    Text(
                        stringResource(R.string.template_qr_import_progress, parts.received, parts.total),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    TextButton(enabled = !processing, onClick = {
                        model.qrParts = null
                        issue = null
                        lastCode = null
                    }) { Text(stringResource(R.string.template_qr_discard_parts)) }
                }
                issue?.let {
                    Text(
                        stringResource(it),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        } else {
            InformationColumn(modifier) {
                val message = when {
                    !cameraAvailable -> R.string.template_qr_camera_unavailable
                    cameraFailed -> R.string.template_qr_camera_failed
                    else -> R.string.template_qr_camera_permission
                }
                Text(stringResource(message))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cameraAvailable && !allowed) {
                        Button(onClick = {
                            asked = true
                            requestCamera.launch(Manifest.permission.CAMERA)
                        }) { Text(stringResource(R.string.template_qr_camera_allow)) }
                        if (asked) TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }) { Text(stringResource(R.string.template_qr_camera_settings)) }
                    } else if (cameraFailed) {
                        Button(onClick = { cameraFailed = false }) { Text(stringResource(R.string.template_retry)) }
                    }
                }
            }
        }
    }
}

private fun Context.canUseCamera() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
