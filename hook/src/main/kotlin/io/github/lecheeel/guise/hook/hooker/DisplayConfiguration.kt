package io.github.lecheeel.guise.hook.hooker

import android.content.res.Configuration
import android.util.DisplayMetrics
import kotlin.math.roundToInt

internal class DisplayConfiguration(
    private val densityDpi: Int?,
    private val fontScale: Float?,
    private val applyFontConverter: ((DisplayMetrics) -> Unit)?,
) {
    fun apply(configuration: Configuration) {
        densityDpi?.let { requested ->
            val original = configuration.densityDpi
            if (original > 0 && original != requested) {
                fun Int.rescaleDp() = if (this > 0) (toFloat() * original / requested).roundToInt().coerceAtLeast(1) else this
                configuration.screenWidthDp = configuration.screenWidthDp.rescaleDp()
                configuration.screenHeightDp = configuration.screenHeightDp.rescaleDp()
                configuration.smallestScreenWidthDp = configuration.smallestScreenWidthDp.rescaleDp()
            }
            configuration.densityDpi = requested
        }
        fontScale?.let { configuration.fontScale = it }
    }

    fun copyMetrics(metrics: DisplayMetrics): DisplayMetrics {
        if (fontScale == null && densityDpi == metrics.densityDpi) return metrics
        return DisplayMetrics().apply {
            setTo(metrics)
            applyMetrics(this)
        }
    }

    @Suppress("DEPRECATION")
    fun applyMetrics(metrics: DisplayMetrics) {
        val inheritedScale = (metrics.scaledDensity / metrics.density).takeIf { it.isFinite() && it > 0f } ?: 1f
        densityDpi?.let {
            metrics.densityDpi = it
            metrics.density = it / DisplayMetrics.DENSITY_DEFAULT.toFloat()
        }
        metrics.scaledDensity = metrics.density * (fontScale ?: inheritedScale)
        applyFontConverter?.invoke(metrics)
    }
}
