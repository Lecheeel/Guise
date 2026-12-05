package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.lecheeel.guise.R

@Composable
internal fun <T> ProfileFieldChange(
    editor: ProfileReviseEditor.Editor<T>,
    from: Profiles,
    to: Profiles,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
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
        trailingContent = trailingContent,
        modifier = modifier,
    )
}
