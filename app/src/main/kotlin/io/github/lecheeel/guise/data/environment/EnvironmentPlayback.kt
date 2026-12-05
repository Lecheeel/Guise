package io.github.lecheeel.guise.data.environment

import android.content.pm.PackageManager
import android.location.GnssStatus
import android.os.Build
import android.telephony.TelephonyManager
import io.github.lecheeel.guise.client.FrameworkClient
import io.github.lecheeel.guise.client.PendingScopeRequests
import io.github.lecheeel.guise.client.ProfileApplyStatus
import io.github.lecheeel.guise.client.bluetoothScopePackages
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ReplayCell
import io.github.lecheeel.guise.hook.profile.ReplayLocation
import io.github.lecheeel.guise.hook.profile.ReplaySatellite
import io.github.lecheeel.guise.hook.profile.ReplayWifi
import io.github.lecheeel.guise.hook.store.ModuleStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

internal class EnvironmentPlayback(
    private val records: EnvironmentStore,
    private val store: ModuleStore.Hooker,
    private val packageManager: PackageManager,
    private val scopes: PendingScopeRequests,
) {
    private val mutation = Mutex()
    private val telephony = packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    private val wifi = packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)
    private val gnss = packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
    private val bluetooth by lazy { packageManager.bluetoothScopePackages().isNotEmpty() }
    val configuration get() = store.configuration

    fun preview(id: String, snapshot: EnvironmentSnapshot): EnvironmentReplay? = snapshot.replay(
        id,
        locationSupported = Build.VERSION.SDK_INT >= 31,
        wifiSupported = Build.VERSION.SDK_INT >= 31 && wifi,
        cellsSupported = Build.VERSION.SDK_INT >= 30 && telephony,
        carrierSupported = telephony,
        satellitesSupported = Build.VERSION.SDK_INT >= 31 && gnss,
        rawGnssSupported = Build.VERSION.SDK_INT >= 33 && gnss,
        bluetoothSupported = bluetooth,
        batterySupported = Build.VERSION.SDK_INT >= 31,
    )

    suspend fun start(id: String): ProfileApplyStatus = mutation.withLock {
        val replay = requireNotNull(preview(id, records.read(id))) { "No supported readings for replay" }
        withContext(NonCancellable) {
            val status = FrameworkClient.saveAppSettings(store, packageManager) {
                store.updateConfiguration {
                    val previous = it.environmentReplay
                    val sessionId = previous?.sessionId ?: previous?.recordId ?: UUID.randomUUID().toString()
                    it.copy(environmentReplay = replay.copy(sessionId = sessionId))
                }
            }
            scopes.onFrameworkAvailable()
            status
        }
    }

    suspend fun stop(id: String): ProfileApplyStatus = mutation.withLock {
        if (store.configuration.value.environmentReplay?.recordId != id) return@withLock ProfileApplyStatus.SAVED
        withContext(NonCancellable) {
            val status = FrameworkClient.saveAppSettings(store, packageManager) {
                store.updateConfiguration { it.copy(environmentReplay = null) }
            }
            scopes.onFrameworkAvailable()
            status
        }
    }

    suspend fun delete(id: String) = mutation.withLock {
        check(store.configuration.value.environmentReplay?.recordId != id) { "Stop replay before deleting this record" }
        records.delete(id)
    }
}

internal fun EnvironmentSnapshot.replay(
    id: String,
    locationSupported: Boolean,
    wifiSupported: Boolean,
    cellsSupported: Boolean,
    carrierSupported: Boolean,
    satellitesSupported: Boolean = locationSupported,
    rawGnssSupported: Boolean = satellitesSupported,
    bluetoothSupported: Boolean = false,
    batterySupported: Boolean = false,
): EnvironmentReplay? {
    if (schemaVersion != ENVIRONMENT_SCHEMA_VERSION) return null
    val fix = gps.usable()?.takeIf { locationSupported && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
    val scans = if (wifiSupported) when (wifi.status) {
        ReadingStatus.EMPTY -> emptyList()
        else -> wifi.usable()?.asSequence()?.mapNotNull(WifiObservation::replay)
            ?.distinctBy { it.bssid }?.take(128)?.toList()?.takeIf { it.isNotEmpty() }
    } else null
    val satelliteFrame = if (satellitesSupported) when (satellites.status) {
        ReadingStatus.EMPTY -> emptyList()
        else -> satellites.usable()?.asSequence()?.mapNotNull(SatelliteObservation::replay)
            ?.take(192)?.toList()?.takeIf { it.isNotEmpty() }
    } else null
    val rawMeasurements = if (rawGnssSupported) gnssMeasurements.usable()?.forReplay() else null
    val advertisements = if (bluetoothSupported) bluetooth.bluetoothReplay() else null
    // The existing telephony overlay supports the first slot and registered NR, LTE, and 3G/2G identities.
    val carrier = carriers.usable()?.firstOrNull { carrierSupported && (it.slot == 0 || it.slot == null) }
    val cell = cells.usable()?.firstOrNull {
        cellsSupported && it.registered && (it.subscriptionId == null || carrier == null || it.subscriptionId == carrier.subscriptionId) &&
            it.hasSupportedIdentity()
    }
    val profile = HookProfiles(
        latitude = fix?.latitude,
        longitude = fix?.longitude,
        cid = cell?.cellId,
        lac = cell?.areaCode,
        pci = cell?.physicalId?.takeIf { cell.radio == "LTE" || cell.radio == "NR" },
        disableCellLocation = cellsSupported && cells.status == ReadingStatus.EMPTY,
        simOperator = carrier?.simOperator.validOperator(),
        simOperatorName = carrier?.simName.validCarrierName(),
        simCountryIso = carrier?.simCountryIso.validCountry(),
        networkOperator = carrier?.networkOperator.validOperator(),
        networkOperatorName = carrier?.networkName.validCarrierName(),
        networkCountryIso = carrier?.networkCountryIso.validCountry(),
        mobileNetType = carrier?.dataNetworkType?.takeIf { it in TelephonyManager.NETWORK_TYPE_GPRS..TelephonyManager.NETWORK_TYPE_NR },
        batteryLevel = batteryPercent?.takeIf { batterySupported },
    )
    if (!profile.isAvailable && scans == null && cell == null && satelliteFrame == null &&
        rawMeasurements == null && advertisements == null) return null
    return EnvironmentReplay(
        recordId = id,
        recordedAt = startedAtMillis,
        profile = profile,
        location = fix?.let {
            ReplayLocation(
                accuracyMeters = it.accuracyMeters?.takeIf { value -> value.isFinite() && value >= 0f },
                altitudeMeters = it.altitudeMeters?.takeIf(Double::isFinite),
                speedMetersPerSecond = it.speedMetersPerSecond?.takeIf { value -> value.isFinite() && value >= 0f },
                bearingDegrees = it.bearingDegrees?.takeIf { value -> value >= 0f && value < 360f },
            )
        },
        wifi = scans,
        cell = cell?.let { ReplayCell(it.radio, (it.mcc.orEmpty() + it.mnc.orEmpty()).validOperator()) },
        satellites = satelliteFrame,
        gnssMeasurements = rawMeasurements,
        bluetooth = advertisements,
    )
}

private fun SatelliteObservation.replay(): ReplaySatellite? {
    if (constellation !in GnssStatus.CONSTELLATION_UNKNOWN..GnssStatus.CONSTELLATION_IRNSS || svid !in 1..4095) return null
    val cn0 = cn0DbHz?.takeIf { it in 0f..63f } ?: return null
    val elevation = elevationDegrees?.takeIf { it in -90f..90f } ?: return null
    val azimuth = azimuthDegrees?.takeIf { it >= 0f && it < 360f } ?: return null
    return ReplaySatellite(
        constellation = constellation,
        svid = svid,
        cn0DbHz = cn0,
        elevationDegrees = elevation,
        azimuthDegrees = azimuth,
        usedInFix = usedInFix,
        carrierFrequencyHz = carrierFrequencyHz?.takeIf { it.isFinite() && it > 0f },
        hasEphemeris = hasEphemeris == true,
        hasAlmanac = hasAlmanac == true,
        basebandCn0DbHz = basebandCn0DbHz?.takeIf { it in 0f..63f },
    )
}

private fun CellObservation.hasSupportedIdentity(): Boolean {
    val maximumId = when (radio) {
        "NR" -> 0xFFFFFFFFFL
        "LTE", "WCDMA", "TD-SCDMA" -> 0xFFFFFFFL
        "GSM" -> 0xFFFFL
        else -> return false
    }
    val maximumArea = if (radio == "NR") 0xFFFFFF else 0xFFFF
    return (cellId == null || cellId in 0..maximumId) && (areaCode == null || areaCode in 0..maximumArea) &&
        (cellId != null || areaCode != null || physicalId != null &&
            (radio == "NR" && physicalId in 0..1007 || radio == "LTE" && physicalId in 0..503))
}

private val BSSID = Regex("(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")
private fun WifiObservation.replay(): ReplayWifi? {
    val address = bssid.lowercase(Locale.ROOT)
    if (!BSSID.matches(address) || address in setOf("00:00:00:00:00:00", "02:00:00:00:00:00", "ff:ff:ff:ff:ff:ff") ||
        frequencyMhz !in 1..71_000 || rssiDbm !in -127..0) return null
    return ReplayWifi(
        ssid?.takeIf { it.isNotBlank() && it.toByteArray().size <= 32 },
        address, frequencyMhz, rssiDbm, capabilities.orEmpty().take(512),
    )
}

private fun String?.validOperator() = this?.takeIf { it.length in 5..6 && it.all { digit -> digit in '0'..'9' } }
private fun String?.validCarrierName() = this?.takeIf { it.isNotBlank() && '\u0000' !in it && it.toByteArray().size <= 64 }
private fun String?.validCountry() = this?.lowercase(Locale.ROOT)?.takeIf { it.length == 2 && it.all { letter -> letter in 'a'..'z' } }
