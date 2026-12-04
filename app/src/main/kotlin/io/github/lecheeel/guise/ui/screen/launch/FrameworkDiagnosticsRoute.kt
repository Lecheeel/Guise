package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.FrameworkDiagnostics
import io.github.lecheeel.guise.hook.ModuleStatus
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import io.github.libxposed.service.HookedTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FrameworkDiagnosticsRoute() {
    val service by ModuleStatus.serviceState.collectAsStateWithLifecycle()
    val connected = service
    var refresh by remember { mutableIntStateOf(0) }
    val result by produceState<Result<FrameworkDiagnostics>?>(null, connected, refresh) {
        value = null
        if (connected != null) {
            value = try {
                Result.success(withContext(Dispatchers.IO) { FrameworkClient.readDiagnostics(connected) })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.framework_diagnostics_title)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                IconButton(enabled = connected != null && result != null, onClick = { refresh++ }) {
                    Icon(Icons.Outlined.Refresh, stringResource(R.string.framework_diagnostics_refresh))
                }
            },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val diagnostics = result?.getOrNull()
            val content = Modifier.widthIn(max = 680.dp).fillMaxWidth()
            when {
                connected == null -> Text(stringResource(R.string.dashboard_framework_disconnected), Modifier.padding(16.dp))
                result == null -> LinearProgressIndicator(content)
                diagnostics == null -> Text(stringResource(R.string.framework_diagnostics_failed), Modifier.padding(16.dp))
                else -> FrameworkDiagnosticsList(diagnostics, content)
            }
        }
    }
}

@Composable
private fun FrameworkDiagnosticsList(diagnostics: FrameworkDiagnostics, modifier: Modifier) {
    var scopeSelected by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val search = query.trim()
    val packages = remember(diagnostics, search, scopeSelected) {
        if (scopeSelected) diagnostics.approvedPackages.filter { it.contains(search, ignoreCase = true) } else emptyList()
    }
    val processes = remember(diagnostics, search, scopeSelected) {
        if (scopeSelected) emptyList() else diagnostics.runningTargets.filter {
            it.processName.contains(search, ignoreCase = true) || it.pid.toString() == search
        }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        item(key = "framework") {
            Text(stringResource(R.string.framework_diagnostics_version, diagnostics.name, diagnostics.version, diagnostics.apiVersion))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!scopeSelected, { scopeSelected = false }, {
                    Text(stringResource(R.string.framework_diagnostics_running, diagnostics.runningTargets.size))
                })
                FilterChip(scopeSelected, { scopeSelected = true }, {
                    Text(stringResource(R.string.framework_diagnostics_approved, diagnostics.approvedPackages.size))
                })
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = {
                    Text(stringResource(if (scopeSelected) R.string.framework_diagnostics_find_package else R.string.framework_diagnostics_find_process))
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
        items(processes, key = { it.pid }) { target ->
            val state = when (target.state) {
                HookedTarget.State.UP_TO_DATE -> R.string.framework_target_current
                HookedTarget.State.STALE -> R.string.framework_target_stale
                HookedTarget.State.RELOADING -> R.string.framework_target_reloading
                HookedTarget.State.FAILED -> R.string.framework_target_failed
            }
            ListItem(
                content = { Text(target.processName) },
                supportingContent = {
                    Text(stringResource(R.string.framework_target_detail, target.pid, target.loadedVersionCode, stringResource(state)))
                },
            )
        }
        items(packages, key = { "package-$it" }) { name -> ListItem(content = { Text(name) }) }
        if (packages.isEmpty() && processes.isEmpty()) {
            item { Text(stringResource(R.string.framework_diagnostics_empty), Modifier.padding(vertical = 12.dp)) }
        }
    }
}
