package io.github.lecheeel.guise.ui.screen.launch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.FrameworkEvent
import io.github.lecheeel.guise.client.FrameworkEventKind
import io.github.lecheeel.guise.client.FrameworkReloadDetail
import io.github.lecheeel.guise.client.FrameworkReloadOutcome
import io.github.lecheeel.guise.client.ReloadFailureStage

@Composable
internal fun FrameworkActivityRow(
    event: FrameworkEvent,
    time: String,
    details: List<FrameworkReloadDetail>,
    expanded: Boolean,
    showOmitted: Boolean,
    onToggle: (() -> Unit)?,
) {
    val canExpand = details.isNotEmpty() && onToggle != null
    val state = stringResource(if (expanded) R.string.section_expanded else R.string.section_collapsed)
    Column {
        ListItem(
            content = {
                Text(event.description(), color = if (event.isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            },
            supportingContent = { Text(time) },
            trailingContent = if (canExpand) {
                { Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null) }
            } else null,
            modifier = if (onToggle != null && canExpand) {
                Modifier.semantics { stateDescription = state }.clickable(role = Role.Button, onClick = onToggle)
            } else Modifier,
        )
        if (expanded && details.isNotEmpty()) {
            details.forEach { target ->
                ListItem(
                    content = { Text(target.processName) },
                    supportingContent = {
                        Column {
                            Text(
                                stringResource(R.string.framework_reload_detail, target.pid, stringResource(target.outcome.label)),
                            )
                            target.installation?.let { HookInstallationCounts(it) }
                        }
                    },
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
            if (showOmitted && event.omittedReloadDetails > 0) {
                Text(
                    stringResource(R.string.framework_reload_details_omitted, event.omittedReloadDetails),
                    Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                )
            }
        }
    }
}

internal val FrameworkReloadOutcome.label: Int get() = when (this) {
    FrameworkReloadOutcome.SUCCEEDED -> R.string.framework_reload_succeeded
    FrameworkReloadOutcome.FAILED -> R.string.framework_reload_failed
    FrameworkReloadOutcome.UNSUPPORTED -> R.string.framework_reload_unsupported
    FrameworkReloadOutcome.IN_PROGRESS -> R.string.framework_reload_in_progress
    FrameworkReloadOutcome.PROCESS_DIED -> R.string.framework_reload_process_exited
    FrameworkReloadOutcome.TIMED_OUT -> R.string.framework_reload_timed_out
    FrameworkReloadOutcome.REQUEST_FAILED -> R.string.framework_reload_request_failed
}

@Composable
private fun FrameworkEvent.description() = when (kind) {
    FrameworkEventKind.PROFILES_SAVED_LOCALLY -> stringResource(R.string.profile_waiting_for_framework)
    FrameworkEventKind.PROFILES_SYNCED -> stringResource(R.string.framework_diagnostics_synced)
    FrameworkEventKind.PROFILE_SYNC_FAILED -> stringResource(R.string.framework_diagnostics_sync_failed)
    FrameworkEventKind.RELOAD_RESULT -> stringResource(R.string.framework_event_reload_result, count, remaining)
    FrameworkEventKind.RELOAD_FAILED -> stringResource(when (reloadFailureStage) {
        ReloadFailureStage.UPDATE_PENDING_WORK -> R.string.framework_event_reload_journal_failed
        ReloadFailureStage.LIST_PROCESSES, null -> R.string.framework_event_reload_failed
    })
    FrameworkEventKind.SCOPE_REQUESTED -> stringResource(R.string.framework_event_scope_requested, count)
    FrameworkEventKind.SCOPE_RESULT -> stringResource(R.string.framework_event_scope_result, count, remaining)
    FrameworkEventKind.SCOPE_FAILED -> stringResource(R.string.framework_event_scope_failed)
}
