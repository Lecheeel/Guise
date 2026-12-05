package io.github.lecheeel.guise.ui.screen.profile

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.hook.profile.ModuleConfiguration
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppScopeDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun AppProfileApplyStatus(
    packageName: String,
    configuration: ModuleConfiguration,
    store: ModuleStore.Hooker,
    enabled: Boolean,
) {
    val reader = koinInject<FrameworkDiagnosticsReader>()
    val work by reader.work.collectAsStateWithLifecycle(initialValue = null)
    val approved by FrameworkClient.approvedPackages.collectAsStateWithLifecycle()
    val requested by FrameworkClient.requestedPackages.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) { FrameworkClient.refreshScope() }
    }

    val state = appProfileApplyState(configuration, packageName, work ?: return, approved, requested) ?: return
    val nav = LocalNavHostController.current
    val packageManager = LocalContext.current.packageManager
    val showMessage = LocalShowMessage.current
    var retrying by remember(packageName) { mutableStateOf(false) }
    val status = if (retrying) R.string.app_profile_retrying_reload else state.label
    ListItem(
        content = { Text(stringResource(R.string.app_profile_apply_status)) },
        supportingContent = { Text(stringResource(status)) },
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    val action = when (state) {
        AppProfileApplyState.OUT_OF_SCOPE -> R.string.settings_scope
        AppProfileApplyState.NEEDS_APPROVAL -> R.string.scope_request
        AppProfileApplyState.APPROVAL_REQUESTED, AppProfileApplyState.APPROVAL_INCOMPLETE -> R.string.app_profile_request_again
        AppProfileApplyState.RELOAD_PENDING -> R.string.app_profile_retry_reload
        else -> null
    }
    if (action != null) TextButton(
        modifier = Modifier.padding(horizontal = 12.dp),
        enabled = enabled && !retrying && packageName !in requested,
        onClick = {
            when (state) {
                AppProfileApplyState.OUT_OF_SCOPE -> nav.navigate(AppScopeDestination) { launchSingleTop = true }
                AppProfileApplyState.NEEDS_APPROVAL, AppProfileApplyState.APPROVAL_REQUESTED, AppProfileApplyState.APPROVAL_INCOMPLETE -> {
                    scope.launch(Dispatchers.IO) { FrameworkClient.requestScope(setOf(packageName)) }
                }
                AppProfileApplyState.RELOAD_PENDING -> {
                    retrying = true
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) {
                                FrameworkClient.retryAppReload(store, packageManager, packageName)
                            }
                            showMessage(result.message)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            showMessage(R.string.framework_event_reload_failed)
                        } finally {
                            retrying = false
                        }
                    }
                }
                else -> Unit
            }
        },
    ) { Text(stringResource(action)) }
}

private val AppProfileApplyState.label: Int
    get() = when (this) {
        AppProfileApplyState.OUT_OF_SCOPE -> R.string.scope_excluded
        AppProfileApplyState.OFFLINE -> R.string.profile_waiting_for_framework
        AppProfileApplyState.SYNCING -> R.string.framework_diagnostics_syncing
        AppProfileApplyState.SYNC_FAILED -> R.string.framework_diagnostics_sync_failed
        AppProfileApplyState.APPROVAL_UNKNOWN -> R.string.scope_framework_loading
        AppProfileApplyState.NEEDS_APPROVAL -> R.string.scope_needs_approval
        AppProfileApplyState.APPROVAL_REQUESTED -> R.string.app_profile_awaiting_approval
        AppProfileApplyState.APPROVAL_INCOMPLETE -> R.string.framework_scope_unapproved
        AppProfileApplyState.RELOAD_PENDING -> R.string.app_profile_reload_pending
        AppProfileApplyState.SYNCED -> R.string.app_profile_synced
    }
