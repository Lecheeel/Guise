package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.toRoute
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.BuiltInTemplateVisibility
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.TemplateQrParts
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.profile.TEMPLATE_DRAFT
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.Profiles
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfilesReviseItemsDef
import io.github.lecheeel.guise.ui.screen.profile.editor.SupportedDeviceProfileGroups
import io.github.lecheeel.guise.ui.screen.profile.editor.applyTemplate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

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
    val editors = if (kind == ProfileTemplateKind.APP) appTemplateEditors
    else groups.flatten().filterIsInstance<ProfileReviseEditor.Editor<*>>()
    val presets = BuiltInProfileTemplate.entries.mapNotNull { preset ->
        val supported = editors.applyTemplate(HookProfiles.Empty, preset.profile)
        if (supported.isAvailable) preset to supported else null
    }.toMap()
    private val state = MutableStateFlow<TemplateLibraryState>(TemplateLibraryState.Loading)
    val library = state.asStateFlow()
    var pendingImport: List<ProfileTemplate>? = null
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

    suspend fun mergeImport(templates: List<ProfileTemplate>) {
        viewModelScope.async { update(store.merge(templates)) }.await()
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
