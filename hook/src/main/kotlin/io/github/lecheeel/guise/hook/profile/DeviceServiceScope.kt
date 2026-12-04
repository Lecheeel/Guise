package io.github.lecheeel.guise.hook.profile

object DeviceServiceScope {
    const val SYSTEM = "system"
    const val PHONE = "com.android.phone"
    const val ANDROID_FUSED = "com.android.location.fused"
    const val XIAOMI_FUSED = "com.xiaomi.location.fused"
    const val ANDROID_BLUETOOTH = "com.android.bluetooth"
    const val GOOGLE_BLUETOOTH = "com.google.android.bluetooth"

    val fusedPackages = setOf(ANDROID_FUSED, XIAOMI_FUSED)
    val bluetoothPackages = setOf(ANDROID_BLUETOOTH, GOOGLE_BLUETOOTH)
    val manualProfilePackages = setOf(SYSTEM, PHONE) + fusedPackages
    val packages = manualProfilePackages + bluetoothPackages
}
