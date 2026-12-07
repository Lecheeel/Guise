package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.repository.profile.AndroidIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.AdvertisingIdRandomRepo
import io.github.lecheeel.guise.data.repository.profile.IccidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.ImeiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.imsiRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MacAddressRandomRepo
import io.github.lecheeel.guise.data.repository.profile.MeidRandomRepo
import io.github.lecheeel.guise.data.repository.profile.SerialNumberRandomRepo
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.profile.rescaleDisplayDp
import kotlinx.serialization.json.Json

internal val PropertiesReviseItems = listOf(
    ProfileReviseHeader(R.string.system_properties),
    ProfileReviseEditor.DevicePreset,
    // Brand
    ProfileReviseEditor.Text(
        title = R.string.brand,
        value = { properties.brand },
        onValueChange = { properties { copy(brand = it) } }
    ),
    ProfileReviseEditor.Text(
        title = R.string.manufacturer,
        value = { properties.manufacturer },
        onValueChange = { properties { copy(manufacturer = it) } },
    ),
    // Model
    ProfileReviseEditor.Text(
        title = R.string.model,
        value = { properties.model },
        onValueChange = { properties { copy(model = it) } },
    ),
    // Device Code
    ProfileReviseEditor.Text(
        title = R.string.device,
        value = { properties.device },
        onValueChange = { properties { copy(device = it) } },
    ),
    ProfileReviseEditor.Text(
        title = R.string.product,
        value = { properties.product },
        onValueChange = { properties { copy(product = it) } }
    ),
    // Characteristic
    ProfileReviseEditor.Enum(
        title = R.string.characteristic,
        value = { properties.characteristics },
        options = { characteristics },
        onValueClear = { properties { copy(characteristics = null) } },
        onSelectedChange = { properties { copy(characteristics = it.value) } },
    ),
    ProfileReviseEditor.Text(
        title = R.string.android_build_id,
        value = { properties.buildId },
        onValueChange = { properties { copy(buildId = it) } },
    ),
    ProfileReviseEditor.Text(
        title = R.string.build_display_id,
        value = { properties.displayId },
        onValueChange = { properties { copy(displayId = it) } }
    ),
    ProfileReviseEditor.Text(
        title = R.string.android_release_string,
        value = { properties.androidRelease },
        onValueChange = { properties { copy(androidRelease = it) } },
    ),
    ProfileReviseEditor.Text(
        title = R.string.build_board,
        value = { properties.board },
        onValueChange = { properties { copy(board = it) } },
    ),
    ProfileReviseEditor.Text(
        title = R.string.build_hardware,
        value = { properties.hardware },
        onValueChange = { properties { copy(hardware = it) } },
    ),
    ProfileReviseEditor.Text(
        title = R.string.fingerprint,
        value = { properties.fingerprint },
        onValueChange = { properties { copy(fingerprint = it) } }
    ),
    ProfileReviseEditor.FingerprintImport,
    ProfileReviseEditor.Text(
        title = R.string.profile_custom_properties,
        value = { properties.customProperties.takeIf { it.isNotEmpty() }?.let { Json.encodeToString(it) } },
        onValueChange = { input -> properties { copy(customProperties = input?.let { Json.decodeFromString(it) } ?: emptyMap()) } },
        validator = { input -> input == null || runCatching { Json.decodeFromString<Map<String, String>>(input) }.isSuccess },
        multiline = true
    )
)


internal val PackageInfoReviseItems = listOf(
    ProfileReviseHeader(R.string.app_info),
    // App Version Name
    ProfileReviseEditor.Text(
        title = R.string.version_name,
        value = { versionName },
        onValueChange = { copy(versionName = it) },
    ),
    // App Version Code
    ProfileReviseEditor.TextNumber(
        title = R.string.version_code,
        value = { versionCode },
        onValueChange = { copy(versionCode = it) },
        stringToNumber = { it.toLongOrNull() }
    )
)

internal val ResourceConfigReviseItems = listOf(
    ProfileReviseHeader(R.string.resource_configuration),
    ProfileReviseEditor.Enum(
        title = R.string.language,
        value = { language },
        options = { language },
        onValueClear = { copy(language = null) },
        onSelectedChange = { copy(language = it.value) }
    ),
    ProfileReviseEditor.BooleanEnum(
        title = R.string.night_mode,
        value = { nightMode },
        onValueClear = { copy(nightMode = null) },
        onSelectedChange = { copy(nightMode = it.value) }
    ),
    ProfileReviseEditor.TextNumber(
        title = R.string.density_dpi,
        value = { densityDpi },
        onValueChange = { copy(densityDpi = it) },
        stringToNumber = { it.toIntOrNull() },
        validator = { it != null && it > 0 },
        supportingText = { dpi ->
            val configuration = LocalConfiguration.current
            val size = configuration.smallestScreenWidthDp
            val originalDpi = configuration.densityDpi
            if (size > 0 && originalDpi > 0) {
                Text(stringResource(R.string.profile_density_smallest_width, rescaleDisplayDp(size, originalDpi, dpi)))
            }
        },
    ),
    ProfileReviseEditor.TextNumber(
        title = R.string.font_scale,
        value = { fontScale },
        onValueChange = { copy(fontScale = it) },
        stringToNumber = { it.toFloatOrNull() },
        decimal = true,
        validator = { it != null && it.isFinite() && it > 0 },
    ),
    ProfileReviseEditor.Enum(
        title = R.string.profile_timezone,
        value = { timezone },
        options = { timezones },
        onValueClear = { copy(timezone = null) },
        onSelectedChange = { copy(timezone = it.value) }
    )
)

internal val identityEditors = listOf(
    ProfileReviseEditor.Text(
        title = R.string.identifier_imei,
        value = { imei },
        onValueChange = { copy(imei = it) },
        suggestRepo = { ImeiRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isImei(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_meid,
        value = { meid },
        onValueChange = { copy(meid = it) },
        suggestRepo = { MeidRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isMeid(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_imsi,
        value = { imsi },
        onValueChange = { copy(imsi = it) },
        suggestRepo = { imsiRandomRepo(simOperator) },
        validator = { it.isNullOrBlank() || IdentifierFormats.isImsi(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_iccid,
        value = { iccid },
        onValueChange = { copy(iccid = it) },
        suggestRepo = { IccidRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isIccid(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.ssaid,
        value = { ssaid },
        onValueChange = { copy(ssaid = it) },
        suggestRepo = { AndroidIdRandomRepo }
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_gaid,
        value = { gaid },
        onValueChange = { copy(gaid = it) },
        suggestRepo = { AdvertisingIdRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isAdvertisingIdentifier(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_oaid,
        value = { oaid },
        onValueChange = { copy(oaid = it) },
        suggestRepo = { AdvertisingIdRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isAdvertisingIdentifier(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_msa_aaid,
        value = { msaAaid },
        onValueChange = { copy(msaAaid = it) },
        suggestRepo = { AdvertisingIdRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isAdvertisingIdentifier(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_serial_number,
        value = { serialNumber },
        onValueChange = { copy(serialNumber = it) },
        suggestRepo = { SerialNumberRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isSerialNumber(it) },
    ),
    ProfileReviseEditor.Text(
        title = R.string.identifier_bluetooth_mac,
        value = { bluetoothMac },
        onValueChange = { copy(bluetoothMac = it) },
        suggestRepo = { MacAddressRandomRepo },
        validator = { it.isNullOrBlank() || IdentifierFormats.isMacAddress(it) },
    ),
)

internal val IdentityReviseItems = listOf(ProfileReviseHeader(R.string.identity)) + identityEditors

internal val PrivacyReviseItems = listOf(
    ProfileReviseHeader(R.string.profile_privacy),
    ProfileReviseEditor.BooleanEnum(
        title = R.string.profile_allow_screenshots,
        value = { allowScreenshots },
        onValueClear = { copy(allowScreenshots = null) },
        onSelectedChange = { copy(allowScreenshots = it.value) },
    ),
    ProfileReviseEditor.BooleanEnum(
        title = R.string.profile_hide_contact_queries,
        value = { hideContactQueries },
        onValueClear = { copy(hideContactQueries = null) },
        onSelectedChange = { copy(hideContactQueries = it.value) },
        detail = R.string.profile_hide_contact_queries_detail,
    ),
    ProfileReviseEditor.BooleanEnum(
        title = R.string.profile_hide_image_queries,
        value = { hideImageQueries },
        onValueClear = { copy(hideImageQueries = null) },
        onSelectedChange = { copy(hideImageQueries = it.value) },
        detail = R.string.profile_hide_media_queries_detail,
    ),
    ProfileReviseEditor.BooleanEnum(
        title = R.string.profile_hide_video_queries,
        value = { hideVideoQueries },
        onValueClear = { copy(hideVideoQueries = null) },
        onSelectedChange = { copy(hideVideoQueries = it.value) },
        detail = R.string.profile_hide_media_queries_detail,
    ),
    ProfileReviseEditor.BooleanEnum(
        title = R.string.profile_hide_audio_queries,
        value = { hideAudioQueries },
        onValueClear = { copy(hideAudioQueries = null) },
        onSelectedChange = { copy(hideAudioQueries = it.value) },
        detail = R.string.profile_hide_media_queries_detail,
    ),
)

internal val BatteryReviseItems = listOf(
    ProfileReviseHeader(R.string.profile_battery),
    ProfileReviseEditor.TextNumber(
        title = R.string.profile_battery_level,
        value = { batteryLevel },
        onValueChange = { copy(batteryLevel = it) },
        stringToNumber = { it.toIntOrNull() },
        validator = { it != null && it in 0..100 },
    ),
)

private fun Profiles.properties(function: PropertiesProfile.() -> PropertiesProfile) =
    copy(properties = properties.function())
