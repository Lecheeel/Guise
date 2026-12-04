package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.util.app.AppSortOrder

@Composable
internal fun AppListLayout(
    state: LazyListState,
    search: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val useSidebar = maxWidth >= 840.dp
        Column(Modifier.widthIn(max = 1200.dp).fillMaxSize()) {
            if (!useSidebar) search()
            Row(Modifier.weight(1f)) {
                if (useSidebar) {
                    Column(Modifier.width(352.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        search()
                        controls()
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    state = state,
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    item(key = "list:controls") { if (!useSidebar) controls() }
                    content()
                }
            }
        }
    }
}

@Composable
internal fun AppSearch(query: String, setQuery: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = setQuery,
        label = { Text(stringResource(R.string.settings_search_apps)) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { setQuery("") }) {
                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.apps_clear_search))
                }
            }
        } else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
internal fun AppSortMenu(order: AppSortOrder, select: (AppSortOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SuggestionChip(
            onClick = { expanded = true },
            label = { Text(stringResource(R.string.apps_sort_by, stringResource(order.label))) },
            icon = { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null) },
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            AppSortOrder.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(stringResource(choice.label)) },
                    onClick = {
                        expanded = false
                        if (choice != order) select(choice)
                    },
                    modifier = Modifier.semantics { selected = choice == order },
                    trailingIcon = if (choice == order) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else null,
                )
            }
        }
    }
}

@Composable
internal fun AppListRefreshButton(loading: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = !loading) {
        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.apps_refresh))
    }
}

private val AppSortOrder.label: Int
    get() = when (this) {
        AppSortOrder.NAME -> R.string.apps_sort_name
        AppSortOrder.PACKAGE -> R.string.apps_sort_package
        AppSortOrder.INSTALL_TIME -> R.string.apps_sort_install_time
        AppSortOrder.UPDATE_TIME -> R.string.apps_sort_update_time
    }
