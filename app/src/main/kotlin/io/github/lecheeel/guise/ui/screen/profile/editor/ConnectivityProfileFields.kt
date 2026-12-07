package io.github.lecheeel.guise.ui.screen.profile.editor

import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MobileNetworkTypeRepo
import io.github.lecheeel.guise.data.repository.profile.NetworkType
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo
import io.github.lecheeel.guise.data.repository.profile.WiFiNameRandomRepo
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import org.koin.java.KoinJavaComponent.get as koinGet

internal val locationCoordinateItems = listOf(
    ProfileReviseHeader(R.string.location, portalDetail = R.string.profile_portal_detail),
    ProfileReviseEditor.TextNumber(
        title = R.string.longitude,
        value = { longitude },
        onValueChange = { copy(longitude = it) },
        stringToNumber = { it.toDoubleOrNull() },
        decimal = true,
        validator = { it != null && it in -180.0..180.0 }
    ),
    ProfileReviseEditor.TextNumber(
        title = R.string.latitude,
        value = { latitude },
        onValueChange = { copy(latitude = it) },
        stringToNumber = { it.toDoubleOrNull() },
        decimal = true,
        validator = { it != null && it in -90.0..90.0 }
    ),
)

internal val hideWifiLocationEditor = ProfileReviseEditor.BooleanEnum(
    title = R.string.profile_hide_wifi,
    value = { disableWifiLocation.takeIf { it } },
    onValueClear = { copy(disableWifiLocation = false) },
    onSelectedChange = { copy(disableWifiLocation = it.value) }
)

internal val hideCellLocationEditor = ProfileReviseEditor.BooleanEnum(
    title = R.string.profile_hide_cell,
    value = { disableCellLocation.takeIf { it } },
    onValueClear = { copy(disableCellLocation = false) },
    onSelectedChange = { copy(disableCellLocation = it.value) }
)

internal val LocationReviseItems = locationCoordinateItems + listOf(hideWifiLocationEditor, hideCellLocationEditor)

internal val BaseStationReviseItems = listOf(
    ProfileReviseHeader(R.string.base_station, portalDetail = R.string.profile_portal_cell_detail),
    ProfileReviseEditor.TextNumber(
        title = R.string.profile_cell_cid,
        value = { cid },
        onValueChange = { copy(cid = it) },
        stringToNumber = { it.toLongOrNull() }
    ),
    ProfileReviseEditor.TextNumber(
        title = R.string.profile_cell_lac_tac,
        value = { lac },
        onValueChange = { copy(lac = it) },
        stringToNumber = { it.toIntOrNull() }
    ),
    ProfileReviseEditor.TextNumber(
        title = R.string.profile_cell_pci,
        value = { pci },
        onValueChange = { copy(pci = it) },
        stringToNumber = { it.toIntOrNull() }
    )
)

internal val mobileNetworkTypeEditor = ProfileReviseEditor.TextNumber(
    title = R.string.mobile_network_type,
    value = { mobileNetType },
    onValueChange = { copy(mobileNetType = it) },
    stringToNumber = { it.toIntOrNull() },
    suggestRepo = MobileNetworkTypeRepo
)

internal val wifiEditors = listOf(
    ProfileReviseEditor.Text(
        title = R.string.profile_wifi_ssid,
        value = { wifiSsid },
        onValueChange = { copy(wifiSsid = it) },
        suggestRepo = { WiFiNameRandomRepo }
    ),
    ProfileReviseEditor.Text(
        title = R.string.profile_wifi_bssid,
        value = { wifiBssid },
        onValueChange = { copy(wifiBssid = it) },
        suggestRepo = { MacAddressRandomRepo }
    ),
    ProfileReviseEditor.Text(
        title = R.string.profile_wifi_mac,
        value = { wifiMac },
        onValueChange = { copy(wifiMac = it) },
        suggestRepo = { MacAddressRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isMacAddress(it) },
    )
)

internal val NetworkReviseItems = listOf(
    ProfileReviseHeader(R.string.network_info),
    ProfileReviseEditor.TextNumber(
        title = R.string.network_type,
        value = { networkType },
        onValueChange = { copy(networkType = it) },
        stringToNumber = { it.toIntOrNull() },
        suggestRepo = object : ProfilesSuggestRepo.Local<Int> {
            override fun get() = koinGet<NetworkType>(NetworkType::class.java).get()
        },
    ),
    mobileNetworkTypeEditor,
) + wifiEditors

private fun isOperatorCode(value: String?) =
    value == null || (value.length in 5..6 && value.all { it in '0'..'9' })

internal val simPresenceEditor = ProfileReviseEditor.BooleanEnum(
    title = R.string.profile_sim_present,
    value = { simPresent },
    onValueClear = { copy(simPresent = null) },
    onSelectedChange = { copy(simPresent = it.value) },
)

internal val CarrierReviseItems = listOf(
    ProfileReviseHeader(R.string.profile_carrier_title),
    ProfileReviseEditor.CarrierPreset,
    simPresenceEditor,
    ProfileReviseEditor.Enum(
        title = R.string.profile_sim_country,
        value = { simCountryIso },
        onValueClear = { copy(simCountryIso = null) },
        onSelectedChange = { copy(simCountryIso = it.value) },
        options = { carrierCountries },
    ),
    ProfileReviseEditor.Text(
        title = R.string.profile_sim_operator,
        value = { simOperator },
        onValueChange = { copy(simOperator = it) },
        validator = ::isOperatorCode,
    ),
    ProfileReviseEditor.Text(
        title = R.string.profile_sim_name,
        value = { simOperatorName },
        onValueChange = { copy(simOperatorName = it) },
    ),
    ProfileReviseEditor.SimPhoneNumber,
    ProfileReviseEditor.Enum(
        title = R.string.profile_network_country,
        value = { networkCountryIso },
        onValueClear = { copy(networkCountryIso = null) },
        onSelectedChange = { copy(networkCountryIso = it.value) },
        options = { carrierCountries },
    ),
    ProfileReviseEditor.Text(
        title = R.string.profile_network_operator,
        value = { networkOperator },
        onValueChange = { copy(networkOperator = it) },
        validator = ::isOperatorCode,
    ),
    ProfileReviseEditor.Text(
        title = R.string.profile_network_name,
        value = { networkOperatorName },
        onValueChange = { copy(networkOperatorName = it) },
    ),
)
