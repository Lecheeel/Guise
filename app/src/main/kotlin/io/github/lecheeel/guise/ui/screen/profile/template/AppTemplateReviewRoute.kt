package io.github.lecheeel.guise.ui.screen.profile.template

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.data.AppsStore
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppTemplateTargetsDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.ProfileTemplatePreviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.launch.InformationScaffold
import io.github.lecheeel.guise.ui.screen.profile.ReplayLockedProfileRoute
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileFieldChange
import io.github.lecheeel.guise.util.app.AppSortOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private sealed interface AppTemplateApplyResult {
    data class Saved(val message: Int) : AppTemplateApplyResult
    data object Changed : AppTemplateApplyResult
    data object Failed : AppTemplateApplyResult
}

private class AppTemplateReviewModel : ViewModel() {
    var saving by mutableStateOf(false)
        private set
    var result by mutableStateOf<AppTemplateApplyResult?>(null)
        private set

    fun consumeResult() { result = null }

    fun save(write: suspend () -> Int) {
        if (saving || result != null) return
        saving = true
        viewModelScope.launch {
            try {
                result = AppTemplateApplyResult.Saved(withContext(Dispatchers.IO) { write() })
            } catch (error: CancellationException) {
                throw error
            } catch (_: AppTemplateReviewChanged) {
                result = AppTemplateApplyResult.Changed
            } catch (error: Exception) {
                Log.w("GuiseEditor", "Could not apply app template", error)
                result = AppTemplateApplyResult.Failed
            } finally {
                saving = false
            }
        }
    }
}

@Composable
internal fun AppTemplateReviewRoute(entry: NavBackStackEntry) {
    val nav = LocalNavHostController.current
    val selectionEntry = remember(entry) { nav.getBackStackEntry<AppTemplateTargetsDestination>() }
    val previewEntry = remember(entry) { nav.getBackStackEntry<ProfileTemplatePreviewDestination>() }
    val selection = remember(selectionEntry) {
        templateTargetSelection(previewEntry.savedStateHandle, selectionEntry.savedStateHandle).value.toSet()
    }
    val template = remember(previewEntry) {
        previewEntry.savedStateHandle.get<String>(APP_TEMPLATE_BATCH_PROFILE)?.let(HookProfiles::fromJsonStr)
    }
    val apps = koinInject<AppsStore>()
    val store = koinInject<ModuleStore.Hooker>()
    val scopeRequests = koinInject<PendingScopeRequests>()
    val pm = LocalContext.current.packageManager
    val configuration by store.configuration.collectAsStateWithLifecycle()
    val state by apps.appState.collectAsStateWithLifecycle()
    val model = viewModel(viewModelStoreOwner = entry) { AppTemplateReviewModel() }
    val showMessage = LocalShowMessage.current
    val result = model.result
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apps.refreshIfStale() }
    LaunchedEffect(result) {
        when (val outcome = result ?: return@LaunchedEffect) {
            is AppTemplateApplyResult.Saved -> {
                showMessage(outcome.message)
                nav.popBackStack<ProfileTemplatesDestination>(inclusive = false)
            }
            AppTemplateApplyResult.Changed -> {
                apps.refresh()
                showMessage(R.string.template_batch_changed)
            }
            AppTemplateApplyResult.Failed -> showMessage(R.string.profile_save_failed)
        }
        model.consumeResult()
    }

    if (configuration.environmentReplay != null && !model.saving) {
        ReplayLockedProfileRoute(R.string.template_review_title)
        return
    }

    val catalog = state.catalog
    val installed = remember(catalog, selection) {
        catalog?.ordered(AppSortOrder.NAME).orEmpty().filter { it.packageName in selection }.associateBy { it.packageName }
    }
    val plan = remember(configuration, template, selection, installed) {
        template?.let { planAppTemplate(configuration, it, selection, installed.keys) }
    }
    BackHandler(enabled = model.saving) {}
    InformationScaffold(stringResource(R.string.template_review_title), backEnabled = !model.saving) { modifier ->
        Column(modifier.fillMaxHeight()) {
            LazyColumn(Modifier.weight(1f)) {
                item {
                    val message = when {
                        template == null -> R.string.template_load_failed
                        plan?.changes.isNullOrEmpty() -> R.string.template_no_changes
                        else -> R.string.template_batch_detail
                    }
                    Text(stringResource(message), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                if (plan != null) {
                    if (plan.unavailable.isNotEmpty()) item {
                        Text(
                            pluralStringResource(R.plurals.template_batch_unavailable, plan.unavailable.size, plan.unavailable.size),
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    for (change in plan.changes) {
                        val packageName = change.packageName
                        item(key = "$packageName:heading") {
                            ListItem(
                                content = {
                                    Text(installed[packageName]?.name ?: packageName,
                                        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                                },
                                supportingContent = {
                                    Text(if (change.entersScope) stringResource(R.string.template_batch_enters_scope) else packageName)
                                },
                            )
                        }
                        val changed = appTemplateEditors.filter { it.value(change.before) != it.value(change.after) }
                        items(changed, key = { "$packageName:${it.title}" }) { editor ->
                            ProfileFieldChange(editor, change.before, change.after)
                        }
                    }
                }
            }
            if (plan != null && template != null && plan.changes.isNotEmpty()) {
                Button(
                    onClick = {
                        model.save { applyAppTemplate(store, pm, scopeRequests, template, selection, plan).message }
                    },
                    enabled = !model.saving,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    val count = plan.changes.size
                    Text(pluralStringResource(R.plurals.template_apply_apps, count, count))
                }
            }
        }
    }
}
