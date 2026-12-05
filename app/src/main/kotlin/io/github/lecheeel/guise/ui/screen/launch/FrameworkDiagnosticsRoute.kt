package io.github.lecheeel.guise.ui.screen.launch

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.lecheeel.guise.BuildConfig
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkDiagnostics
import io.github.lecheeel.guise.client.FrameworkDiagnosticsReader
import io.github.lecheeel.guise.client.FrameworkEvent
import io.github.lecheeel.guise.client.FrameworkInspection
import io.github.lecheeel.guise.client.FrameworkProcess
import io.github.lecheeel.guise.client.FrameworkWork
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.client.ProfileSyncPhase
import io.github.lecheeel.guise.client.writeFrameworkReport
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.ui.HookInstallationDestination
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalShowMessage
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date

private enum class DiagnosticsTab(@StringRes val label: Int) {
    PROCESSES(R.string.framework_diagnostics_processes),
    SCOPES(R.string.framework_diagnostics_scopes),
    PENDING(R.string.framework_diagnostics_pending),
    ACTIVITY(R.string.framework_diagnostics_activity),
}

private data class FrameworkRead(val service: XposedService, val inspection: FrameworkInspection)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FrameworkDiagnosticsRoute(reader: FrameworkDiagnosticsReader = koinInject()) {
    val connected by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val nav = LocalNavHostController.current
    val work by reader.work.collectAsStateWithLifecycle(FrameworkWork())
    val activity by reader.activity.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val showMessage = LocalShowMessage.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val refreshes = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    var exporting by remember { mutableStateOf(false) }
    var retrying by remember { mutableStateOf(false) }
    var retryingScopes by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<FrameworkRead?>(null) }
    LaunchedEffect(reader, lifecycle, connected) {
        val service = connected
        if (service == null) {
            result = null
        } else {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val previous = result?.takeIf { it.service === service }?.inspection?.diagnostics
                reader.observeFramework(service, refreshes, previous).collect { inspection ->
                    result = FrameworkRead(service, inspection)
                }
            }
        }
    }
    val inspection = result?.takeIf { it.service === connected }?.inspection

    fun retryProfiles() {
        val service = connected ?: return
        if (retrying) return
        retrying = true
        scope.launch {
            try {
                val status = reader.retryPendingProfiles(service)
                showMessage(when {
                    status == ProfileApplyStatus.SAVED -> R.string.framework_diagnostics_synced
                    status == ProfileApplyStatus.WAITING_FOR_FRAMEWORK && ModuleStatus.service === service ->
                        R.string.framework_diagnostics_sync_failed
                    else -> status.message
                })
                refreshes.tryEmit(Unit)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.framework_diagnostics_retry_failed)
            } finally {
                retrying = false
            }
        }
    }

    fun retryScopes() {
        val service = connected ?: return
        if (retryingScopes) return
        retryingScopes = true
        scope.launch {
            try {
                if (reader.retryPendingScopes(service)) showMessage(R.string.scope_request_sent)
                refreshes.tryEmit(Unit)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.scope_failed)
            } finally {
                retryingScopes = false
            }
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { document ->
        if (document != null) scope.launch {
            exporting = true
            try {
                withContext(Dispatchers.IO) {
                    val service = ModuleStatus.service
                    val inspection = service?.let { runCatching { FrameworkClient.readDiagnostics(it) }.getOrNull() }
                    val snapshot = reader.snapshot()
                    checkNotNull(context.contentResolver.openOutputStream(document, "wt")).use {
                        writeFrameworkReport(
                            it, BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, System.currentTimeMillis(),
                            inspection.takeIf { ModuleStatus.service === service }, snapshot, reader.activitySnapshot(),
                        )
                    }
                }
                showMessage(R.string.framework_diagnostics_exported)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.framework_diagnostics_export_failed)
            } finally {
                exporting = false
            }
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.framework_diagnostics_title)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                IconButton(enabled = connected != null, onClick = { refreshes.tryEmit(Unit) }) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.framework_diagnostics_refresh))
                }
                IconButton(enabled = !exporting, onClick = { export.launch("guise-diagnostics.json") }) {
                    Icon(Icons.Outlined.FileDownload, stringResource(R.string.framework_diagnostics_export))
                }
            },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            DiagnosticsList(
                connected = connected != null,
                inspection = inspection,
                work = work,
                activity = activity,
                retrying = retrying,
                onRetry = ::retryProfiles,
                retryingScopes = retryingScopes,
                onRetryScopes = ::retryScopes,
                onProcessSelected = { process ->
                    nav.navigate(HookInstallationDestination(process.pid, process.uid, process.processName)) { launchSingleTop = true }
                },
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DiagnosticsList(
    connected: Boolean,
    inspection: FrameworkInspection?,
    work: FrameworkWork,
    activity: List<FrameworkEvent>,
    retrying: Boolean,
    onRetry: () -> Unit,
    retryingScopes: Boolean,
    onRetryScopes: () -> Unit,
    onProcessSelected: (FrameworkProcess) -> Unit,
    modifier: Modifier,
) {
    val diagnostics = inspection?.diagnostics
    var selected by rememberSaveable { mutableStateOf<DiagnosticsTab?>(null) }
    val tab = selected ?: if (connected) DiagnosticsTab.PROCESSES else DiagnosticsTab.ACTIVITY
    var query by rememberSaveable(tab) { mutableStateOf("") }
    var problemsOnly by rememberSaveable { mutableStateOf(false) }
    var expandedActivity by rememberSaveable { mutableStateOf<String?>(null) }
    val search = query.trim()
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, locale) }
    val processes = remember(diagnostics, search, tab) {
        if (tab == DiagnosticsTab.PROCESSES) diagnostics?.runningTargets.orEmpty().filter {
            it.processName.contains(search, ignoreCase = true) || it.pid.toString() == search
        } else emptyList()
    }
    val scopes = remember(diagnostics, search, tab) {
        if (tab == DiagnosticsTab.SCOPES) diagnostics?.approvedPackages.orEmpty().matching(search) else emptyList()
    }
    val reloads = remember(work.reloadPackages, search, tab) {
        if (tab == DiagnosticsTab.PENDING) work.reloadPackages.matching(search) else emptyList()
    }
    val queuedScopes = remember(work.scopePackages, search, tab) {
        if (tab == DiagnosticsTab.PENDING) work.scopePackages.matching(search) else emptyList()
    }
    val deviceScopes = remember(work.deviceScopePackages, work.deferredDeviceScopePackages, search, tab) {
        if (tab == DiagnosticsTab.PENDING) (work.deviceScopePackages + work.deferredDeviceScopePackages).matching(search)
        else emptyList()
    }
    val entries = remember(activity, problemsOnly, search, tab) {
        if (tab == DiagnosticsTab.ACTIVITY) {
            activity.filter { event ->
                (!problemsOnly || event.isProblem) && (search.isEmpty() || event.reloadDetails.any {
                    it.matches(search) && (!problemsOnly || it.isProblem)
                })
            }
        } else emptyList()
    }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        item(key = "overview") {
            DiagnosticsOverview(connected, inspection, work, showPendingCounts = tab != DiagnosticsTab.PENDING) {
                if (connected) FrameworkRecoveryAction(work, retrying, onRetry)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                DiagnosticsTab.entries.forEach { choice ->
                    val label = when {
                        diagnostics != null && choice == DiagnosticsTab.PROCESSES ->
                            stringResource(R.string.framework_diagnostics_running, diagnostics.runningTargets.size)
                        diagnostics != null && choice == DiagnosticsTab.SCOPES ->
                            stringResource(R.string.framework_diagnostics_approved, diagnostics.approvedPackages.size)
                        else -> stringResource(choice.label)
                    }
                    FilterChip(tab == choice, { selected = choice }, { Text(label) })
                }
            }
            if (tab == DiagnosticsTab.ACTIVITY) {
                FilterChip(problemsOnly, { problemsOnly = !problemsOnly }, {
                    Text(stringResource(R.string.framework_diagnostics_problems_only))
                })
            }
            if (tab == DiagnosticsTab.ACTIVITY || tab == DiagnosticsTab.PENDING || diagnostics != null) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = {
                        Text(stringResource(if (tab == DiagnosticsTab.PROCESSES || tab == DiagnosticsTab.ACTIVITY) {
                            R.string.framework_diagnostics_find_process
                        } else {
                            R.string.framework_diagnostics_find_package
                        }))
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
        }
        when (tab) {
            DiagnosticsTab.PROCESSES -> {
                items(processes, key = { it.pid }) { target -> ProcessRow(target) { onProcessSelected(target) } }
                if (diagnostics != null && processes.isEmpty()) item { EmptyDiagnostics() }
            }
            DiagnosticsTab.SCOPES -> {
                items(scopes, key = { it }) { ListItem(content = { Text(it) }) }
                if (diagnostics != null && scopes.isEmpty()) item { EmptyDiagnostics() }
            }
            DiagnosticsTab.PENDING -> {
                if (reloads.isNotEmpty()) item {
                    Text(stringResource(R.string.framework_diagnostics_pending_reloads, reloads.size), Modifier.padding(top = 8.dp))
                }
                items(reloads, key = { "reload-$it" }) { ListItem(content = { Text(it) }) }
                if (queuedScopes.isNotEmpty()) item {
                    Text(stringResource(R.string.framework_diagnostics_pending_scopes, queuedScopes.size), Modifier.padding(top = 8.dp))
                }
                items(queuedScopes, key = { "scope-$it" }) { packageName ->
                    PendingScopeRow(packageName, work)
                }
                if (deviceScopes.isNotEmpty()) item {
                    Text(stringResource(R.string.framework_diagnostics_pending_device), Modifier.padding(top = 8.dp))
                }
                items(deviceScopes, key = { "device-scope-$it" }) { packageName -> PendingScopeRow(packageName, work) }
                if (connected) item { ScopeRecoveryAction(work, retryingScopes, onRetryScopes) }
                if (reloads.isEmpty() && queuedScopes.isEmpty() && deviceScopes.isEmpty()) item { EmptyDiagnostics() }
            }
            DiagnosticsTab.ACTIVITY -> {
                items(entries) { event ->
                    val key = "${event.timeMillis}:${event.reloadDetails.hashCode()}"
                    val details = remember(event, problemsOnly, search) {
                        event.reloadDetails.filter { it.matches(search) && (!problemsOnly || it.isProblem) }
                    }
                    val expanded = search.isNotEmpty() || expandedActivity == key
                    FrameworkActivityRow(event, dateFormat.format(Date(event.timeMillis)), details, expanded,
                        showOmitted = search.isEmpty() && !problemsOnly,
                        onToggle = if (search.isEmpty()) {
                            { expandedActivity = if (expanded) null else key }
                        } else null,
                    )
                }
                if (entries.isEmpty()) item { EmptyDiagnostics() }
            }
        }
    }
}

@Composable
private fun PendingScopeRow(packageName: String, work: FrameworkWork) {
    val status = when {
        packageName in work.deferredDeviceScopePackages -> R.string.framework_scope_deferred
        packageName in work.unapprovedScopePackages -> R.string.framework_scope_unapproved
        packageName in work.submittedScopePackages || packageName in work.submittedDeviceScopePackages -> R.string.scope_request_sent
        else -> R.string.framework_scope_queued
    }
    ListItem(content = { Text(packageName) }, supportingContent = { Text(stringResource(status)) })
}

@Composable
internal fun ScopeRecoveryAction(work: FrameworkWork, retrying: Boolean, onRetry: () -> Unit) {
    if (retrying) {
        Text(stringResource(R.string.framework_scope_retrying), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    val canRetry = work.sync == ProfileSyncPhase.READY &&
        (work.scopePackages + work.deviceScopePackages).any { it !in work.scopeRequestsInFlight }
    if (canRetry) TextButton(onClick = onRetry) { Text(stringResource(R.string.framework_scope_retry)) }
}

@Composable
private fun DiagnosticsOverview(
    connected: Boolean,
    inspection: FrameworkInspection?,
    work: FrameworkWork,
    showPendingCounts: Boolean,
    recovery: @Composable () -> Unit,
) {
    val diagnostics = inspection?.diagnostics
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val connection = when {
                diagnostics != null -> stringResource(
                    R.string.framework_diagnostics_version, diagnostics.name, diagnostics.version, diagnostics.apiVersion,
                )
                connected -> stringResource(R.string.dashboard_framework_connected)
                else -> stringResource(R.string.dashboard_framework_disconnected)
            }
            Text(connection, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(when (work.sync) {
                ProfileSyncPhase.DISCONNECTED -> R.string.framework_diagnostics_sync_offline
                ProfileSyncPhase.SYNCING -> R.string.framework_diagnostics_syncing
                ProfileSyncPhase.READY -> R.string.framework_diagnostics_synced
                ProfileSyncPhase.FAILED -> R.string.framework_diagnostics_sync_failed
            }))
            if (connected && inspection == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (inspection?.refreshFailed == true) {
                Text(
                    stringResource(if (diagnostics == null) R.string.framework_diagnostics_failed
                    else R.string.framework_diagnostics_showing_last_status),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (showPendingCounts && work.reloadPackages.isNotEmpty()) {
                Text(stringResource(R.string.framework_diagnostics_pending_reloads, work.reloadPackages.size))
            }
            if (showPendingCounts && work.scopePackages.isNotEmpty()) {
                Text(stringResource(R.string.framework_diagnostics_pending_scopes, work.scopePackages.size))
            }
            if (showPendingCounts && work.deviceScope) Text(stringResource(R.string.framework_diagnostics_pending_device))
            recovery()
        }
    }
}

@Composable
internal fun FrameworkRecoveryAction(work: FrameworkWork, retrying: Boolean, onRetry: () -> Unit) {
    if (retrying) {
        Text(stringResource(R.string.framework_diagnostics_retrying), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    val label = when {
        work.sync == ProfileSyncPhase.FAILED -> R.string.framework_diagnostics_retry_sync
        work.sync == ProfileSyncPhase.READY && work.reloadPackages.isNotEmpty() -> R.string.framework_diagnostics_retry_reloads
        else -> return
    }
    TextButton(onClick = onRetry) { Text(stringResource(label)) }
}

@Composable
private fun ProcessRow(target: FrameworkProcess, onClick: () -> Unit) {
    val state = when (target.state) {
        HookedTarget.State.UP_TO_DATE -> R.string.framework_target_current
        HookedTarget.State.STALE -> R.string.framework_target_stale
        HookedTarget.State.RELOADING -> R.string.framework_target_reloading
        HookedTarget.State.FAILED -> R.string.framework_target_failed
    }
    ListItem(
        content = { Text(target.processName) },
        supportingContent = {
            Text(stringResource(R.string.framework_target_detail, target.pid, target.versionCode, stringResource(state)))
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun EmptyDiagnostics() {
    Text(stringResource(R.string.framework_diagnostics_empty), Modifier.padding(vertical = 12.dp))
}

private fun List<String>.matching(query: String) = filter { it.contains(query, ignoreCase = true) }
