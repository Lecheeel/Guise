package io.github.lecheeel.guise.ui.screen.profile.template

import io.github.lecheeel.guise.ui.screen.profile.editor.Profiles
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileRevise
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.rememberProfileReviseState
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.toRoute
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileTemplateReviseDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.lecheeel.guise.ui.compontent.rememberDraftEditor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileTemplateReviseRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val libraryEntry = remember(entry) { nav.getBackStackEntry<ProfileTemplatesDestination>() }
    val model = templateLibrary(libraryEntry)
    val library by model.library.collectAsStateWithLifecycle()
    val id = entry.toRoute<ProfileTemplateReviseDestination>().id
    val template = (library as? TemplateLibraryState.Ready)?.templates?.firstOrNull { it.id == id && it.kind == model.kind }
    if (template == null) {
        Scaffold(topBar = {
            TopAppBar(title = { Text(stringResource(R.string.template_edit_values)) }, navigationIcon = { ArrowBackButton() })
        }) { padding ->
            if (library == TemplateLibraryState.Loading) {
                LinearProgressIndicator(Modifier.padding(padding).fillMaxWidth())
            } else {
                Text(stringResource(R.string.template_load_failed), Modifier.padding(padding).padding(16.dp))
            }
        }
        return
    }

    var originalJson by rememberSaveable { mutableStateOf(template.profile.toJsonStr()) }
    val original = remember(originalJson) { Profiles.fromJsonStr(originalJson) }
    val state = rememberProfileReviseState(template.profile)
    val profile by state.profilesState
    LaunchedEffect(template.profile, profile) {
        if (profile == template.profile) originalJson = template.profile.toJsonStr()
    }
    val changed = profile != original
    val editor = rememberDraftEditor(
        changed = changed,
        fieldEditorOpen = state.editor != ProfileReviseEditor.None,
        canSave = profile.isAvailable,
        failureMessage = R.string.template_write_failed,
        unsavedMessage = if (profile.isAvailable) R.string.draft_unsaved_detail else R.string.template_edit_empty,
    ) {
        model.replaceProfile(id, original, profile)
        R.string.template_values_saved
    }

    Scaffold(modifier = editor.backMotion, topBar = {
        TopAppBar(
            title = { Text(template.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { ArrowBackButton(onBack = editor.back) },
            actions = {
                TextButton(enabled = changed && profile.isAvailable && !editor.saving, onClick = editor.save) {
                    Text(stringResource(R.string.settings_save))
                }
            },
        )
    }) { padding ->
        ProfileRevise(
            state = state,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            description = stringResource(if (profile.isAvailable) R.string.template_edit_detail else R.string.template_edit_empty),
            groups = model.groups,
            templateKind = null,
            simulateSimPresence = model.kind == ProfileTemplateKind.APP,
            enabled = !editor.saving,
        )
    }
}
