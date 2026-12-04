package io.github.lecheeel.guise.ui.screen.profile.components

import android.net.Uri
import android.os.Parcelable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.DifferentTemplateQr
import io.github.lecheeel.guise.data.repository.profile.DuplicateProfileTemplateName
import io.github.lecheeel.guise.data.repository.profile.MAX_TEMPLATE_LINK_LENGTH
import io.github.lecheeel.guise.data.repository.profile.MAX_TEMPLATE_QR_IMAGES
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateLink
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.data.repository.profile.TemplateQrResult
import io.github.lecheeel.guise.data.repository.profile.assembleTemplateQr
import io.github.lecheeel.guise.data.repository.profile.parseTemplateLink
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize

internal enum class TemplateImportType { FILE, LINK, QR_IMAGE }

@Parcelize
internal data class TemplateImport(val type: TemplateImportType, val values: List<String>) : Parcelable {
    constructor(type: TemplateImportType, value: String) : this(type, listOf(value))
}

@Parcelize
private data class TemplateNameDraft(val name: String, val templateId: String? = null, val presetId: String? = null) : Parcelable

@Composable
internal fun ProfileTemplateEditor(
    model: TemplateLibraryModel,
    profile: Profiles,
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
    val capture = remember(editors, profile) { editors.applyTemplate(HookProfiles.Empty, profile) }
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
            val templates = when (request.type) {
                TemplateImportType.LINK -> ProfileTemplateLink().read(request.values.single())
                TemplateImportType.FILE -> withContext(Dispatchers.IO) {
                    checkNotNull(resolver.openInputStream(Uri.parse(request.values.single()))).use(ProfileTemplateTransfer::read)
                }
                TemplateImportType.QR_IMAGE -> {
                    val previous = model.qrParts
                    val result = withContext(Dispatchers.IO) {
                        val images = request.values.asSequence().map { value ->
                            ensureActive()
                            ProfileTemplateQr.read { checkNotNull(resolver.openInputStream(Uri.parse(value))) }
                        }
                        assembleTemplateQr(images, previous)
                    }
                    when (result) {
                        is TemplateQrResult.Complete -> {
                            model.qrParts = null
                            listOf(result.template)
                        }
                        is TemplateQrResult.Incomplete -> {
                            model.qrParts = result.parts
                            clearImport()
                            return@LaunchedEffect
                        }
                    }
                }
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
            TextButton(
                onClick = {
                    nameDraft = TemplateNameDraft("")
                    duplicate = false
                },
                enabled = visible != null && capture.isAvailable && !busy,
            ) { Text(stringResource(R.string.template_save_current)) }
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
            when {
                library == TemplateLibraryState.Failed -> item {
                    Text(stringResource(R.string.template_load_failed), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    TextButton(onClick = model::retry) { Text(stringResource(R.string.template_retry)) }
                }
                visible == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                visible.isEmpty() -> item { Text(stringResource(R.string.templates_empty), Modifier.padding(16.dp)) }
                else -> {
                    item(key = "saved") { TemplateSectionTitle(stringResource(R.string.template_saved_section)) }
                    items(visible, key = ProfileTemplate::id) { template ->
                        ListItem(
                            content = { Text(template.name) },
                            trailingContent = {
                                TemplateActions(
                                    template.name, !busy,
                                    TemplateAction(R.string.template_qr_show, Icons.Outlined.QrCode) { qrId = template.id },
                                    TemplateAction(R.string.template_edit_values, Icons.Outlined.Tune) { onEdit(template.id) },
                                    TemplateAction(R.string.template_rename, Icons.Outlined.Edit) {
                                        nameDraft = TemplateNameDraft(template.name, templateId = template.id)
                                        duplicate = false
                                    },
                                    TemplateAction(R.string.template_delete, Icons.Outlined.DeleteOutline) { deleteId = template.id },
                                )
                            },
                            modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { onPreview(template.id, false) },
                        )
                    }
                }
            }
            if (model.presets.isNotEmpty()) {
                item(key = "presets") { TemplateSectionTitle(stringResource(R.string.template_preset_section)) }
            }
            items(presets, key = BuiltInProfileTemplate::id) { preset ->
                val title = stringResource(preset.title)
                val copyName = stringResource(R.string.template_preset_copy_name, title)
                ListItem(
                    content = { Text(title) },
                    supportingContent = { Text(stringResource(preset.description)) },
                    trailingContent = {
                        TemplateActions(
                            title, !busy,
                            TemplateAction(R.string.template_copy_preset, Icons.Outlined.ContentCopy) {
                                nameDraft = TemplateNameDraft(copyName, presetId = preset.id)
                                duplicate = false
                            },
                            TemplateAction(R.string.template_hide_preset, Icons.Outlined.VisibilityOff) {
                                model.visibility.setHidden(kind, preset, true)
                            },
                        )
                    },
                    modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { onPreview(preset.id, true) },
                )
            }
            if (hidden.isNotEmpty()) item(key = "hidden-presets") {
                TextButton(onClick = onShowHidden, enabled = !busy, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(stringResource(R.string.template_hidden_presets))
                }
            }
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
        val valid = remember(link) { runCatching { parseTemplateLink(link) }.isSuccess }
        AlertDialog(
            onDismissRequest = { linkInput = null },
            title = { Text(stringResource(R.string.template_import_link)) },
            text = {
                OutlinedTextField(
                    value = link,
                    onValueChange = {
                        if (it.length <= MAX_TEMPLATE_LINK_LENGTH) {
                            linkInput = it
                            linkFailed = false
                        }
                    },
                    label = { Text(stringResource(R.string.template_link_address)) },
                    supportingText = {
                        Text(stringResource(if (linkFailed) R.string.template_import_link_failed else R.string.template_link_detail))
                    },
                    isError = linkFailed,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            dismissButton = { TextButton(onClick = { linkInput = null }) { Text(stringResource(android.R.string.cancel)) } },
            confirmButton = {
                TextButton(enabled = valid && !busy, onClick = {
                    linkInput = null
                    source = TemplateImport(TemplateImportType.LINK, link.trim())
                }) { Text(stringResource(R.string.template_link_review)) }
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
        AlertDialog(
            onDismissRequest = { if (!writing) closeNameEditor() },
            title = { Text(stringResource(title)) },
            text = {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = {
                        if (it.length <= ProfileTemplateStore.MAX_NAME_LENGTH) nameDraft = draft.copy(name = it)
                        duplicate = false
                    },
                    label = { Text(stringResource(R.string.template_name)) },
                    isError = duplicate,
                    enabled = !writing,
                    supportingText = if (duplicate) {
                        { Text(stringResource(R.string.template_duplicate_name)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = draft.name.isNotBlank() && canSave && !duplicate && !writing,
                    onClick = {
                        update({
                            if (id == null) store.add(draft.name, kind, checkNotNull(inputs)) else store.rename(id, draft.name)
                        }, ::closeNameEditor)
                    },
                ) { Text(stringResource(R.string.settings_save)) }
            },
            dismissButton = {
                TextButton(enabled = !writing, onClick = ::closeNameEditor) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    visible?.firstOrNull { it.id == deleteId }?.let { template ->
        AlertDialog(
            onDismissRequest = { if (!writing) deleteId = null },
            title = { Text(stringResource(R.string.template_delete_named, template.name)) },
            confirmButton = {
                TextButton(
                    enabled = !writing,
                    onClick = { update({ store.remove(template.id) }) { deleteId = null } },
                ) { Text(stringResource(R.string.template_delete)) }
            },
            dismissButton = {
                TextButton(enabled = !writing, onClick = { deleteId = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

private data class TemplateAction(@StringRes val label: Int, val icon: ImageVector, val select: () -> Unit)

@Composable
private fun TemplateActions(name: String, enabled: Boolean, vararg actions: TemplateAction) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(enabled = enabled, onClick = { expanded = true }) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.template_actions, name))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(stringResource(action.label)) },
                    leadingIcon = { Icon(action.icon, contentDescription = null) },
                    onClick = {
                        expanded = false
                        action.select()
                    },
                )
            }
        }
    }
}

@Composable
private fun TemplateImportPreview(names: List<String>, skipped: Int, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.template_import_preview)) },
        text = {
            Column {
                Text(stringResource(R.string.template_import_counts, names.size, skipped))
                LazyColumn(Modifier.heightIn(max = 200.dp)) {
                    items(names) { name -> Text(name, Modifier.padding(vertical = 4.dp)) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && names.isNotEmpty(), onClick = onConfirm) {
                Text(stringResource(R.string.template_import_confirm))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun TemplateSectionTitle(title: String) {
    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun TemplatePreview(
    template: Profiles,
    editors: List<ProfileReviseEditor.Editor<*>>,
    profile: Profiles,
    modifier: Modifier,
    onApply: (Profiles) -> Unit,
) {
    val merged = remember(editors, profile, template) { editors.applyTemplate(profile, template) }
    val changed = remember(editors, profile, merged) { editors.filter { it.value(profile) != it.value(merged) } }
    val message = when {
        changed.isNotEmpty() -> R.string.template_preview_detail
        editors.applyTemplate(HookProfiles.Empty, template).isAvailable -> R.string.template_no_changes
        else -> R.string.template_no_supported_values
    }
    Column(modifier.fillMaxHeight()) {
        Text(
            stringResource(message),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.weight(1f)) {
            items(changed) { editor -> ProfileFieldChange(editor, profile, merged) }
        }
        Button(
            onClick = { onApply(merged) },
            enabled = changed.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) { Text(stringResource(R.string.template_apply_draft)) }
    }
}

@Composable
internal fun <T> ProfileFieldChange(editor: ProfileReviseEditor.Editor<T>, from: Profiles, to: Profiles) {
    ListItem(
        content = { Text(stringResource(editor.title)) },
        supportingContent = {
            Text(
                stringResource(
                    R.string.template_field_change,
                    profileFieldValue(editor, editor.value(from)),
                    profileFieldValue(editor, editor.value(to)),
                ),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

internal fun List<ProfileReviseEditor.Editor<*>>.applyTemplate(profile: Profiles, template: Profiles): Profiles =
    fold(profile) { result, editor -> editor.applyTemplate(result, template) }
