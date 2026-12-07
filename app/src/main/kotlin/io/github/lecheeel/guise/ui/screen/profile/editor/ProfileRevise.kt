package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContent
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.DeviceCatalog
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfilesPlaceholderRepo
import io.github.lecheeel.guise.ui.BuildFingerprintImportDestination
import io.github.lecheeel.guise.ui.DeviceCatalogDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalSnackBarHostState
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.profile.TEMPLATE_DRAFT
import io.github.lecheeel.guise.ui.screen.profile.TEMPLATE_RESULT
import io.github.lecheeel.guise.util.app.App
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileRevise(
    state: ProfileReviseState,
    modifier: Modifier = Modifier,
    app: App? = null,
    description: String? = null,
    groups: List<List<ProfileReviseContract>> = ProfilesReviseItemsDef,
    templateKind: ProfileTemplateKind? = ProfileTemplateKind.APP,
    simulateSimPresence: Boolean = true,
    enabled: Boolean = true,
    headerContent: @Composable (() -> Unit)? = null,
) {
    val nav = LocalNavHostController.current
    val entry = LocalLifecycleOwner.current as? NavBackStackEntry
    if (templateKind != null && entry != null) {
        val templateResult by entry.savedStateHandle.getStateFlow<String?>(TEMPLATE_RESULT, null).collectAsStateWithLifecycle()
        LaunchedEffect(templateResult) {
            templateResult?.let { result ->
                state.update(Profiles.fromJsonStr(result).copy(packageName = state.profilesState.value.packageName))
                entry.savedStateHandle.set<String?>(TEMPLATE_RESULT, null)
            }
        }
    }
    if (entry != null) {
        val selection by entry.savedStateHandle.getStateFlow<String?>(SYSTEM_PROFILE_SELECTION, null).collectAsStateWithLifecycle()
        LaunchedEffect(selection) {
            selection?.let { result ->
                state.update(applySystemProfileSelection(state.profilesState.value, Profiles.fromJsonStr(result)))
                entry.savedStateHandle.set<String?>(SYSTEM_PROFILE_SELECTION, null)
            }
        }
        val identity by entry.savedStateHandle.getStateFlow<String?>(SYSTEM_PROFILE_REPLACEMENT, null).collectAsStateWithLifecycle()
        LaunchedEffect(identity) {
            identity?.let { result ->
                state.update(state.profilesState.value.copy(properties = Profiles.fromJsonStr(result).properties))
                entry.savedStateHandle.set<String?>(SYSTEM_PROFILE_REPLACEMENT, null)
            }
        }
    }
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val assets = LocalContext.current.assets
    val catalog = koinInject<DeviceCatalog>()
    val snackbar = LocalSnackBarHostState.current
    val scope = rememberCoroutineScope()
    val randomizeError = stringResource(R.string.profile_randomize_failed)
    val identitySource = stringResource(R.string.device_catalog_identity_source)
    val canRandomize by rememberUpdatedState(enabled)
    val currentState by rememberUpdatedState(state)
    var randomizing by remember { mutableStateOf(false) }
    val sections = remember(groups, resources, configuration) {
        groups.map { group ->
            val header = group.filterIsInstance<ProfileReviseHeader>().single()
            val entries = group.filterIsInstance<ProfileReviseEditor>()
            val sectionName = resources.getString(header.title)
            ProfileEditorSection(
                header,
                entries,
                entries.map { profileFieldSearchKey("$sectionName ${resources.getString(it.title)}") },
            )
        }
    }
    var expanded by rememberSaveable { mutableStateOf(sections.firstOrNull()?.header?.title) }
    var query by rememberSaveable { mutableStateOf("") }
    var configuredOnly by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val focus = LocalFocusManager.current
    val terms = remember(query) { profileFieldSearchKey(query).split(' ').filter { it.isNotEmpty() } }
    val filtering = terms.isNotEmpty() || configuredOnly
    val profile by state.profilesState
    val visible = remember(sections, profile, terms, configuredOnly) {
        sections.mapNotNull { section ->
            val entries = section.matching(profile, terms, configuredOnly)
            if (entries.isEmpty()) null else section to entries
        }
    }

    fun edit(editor: ProfileReviseEditor) {
        focus.clearFocus()
        state.edit(editor)
    }

    fun randomize(section: ProfileEditorSection) {
        if (!canRandomize || randomizing) return
        focus.clearFocus()
        randomizing = true
        scope.launch {
            try {
                val generated = randomProfileSection(section.header.title, assets, catalog, state.profilesState.value.simOperator)
                if (canRandomize && currentState === state) {
                    state.update(section.applyRandomValues(state.profilesState.value, generated))
                    if (section.header.title == R.string.system_properties) {
                        scope.launch { snackbar.showSnackbar(identitySource) }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                scope.launch { snackbar.showSnackbar(randomizeError) }
            } finally {
                randomizing = false
            }
        }
    }

    fun search(text: String) {
        listState.requestScrollToItem(0)
        query = text
    }

    val controls = @Composable {
        Column {
            headerContent?.invoke()
            description?.let {
                Text(it, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
            if (templateKind != null) {
                ListItem(
                    content = { Text(stringResource(R.string.templates_title)) },
                    leadingContent = { Icon(Icons.Outlined.Bookmarks, null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    modifier = Modifier.clickable(enabled = enabled, role = Role.Button) {
                        focus.clearFocus()
                        nav.navigate(ProfileTemplatesDestination(device = templateKind == ProfileTemplateKind.DEVICE)) { launchSingleTop = true }
                        nav.currentBackStackEntry?.savedStateHandle?.set(TEMPLATE_DRAFT, profile.toJsonStr())
                    },
                )
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = ::search,
                    label = { Text(stringResource(R.string.profile_search_fields)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { search("") }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.profile_clear_field_search))
                            }
                        }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                FilterChip(
                    selected = configuredOnly,
                    onClick = {
                        listState.requestScrollToItem(0)
                        configuredOnly = !configuredOnly
                    },
                    label = { Text(stringResource(R.string.profile_configured_only)) },
                )
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 840.dp
        Row(Modifier.widthIn(max = if (wide) 1120.dp else 680.dp).fillMaxWidth()) {
            if (wide) {
                Column(Modifier.width(352.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    controls()
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                if (!wide) item(key = "controls") { controls() }
                if (visible.isEmpty()) {
                    item(key = "empty") {
                        Text(stringResource(R.string.profile_no_matching_fields), Modifier.padding(16.dp))
                    }
                }
                visible.forEach { (section, entries) ->
                    val header = section.header
                    val count = section.entries.count { it is ProfileReviseEditor.Editor<*> && it.isEdited(profile) }
                    val showFields = filtering || expanded == header.title
                    item(key = "group-${header.title}") {
                        val headingModifier = Modifier.fillMaxWidth().semantics { heading() }
                        val disclosure = if (filtering) headingModifier else {
                            val expansionState = stringResource(if (showFields) R.string.section_expanded else R.string.section_collapsed)
                            headingModifier.semantics { stateDescription = expansionState }.clickable(role = Role.Button) {
                                expanded = if (showFields) null else header.title
                            }
                        }
                        HorizontalDivider()
                        ListItem(
                            content = { Text(stringResource(header.title), style = MaterialTheme.typography.titleMedium) },
                            supportingContent = {
                                if (count > 0) Text(stringResource(R.string.settings_fields_configured, count))
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { randomize(section) }, enabled = enabled && !randomizing) {
                                        Icon(
                                            Icons.Outlined.Shuffle,
                                            contentDescription = stringResource(R.string.profile_randomize_section, stringResource(header.title)),
                                        )
                                    }
                                    if (!filtering) {
                                        Icon(if (showFields) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                                    }
                                }
                            },
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            modifier = disclosure,
                        )
                    }
                    if (showFields) {
                        items(entries, key = { "field-${header.title}-${it.title}" }) { editor ->
                            if (editor is ProfileReviseEditor.Editor<*>) {
                                EditorRow(editor, state, profile, enabled, onEdit = { edit(editor) })
                            } else {
                                ListItem(
                                    content = { Text(stringResource(editor.title)) },
                                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                                    modifier = Modifier.padding(start = 12.dp)
                                        .clickable(enabled = enabled, role = Role.Button) { edit(editor) },
                                )
                            }
                        }
                        if (!filtering) header.portalDetail?.let { detail ->
                            item(key = "portal-${header.title}") { PortalLink(detail) }
                        }
                    }
                }
            }
        }
    }
    when (val editor = state.editor) {
        ProfileReviseEditor.DevicePreset, ProfileReviseEditor.FingerprintImport -> LaunchedEffect(entry, editor) {
            if (entry != null && nav.currentBackStackEntry == entry) {
                val draft = state.profilesState.value.toJsonStr()
                state.editNone()
                if (editor == ProfileReviseEditor.DevicePreset) {
                    nav.navigate(DeviceCatalogDestination) { launchSingleTop = true }
                } else {
                    nav.navigate(BuildFingerprintImportDestination) { launchSingleTop = true }
                }
                nav.currentBackStackEntry?.savedStateHandle?.set(SYSTEM_PROFILE_DRAFT, draft)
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
                Text(stringResource(editor.title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(8.dp))
                editor.detail?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
                }
                editor.EditorContent(state)
            }
        }
        is ProfileReviseEditor.Text, is ProfileReviseEditor.TextNumber<*> -> key(editor.title) {
            Dialog(onDismissRequest = state::editNone) {
                val placeholders = remember(app, configuration) { ProfilesPlaceholderRepo.forApp(app) }
                Card(Modifier.windowInsetsPadding(WindowInsets.safeContent).fillMaxHeight(0.8f).wrapContentHeight()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.Top) {
                        when (editor) {
                            is ProfileReviseEditor.Text -> editor.EditorContent(state, placeholders)
                            is ProfileReviseEditor.TextNumber<*> -> editor.EditorContent(state, placeholders)
                        }
                    }
                }
            }
        }
        ProfileReviseEditor.None -> Unit
    }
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
private fun <T> EditorRow(
    editor: ProfileReviseEditor.Editor<T>,
    state: ProfileReviseState,
    profile: Profiles,
    enabled: Boolean,
    onEdit: () -> Unit,
) {
    val value = editor.value(profile)
    val label = stringResource(editor.title)
    ListItem(
        content = { Text(label) },
        supportingContent = { Text(profileFieldValue(editor, value), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            if (value == null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            } else {
                IconButton(onClick = { state.update(editor.onValueClear(profile)) }, enabled = enabled) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.settings_reset_value, label))
                }
            }
        },
        modifier = Modifier.padding(start = 12.dp).clickable(enabled = enabled, role = Role.Button, onClick = onEdit)
    )
}

@Composable
internal fun <T> profileFieldValue(editor: ProfileReviseEditor.Editor<T>, value: T?): String = when (value) {
    null -> stringResource(R.string.settings_follow_system)
    is Boolean -> stringResource(if (value) R.string.turn_on else R.string.turn_off)
    else -> editor.display(value)
}
