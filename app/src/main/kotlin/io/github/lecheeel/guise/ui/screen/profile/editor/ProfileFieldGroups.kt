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
    ScreenshotsReviseItems,
    BatteryReviseItems,
)

internal val DeviceProfileItems = listOf(
    (CarrierReviseItems - simPresenceEditor) + mobileNetworkTypeEditor,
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
        if (Build.VERSION.SDK_INT >= 30) addAll(DeviceCellProfileItems)
        if (Build.VERSION.SDK_INT >= 31) addAll(DeviceSystemProfileItems)
    }
}
