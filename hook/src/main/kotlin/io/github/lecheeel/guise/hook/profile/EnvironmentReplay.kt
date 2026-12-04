package io.github.lecheeel.guise.hook.profile

import kotlinx.serialization.Serializable

@Serializable
data class EnvironmentReplay(
    val recordId: String,
    val recordedAt: Long,
    val profile: HookProfiles,
    val location: ReplayLocation? = null,
    val wifi: List<ReplayWifi>? = null,
    val cell: ReplayCell? = null,
    val satellites: List<ReplaySatellite>? = null,
    val sessionId: String? = null,
    val gnssMeasurements: GnssEpoch? = null,
    val bluetooth: List<ReplayBluetoothAdvertisement>? = null,
)

@Serializable
data class ReplayBluetoothAdvertisement(
    val address: String,
    val rssiDbm: Int,
    val txPowerDbm: Int?,
    val connectable: Boolean,
    val payloadHex: String,
    val legacy: Boolean = true,
    val primaryPhy: Int = 1,
    val secondaryPhy: Int = 0,
    val advertisingSid: Int = 255,
    val periodicAdvertisingInterval: Int = 0,
    val addressType: Int? = null,
    val dataStatus: Int = 0,
)

@Serializable
data class ReplayLocation(
    val accuracyMeters: Float?,
    val altitudeMeters: Double?,
    val speedMetersPerSecond: Float?,
    val bearingDegrees: Float?,
)

@Serializable
data class ReplayWifi(
    val ssid: String?,
    val bssid: String,
    val frequencyMhz: Int,
    val rssiDbm: Int,
    val capabilities: String,
)

@Serializable
data class ReplayCell(val radio: String, val operatorCode: String?)

@Serializable
data class ReplaySatellite(
    val constellation: Int,
    val svid: Int,
    val cn0DbHz: Float,
    val elevationDegrees: Float,
    val azimuthDegrees: Float,
    val usedInFix: Boolean,
    val carrierFrequencyHz: Float?,
    val hasEphemeris: Boolean,
    val hasAlmanac: Boolean,
    val basebandCn0DbHz: Float?,
)
