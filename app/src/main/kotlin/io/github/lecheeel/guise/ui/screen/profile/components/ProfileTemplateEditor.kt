package io.github.lecheeel.guise.ui.screen.profile.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.DuplicateProfileTemplateName
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun ProfileTemplateEditor(
    state: ProfileReviseState,
    kind: ProfileTemplateKind,
    editors: List<ProfileReviseEditor.Editor<*>>,
) {
    val store = koinInject<ProfileTemplateStore>()
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val profile by state.profilesState
    val capture = remember(editors, profile) { editors.applyTemplate(HookProfiles.Empty, profile) }
    val presets = remember(editors) {
        BuiltInProfileTemplate.entries.filter { editors.applyTemplate(HookProfiles.Empty, it.profile).isAvailable }
    }
    var templates by remember { mutableStateOf<List<ProfileTemplate>?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    var duplicate by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var importUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingImport by remember { mutableStateOf<List<ProfileTemplate>?>(null) }

    val selectTemplateFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUri = uri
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

    LaunchedEffect(importUri, kind, resolver) {
        pendingImport = null
        val uri = importUri ?: return@LaunchedEffect
        try {
            val incoming = withContext(Dispatchers.IO) {
                checkNotNull(resolver.openInputStream(uri)).use(ProfileTemplateTransfer::read).filter { it.kind == kind }
            }
            if (incoming.isEmpty()) {
                importUri = null
                showMessage(R.string.template_import_kind_empty)
            } else pendingImport = incoming
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            importUri = null
            showMessage(R.string.template_import_failed)
        }
    }

    LaunchedEffect(store, kind, loadAttempt) {
        loadFailed = false
        try {
            templates = store.list().filter { it.kind == kind }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    fun update(write: suspend () -> List<ProfileTemplate>, onSuccess: () -> Unit) {
        if (writing) return
        writing = true
        scope.launch {
            try {
                templates = write().filter { it.kind == kind }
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

    val visible = templates
    val reading = importUri != null && pendingImport == null
    val busy = reading || writing
    val selected = visible?.firstOrNull { it.id == selectedId }
    val selectedPreset = presets.firstOrNull { it.name == selectedId }
    val selectedProfile = selected?.profile ?: selectedPreset?.profile
    if (selectedProfile != null) {
        TemplatePreview(
            title = selected?.name ?: stringResource(checkNotNull(selectedPreset).title),
            template = selectedProfile,
            editors = editors,
            profile = profile,
            onBack = { selectedId = null },
            onApply = state::updateAndDone,
        )
    } else {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.78f)) {
            Text(stringResource(R.string.templates_title), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            FlowRow(Modifier.padding(horizontal = 8.dp)) {
                TextButton(
                    onClick = {
                        name = ""
                        duplicate = false
                    },
                    enabled = visible != null && capture.isAvailable && !busy,
                ) { Text(stringResource(R.string.template_save_current)) }
                TextButton(
                    onClick = { selectTemplateFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    enabled = visible != null && !busy,
                ) { Text(stringResource(R.string.template_import)) }
                TextButton(
                    onClick = { exportTemplates.launch("guise-${if (kind == ProfileTemplateKind.APP) "app" else "device"}-templates.json") },
                    enabled = visible?.isNotEmpty() == true && !busy,
                ) { Text(stringResource(R.string.template_export)) }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn {
                when {
                    loadFailed -> item {
                        Text(stringResource(R.string.template_load_failed), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                        TextButton(onClick = { loadAttempt++ }) { Text(stringResource(R.string.template_retry)) }
                    }
                    visible == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    visible.isEmpty() -> item { Text(stringResource(R.string.templates_empty), Modifier.padding(16.dp)) }
                    else -> {
                        item { TemplateSectionTitle(stringResource(R.string.template_saved_section)) }
                        items(visible, key = ProfileTemplate::id) { template ->
                            ListItem(
                                content = { Text(template.name) },
                                trailingContent = {
                                    IconButton(enabled = !busy, onClick = { deleteId = template.id }) {
                                        Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.template_delete_named, template.name))
                                    }
                                },
                                modifier = Modifier.clickable(enabled = !busy) { selectedId = template.id },
                            )
                        }
                    }
                }
                if (presets.isNotEmpty()) item { TemplateSectionTitle(stringResource(R.string.template_preset_section)) }
                items(presets, key = BuiltInProfileTemplate::name) { preset ->
                    ListItem(
                        content = { Text(stringResource(preset.title)) },
                        supportingContent = { Text(stringResource(preset.description)) },
                        modifier = Modifier.clickable(enabled = !busy) { selectedId = preset.name },
                    )
                }
            }
        }
    }

    val incoming = pendingImport
    if (incoming != null && visible != null) {
        val newTemplates = remember(visible, incoming) { ProfileTemplateTransfer.newTemplates(visible, incoming) }
        TemplateImportPreview(
            names = newTemplates.map(ProfileTemplate::name),
            skipped = incoming.size - newTemplates.size,
            busy = writing,
            onDismiss = {
                importUri = null
                pendingImport = null
            },
            onConfirm = {
                update({ store.merge(newTemplates) }) {
                    importUri = null
                    pendingImport = null
                    showMessage(R.string.template_imported)
                }
            },
        )
    }

    name?.let { draftName ->
        AlertDialog(
            onDismissRequest = { if (!writing) name = null },
            title = { Text(stringResource(R.string.template_save_current)) },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = {
                        if (it.length <= ProfileTemplateStore.MAX_NAME_LENGTH) name = it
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
                    enabled = draftName.isNotBlank() && capture.isAvailable && !duplicate && !writing,
                    onClick = { update({ store.add(draftName, kind, capture) }) { name = null } },
                ) { Text(stringResource(R.string.settings_save)) }
            },
            dismissButton = {
                TextButton(enabled = !writing, onClick = { name = null }) { Text(stringResource(android.R.string.cancel)) }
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
    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun TemplatePreview(
    title: String,
    template: Profiles,
    editors: List<ProfileReviseEditor.Editor<*>>,
    profile: Profiles,
    onBack: () -> Unit,
    onApply: (Profiles) -> Unit,
) {
    val merged = remember(editors, profile, template) { editors.applyTemplate(profile, template) }
    val changed = remember(editors, profile, merged) { editors.filter { it.value(profile) != it.value(merged) } }
    val message = when {
        changed.isNotEmpty() -> R.string.template_preview_detail
        editors.applyTemplate(HookProfiles.Empty, template).isAvailable -> R.string.template_no_changes
        else -> R.string.template_no_supported_values
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.78f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.navigate_back)) }
            Text(title, style = MaterialTheme.typography.titleLarge)
        }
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
