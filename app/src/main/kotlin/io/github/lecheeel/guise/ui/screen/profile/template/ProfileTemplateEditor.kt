package io.github.lecheeel.guise.ui.screen.profile.template

import android.net.Uri
import android.os.Parcelable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.DifferentTemplateQr
import io.github.lecheeel.guise.data.repository.profile.DuplicateProfileTemplateName
import io.github.lecheeel.guise.data.repository.profile.MAX_TEMPLATE_QR_IMAGES
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.screen.profile.editor.applyTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize

@Parcelize
private data class TemplateNameDraft(val name: String, val templateId: String? = null, val presetId: String? = null) : Parcelable

@Composable
internal fun ProfileTemplateEditor(
    model: TemplateLibraryModel,
    modifier: Modifier,
    onScan: () -> Unit,
    onShowHidden: () -> Unit,
    onEdit: (String) -> Unit,
    onPreview: (id: String, builtIn: Boolean) -> Unit,
) {
    val store = model.store
    val kind = model.kind
    val editors = model.editors
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val capture = remember(editors, model.draft) { model.draft?.let { editors.applyTemplate(HookProfiles.Empty, it) } }
    val hiddenPresets by model.visibility.hidden.collectAsStateWithLifecycle()
    val (hidden, presets) = model.presets.keys.partition { it.id in hiddenPresets.getValue(kind) }
    val library by model.library.collectAsStateWithLifecycle()
    val saved = (library as? TemplateLibraryState.Ready)?.templates
    val visible = remember(saved, kind) { saved?.filter { it.kind == kind } }
    val listState = rememberLazyListState()
    var writing by remember { mutableStateOf(false) }
    var nameDraft by rememberSaveable { mutableStateOf<TemplateNameDraft?>(null) }
    var duplicate by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var qrId by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf<TemplateImport?>(null) }
    var linkInput by rememberSaveable { mutableStateOf<String?>(null) }
    var linkFailed by rememberSaveable { mutableStateOf(false) }
    var importMenu by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<List<ProfileTemplate>?>(null) }

    val selectTemplateFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) source = TemplateImport(TemplateImportType.FILE, uri.toString())
    }
    val selectQrImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size > MAX_TEMPLATE_QR_IMAGES) {
            showMessage(R.string.template_qr_too_many_images)
        } else if (uris.isNotEmpty()) {
            source = TemplateImport(TemplateImportType.QR_IMAGE, uris.distinct().map(Uri::toString))
        }
    }
    val exportTemplates = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            writing = true
            try {
                withContext(Dispatchers.IO) {
                    val source = store.list().filter { it.kind == kind }
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { ProfileTemplateTransfer.write(it, source) }
                }
                showMessage(R.string.template_exported)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.template_export_failed)
            } finally {
                writing = false
            }
        }
    }

    fun clearImport() {
        source = null
        pendingImport = null
        model.reviewedImport = null
        model.scannedTemplate = null
    }

    LaunchedEffect(source, kind, resolver) {
        val request = source ?: return@LaunchedEffect
        val cached = model.reviewedImport?.takeIf { it.first == request }?.second
        if (cached != null) {
            pendingImport = cached
            return@LaunchedEffect
        }
        try {
            val templates = model.readImport(request, resolver)
            if (templates == null) {
                clearImport()
                return@LaunchedEffect
            }
            val incoming = templates.filter { it.kind == kind }
            if (incoming.isEmpty()) {
                clearImport()
                showMessage(R.string.template_import_kind_empty)
            } else {
                model.reviewedImport = request to incoming
                pendingImport = incoming
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            clearImport()
            when (request.type) {
                TemplateImportType.LINK -> {
                    linkInput = request.values.single()
                    linkFailed = true
                }
                TemplateImportType.FILE -> showMessage(R.string.template_import_failed)
                TemplateImportType.QR_IMAGE -> showMessage(
                    if (error is DifferentTemplateQr) R.string.template_qr_mixed else R.string.template_qr_read_failed,
                )
            }
        }
    }

    fun update(write: suspend () -> List<ProfileTemplate>, onSuccess: () -> Unit) {
        if (writing) return
        writing = true
        scope.launch {
            try {
                model.update(write())
                onSuccess()
            } catch (error: CancellationException) {
                throw error
            } catch (_: DuplicateProfileTemplateName) {
                duplicate = true
            } catch (_: Exception) {
                showMessage(R.string.template_write_failed)
            } finally {
                writing = false
            }
        }
    }

    val reading = source != null && pendingImport == null
    val busy = reading || writing
    Column(modifier.fillMaxHeight()) {
        FlowRow(Modifier.padding(horizontal = 8.dp)) {
            if (capture != null) {
                TextButton(
                    onClick = {
                        nameDraft = TemplateNameDraft("")
                        duplicate = false
                    },
                    enabled = visible != null && capture.isAvailable && !busy,
                ) { Text(stringResource(R.string.template_save_current)) }
            }
            Box {
                TextButton(onClick = { importMenu = true }, enabled = visible != null && !busy) {
                    Text(stringResource(R.string.template_import))
                }
                DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.template_import_file)) }, onClick = {
                        importMenu = false
                        selectTemplateFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.template_import_link)) }, onClick = {
                        importMenu = false
                        linkInput = ""
                        linkFailed = false
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.template_import_qr_image)) }, onClick = {
                        importMenu = false
                        selectQrImage.launch(arrayOf("image/*"))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.template_qr_scan)) }, onClick = {
                        importMenu = false
                        onScan()
                    })
                }
            }
            TextButton(
                onClick = { exportTemplates.launch("guise-${if (kind == ProfileTemplateKind.APP) "app" else "device"}-templates.json") },
                enabled = visible?.isNotEmpty() == true && !busy,
            ) { Text(stringResource(R.string.template_export)) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(state = listState) {
            model.qrParts?.let { parts ->
                item(key = "qr-progress") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.template_qr_import_progress, parts.received, parts.total))
                        FlowRow {
                            TextButton(enabled = !busy, onClick = { selectQrImage.launch(arrayOf("image/*")) }) {
                                Text(stringResource(R.string.template_qr_add_images))
                            }
                            TextButton(enabled = !busy, onClick = { model.qrParts = null }) {
                                Text(stringResource(R.string.template_qr_discard_parts))
                            }
                        }
                    }
                }
            }
            savedTemplateItems(
                library = library,
                visible = visible,
                busy = busy,
                retry = model::retry,
                onQr = { qrId = it },
                onEdit = onEdit,
                onRename = {
                    nameDraft = TemplateNameDraft(it.name, templateId = it.id)
                    duplicate = false
                },
                onDelete = { deleteId = it },
                onPreview = { onPreview(it, false) },
            )
            builtInTemplateItems(
                presets = presets,
                hasHiddenPresets = hidden.isNotEmpty(),
                busy = busy,
                onPreview = { onPreview(it, true) },
                onCopy = { id, name ->
                    nameDraft = TemplateNameDraft(name, presetId = id)
                    duplicate = false
                },
                onHide = { model.visibility.setHidden(kind, it, true) },
                onShowHidden = onShowHidden,
            )
        }
    }

    visible?.firstOrNull { it.id == qrId }?.let { template ->
        TemplateQrDialog(template, onDismiss = { qrId = null })
    }

    val incoming = pendingImport ?: model.scannedTemplate?.let(::listOf)
    if (incoming != null && saved != null) {
        val newTemplates = remember(saved, incoming) { ProfileTemplateTransfer.newTemplates(saved, incoming) }
        TemplateImportPreview(
            names = newTemplates.map(ProfileTemplate::name),
            skipped = incoming.size - newTemplates.size,
            busy = writing,
            onDismiss = ::clearImport,
            onConfirm = {
                update({ store.merge(newTemplates) }) {
                    clearImport()
                    showMessage(R.string.template_imported)
                }
            },
        )
    }

    linkInput?.let { link ->
        TemplateLinkDialog(
            link = link,
            failed = linkFailed,
            busy = busy,
            onLinkChanged = {
                linkInput = it
                linkFailed = false
            },
            onDismiss = { linkInput = null },
            onReview = {
                linkInput = null
                source = TemplateImport(TemplateImportType.LINK, it)
            },
        )
    }

    nameDraft?.let { draft ->
        val id = draft.templateId
        val presetId = draft.presetId
        val original = visible?.firstOrNull { it.id == id }
        val inputs = if (presetId == null) capture else model.presets.entries.firstOrNull { it.key.id == presetId }?.value
        val canSave = if (id == null) inputs?.isAvailable == true else original != null && draft.name.trim() != original.name
        fun closeNameEditor() {
            nameDraft = null
        }
        val title = when {
            id != null -> R.string.template_rename
            presetId != null -> R.string.template_copy_preset
            else -> R.string.template_save_current
        }
        TemplateNameDialog(
            title = title,
            name = draft.name,
            duplicate = duplicate,
            busy = writing,
            canSave = canSave,
            onNameChanged = {
                nameDraft = draft.copy(name = it)
                duplicate = false
            },
            onDismiss = ::closeNameEditor,
            onSave = {
                update({
                    if (id == null) store.add(draft.name, kind, checkNotNull(inputs)) else store.rename(id, draft.name)
                }, ::closeNameEditor)
            },
        )
    }
    visible?.firstOrNull { it.id == deleteId }?.let { template ->
        TemplateDeleteDialog(
            name = template.name,
            busy = writing,
            onDismiss = { deleteId = null },
            onConfirm = { update({ store.remove(template.id) }) { deleteId = null } },
        )
    }
}
