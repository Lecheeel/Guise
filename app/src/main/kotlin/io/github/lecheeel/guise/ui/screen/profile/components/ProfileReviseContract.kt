package io.github.lecheeel.guise.ui.screen.profile.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.AndroidIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MobileNetworkTypeRepo
import io.github.lecheeel.guise.data.repository.profile.NetworkType
import io.github.lecheeel.guise.data.repository.profile.ProfilesPlaceholderRepo
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.data.repository.profile.WiFiNameRandomRepo
import io.github.lecheeel.guise.data.repository.profile.isPhoneNumber
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import kotlinx.serialization.json.Json
import org.koin.java.KoinJavaComponent.inject

typealias Profiles = HookProfiles

sealed class ProfileReviseContract

class ProfileReviseHeader(
    @StringRes val title: Int,
    @StringRes val portalDetail: Int? = null,
) : ProfileReviseContract()

sealed class ProfileReviseEditor : ProfileReviseContract() {

    data object None : ProfileReviseEditor()
    data object CarrierPreset : ProfileReviseEditor()
    data object DevicePreset : ProfileReviseEditor()
    data object Templates : ProfileReviseEditor()

    sealed class Editor<T> : ProfileReviseEditor() {
        abstract val label: @Composable () -> String
        abstract val value: Profiles.() -> T?
        abstract val onValueClear: Profiles.() -> Profiles

        open val display: (T?) -> String = { it.toString() }
        open val validator: (T?) -> Boolean = { true }

        internal abstract fun withValue(profile: Profiles, value: T): Profiles

        internal fun applyTemplate(profile: Profiles, template: Profiles): Profiles =
            value(template)?.takeIf(validator)?.let { withValue(profile, it) } ?: profile

        val placeholder get() = ProfilesPlaceholderRepo.get(value)?.let(display).orEmpty()

        fun isEdited(profiles: Profiles) = value.invoke(profiles) != null
    }

    data object SimPhoneNumber : Editor<String>() {
        override val label: @Composable () -> String = { stringResource(R.string.profile_sim_phone_number) }
        override val value: Profiles.() -> String? = { simPhoneNumber }
        override val onValueClear: Profiles.() -> Profiles = { copy(simPhoneNumber = null) }
        override val validator: (String?) -> Boolean = { it == null || isPhoneNumber(it) }
        override fun withValue(profile: Profiles, value: String): Profiles = profile.copy(simPhoneNumber = value)
    }

    class Text(
        override val label: @Composable () -> String,
        override val value: Profiles.() -> String?,
        val onValueChange: Profiles.(String?) -> Profiles,
        val suggestRepo: ProfilesSuggestRepo? = null,
        override val validator: (String?) -> Boolean = { true },
        val multiline: Boolean = false,
        override val onValueClear: Profiles.() -> Profiles = { onValueChange(null) }
    ) : Editor<String>() {
        override fun withValue(profile: Profiles, value: String): Profiles = onValueChange(profile, value)
    }

    class TextNumber<T : Number>(
        override val label: @Composable () -> String,
        override val value: Profiles.() -> T?,
        val onValueChange: Profiles.(T?) -> Profiles,
        val stringToNumber: (String) -> T?,
        val suggestRepo: ProfilesSuggestRepo? = null,
        val decimal: Boolean = false,
        override val validator: (T?) -> Boolean = { it != null },
        override val onValueClear: Profiles.() -> Profiles = { onValueChange(null) },
    ) : Editor<T>() {
        override fun withValue(profile: Profiles, value: T): Profiles = onValueChange(profile, value)
    }

    open class Enum<T>(
        override val label: @Composable () -> String,
        override val value: Profiles.() -> T?,
        override val onValueClear: Profiles.() -> Profiles,
        val options: ProfilesSuggestRepo_Enum.() -> List<ProfileSuggest<T>>,
        open val onSelectedChange: Profiles.(ProfileSuggest<T>) -> Profiles,
    ) : Editor<T>() {
        override fun withValue(profile: Profiles, value: T): Profiles = onSelectedChange(profile, ProfileSuggest(display(value), value))
    }

    class BooleanEnum(
        override val label: @Composable () -> String,
        override val value: Profiles.() -> Boolean?,
        override val onValueClear: Profiles.() -> Profiles,
        override val onSelectedChange: Profiles.(ProfileSuggest<Boolean>) -> Profiles
    ) : Enum<Boolean>(
        label = label,
        value = value,
        onValueClear = onValueClear,
        onSelectedChange = onSelectedChange,
        options = { boolean }
    )
}


internal val PropertiesReviseItems = listOf(
    ProfileReviseHeader(R.string.system_properties),
    ProfileReviseEditor.DevicePreset,
    // Brand
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.brand) },
        value = { properties.brand },
        onValueChange = { properties { copy(brand = it) } }
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.manufacturer) },
        value = { properties.manufacturer },
        onValueChange = { properties { copy(manufacturer = it) } },
    ),
    // Model
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.model) },
        value = { properties.model },
        onValueChange = { properties { copy(model = it) } },
    ),
    // Device Code
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.device) },
        value = { properties.device },
        onValueChange = { properties { copy(device = it) } },
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.product) },
        value = { properties.product },
        onValueChange = { properties { copy(product = it) } }
    ),
    // Characteristic
    ProfileReviseEditor.Enum(
        label = { stringResource(id = R.string.characteristic) },
        value = { properties.characteristics },
        options = { characteristics },
        onValueClear = { properties { copy(characteristics = null) } },
        onSelectedChange = { properties { copy(characteristics = it.value) } },
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.build_display_id) },
        value = { properties.displayId },
        onValueChange = { properties { copy(displayId = it) } }
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.fingerprint) },
        value = { properties.fingerprint },
        onValueChange = { properties { copy(fingerprint = it) } }
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_custom_properties) },
        value = { properties.customProperties.takeIf { it.isNotEmpty() }?.let { Json.encodeToString(it) } },
        onValueChange = { input -> properties { copy(customProperties = input?.let { Json.decodeFromString(it) } ?: emptyMap()) } },
        validator = { input -> input == null || runCatching { Json.decodeFromString<Map<String, String>>(input) }.isSuccess },
        multiline = true
    )
)


private val PackageInfoReviseItems = listOf(
    ProfileReviseHeader(R.string.app_info),
    // App Version Name
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.version_name) },
        value = { versionName },
        onValueChange = { copy(versionName = it) },
    ),
    // App Version Code
    ProfileReviseEditor.TextNumber(
        label = { stringResource(id = R.string.version_code) },
        value = { versionCode },
        onValueChange = { copy(versionCode = it) },
        stringToNumber = { it.toIntOrNull() }
    )
)

private val ResourceConfigReviseItems = listOf(
    ProfileReviseHeader(R.string.resource_configuration),
    ProfileReviseEditor.Enum(
        label = { stringResource(id = R.string.language) },
        value = { language },
        options = { language },
        onValueClear = { copy(language = null) },
        onSelectedChange = { copy(language = it.value) }
    ),
    ProfileReviseEditor.BooleanEnum(
        label = { stringResource(id = R.string.night_mode) },
        value = { nightMode },
        onValueClear = { copy(nightMode = null) },
        onSelectedChange = { copy(nightMode = it.value) }
    ),
    ProfileReviseEditor.TextNumber(
        label = { stringResource(id = R.string.density_dpi) },
        value = { densityDpi },
        onValueChange = { copy(densityDpi = it) },
        stringToNumber = { it.toIntOrNull() },
        validator = { it != null && it > 0 },
    ),
    ProfileReviseEditor.TextNumber(
        label = { stringResource(id = R.string.font_scale) },
        value = { fontScale },
        onValueChange = { copy(fontScale = it) },
        stringToNumber = { it.toFloatOrNull() },
        decimal = true,
        validator = { it != null && it.isFinite() && it > 0 },
    ),
    ProfileReviseEditor.Enum(
        label = { stringResource(R.string.profile_timezone) },
        value = { timezone },
        options = { timezones },
        onValueClear = { copy(timezone = null) },
        onSelectedChange = { copy(timezone = it.value) }
    )
)

private val locationCoordinateItems = listOf(
    ProfileReviseHeader(R.string.location, portalDetail = R.string.profile_portal_detail),
    ProfileReviseEditor.TextNumber(
        label = { stringResource(id = R.string.longitude) },
        value = { longitude },
        onValueChange = { copy(longitude = it) },
        stringToNumber = { it.toDoubleOrNull() },
        decimal = true,
        validator = { it != null && it in -180.0..180.0 }
    ),
    ProfileReviseEditor.TextNumber(
        label = { stringResource(id = R.string.latitude) },
        value = { latitude },
        onValueChange = { copy(latitude = it) },
        stringToNumber = { it.toDoubleOrNull() },
        decimal = true,
        validator = { it != null && it in -90.0..90.0 }
    ),
)

private val hideWifiLocationEditor = ProfileReviseEditor.BooleanEnum(
    label = { stringResource(R.string.profile_hide_wifi) },
    value = { disableWifiLocation.takeIf { it } },
    onValueClear = { copy(disableWifiLocation = false) },
    onSelectedChange = { copy(disableWifiLocation = it.value) }
)

private val hideCellLocationEditor = ProfileReviseEditor.BooleanEnum(
    label = { stringResource(R.string.profile_hide_cell) },
    value = { disableCellLocation.takeIf { it } },
    onValueClear = { copy(disableCellLocation = false) },
    onSelectedChange = { copy(disableCellLocation = it.value) }
)

private val LocationReviseItems = locationCoordinateItems + listOf(hideWifiLocationEditor, hideCellLocationEditor)

private val BaseStationReviseItems = listOf(
    ProfileReviseHeader(R.string.base_station, portalDetail = R.string.profile_portal_cell_detail),
    ProfileReviseEditor.TextNumber(
        label = { "Cid" },
        value = { cid },
        onValueChange = { copy(cid = it) },
        stringToNumber = { it.toLongOrNull() }
    ),
    ProfileReviseEditor.TextNumber(
        label = { "Lac/Tac" },
        value = { lac },
        onValueChange = { copy(lac = it) },
        stringToNumber = { it.toIntOrNull() }
    ),
    ProfileReviseEditor.TextNumber(
        label = { "Pci" },
        value = { pci },
        onValueChange = { copy(pci = it) },
        stringToNumber = { it.toIntOrNull() }
    )
)

private val mobileNetworkTypeEditor = ProfileReviseEditor.TextNumber(
    label = { stringResource(id = R.string.mobile_network_type) },
    value = { mobileNetType },
    onValueChange = { copy(mobileNetType = it) },
    stringToNumber = { it.toIntOrNull() },
    suggestRepo = MobileNetworkTypeRepo
)

private val wifiEditors = listOf(
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_wifi_ssid) },
        value = { wifiSsid },
        onValueChange = { copy(wifiSsid = it) },
        suggestRepo = WiFiNameRandomRepo
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_wifi_bssid) },
        value = { wifiBssid },
        onValueChange = { copy(wifiBssid = it) },
        suggestRepo = MacAddressRandomRepo
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_wifi_mac) },
        value = { wifiMac },
        onValueChange = { copy(wifiMac = it) },
        suggestRepo = MacAddressRandomRepo
    )
)

private val NetworkReviseItems = listOf(
    ProfileReviseHeader(R.string.network_info),
    ProfileReviseEditor.TextNumber(
        label = { stringResource(id = R.string.network_type) },
        value = { networkType },
        onValueChange = { copy(networkType = it) },
        stringToNumber = { it.toIntOrNull() },
        suggestRepo = inject<NetworkType>(NetworkType::class.java).value
    ),
    mobileNetworkTypeEditor,
) + wifiEditors

private fun isOperatorCode(value: String?) =
    value == null || (value.length in 5..6 && value.all { it in '0'..'9' })

private val simPresenceEditor = ProfileReviseEditor.BooleanEnum(
    label = { stringResource(R.string.profile_sim_present) },
    value = { simPresent },
    onValueClear = { copy(simPresent = null) },
    onSelectedChange = { copy(simPresent = it.value) },
)

private val CarrierReviseItems = listOf(
    ProfileReviseHeader(R.string.profile_carrier_title),
    ProfileReviseEditor.CarrierPreset,
    simPresenceEditor,
    ProfileReviseEditor.Enum(
        label = { stringResource(R.string.profile_sim_country) },
        value = { simCountryIso },
        onValueClear = { copy(simCountryIso = null) },
        onSelectedChange = { copy(simCountryIso = it.value) },
        options = { carrierCountries },
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_sim_operator) },
        value = { simOperator },
        onValueChange = { copy(simOperator = it) },
        validator = ::isOperatorCode,
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_sim_name) },
        value = { simOperatorName },
        onValueChange = { copy(simOperatorName = it) },
    ),
    ProfileReviseEditor.SimPhoneNumber,
    ProfileReviseEditor.Enum(
        label = { stringResource(R.string.profile_network_country) },
        value = { networkCountryIso },
        onValueClear = { copy(networkCountryIso = null) },
        onSelectedChange = { copy(networkCountryIso = it.value) },
        options = { carrierCountries },
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_network_operator) },
        value = { networkOperator },
        onValueChange = { copy(networkOperator = it) },
        validator = ::isOperatorCode,
    ),
    ProfileReviseEditor.Text(
        label = { stringResource(R.string.profile_network_name) },
        value = { networkOperatorName },
        onValueChange = { copy(networkOperatorName = it) },
    ),
)

private val IdentityReviseItems = listOf(
    ProfileReviseHeader(R.string.identity),
    ProfileReviseEditor.Text(
        label = { stringResource(id = R.string.ssaid) },
        value = { ssaid },
        onValueChange = { copy(ssaid = it) },
        suggestRepo = AndroidIdRandomRepo
    )
)

val ProfilesReviseItemsDef = listOf(
    PropertiesReviseItems,
    NetworkReviseItems,
    CarrierReviseItems,
    LocationReviseItems,
    BaseStationReviseItems,
    PackageInfoReviseItems,
    ResourceConfigReviseItems,
    IdentityReviseItems
)

internal val DeviceProfileItems = listOf(
    (CarrierReviseItems - simPresenceEditor) + mobileNetworkTypeEditor,
)

internal val DeviceCellProfileItems = listOf(BaseStationReviseItems + hideCellLocationEditor)

internal val DeviceSystemProfileItems = listOf(
    listOf(ProfileReviseHeader(R.string.device_profile_wifi)) + wifiEditors + hideWifiLocationEditor,
    locationCoordinateItems,
)

private fun Profiles.properties(function: PropertiesProfile.() -> PropertiesProfile) =
    copy(properties = properties.function())
