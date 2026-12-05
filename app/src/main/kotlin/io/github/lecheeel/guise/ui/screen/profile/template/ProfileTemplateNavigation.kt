package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.toRoute
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.AppTemplateTargetsDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.ProfileTemplateHiddenDestination
import io.github.lecheeel.guise.ui.ProfileTemplateImportReviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplatePreviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplateReviseDestination
import io.github.lecheeel.guise.ui.ProfileTemplateScannerDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import io.github.lecheeel.guise.ui.screen.profile.TEMPLATE_RESULT
import kotlinx.coroutines.flow.first

@Composable
internal fun ProfileTemplatesRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val model = templateLibrary(entry)
    val standalone = entry.toRoute<ProfileTemplatesDestination>().standalone
    LaunchedEffect(entry, model) {
        entry.lifecycle.currentStateFlow.collect {
            if (it == Lifecycle.State.RESUMED && nav.currentBackStackEntry == entry) model.pendingImport = null
        }
    }
    InformationScaffold(stringResource(R.string.templates_title)) { modifier ->
        if (model.draft == null && !standalone) {
            Text(stringResource(R.string.template_load_failed), modifier.padding(16.dp))
        } else {
            ProfileTemplateEditor(model, modifier,
                onScan = { nav.navigate(ProfileTemplateScannerDestination) { launchSingleTop = true } },
                onReviewImport = { templates, source ->
                    entry.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
                    if (nav.currentBackStackEntry == entry) {
                        model.pendingImport = templates
                        nav.navigate(ProfileTemplateImportReviewDestination) { launchSingleTop = true }
                        nav.currentBackStackEntry?.savedStateHandle?.set(TEMPLATE_IMPORT_SOURCE, source)
                    }
                },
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
    val standalone = libraryEntry.toRoute<ProfileTemplatesDestination>().standalone
    val route = entry.toRoute<ProfileTemplatePreviewDestination>()
    val preset = if (route.builtIn) model.presets.keys.firstOrNull { it.id == route.id } else null
    val template = if (route.builtIn) null else (state as? TemplateLibraryState.Ready)?.templates
        ?.firstOrNull { it.id == route.id && it.kind == model.kind }
    val title = template?.name ?: preset?.let { stringResource(it.title) } ?: stringResource(R.string.templates_title)
    val profile = template?.profile ?: preset?.let(model.presets::get)
    InformationScaffold(title) { modifier ->
        when {
            profile != null && standalone -> TemplatePreview(
                profile, model.editors, HookProfiles.Empty, modifier, R.string.template_choose_apps,
            ) { supported ->
                entry.savedStateHandle[APP_TEMPLATE_BATCH_PROFILE] = supported.toJsonStr()
                nav.navigate(AppTemplateTargetsDestination) { launchSingleTop = true }
            }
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
