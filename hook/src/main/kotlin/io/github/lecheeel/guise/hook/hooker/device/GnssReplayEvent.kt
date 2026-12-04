package io.github.lecheeel.guise.hook.hooker.device

import android.location.GnssClock
import android.location.GnssMeasurement
import android.location.GnssMeasurementsEvent
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.GnssEpoch
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

@RequiresApi(33)
internal object GnssReplayEvent {
    private val clockConstructor by lazy { GnssClock::class.java.getDeclaredConstructor().apply { isAccessible = true } }
    private val measurementConstructor by lazy { GnssMeasurement::class.java.getDeclaredConstructor().apply { isAccessible = true } }
    private val setters = ConcurrentHashMap<Pair<Class<*>, String>, Method>()

    fun create(epoch: GnssEpoch): GnssMeasurementsEvent {
        val clock = clockConstructor.newInstance().apply {
            setRecorded("setTimeNanos", epoch.receiverTimeNanos)
            setRecorded("setHardwareClockDiscontinuityCount", epoch.hardwareClockDiscontinuityCount)
            setRecorded("setFullBiasNanos", epoch.fullBiasNanos)
            setRecorded("setBiasNanos", epoch.biasNanos)
            setRecorded("setTimeUncertaintyNanos", epoch.timeUncertaintyNanos)
            setRecorded("setBiasUncertaintyNanos", epoch.biasUncertaintyNanos)
            setRecorded("setDriftNanosPerSecond", epoch.driftNanosPerSecond)
            setRecorded("setDriftUncertaintyNanosPerSecond", epoch.driftUncertaintyNanosPerSecond)
            setRecorded("setElapsedRealtimeNanos", epoch.elapsedRealtimeNanos)
            setRecorded("setElapsedRealtimeUncertaintyNanos", epoch.elapsedRealtimeUncertaintyNanos)
            setRecorded("setLeapSecond", epoch.leapSecond)
        }
        val measurements = epoch.signals.map { signal ->
            measurementConstructor.newInstance().apply {
                setRecorded("setConstellationType", signal.constellation)
                setRecorded("setSvid", signal.svid)
                setRecorded("setState", signal.state)
                setRecorded("setTimeOffsetNanos", signal.timeOffsetNanos)
                setRecorded("setReceivedSvTimeNanos", signal.receivedSvTimeNanos)
                setRecorded("setReceivedSvTimeUncertaintyNanos", signal.receivedSvTimeUncertaintyNanos)
                setRecorded("setCn0DbHz", signal.cn0DbHz)
                setRecorded("setPseudorangeRateMetersPerSecond", signal.pseudorangeRateMetersPerSecond)
                // Older recordings omitted this required uncertainty. Preserve it as unbounded.
                setRecorded("setPseudorangeRateUncertaintyMetersPerSecond",
                    signal.pseudorangeRateUncertaintyMetersPerSecond ?: Double.POSITIVE_INFINITY)
                setRecorded("setCarrierFrequencyHz", signal.carrierFrequencyHz)
                setRecorded("setAccumulatedDeltaRangeState", signal.accumulatedDeltaRangeState)
                setRecorded("setAccumulatedDeltaRangeMeters", signal.accumulatedDeltaRangeMeters)
                setRecorded("setAccumulatedDeltaRangeUncertaintyMeters", signal.accumulatedDeltaRangeUncertaintyMeters)
                setRecorded("setMultipathIndicator", signal.multipathIndicator)
                setRecorded("setBasebandCn0DbHz", signal.basebandCn0DbHz)
                setRecorded("setCodeType", signal.codeType)
                setRecorded("setSnrInDb", signal.snrDb)
                setRecorded("setAutomaticGainControlLevelInDb", signal.automaticGainControlDb)
            }
        }
        return GnssMeasurementsEvent.Builder().setClock(clock).setMeasurements(measurements).apply {
            if (Build.VERSION.SDK_INT >= 34) epoch.fullTracking?.let(::setIsFullTracking)
        }.build()
    }

    private fun Any.setRecorded(name: String, value: Any?) {
        value ?: return
        val method = setters.getOrPut(javaClass to name) {
            javaClass.getMethod(name, value.javaClass.kotlin.javaPrimitiveType ?: value.javaClass)
        }
        method.invoke(this, value)
    }
}
