package io.github.lecheeel.guise.hook.hooker

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.lecheeel.guise.hook.profile.rescaleDisplayDp

internal class DisplayConfiguration(
    private val densityDpi: Int?,
    private val fontScale: Float?,
    private val applyFontConverter: ((DisplayMetrics) -> Unit)?,
) {
    fun changes(configuration: Configuration): Boolean =
        (densityDpi != null && densityDpi != configuration.densityDpi) ||
            (fontScale != null && fontScale != configuration.fontScale)

    fun apply(configuration: Configuration) {
        densityDpi?.let { requested ->
            val original = configuration.densityDpi
            if (original > 0 && original != requested) {
                configuration.screenWidthDp = rescaleDisplayDp(configuration.screenWidthDp, original, requested)
                configuration.screenHeightDp = rescaleDisplayDp(configuration.screenHeightDp, original, requested)
                configuration.smallestScreenWidthDp = rescaleDisplayDp(configuration.smallestScreenWidthDp, original, requested)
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
