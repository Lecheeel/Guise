package io.github.lecheeel.guise.hook.profile

import kotlinx.serialization.Serializable

@Serializable
data class GnssEpoch(
    val receiverTimeNanos: Long,
    val fullBiasNanos: Long?,
    val biasNanos: Double?,
    val hardwareClockDiscontinuityCount: Int,
    val signals: List<GnssSignalObservation>,
    val timeUncertaintyNanos: Double? = null,
    val biasUncertaintyNanos: Double? = null,
    val driftNanosPerSecond: Double? = null,
    val driftUncertaintyNanosPerSecond: Double? = null,
    val elapsedRealtimeNanos: Long? = null,
    val elapsedRealtimeUncertaintyNanos: Double? = null,
    val leapSecond: Int? = null,
    val fullTracking: Boolean? = null,
)

@Serializable
data class GnssSignalObservation(
    val constellation: Int,
    val svid: Int,
    val state: Int,
    val timeOffsetNanos: Double?,
    val receivedSvTimeNanos: Long,
    val receivedSvTimeUncertaintyNanos: Long,
    val cn0DbHz: Double?,
    val pseudorangeRateMetersPerSecond: Double?,
    val carrierFrequencyHz: Float?,
    val pseudorangeRateUncertaintyMetersPerSecond: Double? = null,
    val accumulatedDeltaRangeState: Int? = null,
    val accumulatedDeltaRangeMeters: Double? = null,
    val accumulatedDeltaRangeUncertaintyMeters: Double? = null,
    val multipathIndicator: Int? = null,
    val basebandCn0DbHz: Double? = null,
    val codeType: String? = null,
    val snrDb: Double? = null,
    val automaticGainControlDb: Double? = null,
)
