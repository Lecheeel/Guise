package io.github.lecheeel.guise.ui.screen.profile.components

import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.github.lecheeel.guise.data.repository.profile.templateQrPayloads
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream

@Composable
internal fun TemplateQrDialog(template: ProfileTemplate, onDismiss: () -> Unit) {
    val result by produceState<Result<List<String>>?>(null, template) {
        value = try {
            Result.success(withContext(Dispatchers.Default) { templateQrPayloads(template) })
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
    var selectedPage by rememberSaveable { mutableIntStateOf(0) }
    val payloads = result?.getOrNull()
    val activePage = payloads?.let { selectedPage.coerceIn(it.indices) } ?: 0
    val payload = payloads?.get(activePage)
    val bitmap = key(payload) {
        val page by produceState<Bitmap?>(null, payload) {
            if (payload != null) value = withContext(Dispatchers.Default) { ProfileTemplateQr.encode(payload) }
        }
        page
    }

    fun save(message: Int, write: suspend (List<String>) -> Unit) {
        if (saving) return
        saving = true
        failedToSave = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    write(payloads ?: templateQrPayloads(template))
                }
                onDismiss()
                showMessage(message)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failedToSave = true
            } finally {
                saving = false
            }
        }
    }
    val savePng = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) save(R.string.template_qr_saved) { pages ->
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { output -> writePng(pages.single(), output) }
        }
    }
    val saveFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) save(R.string.template_qr_all_saved) { pages ->
            val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val created = mutableListOf<Uri>()
            try {
                for ((index, contents) in pages.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val document = checkNotNull(DocumentsContract.createDocument(
                        resolver,
                        folder,
                        "image/png",
                        template.qrFilename(index, pages.size),
                    ))
                    created.add(document)
                    checkNotNull(resolver.openOutputStream(document, "wt")).use { output -> writePng(contents, output) }
                }
            } catch (error: Exception) {
                created.forEach { document -> runCatching { DocumentsContract.deleteDocument(resolver, document) } }
                throw error
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(template.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    payloads != null -> {
                        Text(stringResource(R.string.template_qr_detail))
                        if (payloads.size > 1) {
                            Text(stringResource(R.string.template_qr_page, activePage + 1, payloads.size))
                            FlowRow {
                                TextButton(enabled = activePage > 0 && !saving, onClick = { selectedPage = activePage - 1 }) {
                                    Text(stringResource(R.string.template_qr_previous_page))
                                }
                                TextButton(enabled = activePage < payloads.lastIndex && !saving, onClick = { selectedPage = activePage + 1 }) {
                                    Text(stringResource(R.string.template_qr_next_page))
                                }
                            }
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                                contentDescription = stringResource(R.string.template_qr_image),
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                filterQuality = FilterQuality.None,
                            )
                        } else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    result?.exceptionOrNull() is TemplateQrTooLarge -> Text(stringResource(R.string.template_qr_too_large))
                    else -> Text(stringResource(R.string.template_export_failed))
                }
                if (failedToSave) Text(stringResource(R.string.template_export_failed))
            }
        },
        confirmButton = {
            if (payloads != null && payloads.size > 1) {
                TextButton(enabled = !saving, onClick = { saveFolder.launch(null) }) {
                    Text(stringResource(R.string.template_qr_save_all))
                }
            } else {
                TextButton(enabled = bitmap != null && !saving, onClick = { savePng.launch(template.qrFilename(0, 1)) }) {
                    Text(stringResource(R.string.template_qr_save))
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

internal fun ProfileTemplate.qrFilename(index: Int, total: Int): String {
    val suffix = if (total > 1) "-${(index + 1).toString().padStart(2, '0')}-of-$total" else ""
    return "guise-template-$id$suffix.png"
}

internal fun writePng(contents: String, output: OutputStream) {
    val bitmap = ProfileTemplateQr.encode(contents)
    try {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
    } finally {
        bitmap.recycle()
    }
}
