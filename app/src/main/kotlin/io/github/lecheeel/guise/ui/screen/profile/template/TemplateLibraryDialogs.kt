package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.MAX_TEMPLATE_LINK_LENGTH
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.parseTemplateLink

@Composable
internal fun TemplateLinkDialog(
    link: String,
    failed: Boolean,
    busy: Boolean,
    onLinkChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onReview: (String) -> Unit,
) {
    val valid = remember(link) { runCatching { parseTemplateLink(link) }.isSuccess }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.template_import_link)) },
        text = {
            OutlinedTextField(
                value = link,
                onValueChange = { if (it.length <= MAX_TEMPLATE_LINK_LENGTH) onLinkChanged(it) },
                label = { Text(stringResource(R.string.template_link_address)) },
                supportingText = {
                    Text(stringResource(if (failed) R.string.template_import_link_failed else R.string.template_link_detail))
                },
                isError = failed,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = {
            TextButton(enabled = valid && !busy, onClick = { onReview(link.trim()) }) {
                Text(stringResource(R.string.template_link_review))
            }
        },
    )
}

@Composable
internal fun TemplateNameDialog(
    @StringRes title: Int,
    name: String,
    duplicate: Boolean,
    busy: Boolean,
    canSave: Boolean,
    onNameChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    onNameChanged(if (it.length <= ProfileTemplateStore.MAX_NAME_LENGTH) it else name)
                },
                label = { Text(stringResource(R.string.template_name)) },
                isError = duplicate,
                enabled = !busy,
                supportingText = if (duplicate) {
                    { Text(stringResource(R.string.template_duplicate_name)) }
                } else null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && canSave && !duplicate && !busy, onClick = onSave) {
                Text(stringResource(R.string.settings_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun TemplateDeleteDialog(name: String, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.template_delete_named, name)) },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onConfirm) { Text(stringResource(R.string.template_delete)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
internal fun TemplateImportPreview(names: List<String>, skipped: Int, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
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
