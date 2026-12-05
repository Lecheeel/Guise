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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.CatalogDevice
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.ui.DeviceCatalogDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import org.koin.compose.koinInject

@Composable
internal fun DeviceCatalogPreviewRoute(entry: NavBackStackEntry, deviceId: Long) {
    val nav = LocalNavHostController.current
    val catalog = koinInject<DeviceCatalog>()
    val original = remember(entry) {
        nav.getBackStackEntry<DeviceCatalogDestination>().savedStateHandle.get<String>(DEVICE_CATALOG_DRAFT)
            ?.let(Profiles::fromJsonStr)
    }
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<CatalogDevice>?>(null, catalog, deviceId, retry) {
        value = null
        value = catalogResult { requireNotNull(catalog.lookup(deviceId)) }
    }
    InformationScaffold(stringResource(R.string.device_catalog_preview)) { modifier ->
        val device = result?.getOrNull()
        when {
            original == null -> Text(stringResource(R.string.device_catalog_failed), modifier.padding(16.dp))
            result == null -> LinearProgressIndicator(modifier)
            device == null -> Column(modifier) { DeviceCatalogError { retry++ } }
            else -> DeviceCatalogPreview(device, original, modifier) { selection ->
                if (nav.currentBackStackEntry == entry && nav.popBackStack<DeviceCatalogDestination>(inclusive = true)) {
                    nav.currentBackStackEntry?.savedStateHandle?.set(DEVICE_CATALOG_RESULT, selection.toJsonStr())
                }
            }
        }
    }
}

@Composable
private fun DeviceCatalogPreview(
    device: CatalogDevice,
    profile: Profiles,
    modifier: Modifier,
    onApply: (Profiles) -> Unit,
) {
    val changes = remember(device, profile) { DevicePresetChanges(profile, device.applyTo(profile)) }
    var chosen by rememberSaveable(device.id) { mutableStateOf(changes.defaultSelection) }
    val fields = changes.fields
    Column(modifier.fillMaxHeight()) {
        LazyColumn(Modifier.weight(1f)) {
            item(key = "device") {
                Column(Modifier.padding(16.dp)) {
                    Text(device.marketingName, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(device.catalogLine(), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(if (fields.isEmpty()) R.string.template_no_changes else R.string.device_catalog_select_fields),
                        Modifier.padding(top = 12.dp),
                    )
                }
            }
            items(fields, key = { it.title }) { field ->
                val selected = field.title in chosen
                ProfileFieldChange(
                    field, profile, changes.suggested,
                    modifier = Modifier.toggleable(selected, role = Role.Checkbox) { checked ->
                        chosen = if (checked) chosen + field.title else chosen.filterNot { it == field.title }.toIntArray()
                    },
                    trailingContent = { Checkbox(checked = selected, onCheckedChange = null) },
                )
            }
        }
        Button(
            enabled = fields.any { it.title in chosen },
            onClick = { onApply(changes.selection(chosen)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) { Text(stringResource(R.string.template_apply_draft)) }
    }
}

private val devicePresetFields = PropertiesReviseItems.filterIsInstance<ProfileReviseEditor.Editor<*>>()

internal fun applyDevicePresetSelection(profile: Profiles, selection: Profiles): Profiles =
    devicePresetFields.applyTemplate(profile, selection)

internal class DevicePresetChanges(private val profile: Profiles, val suggested: Profiles) {
    val fields = devicePresetFields.filter { it.value(profile) != it.value(suggested) }

    val defaultSelection: IntArray
        get() = fields.filterNot { it.isEdited(profile) }.map { it.title }.toIntArray()

    fun selection(selected: IntArray): Profiles = fields.filter { it.title in selected }.applyTemplate(Profiles.Empty, suggested)
}
