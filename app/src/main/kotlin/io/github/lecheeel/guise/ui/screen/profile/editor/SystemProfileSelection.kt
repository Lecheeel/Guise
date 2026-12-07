package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile

internal const val SYSTEM_PROFILE_DRAFT = "deviceCatalogDraft"
internal const val SYSTEM_PROFILE_SELECTION = "deviceCatalogResult"
internal const val SYSTEM_PROFILE_REPLACEMENT = "deviceCatalogReplacement"

private val systemProfileFields = PropertiesReviseItems.filterIsInstance<ProfileReviseEditor.Editor<*>>()

private val productIdentityKey = Regex("""ro\.product(?:\.[^.]+)?\.(brand|manufacturer|model|name|device|board)""")
private val buildIdentityKey = Regex(
    """ro(?:\.[^.]+)?\.build\.(id|display\.id|fingerprint|version\.(release|incremental)|characteristics|type|tags)""",
)

internal fun Profiles.replaceDeviceIdentity(identity: PropertiesProfile): Profiles = copy(
    properties = identity.copy(customProperties = properties.customProperties.filterKeys { key ->
        key != "ro.hardware" && !productIdentityKey.matches(key) && !buildIdentityKey.matches(key)
    }),
)

internal fun applySystemProfileSelection(profile: Profiles, selection: Profiles): Profiles =
    systemProfileFields.applyTemplate(profile, selection)

internal class SystemProfileChanges(val original: Profiles, val suggested: Profiles, selectAll: Boolean = false) {
    val fields = systemProfileFields.filter { it.value(original) != it.value(suggested) }

    val defaultSelection: IntArray = fields.filter { selectAll || !it.isEdited(original) }.map { it.title }.toIntArray()

    fun selection(selected: IntArray): Profiles = fields.filter { it.title in selected }.applyTemplate(Profiles.Empty, suggested)

    fun applySelection(selected: IntArray): Profiles = fields.filter { it.title in selected }.fold(original) { draft, field ->
        if (field.isEdited(suggested)) field.applyTemplate(draft, suggested) else field.onValueClear(draft)
    }
}

@Composable
internal fun SystemProfileSelection(
    changes: SystemProfileChanges?,
    modifier: Modifier,
    onApply: (IntArray) -> Unit,
    header: @Composable () -> Unit,
) {
    var chosen by rememberSaveable(changes?.suggested) { mutableStateOf(changes?.defaultSelection ?: intArrayOf()) }
    val fields = changes?.fields.orEmpty()
    Column(modifier.fillMaxHeight()) {
        LazyColumn(Modifier.weight(1f)) {
            item(key = "header") { header() }
            if (changes != null) {
                item(key = "instructions") {
                    Text(
                        stringResource(if (fields.isEmpty()) R.string.template_no_changes else R.string.system_profile_select_fields),
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(fields, key = { it.title }) { field ->
                    val selected = field.title in chosen
                    ProfileFieldChange(
                        field, changes.original, changes.suggested,
                        modifier = Modifier.toggleable(selected, role = Role.Checkbox) { checked ->
                            chosen = if (checked) chosen + field.title else chosen.filterNot { it == field.title }.toIntArray()
                        },
                        trailingContent = { Checkbox(checked = selected, onCheckedChange = null) },
                    )
                }
            }
        }
        Button(
            enabled = fields.any { it.title in chosen },
            onClick = { onApply(chosen) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) { Text(stringResource(R.string.template_apply_draft)) }
    }
}
