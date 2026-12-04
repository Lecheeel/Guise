package io.github.lecheeel.guise.data.environment

import android.location.GnssStatus
import io.github.lecheeel.guise.hook.profile.GnssEpoch
import io.github.lecheeel.guise.hook.profile.GnssSignalObservation

internal fun GnssEpoch.forReplay(): GnssEpoch? {
    if (receiverTimeNanos == Long.MIN_VALUE || hardwareClockDiscontinuityCount < 0) return null
    val measurements = signals.asSequence().mapNotNull(GnssSignalObservation::forReplay).take(192).toList()
    if (measurements.isEmpty()) return null
    return copy(
        fullBiasNanos = fullBiasNanos?.takeUnless { it == Long.MIN_VALUE },
        biasNanos = biasNanos.finite(),
        signals = measurements,
        timeUncertaintyNanos = timeUncertaintyNanos.uncertainty(),
        biasUncertaintyNanos = biasUncertaintyNanos.uncertainty(),
        driftNanosPerSecond = driftNanosPerSecond.finite(),
        driftUncertaintyNanosPerSecond = driftUncertaintyNanosPerSecond.uncertainty(),
        elapsedRealtimeNanos = elapsedRealtimeNanos?.takeIf { it >= 0 },
        elapsedRealtimeUncertaintyNanos = elapsedRealtimeUncertaintyNanos.uncertainty(),
        leapSecond = leapSecond?.takeIf { it in -128..127 },
    )
}

private fun GnssSignalObservation.forReplay(): GnssSignalObservation? {
    if (constellation !in GnssStatus.CONSTELLATION_UNKNOWN..GnssStatus.CONSTELLATION_IRNSS ||
        svid !in 1..4095 || state < 0 || receivedSvTimeNanos < 0 || receivedSvTimeUncertaintyNanos < 0) return null
    val offset = timeOffsetNanos.finite() ?: return null
    val cn0 = cn0DbHz?.takeIf { it in 0.0..63.0 } ?: return null
    val rate = pseudorangeRateMetersPerSecond.finite() ?: return null
    val delta = accumulatedDeltaRangeMeters.finite()
    val deltaUncertainty = accumulatedDeltaRangeUncertaintyMeters.uncertainty()
    return copy(
        timeOffsetNanos = offset,
        cn0DbHz = cn0,
        pseudorangeRateMetersPerSecond = rate,
        carrierFrequencyHz = carrierFrequencyHz?.takeIf { it.isFinite() && it > 0f },
        pseudorangeRateUncertaintyMetersPerSecond = pseudorangeRateUncertaintyMetersPerSecond.uncertainty(),
        accumulatedDeltaRangeState = accumulatedDeltaRangeState?.takeIf { it >= 0 && delta != null && deltaUncertainty != null },
        accumulatedDeltaRangeMeters = delta,
        accumulatedDeltaRangeUncertaintyMeters = deltaUncertainty,
        multipathIndicator = multipathIndicator?.takeIf { it in 0..2 },
        basebandCn0DbHz = basebandCn0DbHz?.takeIf { it in 0.0..63.0 },
        codeType = codeType?.takeIf { it.length in 1..20 && it.all { character -> character in ' '..'~' } },
        snrDb = snrDb.finite(),
        automaticGainControlDb = automaticGainControlDb.finite(),
    )
}

private fun Double?.finite() = this?.takeIf(Double::isFinite)
private fun Double?.uncertainty() = finite()?.takeIf { it >= 0.0 }
