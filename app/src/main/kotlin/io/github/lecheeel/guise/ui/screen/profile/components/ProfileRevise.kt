package io.github.lecheeel.guise.ui.screen.profile.components

import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfilesPlaceholderRepo
import io.github.lecheeel.guise.ui.LocalSnackBarHostState
import io.github.lecheeel.guise.util.app.App
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileRevise(
    state: ProfileReviseState,
    modifier: Modifier = Modifier,
    app: App? = null,
    description: String? = null,
    groups: List<List<ProfileReviseContract>> = ProfilesReviseItemsDef,
    templateKind: ProfileTemplateKind = ProfileTemplateKind.APP,
    simulateSimPresence: Boolean = true,
    enabled: Boolean = true,
    headerContent: @Composable (() -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf<Int?>(0) }
    val profile by state.profilesState
    LazyColumn(modifier = modifier, contentPadding = PaddingValues(bottom = 20.dp)) {
        headerContent?.let { item(key = "header") { it() } }
        description?.let {
            item { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        item(key = "templates") {
            ListItem(
                content = { Text(stringResource(R.string.templates_title)) },
                leadingContent = { Icon(Icons.Outlined.Bookmarks, null) },
                trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                modifier = Modifier.clickable(enabled = enabled) { state.edit(ProfileReviseEditor.Templates) },
            )
        }
        groups.forEachIndexed { index, group ->
            val heading = group.first() as ProfileReviseHeader
            val editors = group.filterIsInstance<ProfileReviseEditor.Editor<*>>()
            val count = editors.count { it.isEdited(profile) }
            item(key = "group-$index") {
                HorizontalDivider()
                ListItem(
                    content = { Text(stringResource(heading.title), style = MaterialTheme.typography.titleMedium) },
                    supportingContent = {
                        if (count > 0) Text(stringResource(R.string.settings_fields_configured, count))
                    },
                    trailingContent = {
                        Icon(if (expanded == index) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                    },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().clickable { expanded = if (expanded == index) null else index }
                )
            }
            if (expanded == index) {
                if (ProfileReviseEditor.DevicePreset in group) {
                    item(key = "device-preset") {
                        ListItem(
                            content = { Text(stringResource(R.string.device_catalog_title)) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            modifier = Modifier.padding(start = 12.dp)
                                .clickable(enabled = enabled) { state.edit(ProfileReviseEditor.DevicePreset) },
                        )
                    }
                }
                if (ProfileReviseEditor.CarrierPreset in group) {
                    item(key = "carrier-preset") {
                        ListItem(
                            content = { Text(stringResource(R.string.profile_carrier_preset)) },
                            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                            modifier = Modifier.padding(start = 12.dp)
                                .clickable(enabled = enabled) { state.edit(ProfileReviseEditor.CarrierPreset) },
                        )
                    }
                }
                items(editors) { editor -> EditorRow(editor, state, profile, enabled) }
                heading.portalDetail?.let { detail ->
                    item(key = "portal-$index") { PortalLink(detail) }
                }
            }
        }
    }
    when (val editor = state.editor) {
        ProfileReviseEditor.DevicePreset -> ModalBottomSheet(
            onDismissRequest = state::editNone,
            sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        ) {
            Column(Modifier.imePadding()) { DeviceCatalogEditor(state) }
        }
        ProfileReviseEditor.Templates -> ModalBottomSheet(onDismissRequest = state::editNone) {
            val editors = remember(groups) { groups.flatten().filterIsInstance<ProfileReviseEditor.Editor<*>>() }
            Column(Modifier.imePadding()) {
                ProfileTemplateEditor(state, templateKind, editors)
            }
        }
        ProfileReviseEditor.CarrierPreset, ProfileReviseEditor.SimPhoneNumber -> ModalBottomSheet(
            onDismissRequest = state::editNone,
            sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        ) {
            Column(Modifier.imePadding().padding(horizontal = 16.dp)) {
                if (editor == ProfileReviseEditor.CarrierPreset) CarrierPresetEditor(state, simulateSimPresence)
                else CarrierPhoneNumberEditor(state)
            }
        }
        is ProfileReviseEditor.Enum<*> -> ModalBottomSheet(onDismissRequest = state::editNone) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(editor.label(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(8.dp))
                editor.EditorContent(state)
            }
        }
        is ProfileReviseEditor.Text, is ProfileReviseEditor.TextNumber<*> -> Dialog(onDismissRequest = state::editNone) {
            Card(Modifier.windowInsetsPadding(WindowInsets.safeContent).fillMaxHeight(0.8f).wrapContentHeight()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.Top) {
                    when (editor) {
                        is ProfileReviseEditor.Text -> editor.EditorContent(state)
                        is ProfileReviseEditor.TextNumber<*> -> editor.EditorContent(state)
                    }
                }
            }
        }
        ProfileReviseEditor.None -> Unit
    }
    SideEffect { ProfilesPlaceholderRepo.update(app) }
}

@Composable
private fun PortalLink(@StringRes detail: Int) {
    val uriHandler = LocalUriHandler.current
    val snackbar = LocalSnackBarHostState.current
    val scope = rememberCoroutineScope()
    val unavailable = stringResource(R.string.profile_portal_unavailable)
    ListItem(
        content = { Text(stringResource(R.string.profile_portal_title)) },
        supportingContent = { Text(stringResource(detail)) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().clickable {
            try {
                uriHandler.openUri("https://github.com/Lecheeel/Portal")
            } catch (_: IllegalArgumentException) {
                scope.launch { snackbar.showSnackbar(unavailable) }
            }
        },
    )
}

@Composable
private fun <T> EditorRow(editor: ProfileReviseEditor.Editor<T>, state: ProfileReviseState, profile: Profiles, enabled: Boolean) {
    val value = editor.value(profile)
    ListItem(
        content = { Text(editor.label()) },
        supportingContent = { Text(profileFieldValue(editor, value), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            if (value == null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            } else {
                IconButton(onClick = { state.update(editor.onValueClear(profile)) }, enabled = enabled) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.settings_reset_value, editor.label()))
                }
            }
        },
        modifier = Modifier.padding(start = 12.dp).clickable(enabled = enabled) { state.edit(editor) }
    )
}

@Composable
internal fun <T> profileFieldValue(editor: ProfileReviseEditor.Editor<T>, value: T?): String = when (value) {
    null -> stringResource(R.string.settings_follow_system)
    is Boolean -> stringResource(if (value) R.string.turn_on else R.string.turn_off)
    else -> editor.display(value)
}

@Composable
fun rememberProfileReviseState(profiles: Profiles): ProfileReviseState =
    rememberSaveable(saver = profileStateSaver) { ProfileReviseState(profiles) }

@Stable
class ProfileReviseState(profiles: Profiles) {
    val profilesState = mutableStateOf(profiles)
    var editor: ProfileReviseEditor by mutableStateOf(ProfileReviseEditor.None)
        private set

    fun edit(editor: ProfileReviseEditor) {
        this.editor = editor
    }

    fun editNone() = edit(ProfileReviseEditor.None)

    fun update(profiles: Profiles) {
        profilesState.value = profiles
    }

    fun updateAndDone(profiles: Profiles) {
        update(profiles)
        editNone()
    }
}

private val profileStateSaver = Saver<ProfileReviseState, Bundle>(
    save = { state ->
        Bundle().apply {
            putString("profile", state.profilesState.value.toJsonStr())
            putString("package", state.profilesState.value.packageName)
            putBoolean("templates", state.editor == ProfileReviseEditor.Templates)
            putBoolean("devicePreset", state.editor == ProfileReviseEditor.DevicePreset)
        }
    },
    restore = {
        val profile = Profiles.fromJsonStr(it.getString("profile").orEmpty()).copy(packageName = it.getString("package"))
        ProfileReviseState(profile).apply {
            if (it.getBoolean("templates")) edit(ProfileReviseEditor.Templates)
            if (it.getBoolean("devicePreset")) edit(ProfileReviseEditor.DevicePreset)
        }
    }
)
