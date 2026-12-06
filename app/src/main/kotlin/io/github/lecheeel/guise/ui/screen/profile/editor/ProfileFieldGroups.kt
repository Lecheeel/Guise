package io.github.lecheeel.guise.ui.screen.profile.editor

import android.os.Build
import io.github.lecheeel.guise.R

val ProfilesReviseItemsDef = listOf(
    PropertiesReviseItems,
    NetworkReviseItems,
    CarrierReviseItems,
    LocationReviseItems,
    BaseStationReviseItems,
    PackageInfoReviseItems,
    ResourceConfigReviseItems,
    IdentityReviseItems,
    PrivacyReviseItems,
    BatteryReviseItems,
)

internal val DeviceProfileItems = listOf(
    (CarrierReviseItems - simPresenceEditor) + mobileNetworkTypeEditor,
)

internal val DeviceIdentityProfileItems = listOf(
    listOf(ProfileReviseHeader(R.string.device_profile_identifiers, R.string.device_identifiers_detail)) + identityEditors,
)

internal val DeviceCellProfileItems = listOf(BaseStationReviseItems + hideCellLocationEditor)

internal val DeviceSystemProfileItems = listOf(
    listOf(ProfileReviseHeader(R.string.device_profile_wifi)) + wifiEditors + hideWifiLocationEditor,
    locationCoordinateItems,
    BatteryReviseItems,
)

internal val SupportedDeviceProfileGroups by lazy {
    buildList {
        addAll(DeviceProfileItems)
        addAll(DeviceIdentityProfileItems)
        if (Build.VERSION.SDK_INT >= 30) addAll(DeviceCellProfileItems)
        if (Build.VERSION.SDK_INT >= 31) addAll(DeviceSystemProfileItems)
    }
}
