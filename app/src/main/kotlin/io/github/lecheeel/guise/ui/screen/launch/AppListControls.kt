package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.util.app.AppSortOrder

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
