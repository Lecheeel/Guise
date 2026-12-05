package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.CatalogDevice
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalogPage
import io.github.lecheeel.guise.ui.DeviceCatalogBrandsDestination
import io.github.lecheeel.guise.ui.DeviceCatalogPreviewDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

internal const val DEVICE_CATALOG_DRAFT = "deviceCatalogDraft"
internal const val DEVICE_CATALOG_RESULT = "deviceCatalogResult"
private const val BRAND_RESULT = "deviceCatalogBrand"

@Composable
internal fun DeviceCatalogRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val catalog = koinInject<DeviceCatalog>()
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    var brand by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    val receivedBrand by entry.savedStateHandle.getStateFlow<String?>(BRAND_RESULT, null).collectAsStateWithLifecycle()
    LaunchedEffect(receivedBrand) {
        val selected = receivedBrand ?: return@LaunchedEffect
        val filter = selected.ifEmpty { null }
        if (filter != brand) page = 0
        brand = filter
        entry.savedStateHandle[BRAND_RESULT] = null
    }
    val result by produceState<Result<DeviceCatalogPage>?>(null, catalog, brand, query, page, retry) {
        value = null
        if (query.isNotBlank()) delay(120)
        value = catalogResult { catalog.search(brand, query, page) }
    }
    val results = result?.getOrNull()
    val listState = key(brand, query, page) { rememberLazyListState() }
    fun preview(device: CatalogDevice) {
        if (nav.currentBackStackEntry == entry) nav.navigate(DeviceCatalogPreviewDestination(device.id))
    }

    InformationScaffold(stringResource(R.string.device_catalog_title)) { modifier ->
        Column(modifier.fillMaxHeight().imePadding().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { text ->
                    query = text
                    page = 0
                },
                label = { Text(stringResource(R.string.device_catalog_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = brand != null,
                    onClick = { nav.navigate(DeviceCatalogBrandsDestination(brand)) { launchSingleTop = true } },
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
                                catalogResult { catalog.pick(filter, text) }
                                    .onSuccess { if (brand == filter && query == text && it != null) preview(it) }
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
                else -> DeviceCatalogResults(results, listState, page, onPage = { page = it }, onSelect = ::preview)
            }
        }
    }
}

@Composable
private fun DeviceCatalogResults(
    result: DeviceCatalogPage,
    listState: LazyListState,
    page: Int,
    onPage: (Int) -> Unit,
    onSelect: (CatalogDevice) -> Unit,
) {
    Column {
        LazyColumn(Modifier.weight(1f), state = listState) {
            items(result.devices, key = CatalogDevice::id) { device ->
                ListItem(
                    content = { Text(device.marketingName) },
                    supportingContent = { Text(device.catalogLine()) },
                    modifier = Modifier.clickable(role = Role.Button) { onSelect(device) },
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
internal fun DeviceCatalogBrandsRoute(selected: String?) {
    val nav = LocalNavHostController.current
    val catalog = koinInject<DeviceCatalog>()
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
    fun select(brand: String?) {
        nav.previousBackStackEntry?.savedStateHandle?.set(BRAND_RESULT, brand.orEmpty())
        nav.popBackStack()
    }

    InformationScaffold(stringResource(R.string.device_catalog_brand_title)) { modifier ->
        Column(modifier.fillMaxHeight().imePadding().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.device_catalog_brand_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            TextButton(onClick = { select(null) }) { Text(stringResource(R.string.device_catalog_all_brands)) }
            when {
                result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                brands == null -> DeviceCatalogError { retry++ }
                filtered.isEmpty() -> Text(stringResource(R.string.device_catalog_no_results), Modifier.padding(16.dp))
                else -> ProfileOptionList(filtered, selected, showSearch = false) { select(it.value) }
            }
        }
    }
}

@Composable
internal fun CatalogDevice.catalogLine(): String = stringResource(R.string.device_catalog_line, retailBrand, model, codename)

@Composable
internal fun DeviceCatalogError(retry: () -> Unit) {
    Text(stringResource(R.string.device_catalog_failed), Modifier.padding(16.dp))
    TextButton(onClick = retry) { Text(stringResource(R.string.template_retry)) }
}

internal suspend fun <T> catalogResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
