package io.github.lecheeel.guise.data.environment

import io.github.lecheeel.guise.hook.profile.GnssEpoch
import kotlinx.serialization.Serializable

internal const val ENVIRONMENT_SCHEMA_VERSION = 1

@Serializable
internal data class EnvironmentSnapshot(
    val startedAtMillis: Long,
    val finishedAtMillis: Long,
    val wifi: EnvironmentReading<List<WifiObservation>>,
    val gps: EnvironmentReading<GpsFix>,
    val satellites: EnvironmentReading<List<SatelliteObservation>>,
    val gnssMeasurements: EnvironmentReading<GnssEpoch>,
    val bluetooth: EnvironmentReading<List<BleObservation>>,
    val cells: EnvironmentReading<List<CellObservation>>,
    val carriers: EnvironmentReading<List<CarrierObservation>>,
    val schemaVersion: Int = ENVIRONMENT_SCHEMA_VERSION,
    val battery: EnvironmentReading<Int>? = null,
) {
    val batteryPercent: Int? get() = battery?.usable()?.takeIf { it in 0..100 }
}

@Serializable
internal enum class ReadingStatus {
    CAPTURED, CACHED, EMPTY, PERMISSION_REQUIRED, DISABLED, UNSUPPORTED, TIMED_OUT, UNAVAILABLE
}

@Serializable
internal data class EnvironmentReading<T>(
    val status: ReadingStatus,
    val data: T? = null,
)

internal fun <T> EnvironmentReading<T>.usable(): T? =
    data?.takeIf { status == ReadingStatus.CAPTURED || status == ReadingStatus.CACHED }

@Serializable
internal data class WifiObservation(
    val ssid: String?,
    val bssid: String,
    val frequencyMhz: Int,
    val rssiDbm: Int,
    val capabilities: String?,
    val elapsedRealtimeMicros: Long,
)

@Serializable
internal data class GpsFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val altitudeMeters: Double?,
    val speedMetersPerSecond: Float?,
    val bearingDegrees: Float?,
    val timeMillis: Long,
    val elapsedRealtimeNanos: Long,
    val mock: Boolean,
)

@Serializable
internal data class SatelliteObservation(
    val constellation: Int,
    val svid: Int,
    val cn0DbHz: Float?,
    val elevationDegrees: Float?,
    val azimuthDegrees: Float?,
    val usedInFix: Boolean,
    val carrierFrequencyHz: Float?,
    val hasEphemeris: Boolean? = null,
    val hasAlmanac: Boolean? = null,
    val basebandCn0DbHz: Float? = null,
)

@Serializable
internal data class CellObservation(
    val radio: String,
    val subscriptionId: Int?,
    val registered: Boolean,
    val mcc: String?,
    val mnc: String?,
    val cellId: Long?,
    val areaCode: Int?,
    val physicalId: Int?,
    val channel: Int?,
    val bands: List<Int>,
    val signalDbm: Int?,
    val signalLevel: Int,
    val elapsedRealtimeNanos: Long,
    val cached: Boolean,
    val systemId: Int? = null,
)

@Serializable
internal data class CarrierObservation(
    val subscriptionId: Int?,
    val slot: Int?,
    val simOperator: String?,
    val simName: String?,
    val simCountryIso: String?,
    val simState: Int?,
    val networkOperator: String?,
    val networkName: String?,
    val networkCountryIso: String?,
    val dataNetworkType: Int?,
    val voiceNetworkType: Int?,
    val roaming: Boolean?,
)

@Serializable
internal data class BleObservation(
    val address: String,
    val advertisedName: String?,
    val rssiDbm: Int,
    val txPowerDbm: Int?,
    val connectable: Boolean,
    val serviceUuids: List<String>,
    val manufacturerData: Map<Int, String>,
    val serviceData: Map<String, String>,
    val elapsedRealtimeNanos: Long,
    val beacon: BeaconObservation?,
    val advertisementHex: String? = null,
    val legacy: Boolean = true,
    val primaryPhy: Int = 1,
    val secondaryPhy: Int = 0,
    val advertisingSid: Int = 255,
    val periodicAdvertisingInterval: Int = 0,
    val addressType: Int? = null,
    val dataStatus: Int = 0,
)

@Serializable
internal data class BeaconObservation(
    val format: String,
    val identifier: String,
    val major: Int? = null,
    val minor: Int? = null,
    val calibratedPowerDbm: Int? = null,
)
