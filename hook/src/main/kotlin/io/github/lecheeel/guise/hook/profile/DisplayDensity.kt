package io.github.lecheeel.guise.hook.profile

import kotlin.math.roundToInt

fun rescaleDisplayDp(sizeDp: Int, originalDensityDpi: Int, requestedDensityDpi: Int): Int {
    if (sizeDp <= 0 || originalDensityDpi <= 0 || requestedDensityDpi <= 0 || originalDensityDpi == requestedDensityDpi) {
        return sizeDp
    }
    return (sizeDp.toDouble() * originalDensityDpi / requestedDensityDpi).roundToInt().coerceAtLeast(1)
}
