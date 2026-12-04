package io.github.lecheeel.guise.ui.screen.profile.components

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.toRoute
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.BuiltInTemplateVisibility
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.TemplateQrParts
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileTemplateHiddenDestination
import io.github.lecheeel.guise.ui.ProfileTemplatePreviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplateReviseDestination
import io.github.lecheeel.guise.ui.ProfileTemplateScannerDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

internal const val TEMPLATE_DRAFT = "templateDraft"
internal const val TEMPLATE_RESULT = "templateResult"

internal sealed interface TemplateLibraryState {
    data object Loading : TemplateLibraryState
    data object Failed : TemplateLibraryState
    data class Ready(val templates: List<ProfileTemplate>) : TemplateLibraryState
}

internal class TemplateLibraryModel(
    val store: ProfileTemplateStore,
    val visibility: BuiltInTemplateVisibility,
    val kind: ProfileTemplateKind,
    val draft: Profiles?,
) : ViewModel() {
    val groups = if (kind == ProfileTemplateKind.DEVICE) SupportedDeviceProfileGroups else ProfilesReviseItemsDef
    val editors = groups.flatten().filterIsInstance<ProfileReviseEditor.Editor<*>>()
    val presets = BuiltInProfileTemplate.entries.mapNotNull { preset ->
        val supported = editors.applyTemplate(HookProfiles.Empty, preset.profile)
        if (supported.isAvailable) preset to supported else null
    }.toMap()
    private val state = MutableStateFlow<TemplateLibraryState>(TemplateLibraryState.Loading)
    val library = state.asStateFlow()
    var reviewedImport: Pair<TemplateImport, List<ProfileTemplate>>? = null
    var scannedTemplate by mutableStateOf<ProfileTemplate?>(null)
    var qrParts by mutableStateOf<TemplateQrParts?>(null)

    init {
        load()
    }

    fun retry() {
        if (state.value == TemplateLibraryState.Failed) load()
    }

    fun update(templates: List<ProfileTemplate>) {
        state.value = TemplateLibraryState.Ready(templates)
    }

    suspend fun replaceProfile(id: String, original: Profiles, profile: Profiles) {
        // Keep the library and disk in sync if the editor is recreated during the write.
        viewModelScope.async { update(store.replaceProfile(id, original, profile)) }.await()
    }

    private fun load() {
        state.value = TemplateLibraryState.Loading
        viewModelScope.launch {
            try {
                update(store.list())
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                state.value = TemplateLibraryState.Failed
            }
        }
    }
}

@Composable
internal fun templateLibrary(entry: NavBackStackEntry): TemplateLibraryModel {
    val store = koinInject<ProfileTemplateStore>()
    val visibility = koinInject<BuiltInTemplateVisibility>()
    return viewModel(viewModelStoreOwner = entry) {
        TemplateLibraryModel(
            store,
            visibility,
            if (entry.toRoute<ProfileTemplatesDestination>().device) ProfileTemplateKind.DEVICE else ProfileTemplateKind.APP,
            entry.savedStateHandle.get<String>(TEMPLATE_DRAFT)?.let { Profiles.fromJsonStr(it) },
        )
    }
}

@Composable
internal fun ProfileTemplatesRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val model = templateLibrary(entry)
    InformationScaffold(stringResource(R.string.templates_title)) { modifier ->
        if (model.draft == null) {
            Text(stringResource(R.string.template_load_failed), modifier.padding(16.dp))
        } else {
            ProfileTemplateEditor(model, model.draft, modifier,
                onScan = { nav.navigate(ProfileTemplateScannerDestination) { launchSingleTop = true } },
                onShowHidden = { nav.navigate(ProfileTemplateHiddenDestination) { launchSingleTop = true } },
                onEdit = { id -> nav.navigate(ProfileTemplateReviseDestination(id)) { launchSingleTop = true } },
                onPreview = { id, builtIn ->
                    nav.navigate(ProfileTemplatePreviewDestination(id, builtIn)) { launchSingleTop = true }
                },
            )
        }
    }
}

@Composable
internal fun ProfileTemplateHiddenRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val libraryEntry = remember(entry) { nav.getBackStackEntry<ProfileTemplatesDestination>() }
    val model = templateLibrary(libraryEntry)
    val hidden by model.visibility.hidden.collectAsStateWithLifecycle()
    val presets = model.presets.keys.filter { it.id in hidden.getValue(model.kind) }
    InformationScaffold(stringResource(R.string.template_hidden_presets)) { modifier ->
        if (presets.isEmpty()) {
            Text(stringResource(R.string.template_no_hidden_presets), modifier.padding(16.dp))
        } else {
            LazyColumn(modifier.fillMaxHeight()) {
                items(presets, key = BuiltInProfileTemplate::id) { preset ->
                    val title = stringResource(preset.title)
                    val restore = stringResource(R.string.template_restore_named_preset, title)
                    ListItem(
                        content = { Text(title) },
                        supportingContent = { Text(stringResource(preset.description)) },
                        trailingContent = {
                            TextButton(
                                onClick = { model.visibility.setHidden(model.kind, preset, false) },
                                modifier = Modifier.semantics { contentDescription = restore },
                            ) {
                                Text(stringResource(R.string.template_restore_preset))
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProfileTemplatePreviewRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val libraryEntry = remember(entry) { nav.getBackStackEntry<ProfileTemplatesDestination>() }
    val model = templateLibrary(libraryEntry)
    val state by model.library.collectAsStateWithLifecycle()
    val route = entry.toRoute<ProfileTemplatePreviewDestination>()
    val preset = if (route.builtIn) model.presets.keys.firstOrNull { it.id == route.id } else null
    val template = if (route.builtIn) null else (state as? TemplateLibraryState.Ready)?.templates
        ?.firstOrNull { it.id == route.id && it.kind == model.kind }
    val title = template?.name ?: preset?.let { stringResource(it.title) } ?: stringResource(R.string.templates_title)
    val profile = template?.profile ?: preset?.let(model.presets::get)
    InformationScaffold(title) { modifier ->
        when {
            profile != null && model.draft != null -> TemplatePreview(profile, model.editors, model.draft, modifier) { merged ->
                if (nav.popBackStack<ProfileTemplatesDestination>(inclusive = true)) {
                    nav.currentBackStackEntry?.savedStateHandle?.set(TEMPLATE_RESULT, merged.toJsonStr())
                }
            }
            !route.builtIn && state == TemplateLibraryState.Loading -> LinearProgressIndicator(modifier)
            else -> Text(stringResource(R.string.template_load_failed), modifier.padding(16.dp))
        }
    }
}
