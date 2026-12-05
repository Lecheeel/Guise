package io.github.lecheeel.guise.ui.screen.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.compontent.DangerousOperationsDialog
import io.github.lecheeel.guise.ui.compontent.DraftEditorActions
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileRevise
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseState
import io.github.lecheeel.guise.util.app.App

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppProfileReviseScreen(
    actions: AppProfileReviseActions,
    app: App,
    reviseState: ProfileReviseState,
    changed: Boolean,
    draft: DraftEditorActions,
    header: @Composable () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = draft.backMotion.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            AppProfileReviseTopBar(
                app = app,
                reviseState = reviseState,
                changed = changed,
                draft = draft,
                actions = actions,
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        ProfileRevise(
            app = app,
            state = reviseState,
            enabled = !draft.saving,
            description = stringResource(R.string.overrides_detail),
            headerContent = header,
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun AppProfileReviseTopBar(
    app: App,
    actions: AppProfileReviseActions,
    reviseState: ProfileReviseState,
    changed: Boolean,
    draft: DraftEditorActions,
    scrollBehavior: TopAppBarScrollBehavior? = null
) {
    val profiles by reviseState.profilesState

    val dynamicActions = @Composable {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = !draft.saving, onClick = actions.onClearAll) {
                Icon(Icons.Outlined.ClearAll, contentDescription = stringResource(R.string.settings_reset_all))
            }
        }
    }

    val menu = @Composable {
        var isExpanded by remember { mutableStateOf(false) }
        var isEjected by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier.wrapContentSize(Alignment.TopStart),
        ) {
            IconButton(enabled = !draft.saving, onClick = { isExpanded = true }) {
                Icon(imageVector = Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.settings_app_actions))
            }
            DropdownMenu(
                expanded = isExpanded,
                onDismissRequest = { isExpanded = false },
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                border = BorderStroke(
                    width = 2.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = .7f)
                ),
                shape = MaterialTheme.shapes.medium
            ) {
                val itemColors = MenuDefaults.itemColors(
                    textColor = MaterialTheme.colorScheme.primary,
                    leadingIconColor = MaterialTheme.colorScheme.primary,
                    trailingIconColor = MaterialTheme.colorScheme.primary
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(id = R.string.restart)) },
                    onClick = {
                        isExpanded = false
                        actions.onRestart()
                    },
                    colors = itemColors,
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(id = R.string.stop)) },
                    onClick = {
                        isExpanded = false
                        actions.onStop()
                    },
                    colors = itemColors,
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(id = R.string.clear_data)) },
                    onClick = {
                        isExpanded = false
                        isEjected = true
                    },
                    colors = itemColors
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(id = R.string.copy_to_clipboard)) },
                    onClick = {
                        isExpanded = false
                        actions.onCopyToClipboard()
                    },
                    colors = itemColors,
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(id = R.string.import_from_clipboard)) },
                    onClick = {
                        isExpanded = false
                        actions.onImportFromClipboard()
                    },
                    colors = itemColors,
                )
            }
        }

        DangerousOperationsDialog(
            ejected = isEjected,
            onDismissRequest = { isEjected = false },
            onConfirmClick = {
                actions.onClearData.invoke()
                isEjected = false
            }
        )
    }

    MediumTopAppBar(
        title = { Text(text = app.name) },
        navigationIcon = { ArrowBackButton(onBack = draft.back) },
        actions = {
            AnimatedVisibility(visible = profiles.isAvailable) { dynamicActions.invoke() }
            TextButton(enabled = changed && !draft.saving, onClick = draft.save) {
                Text(stringResource(R.string.settings_save))
            }
            menu.invoke()
        },
        scrollBehavior = scrollBehavior
    )
}
