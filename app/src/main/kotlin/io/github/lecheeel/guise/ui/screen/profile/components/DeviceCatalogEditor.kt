package io.github.lecheeel.guise.ui.screen.profile.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.CatalogDevice
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalogPage
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
internal fun DeviceCatalogEditor(state: ProfileReviseState) {
    val catalog = koinInject<DeviceCatalog>()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    val profile by state.profilesState
    var brand by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var choosingBrand by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var picking by remember { mutableStateOf(false) }

    if (choosingBrand) {
        DeviceBrandPicker(catalog, brand, onBack = { choosingBrand = false }) { picked ->
            if (picked != brand) page = 0
            brand = picked
            choosingBrand = false
        }
    } else {
        val result by produceState<Result<DeviceCatalogPage>?>(null, catalog, brand, query, page, retry) {
            value = null
            if (query.isNotBlank()) delay(120)
            value = catalogResult { catalog.search(brand, query, page) }
        }
        val results = result?.getOrNull()
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f).padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.device_catalog_title), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    page = 0
                },
                label = { Text(stringResource(R.string.device_catalog_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = brand != null,
                    onClick = { choosingBrand = true },
                    enabled = !picking,
                    label = { Text(brand ?: stringResource(R.string.device_catalog_all_brands)) },
                    modifier = Modifier.weight(1f, fill = false),
                )
                IconButton(
                    enabled = !picking && results?.devices?.isNotEmpty() == true,
                    onClick = {
                        val filter = brand
                        val text = query
                        picking = true
                        scope.launch {
                            try {
                                val picked = catalogResult { catalog.pick(filter, text) }
                                picked.onSuccess { if (brand == filter && query == text) selectedId = it?.id }
                                    .onFailure { showMessage(R.string.device_catalog_failed) }
                            } finally {
                                picking = false
                            }
                        }
                    },
                ) { Icon(Icons.Outlined.Shuffle, stringResource(R.string.device_catalog_random)) }
            }
            when {
                result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                results == null -> DeviceCatalogError { retry++ }
                results.devices.isEmpty() -> Text(stringResource(R.string.device_catalog_no_results), Modifier.padding(16.dp))
                else -> key(brand, query, page) {
                    DeviceCatalogResults(results, page, onPage = { page = it }, onSelect = { selectedId = it.id })
                }
            }
        }
    }

    selectedId?.let { id ->
        var selected by remember(catalog, id) { mutableStateOf<CatalogDevice?>(null) }
        LaunchedEffect(catalog, id) {
            val result = catalogResult { requireNotNull(catalog.lookup(id)) }
            result.onSuccess { selected = it }.onFailure {
                selectedId = null
                showMessage(R.string.device_catalog_failed)
            }
        }
        selected?.let { device ->
            DevicePresetPreview(device, profile, onDismiss = { selectedId = null }, onApply = state::updateAndDone)
        }
    }
}

@Composable
private fun DeviceCatalogResults(result: DeviceCatalogPage, page: Int, onPage: (Int) -> Unit, onSelect: (CatalogDevice) -> Unit) {
    Column {
        LazyColumn(Modifier.weight(1f)) {
            items(result.devices, key = CatalogDevice::id) { device ->
                ListItem(
                    content = { Text(device.marketingName) },
                    supportingContent = {
                        Text(stringResource(R.string.device_catalog_line, device.retailBrand, device.model, device.codename))
                    },
                    modifier = Modifier.clickable { onSelect(device) },
                )
            }
        }
        if (page > 0 || result.hasMore) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(enabled = page > 0, onClick = { onPage(page - 1) }) {
                    Text(stringResource(R.string.device_catalog_previous))
                }
                TextButton(enabled = result.hasMore, onClick = { onPage(page + 1) }) {
                    Text(stringResource(R.string.device_catalog_next))
                }
            }
        }
    }
}

@Composable
private fun DeviceBrandPicker(catalog: DeviceCatalog, selected: String?, onBack: () -> Unit, onSelect: (String?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<String>>?>(null, catalog, retry) {
        value = null
        value = catalogResult { catalog.brands() }
    }
    val brands = result?.getOrNull()
    val filtered = remember(brands, query) {
        brands.orEmpty().filter { it.contains(query.trim(), ignoreCase = true) }.map { ProfileSuggest(it, it) }
    }
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.navigate_back)) }
            Text(stringResource(R.string.device_catalog_brand_title), style = MaterialTheme.typography.titleLarge)
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text(stringResource(R.string.device_catalog_brand_search)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { onSelect(null) }) { Text(stringResource(R.string.device_catalog_all_brands)) }
        when {
            result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            brands == null -> DeviceCatalogError { retry++ }
            filtered.isEmpty() -> Text(stringResource(R.string.device_catalog_no_results), Modifier.padding(16.dp))
            else -> ProfileOptionList(filtered, selected, showSearch = false) {
                onSelect(it.value)
            }
        }
    }
}

@Composable
private fun DevicePresetPreview(device: CatalogDevice, profile: Profiles, onDismiss: () -> Unit, onApply: (Profiles) -> Unit) {
    val editors = remember { PropertiesReviseItems.filterIsInstance<ProfileReviseEditor.Editor<*>>() }
    val updated = remember(profile, device) { device.applyTo(profile) }
    val changes = remember(editors, profile, updated) { editors.filter { it.value(profile) != it.value(updated) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(device.marketingName) },
        text = {
            Column {
                Text(stringResource(R.string.device_catalog_line, device.retailBrand, device.model, device.codename))
                if (changes.isEmpty()) {
                    Text(stringResource(R.string.template_no_changes), Modifier.padding(top = 8.dp))
                } else {
                    Text(stringResource(R.string.template_preview_detail), Modifier.padding(top = 8.dp))
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(changes) { ProfileFieldChange(it, profile, updated) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = changes.isNotEmpty(), onClick = { onApply(updated) }) {
                Text(stringResource(R.string.template_apply_draft))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun DeviceCatalogError(retry: () -> Unit) {
    Text(stringResource(R.string.device_catalog_failed), Modifier.padding(16.dp))
    TextButton(onClick = retry) { Text(stringResource(R.string.template_retry)) }
}

private suspend fun <T> catalogResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
