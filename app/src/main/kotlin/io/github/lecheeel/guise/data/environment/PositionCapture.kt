package io.github.lecheeel.guise.data.environment

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssMeasurementRequest
import android.location.GnssMeasurementsEvent
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationManagerCompat
import io.github.lecheeel.guise.hook.profile.GnssEpoch
import io.github.lecheeel.guise.hook.profile.GnssSignalObservation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicReference

@SuppressLint("MissingPermission")
internal class PositionCapture(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())

    suspend fun fix(awaitGnss: suspend () -> Unit): EnvironmentReading<GpsFix> = read { manager ->
        val started = SystemClock.elapsedRealtimeNanos()
        val location = CompletableDeferred<Location?>()
        val listener = object : LocationListener {
            override fun onLocationChanged(value: Location) { location.complete(value) }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) { location.complete(null) }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, handler.looper)
        val fix = try {
            val firstFix = withTimeoutOrNull(CAPTURE_MILLIS) { location.await() }
            // A cached or early fix can arrive before the receiver produces any measurements.
            awaitGnss()
            firstFix
        } finally {
            manager.removeUpdates(listener)
        }
        if (fix == null) EnvironmentReading(
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) ReadingStatus.TIMED_OUT else ReadingStatus.DISABLED,
        )
        else EnvironmentReading(
            if (fix.elapsedRealtimeNanos >= started) ReadingStatus.CAPTURED else ReadingStatus.CACHED,
            GpsFix(
                fix.latitude, fix.longitude,
                fix.accuracy.takeIf { fix.hasAccuracy() && it.isFinite() },
                fix.altitude.takeIf { fix.hasAltitude() && it.isFinite() },
                fix.speed.takeIf { fix.hasSpeed() && it.isFinite() },
                fix.bearing.takeIf { fix.hasBearing() && it.isFinite() },
                fix.time, fix.elapsedRealtimeNanos, LocationCompat.isMock(fix),
            ),
        )
    }

    suspend fun satellites(): EnvironmentReading<List<SatelliteObservation>> = read { manager ->
        val frame = CompletableDeferred<List<SatelliteObservation>>()
        val latest = AtomicReference<List<SatelliteObservation>?>()
        val callback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                if (frame.isCompleted) return
                if (status.satelliteCount == 0) {
                    latest.compareAndSet(null, emptyList())
                    return
                }
                val observations = List(status.satelliteCount.coerceAtMost(MAX_SIGNALS)) { index ->
                    SatelliteObservation(
                        status.getConstellationType(index),
                        status.getSvid(index),
                        status.getCn0DbHz(index).takeIf { it.isFinite() },
                        status.getElevationDegrees(index).takeIf { it.isFinite() },
                        status.getAzimuthDegrees(index).takeIf { it.isFinite() },
                        status.usedInFix(index),
                        if (status.hasCarrierFrequencyHz(index)) status.getCarrierFrequencyHz(index).takeIf { it.isFinite() } else null,
                        status.hasEphemerisData(index),
                        status.hasAlmanacData(index),
                        if (Build.VERSION.SDK_INT >= 30 && status.hasBasebandCn0DbHz(index)) {
                            status.getBasebandCn0DbHz(index).takeIf { it.isFinite() }
                        } else null,
                    )
                }
                latest.set(observations)
                if (observations.any { it.usedInFix || (it.cn0DbHz ?: 0f) > 0f }) frame.complete(observations)
            }
        }
        if (!manager.registerGnssStatusCallback(callback, handler)) return@read EnvironmentReading(ReadingStatus.UNSUPPORTED)
        try {
            (withTimeoutOrNull(CAPTURE_MILLIS) { frame.await() } ?: latest.get())
                ?.let { if (it.isEmpty()) EnvironmentReading(ReadingStatus.EMPTY) else EnvironmentReading(ReadingStatus.CAPTURED, it) }
                ?: EnvironmentReading(ReadingStatus.TIMED_OUT)
        } finally {
            manager.unregisterGnssStatusCallback(callback)
        }
    }

    suspend fun measurements(): EnvironmentReading<GnssEpoch> = read { manager ->
        val epoch = CompletableDeferred<GnssEpoch>()
        val unavailable = CompletableDeferred<ReadingStatus>()
        val callback = object : GnssMeasurementsEvent.Callback() {
            override fun onGnssMeasurementsReceived(event: GnssMeasurementsEvent) {
                if (event.measurements.isEmpty() || epoch.isCompleted) return
                val clock = event.clock
                epoch.complete(GnssEpoch(
                    clock.timeNanos,
                    if (clock.hasFullBiasNanos()) clock.fullBiasNanos else null,
                    if (clock.hasBiasNanos()) clock.biasNanos.takeIf { it.isFinite() } else null,
                    clock.hardwareClockDiscontinuityCount,
                    event.measurements.take(MAX_SIGNALS).map { measurement ->
                        GnssSignalObservation(
                            measurement.constellationType,
                            measurement.svid,
                            measurement.state,
                            measurement.timeOffsetNanos.takeIf { it.isFinite() },
                            measurement.receivedSvTimeNanos,
                            measurement.receivedSvTimeUncertaintyNanos,
                            measurement.cn0DbHz.takeIf { it.isFinite() },
                            measurement.pseudorangeRateMetersPerSecond.takeIf { it.isFinite() },
                            if (measurement.hasCarrierFrequencyHz()) measurement.carrierFrequencyHz.takeIf { it.isFinite() } else null,
                            pseudorangeRateUncertaintyMetersPerSecond = measurement.pseudorangeRateUncertaintyMetersPerSecond.takeIf { it.isFinite() },
                            accumulatedDeltaRangeState = measurement.accumulatedDeltaRangeState,
                            accumulatedDeltaRangeMeters = measurement.accumulatedDeltaRangeMeters.takeIf { it.isFinite() },
                            accumulatedDeltaRangeUncertaintyMeters = measurement.accumulatedDeltaRangeUncertaintyMeters.takeIf { it.isFinite() },
                            multipathIndicator = measurement.multipathIndicator,
                            basebandCn0DbHz = if (Build.VERSION.SDK_INT >= 30 && measurement.hasBasebandCn0DbHz()) {
                                measurement.basebandCn0DbHz.takeIf { it.isFinite() }
                            } else null,
                            codeType = if (Build.VERSION.SDK_INT >= 29 && measurement.hasCodeType()) measurement.codeType else null,
                            snrDb = if (measurement.hasSnrInDb()) measurement.snrInDb.takeIf { it.isFinite() } else null,
                            automaticGainControlDb = if (Build.VERSION.SDK_INT >= 26 && measurement.hasAutomaticGainControlLevelDb()) {
                                measurement.automaticGainControlLevelDb.takeIf { it.isFinite() }
                            } else null,
                        )
                    },
                    timeUncertaintyNanos = if (clock.hasTimeUncertaintyNanos()) clock.timeUncertaintyNanos.takeIf { it.isFinite() } else null,
                    biasUncertaintyNanos = if (clock.hasBiasUncertaintyNanos()) clock.biasUncertaintyNanos.takeIf { it.isFinite() } else null,
                    driftNanosPerSecond = if (clock.hasDriftNanosPerSecond()) clock.driftNanosPerSecond.takeIf { it.isFinite() } else null,
                    driftUncertaintyNanosPerSecond = if (clock.hasDriftUncertaintyNanosPerSecond()) {
                        clock.driftUncertaintyNanosPerSecond.takeIf { it.isFinite() }
                    } else null,
                    elapsedRealtimeNanos = if (Build.VERSION.SDK_INT >= 29 && clock.hasElapsedRealtimeNanos()) clock.elapsedRealtimeNanos else null,
                    elapsedRealtimeUncertaintyNanos = if (Build.VERSION.SDK_INT >= 29 && clock.hasElapsedRealtimeUncertaintyNanos()) {
                        clock.elapsedRealtimeUncertaintyNanos.takeIf { it.isFinite() }
                    } else null,
                    leapSecond = if (clock.hasLeapSecond()) clock.leapSecond else null,
                    fullTracking = if (Build.VERSION.SDK_INT >= 34 && event.hasIsFullTracking()) event.isFullTracking else null,
                ))
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onStatusChanged(status: Int) {
                when (status) {
                    STATUS_NOT_SUPPORTED -> unavailable.complete(ReadingStatus.UNSUPPORTED)
                    STATUS_LOCATION_DISABLED -> unavailable.complete(ReadingStatus.DISABLED)
                }
            }
        }
        val registered = if (Build.VERSION.SDK_INT >= 31) {
            val request = GnssMeasurementRequest.Builder().setFullTracking(true).build()
            manager.registerGnssMeasurementsCallback(request, ContextCompat.getMainExecutor(context), callback)
        } else LocationManagerCompat.registerGnssMeasurementsCallback(manager, callback, handler)
        if (!registered) return@read EnvironmentReading(ReadingStatus.UNSUPPORTED)
        try {
            withTimeoutOrNull(CAPTURE_MILLIS) {
                select {
                    epoch.onAwait { EnvironmentReading(ReadingStatus.CAPTURED, it) }
                    unavailable.onAwait { EnvironmentReading(it) }
                }
            } ?: EnvironmentReading(ReadingStatus.TIMED_OUT)
        } finally {
            if (Build.VERSION.SDK_INT >= 31) manager.unregisterGnssMeasurementsCallback(callback)
            else LocationManagerCompat.unregisterGnssMeasurementsCallback(manager, callback)
        }
    }

    private suspend fun <T> read(block: suspend (LocationManager) -> EnvironmentReading<T>): EnvironmentReading<T> =
        captureReading {
            if (!context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                return@captureReading EnvironmentReading(ReadingStatus.PERMISSION_REQUIRED)
            }
            val manager = context.getSystemService(LocationManager::class.java)
                ?: return@captureReading EnvironmentReading(ReadingStatus.UNSUPPORTED)
            if (LocationManager.GPS_PROVIDER !in manager.allProviders) {
                return@captureReading EnvironmentReading(ReadingStatus.UNSUPPORTED)
            }
            if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                return@captureReading EnvironmentReading(ReadingStatus.DISABLED)
            }
            block(manager)
        }

    private companion object {
        const val CAPTURE_MILLIS = 15_000L
        const val MAX_SIGNALS = 192
    }
}
