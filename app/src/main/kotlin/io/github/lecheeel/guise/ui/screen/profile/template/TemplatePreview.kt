package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileFieldChange
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.Profiles
import io.github.lecheeel.guise.ui.screen.profile.editor.applyTemplate

@Composable
internal fun TemplatePreview(
    template: Profiles,
    editors: List<ProfileReviseEditor.Editor<*>>,
    profile: Profiles,
    modifier: Modifier,
    @StringRes applyLabel: Int = R.string.template_apply_draft,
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
        ) { Text(stringResource(applyLabel)) }
    }
}
