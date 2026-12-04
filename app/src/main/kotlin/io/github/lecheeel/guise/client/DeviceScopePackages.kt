package io.github.lecheeel.guise.client

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope

@Suppress("DEPRECATION")
internal fun PackageManager.deviceScopePackages(): Set<String> = buildSet {
    if (hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) add(DeviceServiceScope.PHONE)
    if (Build.VERSION.SDK_INT >= 31) {
        add(DeviceServiceScope.SYSTEM)
        queryIntentServices(Intent("com.android.location.service.FusedLocationProvider"), PackageManager.MATCH_SYSTEM_ONLY)
            .map { it.serviceInfo }
            .filter { it.packageName in DeviceServiceScope.fusedPackages && it.processName !in setOf("system", "system_server") }
            .mapTo(this) { it.packageName }
    }
}
