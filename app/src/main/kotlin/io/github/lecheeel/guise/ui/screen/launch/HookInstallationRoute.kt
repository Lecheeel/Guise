package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.toRoute
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkReloadOutcome
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.hook.diagnostics.HookInstallationReport
import io.github.lecheeel.guise.ui.HookInstallationDestination
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HookInstallationRoute(entry: NavBackStackEntry) {
    val process = entry.toRoute<HookInstallationDestination>()
    val service by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val model = viewModel(viewModelStoreOwner = entry) { HookInstallationModel(process) }
    val state by model.state.collectAsStateWithLifecycle()
    InformationScaffold(stringResource(R.string.hook_installation_title)) { modifier ->
        HookInstallationScreen(process, service != null, state, modifier) {
            service?.let(model::inspect)
        }
    }
}

@Composable
internal fun HookInstallationScreen(
    process: HookInstallationDestination,
    connected: Boolean,
    state: HookInstallationState,
    modifier: Modifier,
    onInspect: () -> Unit,
) {
    InformationColumn(modifier) {
        Text(process.processName, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.hook_installation_pid, process.pid))
        Text(stringResource(R.string.hook_installation_explanation))
        Button(enabled = connected && state != HookInstallationState.Reloading, onClick = onInspect) {
            Text(stringResource(R.string.hook_installation_inspect))
        }
        if (!connected) Text(stringResource(R.string.dashboard_framework_disconnected))
        when (state) {
            HookInstallationState.Idle -> Unit
            HookInstallationState.Reloading -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.framework_target_reloading), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            is HookInstallationState.Result -> {
                Text(stringResource(state.outcome.label), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                val report = state.report
                if (report != null) {
                    HookInstallationCounts(report)
                } else if (state.outcome == FrameworkReloadOutcome.SUCCEEDED) {
                    Text(stringResource(R.string.hook_installation_report_unavailable))
                }
            }
        }
    }
}

@Composable
internal fun HookInstallationCounts(report: HookInstallationReport) {
    Text(stringResource(R.string.hook_installation_interceptors, report.interceptors))
    Text(stringResource(R.string.hook_installation_fields, report.staticFields))
    Text(
        stringResource(R.string.hook_installation_warnings, report.warnings),
        color = if (report.warnings > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}

internal sealed interface HookInstallationState {
    data object Idle : HookInstallationState
    data object Reloading : HookInstallationState
    data class Result(val outcome: FrameworkReloadOutcome, val report: HookInstallationReport? = null) : HookInstallationState
}

private class HookInstallationModel(private val process: HookInstallationDestination) : ViewModel() {
    private val stateFlow = MutableStateFlow<HookInstallationState>(HookInstallationState.Idle)
    val state = stateFlow.asStateFlow()

    fun inspect(service: XposedService) {
        if (stateFlow.value == HookInstallationState.Reloading) return
        stateFlow.value = HookInstallationState.Reloading
        viewModelScope.launch {
            stateFlow.value = try {
                withContext(Dispatchers.IO) {
                    val target = service.runningTargets.firstOrNull {
                        it.pid == process.pid && it.uid == process.uid && it.processName == process.processName
                    }
                    if (target == null) HookInstallationState.Result(FrameworkReloadOutcome.PROCESS_DIED)
                    else {
                        val reload = FrameworkClient.reloadForDiagnostics(service, target, inspectInstallation = true)
                        HookInstallationState.Result(reload.outcome, reload.installation)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                HookInstallationState.Result(FrameworkReloadOutcome.REQUEST_FAILED)
            }
        }
    }
}
