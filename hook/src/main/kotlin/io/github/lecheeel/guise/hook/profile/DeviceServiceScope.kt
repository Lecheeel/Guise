package io.github.lecheeel.guise.hook.profile

object DeviceServiceScope {
    const val SYSTEM = "android"
    const val PHONE = "com.android.phone"
    const val ANDROID_FUSED = "com.android.location.fused"
    const val XIAOMI_FUSED = "com.xiaomi.location.fused"

    val fusedPackages = setOf(ANDROID_FUSED, XIAOMI_FUSED)
    val packages = setOf(SYSTEM, PHONE) + fusedPackages
}
