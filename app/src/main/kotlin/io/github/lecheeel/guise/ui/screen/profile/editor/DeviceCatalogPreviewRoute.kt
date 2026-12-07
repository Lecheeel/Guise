package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
        nav.getBackStackEntry<DeviceCatalogDestination>().savedStateHandle.get<String>(SYSTEM_PROFILE_DRAFT)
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
                    nav.currentBackStackEntry?.savedStateHandle?.set(SYSTEM_PROFILE_REPLACEMENT, selection.toJsonStr())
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
    val changes = remember(device, profile) { SystemProfileChanges(profile, profile.replaceDeviceIdentity(device.identity()), selectAll = true) }
    SystemProfileSelection(changes, modifier, { selected -> onApply(changes.applySelection(selected)) }) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(device.marketingName, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(device.catalogLine(), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.device_catalog_identity_source), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
