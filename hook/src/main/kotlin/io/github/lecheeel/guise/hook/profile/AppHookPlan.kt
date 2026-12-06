package io.github.lecheeel.guise.hook.profile

import android.net.NetworkCapabilities

internal enum class AppHookFeature {
    PROPERTIES, DEVICE_IDENTIFIERS, AD_IDENTIFIERS, PACKAGE_VERSION, RESOURCES, LOCATION, CELLS, SECURE_SETTINGS,
    TIMEZONE, NETWORK, CARRIER, WIFI, BATTERY,
    SCREENSHOTS, LOCALE, PERSONAL_QUERIES,
}

internal fun HookProfiles.activeAppHooks(): List<AppHookFeature> = buildList {
    if (properties.isAvailable || !serialNumber.isNullOrBlank()) add(AppHookFeature.PROPERTIES)
    if (hasTelephonyIdentifiers || !serialNumber.isNullOrBlank() || !bluetoothMac.isNullOrBlank()) {
        add(AppHookFeature.DEVICE_IDENTIFIERS)
    }
    if (hasAdvertisingIdentifiers) add(AppHookFeature.AD_IDENTIFIERS)
    if (versionName != null || versionCode != null) add(AppHookFeature.PACKAGE_VERSION)
    if (language != null) add(AppHookFeature.LOCALE)
    if (language != null || densityDpi != null || fontScale != null || nightMode != null) add(AppHookFeature.RESOURCES)
    if (isLocationAvailable) add(AppHookFeature.LOCATION)
    if (disableCellLocation || cid != null || lac != null || pci != null || mcc != null) add(AppHookFeature.CELLS)
    if (isLocationAvailable || !ssaid.isNullOrBlank()) add(AppHookFeature.SECURE_SETTINGS)
    if (timezone != null) add(AppHookFeature.TIMEZONE)
    if (reportedBatteryLevel != null) add(AppHookFeature.BATTERY)
    if (networkType != null || mobileNetType != null) add(AppHookFeature.NETWORK)
    if (simPresent != null || simOperator != null || simOperatorName != null || simCountryIso != null ||
        networkOperator != null || networkOperatorName != null || networkCountryIso != null || !simPhoneNumber.isNullOrBlank()
    ) add(AppHookFeature.CARRIER)
    if (disableWifiLocation || wifiSsid != null || wifiBssid != null || wifiMac != null ||
        networkType == NetworkCapabilities.TRANSPORT_WIFI
    ) add(AppHookFeature.WIFI)
    if (allowScreenshots != null) add(AppHookFeature.SCREENSHOTS)
    if (hidesPersonalQueries) add(AppHookFeature.PERSONAL_QUERIES)
}
