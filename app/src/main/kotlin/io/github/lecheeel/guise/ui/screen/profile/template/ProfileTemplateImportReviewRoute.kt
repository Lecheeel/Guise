package io.github.lecheeel.guise.ui.screen.profile.template

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.profileFieldValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val TEMPLATE_IMPORT_SOURCE = "templateImportSource"

@Composable
internal fun ProfileTemplateImportReviewRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val libraryEntry = remember(entry) { nav.getBackStackEntry<ProfileTemplatesDestination>() }
    val model = templateLibrary(libraryEntry)
    val library by model.library.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val showMessage = LocalShowMessage.current
    val scope = rememberCoroutineScope()
    val source = remember(entry) { entry.savedStateHandle.get<TemplateImport>(TEMPLATE_IMPORT_SOURCE) }
    var incoming by remember(entry) { mutableStateOf(model.pendingImport) }
    var recovering by remember(entry) { mutableStateOf(incoming == null && source != null) }
    var writing by remember(entry) { mutableStateOf(false) }

    LaunchedEffect(entry) {
        if (!recovering || source == null) return@LaunchedEffect
        try {
            incoming = model.readImport(source, resolver)?.filter { it.kind == model.kind }?.takeIf { it.isNotEmpty() }
            model.pendingImport = incoming
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            incoming = null
        } finally {
            recovering = false
        }
    }

    InformationScaffold(stringResource(R.string.template_import_preview)) { modifier ->
        val candidates = incoming
        val saved = (library as? TemplateLibraryState.Ready)?.templates
        when {
            recovering || library == TemplateLibraryState.Loading -> LinearProgressIndicator(modifier)
            candidates == null || saved == null -> Text(stringResource(R.string.template_load_failed), modifier.padding(16.dp))
            else -> {
                val accepted = remember(saved, candidates) { ProfileTemplateTransfer.newTemplates(saved, candidates) }
                TemplateImportReview(modifier, model.editors, candidates, accepted, writing) {
                    if (!writing) {
                        writing = true
                        scope.launch {
                            try {
                                model.mergeImport(accepted)
                                showMessage(R.string.template_imported)
                                if (nav.currentBackStackEntry == entry) nav.popBackStack()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                showMessage(R.string.template_write_failed)
                            } finally {
                                writing = false
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateImportReview(
    modifier: Modifier,
    editors: List<ProfileReviseEditor.Editor<*>>,
    candidates: List<ProfileTemplate>,
    accepted: List<ProfileTemplate>,
    writing: Boolean,
    onConfirm: () -> Unit,
) {
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    val acceptedIds = remember(accepted) { accepted.mapTo(mutableSetOf(), ProfileTemplate::id) }
    val values = accepted.firstOrNull { it.id == expandedId }?.profile
    val fields = remember(values, editors) {
        if (values == null) emptyList() else editors.filter { it.value(values) != it.value(HookProfiles.Empty) }
    }
    Column(modifier.fillMaxHeight()) {
        Text(
            stringResource(R.string.template_import_counts, accepted.size, candidates.size - accepted.size),
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        Button(
            onClick = onConfirm,
            enabled = accepted.isNotEmpty() && !writing,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        ) { Text(stringResource(R.string.template_import_confirm)) }
        if (writing) LinearProgressIndicator(Modifier.fillMaxWidth())
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f)) {
            candidates.forEach { template ->
                val willImport = template.id in acceptedIds
                val expanded = willImport && expandedId == template.id
                item(key = template.id) {
                    val state = stringResource(if (expanded) R.string.section_expanded else R.string.section_collapsed)
                    ListItem(
                        content = { Text(template.name) },
                        supportingContent = {
                            Text(stringResource(if (willImport) R.string.template_import_review_values else R.string.template_import_skipped))
                        },
                        trailingContent = if (willImport) {
                            { Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null) }
                        } else null,
                        modifier = if (willImport) {
                            Modifier.clickable(role = Role.Button) { expandedId = template.id.takeUnless { expanded } }
                                .semantics { stateDescription = state }
                        } else Modifier,
                    )
                }
                if (expanded && values != null) {
                    if (fields.isEmpty()) {
                        item(key = "${template.id}:empty") {
                            Text(stringResource(R.string.template_no_supported_values), Modifier.padding(16.dp))
                        }
                    } else {
                        items(fields, key = { "${template.id}:${it.title}" }) { editor ->
                            ListItem(
                                content = { Text(stringResource(editor.title)) },
                                supportingContent = {
                                    Text(importValue(editor, values), maxLines = 4, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.padding(start = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> importValue(editor: ProfileReviseEditor.Editor<T>, profile: HookProfiles): String =
    profileFieldValue(editor, editor.value(profile))
