package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate

internal fun LazyListScope.savedTemplateItems(
    library: TemplateLibraryState,
    visible: List<ProfileTemplate>?,
    busy: Boolean,
    retry: () -> Unit,
    onQr: (String) -> Unit,
    onEdit: (String) -> Unit,
    onRename: (ProfileTemplate) -> Unit,
    onDelete: (String) -> Unit,
    onPreview: (String) -> Unit,
) {
    when {
        library == TemplateLibraryState.Failed -> item {
            Text(stringResource(R.string.template_load_failed), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            TextButton(onClick = retry) { Text(stringResource(R.string.template_retry)) }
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
                            TemplateAction(R.string.template_qr_show, Icons.Outlined.QrCode) { onQr(template.id) },
                            TemplateAction(R.string.template_edit_values, Icons.Outlined.Tune) { onEdit(template.id) },
                            TemplateAction(R.string.template_rename, Icons.Outlined.Edit) { onRename(template) },
                            TemplateAction(R.string.template_delete, Icons.Outlined.DeleteOutline) { onDelete(template.id) },
                        )
                    },
                    modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { onPreview(template.id) },
                )
            }
        }
    }
}

internal fun LazyListScope.builtInTemplateItems(
    presets: List<BuiltInProfileTemplate>,
    hasHiddenPresets: Boolean,
    busy: Boolean,
    onPreview: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onHide: (BuiltInProfileTemplate) -> Unit,
    onShowHidden: () -> Unit,
) {
    if (presets.isNotEmpty() || hasHiddenPresets) {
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
                    TemplateAction(R.string.template_copy_preset, Icons.Outlined.ContentCopy) { onCopy(preset.id, copyName) },
                    TemplateAction(R.string.template_hide_preset, Icons.Outlined.VisibilityOff) {
                        onHide(preset)
                    },
                )
            },
            modifier = Modifier.clickable(enabled = !busy, role = Role.Button) { onPreview(preset.id) },
        )
    }
    if (hasHiddenPresets) item(key = "hidden-presets") {
        TextButton(onClick = onShowHidden, enabled = !busy, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.template_hidden_presets))
        }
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
private fun TemplateSectionTitle(title: String) {
    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
}
