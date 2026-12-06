package io.github.lecheeel.guise.client

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.profile.EnvironmentReplay
import io.github.lecheeel.guise.hook.profile.HookProfiles

internal val EnvironmentReplay.replaysCarrier: Boolean
    get() = profile.hasCarrierSettings

private val HookProfiles.hasCarrierSettings: Boolean
    get() =
        simOperator != null || simOperatorName != null || simCountryIso != null ||
            networkOperator != null || networkOperatorName != null || networkCountryIso != null ||
            mobileNetType != null || !simPhoneNumber.isNullOrBlank()

private val HookProfiles.hasDeviceIdentifiers: Boolean
    get() = !imei.isNullOrBlank() || !meid.isNullOrBlank() || !imsi.isNullOrBlank() || !iccid.isNullOrBlank()

internal fun DeviceProfile.requiredDeviceScopes(sdk: Int = Build.VERSION.SDK_INT): Set<String> = with(active) {
    val cellFields = disableCellLocation || cid != null || lac != null || pci != null
    val wifi = disableWifiLocation || wifiSsid != null || wifiBssid != null || wifiMac != null
    val bluetooth = !bluetoothMac.isNullOrBlank()
    val location = latitude?.let { it in -90.0..90.0 } == true || longitude?.let { it in -180.0..180.0 } == true
    buildSet {
        if (hasCarrierSettings || hasDeviceIdentifiers || sdk >= 30 && cellFields) add(DeviceServiceScope.PHONE)
        if (!serialNumber.isNullOrBlank() || (bluetooth && sdk < 34)) add(DeviceServiceScope.SYSTEM)
        if (bluetooth && sdk >= 34) addAll(DeviceServiceScope.bluetoothPackages)
        if (sdk >= 31) {
            if (cellFields || simOperator != null || networkOperator != null || wifi || location ||
                batteryLevel?.let { it in 0..100 } == true
            ) add(DeviceServiceScope.SYSTEM)
            if (location) addAll(DeviceServiceScope.fusedPackages)
        }
    }
}

internal val EnvironmentReplay.requiredDeviceScopes: Set<String>
    get() = buildSet {
        val cells = cell != null || profile.disableCellLocation
        if (profile.isLocationAvailable || wifi != null || satellites != null || gnssMeasurements != null || cells ||
            profile.batteryLevel?.let { it in 0..100 } == true
        ) {
            add(DeviceServiceScope.SYSTEM)
        }
        if (profile.isLocationAvailable) addAll(DeviceServiceScope.fusedPackages)
        if (cells || replaysCarrier) add(DeviceServiceScope.PHONE)
        if (bluetooth != null) addAll(DeviceServiceScope.bluetoothPackages)
    }

@Suppress("DEPRECATION")
internal fun PackageManager.deviceScopePackages(required: Set<String>): Set<String> = buildSet {
    if (DeviceServiceScope.PHONE in required && hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
        add(DeviceServiceScope.PHONE)
    }
    if (DeviceServiceScope.SYSTEM in required) add(DeviceServiceScope.SYSTEM)
    if (Build.VERSION.SDK_INT >= 31) {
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
    if (Build.VERSION.SDK_INT < 34 || !hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)) return emptySet()
    // A migration package may share the Bluetooth UID with the active stack.
    return queryIntentServices(Intent("android.bluetooth.IBluetooth"), PackageManager.MATCH_SYSTEM_ONLY)
        .mapNotNullTo(mutableSetOf()) { result ->
            result.serviceInfo.packageName.takeIf(DeviceServiceScope.bluetoothPackages::contains)
        }
}
