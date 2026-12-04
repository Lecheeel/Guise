package io.github.lecheeel.guise.client

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay

internal val EnvironmentReplay.replaysCarrier: Boolean
    get() = with(profile) {
        simOperator != null || simOperatorName != null || simCountryIso != null ||
            networkOperator != null || networkOperatorName != null || networkCountryIso != null || mobileNetType != null
    }

internal val EnvironmentReplay.requiredDeviceScopes: Set<String>
    get() = buildSet {
        val cells = cell != null || profile.disableCellLocation
        if (profile.isLocationAvailable || wifi != null || satellites != null || gnssMeasurements != null || cells) {
            add(DeviceServiceScope.SYSTEM)
        }
        if (profile.isLocationAvailable) addAll(DeviceServiceScope.fusedPackages)
        if (cells || replaysCarrier) add(DeviceServiceScope.PHONE)
        if (bluetooth != null) addAll(DeviceServiceScope.bluetoothPackages)
    }

@Suppress("DEPRECATION")
internal fun PackageManager.deviceScopePackages(
    required: Set<String> = DeviceServiceScope.manualProfilePackages,
): Set<String> = buildSet {
    if (DeviceServiceScope.PHONE in required && hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
        add(DeviceServiceScope.PHONE)
    }
    if (Build.VERSION.SDK_INT >= 31) {
        if (DeviceServiceScope.SYSTEM in required) add(DeviceServiceScope.SYSTEM)
        val fused = required.intersect(DeviceServiceScope.fusedPackages)
        if (fused.isNotEmpty()) {
            queryIntentServices(Intent("com.android.location.service.FusedLocationProvider"), PackageManager.MATCH_SYSTEM_ONLY)
                .map { it.serviceInfo }
                .filter { it.packageName in fused && it.processName !in setOf("system", "system_server") }
                .mapTo(this) { it.packageName }
        }
    }
    if (required.any { it in DeviceServiceScope.bluetoothPackages }) {
        bluetoothScopePackages().filterTo(this) { it in required }
    }
}

@Suppress("DEPRECATION")
internal fun PackageManager.bluetoothScopePackages(): Set<String> {
    if (Build.VERSION.SDK_INT < 34 || !hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) return emptySet()
    // A migration package may share the Bluetooth UID with the active stack.
    return queryIntentServices(Intent("android.bluetooth.IBluetooth"), PackageManager.MATCH_SYSTEM_ONLY)
        .mapNotNullTo(mutableSetOf()) { result ->
            result.serviceInfo.packageName.takeIf(DeviceServiceScope.bluetoothPackages::contains)
        }
}
