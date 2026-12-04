package io.github.lecheeel.guise.hook.hooker.device

import android.location.GnssMeasurementsEvent
import android.os.SystemClock
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.concurrent.atomic.AtomicLong

internal class DeviceGnssMeasurementsHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    private val lastDelivery = AtomicLong()
    private val fallback = ThreadLocal<GnssMeasurementsEvent>()

    fun install() {
        val native = "com.android.server.location.gnss.hal.GnssNative"
        val report = runtime.methods(native, "reportMeasurementData")
            .firstOrNull { it.parameterTypes.singleOrNull() == GnssMeasurementsEvent::class.java }
            ?.apply { isAccessible = true } ?: return

        val attached = runtime.around(report) { chain ->
            val replay = source.configuration.gnssMeasurements
            val queuedFallback = fallback.get()
            if (queuedFallback != null && queuedFallback !== replay) return@around null
            if (replay == null) return@around chain.proceed()
            lastDelivery.set(SystemClock.elapsedRealtime())
            chain.proceed(arrayOf(replay))
        }
        if (!attached) return

        // Some receivers report satellite status while their raw stream is idle. Use that cadence
        // to send the recorded epoch through Android's original, permission-checked dispatch path.
        runtime.after(native, "reportSvStatus") { original, chain ->
            val replay = source.configuration.gnssMeasurements ?: return@after original
            val now = SystemClock.elapsedRealtime()
            val previous = lastDelivery.get()
            if (now - previous >= IDLE_MILLIS && lastDelivery.compareAndSet(previous, now) &&
                source.configuration.gnssMeasurements === replay
            ) {
                fallback.set(replay)
                try {
                    report.invoke(chain.thisObject, replay)
                } finally {
                    fallback.remove()
                }
            }
            original
        }
    }

    private companion object {
        const val IDLE_MILLIS = 1_500L
    }
}
