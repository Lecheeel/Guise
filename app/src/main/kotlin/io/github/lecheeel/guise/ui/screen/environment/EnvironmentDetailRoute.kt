package io.github.lecheeel.guise.ui.screen.environment

import android.location.GnssStatus
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.environment.EnvironmentPlayback
import io.github.lecheeel.guise.data.environment.EnvironmentSnapshot
import io.github.lecheeel.guise.data.environment.EnvironmentStore
import io.github.lecheeel.guise.data.environment.ReadingStatus
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.ui.LocalNavHostController
import io.github.lecheeel.guise.ui.LocalSnackBarHostState
import io.github.lecheeel.guise.ui.compontent.ArrowBackButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnvironmentDetailRoute(recordId: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val store = koinInject<EnvironmentStore>()
    val playback = koinInject<EnvironmentPlayback>()
    val configuration by playback.configuration.collectAsStateWithLifecycle()
    val actions = rememberEnvironmentReplayActions(playback)
    val nav = LocalNavHostController.current
    val snackbar = LocalSnackBarHostState.current
    val scope = rememberCoroutineScope()
    var snapshot by remember(recordId) { mutableStateOf<EnvironmentSnapshot?>(null) }
    var failed by remember(recordId) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmReplay by rememberSaveable { mutableStateOf(false) }
    val preview = remember(snapshot, recordId) { snapshot?.let { playback.preview(recordId, it) } }
    val active = configuration.environmentReplay?.recordId == recordId
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            try {
                store.writeExport(recordId) { context.contentResolver.openOutputStream(uri, "wt") }
                snackbar.showSnackbar(resources.getString(R.string.environment_exported))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                snackbar.showSnackbar(resources.getString(R.string.environment_export_failed))
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(store, recordId) {
        try {
            snapshot = store.read(recordId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.environment_result)) },
            navigationIcon = { ArrowBackButton() },
            actions = {
                IconButton(
                    onClick = { export.launch("guise-environment-${snapshot?.startedAtMillis}.json") },
                    enabled = snapshot != null && !busy && !actions.busy,
                ) { Icon(Icons.Outlined.FileDownload, stringResource(R.string.environment_export)) }
                IconButton(
                    onClick = { confirmDelete = true },
                    enabled = snapshot != null && !active && !busy && !actions.busy,
                ) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.environment_delete)) }
            },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val data = snapshot
            when {
                data != null -> EnvironmentReadings(data, Modifier.widthIn(max = 680.dp)) {
                    val coverage = preview?.let { replayCoverage(it) }
                    EnvironmentReplayPanel(
                        title = stringResource(if (active) R.string.environment_replay_active else R.string.environment_replay_title),
                        detail = coverage ?: stringResource(R.string.environment_replay_unavailable),
                        action = when {
                            active -> stringResource(R.string.environment_replay_stop)
                            preview != null -> stringResource(R.string.environment_replay_start)
                            else -> null
                        },
                        enabled = !busy && !actions.busy,
                        active = active,
                        onAction = { if (active) actions.stop(recordId) else confirmReplay = true },
                    )
                }
                failed -> Text(stringResource(R.string.environment_read_failed), Modifier.padding(20.dp))
                else -> CircularProgressIndicator(Modifier.padding(20.dp))
            }
        }
    }
    if (confirmReplay && preview != null) AlertDialog(
        onDismissRequest = { confirmReplay = false },
        title = { Text(stringResource(R.string.environment_replay_start)) },
        text = { Text(stringResource(R.string.environment_replay_confirm)) },
        dismissButton = { TextButton(onClick = { confirmReplay = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = {
                confirmReplay = false
                actions.start(recordId)
            }) { Text(stringResource(R.string.confirm)) }
        },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.environment_delete)) },
        text = { Text(stringResource(R.string.environment_delete_prompt)) },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                busy = true
                scope.launch {
                    try {
                        playback.delete(recordId)
                        nav.popBackStack()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        snackbar.showSnackbar(resources.getString(R.string.environment_delete_failed))
                    } finally {
                        busy = false
                    }
                }
            }) { Text(stringResource(R.string.confirm)) }
        },
    )
}

@Composable
private fun EnvironmentReadings(snapshot: EnvironmentSnapshot, modifier: Modifier, replay: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val toggle: (String) -> Unit = { expanded = if (expanded == it) null else it }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "date") {
            Text(observationDate(snapshot.startedAtMillis), Modifier.padding(8.dp), style = MaterialTheme.typography.titleMedium)
        }
        item(key = "replay", content = { replay() })
        source("wifi", R.string.environment_wifi, snapshot.wifi.status, snapshot.wifi.data.orEmpty(), expanded, toggle) { wifi ->
            ReadingRow(
                wifi.ssid ?: stringResource(R.string.environment_unnamed_wifi),
                stringResource(R.string.environment_wifi_reading, wifi.bssid, wifi.rssiDbm, wifi.frequencyMhz),
            )
        }
        source("gps", R.string.environment_gps, snapshot.gps.status, listOfNotNull(snapshot.gps.data), expanded, toggle) { fix ->
            ReadingRow(
                String.format(Locale.ROOT, "%.6f, %.6f", fix.latitude, fix.longitude),
                listOfNotNull(
                    fix.accuracyMeters?.let { stringResource(R.string.environment_accuracy, it) },
                    fix.altitudeMeters?.let { stringResource(R.string.environment_altitude, it) },
                    observationDate(fix.timeMillis),
                    stringResource(R.string.environment_mock_fix).takeIf { fix.mock },
                ).joinToString(" · "),
            )
        }
        source("satellites", R.string.environment_satellites, snapshot.satellites.status,
            snapshot.satellites.data.orEmpty(), expanded, toggle) { satellite ->
            ReadingRow(
                "${constellation(satellite.constellation)} · SVID ${satellite.svid}",
                listOfNotNull(
                    satellite.cn0DbHz?.let { stringResource(R.string.environment_cn0, it) },
                    stringResource(R.string.environment_satellite_used).takeIf { satellite.usedInFix },
                ).joinToString(" · "),
            )
        }
        source("gnss", R.string.environment_gnss_raw, snapshot.gnssMeasurements.status,
            snapshot.gnssMeasurements.data?.signals.orEmpty(), expanded, toggle) { signal ->
            ReadingRow(
                "${constellation(signal.constellation)} · SVID ${signal.svid}",
                listOfNotNull(
                    signal.cn0DbHz?.let { stringResource(R.string.environment_cn0, it) },
                    signal.carrierFrequencyHz?.let { stringResource(R.string.environment_frequency, it / 1_000_000f) },
                ).joinToString(" · "),
            )
        }
        val devices = snapshot.bluetooth.data.orEmpty()
        source("ble", R.string.environment_ble, snapshot.bluetooth.status, devices, expanded, toggle) { device ->
            ReadingRow(
                device.advertisedName ?: device.address,
                listOfNotNull(device.address.takeIf { device.advertisedName != null }, "${device.rssiDbm} dBm").joinToString(" · "),
            )
        }
        val beacons = devices.mapNotNull { device -> device.beacon?.let { it to device.rssiDbm } }
        val beaconStatus = if (beacons.isEmpty() && snapshot.bluetooth.status == ReadingStatus.CAPTURED) {
            ReadingStatus.EMPTY
        } else snapshot.bluetooth.status
        source("beacons", R.string.environment_beacons, beaconStatus, beacons, expanded, toggle) { (beacon, signal) ->
            val numbers = beacon.major?.let { "$it / ${beacon.minor}" }
            ReadingRow(beacon.format, listOfNotNull(beacon.identifier, numbers, "$signal dBm").joinToString(" · "))
        }
        source("cells", R.string.environment_cells, snapshot.cells.status, snapshot.cells.data.orEmpty(), expanded, toggle) { cell ->
            ReadingRow(
                listOfNotNull(
                    cell.radio, operatorCode(cell.mcc, cell.mnc),
                    stringResource(R.string.environment_registered).takeIf { cell.registered },
                ).joinToString(" · "),
                listOfNotNull(
                    cell.cellId?.let { "CID $it" },
                    cell.areaCode?.let { "LAC/TAC $it" },
                    cell.physicalId?.let { stringResource(R.string.environment_physical_id, it) },
                    cell.signalDbm?.let { "$it dBm" },
                ).joinToString(" · "),
            )
        }
        source("carriers", R.string.environment_carriers, snapshot.carriers.status, snapshot.carriers.data.orEmpty(), expanded, toggle) { carrier ->
            ReadingRow(
                carrier.slot?.let { stringResource(R.string.environment_sim_slot, it + 1) }
                    ?: carrier.subscriptionId?.let { stringResource(R.string.environment_sim_subscription, it) }
                    ?: stringResource(R.string.environment_default_sim),
                listOfNotNull(
                    listOfNotNull(carrier.simName?.takeIf { it.isNotBlank() }, carrier.simOperator?.takeIf { it.isNotBlank() },
                        carrier.simCountryIso?.takeIf { it.isNotBlank() }).joinToString(" ").takeIf { it.isNotBlank() },
                    listOfNotNull(carrier.networkName?.takeIf { it.isNotBlank() }, carrier.networkOperator?.takeIf { it.isNotBlank() },
                        carrier.networkCountryIso?.takeIf { it.isNotBlank() }).joinToString(" ").takeIf { it.isNotBlank() },
                    carrier.dataNetworkType?.let(::radioLabel),
                ).distinct().joinToString(" · "),
            )
        }
    }
}

@Composable
private fun replayCoverage(replay: EnvironmentReplay): String {
    val resources = LocalResources.current
    val profile = replay.profile
    val sources = buildList {
        if (replay.location != null) add(R.string.environment_gps)
        if (replay.satellites != null) add(R.string.environment_satellites)
        if (replay.wifi != null) add(R.string.environment_wifi)
        if (replay.cell != null || profile.disableCellLocation) add(R.string.environment_cells)
        if (profile.simOperator != null || profile.simOperatorName != null || profile.simCountryIso != null ||
            profile.networkOperator != null || profile.networkOperatorName != null || profile.networkCountryIso != null ||
            profile.mobileNetType != null
        ) add(R.string.environment_carriers)
    }
    return stringResource(R.string.environment_replay_coverage, sources.joinToString(" · ") { resources.getString(it) })
}

private fun <T> LazyListScope.source(
    key: String,
    @StringRes title: Int,
    status: ReadingStatus,
    values: List<T>,
    expanded: String?,
    toggle: (String) -> Unit,
    row: @Composable (T) -> Unit,
) {
    item(key = key) {
        val message = stringResource(status.label)
        ListItem(
            content = { Text(stringResource(title), style = MaterialTheme.typography.titleMedium) },
            supportingContent = {
                Text(if (values.isEmpty()) message else stringResource(R.string.environment_reading_count, message, values.size))
            },
            trailingContent = {
                if (values.isNotEmpty()) Icon(if (expanded == key) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = if (values.isEmpty()) Modifier else Modifier.clickable { toggle(key) },
        )
    }
    if (expanded == key) itemsIndexed(values, key = { index, _ -> "$key-$index" }) { _, value -> row(value) }
}

@Composable
private fun ReadingRow(title: String, detail: String) {
    ListItem(
        content = { Text(title) },
        supportingContent = { if (detail.isNotEmpty()) Text(detail) },
        modifier = Modifier.padding(start = 8.dp),
    )
}

private val ReadingStatus.label: Int
    @StringRes get() = when (this) {
        ReadingStatus.CAPTURED -> R.string.environment_status_captured
        ReadingStatus.CACHED -> R.string.environment_status_cached
        ReadingStatus.EMPTY -> R.string.environment_status_empty
        ReadingStatus.PERMISSION_REQUIRED -> R.string.environment_status_permission
        ReadingStatus.DISABLED -> R.string.environment_status_disabled
        ReadingStatus.UNSUPPORTED -> R.string.environment_status_unsupported
        ReadingStatus.TIMED_OUT -> R.string.environment_status_timeout
        ReadingStatus.UNAVAILABLE -> R.string.environment_status_unavailable
    }

private fun operatorCode(mcc: String?, mnc: String?): String? =
    listOfNotNull(mcc, mnc).joinToString("-").takeIf { it.isNotEmpty() }

@Suppress("DEPRECATION")
private fun radioLabel(type: Int): String? = when (type) {
    TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
    TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
    TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
    TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
    TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
    TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
    TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
    TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPA+"
    TelephonyManager.NETWORK_TYPE_CDMA -> "CDMA"
    else -> null
}

private fun constellation(type: Int): String = when (type) {
    GnssStatus.CONSTELLATION_GPS -> "GPS"
    GnssStatus.CONSTELLATION_GLONASS -> "GLONASS"
    GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
    GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
    GnssStatus.CONSTELLATION_QZSS -> "QZSS"
    GnssStatus.CONSTELLATION_SBAS -> "SBAS"
    GnssStatus.CONSTELLATION_IRNSS -> "NavIC"
    else -> "GNSS $type"
}
