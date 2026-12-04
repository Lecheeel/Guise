package io.github.lecheeel.guise.ui.screen.profile.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.DuplicateProfileTemplateName
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
internal fun ProfileTemplateEditor(
    state: ProfileReviseState,
    kind: ProfileTemplateKind,
    editors: List<ProfileReviseEditor.Editor<*>>,
) {
    val store = koinInject<ProfileTemplateStore>()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val profile by state.profilesState
    val capture = remember(editors, profile) { editors.applyTemplate(HookProfiles.Empty, profile) }
    var templates by remember { mutableStateOf<List<ProfileTemplate>?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf<String?>(null) }
    var duplicate by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }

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
    val selected = visible?.firstOrNull { it.id == selectedId }
    if (selected != null) {
        TemplatePreview(
            template = selected,
            editors = editors,
            profile = profile,
            onBack = { selectedId = null },
            onApply = state::updateAndDone,
        )
    } else {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.78f)) {
            Text(stringResource(R.string.templates_title), Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            TextButton(
                onClick = {
                    name = ""
                    duplicate = false
                },
                enabled = visible != null && capture.isAvailable && !writing,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) { Text(stringResource(R.string.template_save_current)) }
            when {
                loadFailed -> {
                    Text(stringResource(R.string.template_load_failed), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    TextButton(onClick = { loadAttempt++ }) { Text(stringResource(R.string.template_retry)) }
                }
                visible == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                visible.isEmpty() -> Text(stringResource(R.string.templates_empty), Modifier.padding(16.dp))
                else -> LazyColumn {
                    items(visible, key = ProfileTemplate::id) { template ->
                        ListItem(
                            content = { Text(template.name) },
                            trailingContent = {
                                IconButton(enabled = !writing, onClick = { deleteId = template.id }) {
                                    Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.template_delete_named, template.name))
                                }
                            },
                            modifier = Modifier.clickable(enabled = !writing) { selectedId = template.id },
                        )
                    }
                }
            }
        }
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
private fun TemplatePreview(
    template: ProfileTemplate,
    editors: List<ProfileReviseEditor.Editor<*>>,
    profile: Profiles,
    onBack: () -> Unit,
    onApply: (Profiles) -> Unit,
) {
    val merged = remember(editors, profile, template) { editors.applyTemplate(profile, template.profile) }
    val changed = remember(editors, profile, merged) { editors.filter { it.value(profile) != it.value(merged) } }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.78f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.navigate_back)) }
            Text(template.name, style = MaterialTheme.typography.titleLarge)
        }
        Text(
            stringResource(if (changed.isEmpty()) R.string.template_no_changes else R.string.template_preview_detail),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.weight(1f)) {
            items(changed) { editor -> TemplateFieldChange(editor, profile, merged) }
        }
        Button(
            onClick = { onApply(merged) },
            enabled = changed.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) { Text(stringResource(R.string.template_apply_draft)) }
    }
}

@Composable
private fun <T> TemplateFieldChange(editor: ProfileReviseEditor.Editor<T>, from: Profiles, to: Profiles) {
    ListItem(
        content = { Text(editor.label()) },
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
