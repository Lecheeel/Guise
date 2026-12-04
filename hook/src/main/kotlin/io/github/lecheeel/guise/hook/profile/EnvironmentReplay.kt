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
