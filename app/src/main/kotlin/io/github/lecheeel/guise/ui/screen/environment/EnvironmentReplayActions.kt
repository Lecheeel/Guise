package io.github.lecheeel.guise.ui.screen.environment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.client.replaysCarrier
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.ui.LocalShowMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class EnvironmentReplayActions(
    val busy: Boolean,
    val start: (String) -> Unit,
    val stop: (String) -> Unit,
)

@Composable
internal fun rememberEnvironmentReplayActions(playback: EnvironmentPlayback): EnvironmentReplayActions {
    val scope = rememberCoroutineScope()
    val showMessage = LocalShowMessage.current
    var busy by remember { mutableStateOf(false) }

    fun update(change: suspend () -> ProfileApplyStatus) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val status = withContext(Dispatchers.IO) { change() }
                if (status != ProfileApplyStatus.SAVED) showMessage(status.message)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage(R.string.environment_replay_failed)
            } finally {
                busy = false
            }
        }
    }

    return EnvironmentReplayActions(
        busy = busy,
        start = { id -> update { playback.start(id) } },
        stop = { id -> update { playback.stop(id) } },
    )
}

@Composable
internal fun EnvironmentReplayPanel(
    title: String,
    detail: String,
    action: String? = null,
    enabled: Boolean = true,
    active: Boolean = false,
    onAction: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (active) colors.tertiaryContainer else colors.surfaceContainer,
        contentColor = if (active) colors.onTertiaryContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            if (action != null) {
                if (active) TextButton(enabled = enabled, onClick = onAction) { Text(action) }
                else Button(enabled = enabled, onClick = onAction) { Text(action) }
            }
        }
    }
}

@Composable
internal fun environmentReplayCoverage(replay: EnvironmentReplay): String {
    val resources = LocalResources.current
    val profile = replay.profile
    val sources = buildList {
        if (replay.location != null) add(R.string.environment_gps)
        if (replay.satellites != null) add(R.string.environment_satellites)
        if (replay.gnssMeasurements != null) add(R.string.environment_gnss_raw)
        if (replay.bluetooth != null) add(R.string.environment_ble)
        if (replay.wifi != null) add(R.string.environment_wifi)
        if (replay.cell != null || profile.disableCellLocation) add(R.string.environment_cells)
        if (replay.replaysCarrier) add(R.string.environment_carriers)
        if (profile.batteryLevel != null) add(R.string.environment_battery)
    }
    return stringResource(R.string.environment_replay_coverage, sources.joinToString(" · ") { resources.getString(it) })
}
