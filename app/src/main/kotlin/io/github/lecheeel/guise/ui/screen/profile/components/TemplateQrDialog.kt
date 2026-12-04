package io.github.lecheeel.guise.ui.screen.profile.components

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.TemplateQrTooLarge
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TemplateQrDialog(template: ProfileTemplate, onDismiss: () -> Unit) {
    val result by produceState<Result<Bitmap>?>(null, template) {
        value = try {
            Result.success(withContext(Dispatchers.Default) { ProfileTemplateQr.encode(template) })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val showMessage = LocalShowMessage.current
    var saving by remember { mutableStateOf(false) }
    var failedToSave by remember { mutableStateOf(false) }
    val bitmap = result?.getOrNull()
    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            saving = true
            failedToSave = false
            try {
                withContext(Dispatchers.IO) {
                    val image = bitmap ?: ProfileTemplateQr.encode(template)
                    try {
                        checkNotNull(resolver.openOutputStream(uri, "wt")).use {
                            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                    } finally {
                        if (bitmap == null) image.recycle()
                    }
                }
                onDismiss()
                showMessage(R.string.template_qr_saved)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failedToSave = true
            } finally {
                saving = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(template.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    bitmap != null -> {
                        Text(stringResource(R.string.template_qr_detail))
                        Image(
                            bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                            contentDescription = stringResource(R.string.template_qr_image),
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            filterQuality = FilterQuality.None,
                        )
                        if (failedToSave) Text(stringResource(R.string.template_export_failed))
                    }
                    result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    result?.exceptionOrNull() is TemplateQrTooLarge -> Text(stringResource(R.string.template_qr_too_large))
                    else -> Text(stringResource(R.string.template_export_failed))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = bitmap != null && !saving, onClick = { savePng.launch("guise-template-${template.id}.png") }) {
                Text(stringResource(R.string.template_qr_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
