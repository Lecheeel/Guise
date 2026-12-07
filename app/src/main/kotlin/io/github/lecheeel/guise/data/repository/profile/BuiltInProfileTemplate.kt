package io.github.lecheeel.guise.data.repository.profile

import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import androidx.annotation.StringRes
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.hook.profile.HookProfiles

internal enum class BuiltInProfileTemplate(
    val id: String,
    @StringRes val title: Int,
    @StringRes val description: Int,
    val profile: HookProfiles,
) {
    NEARBY_NETWORK_PRIVACY(
        "NEARBY_NETWORK_PRIVACY",
        R.string.template_preset_network_privacy,
        R.string.template_preset_network_privacy_detail,
        HookProfiles(disableWifiLocation = true, disableCellLocation = true),
    ),
    LARGER_TEXT(
        "LARGER_TEXT",
        R.string.template_preset_large_text,
        R.string.template_preset_large_text_detail,
        HookProfiles(fontScale = 1.3f),
    ),
    UTC(
        "UTC",
        R.string.template_preset_utc,
        R.string.template_preset_utc_detail,
        HookProfiles(timezone = "Etc/UTC"),
    ),
    PERSONAL_QUERY_PRIVACY(
        "PERSONAL_QUERY_PRIVACY",
        R.string.template_preset_personal_queries,
        R.string.template_preset_personal_queries_detail,
        HookProfiles(hideContactQueries = true, hideImageQueries = true, hideVideoQueries = true, hideAudioQueries = true),
    ),
    LIGHT_MODE(
        "LIGHT_MODE",
        R.string.template_preset_light,
        R.string.template_preset_light_detail,
        HookProfiles(nightMode = false),
    ),
    DARK_MODE(
        "DARK_MODE",
        R.string.template_preset_dark,
        R.string.template_preset_dark_detail,
        HookProfiles(nightMode = true),
    ),
    COMPACT_TEXT(
        "COMPACT_TEXT",
        R.string.template_preset_compact_text,
        R.string.template_preset_compact_text_detail,
        HookProfiles(fontScale = 0.85f),
    ),
    ENGLISH_US(
        "ENGLISH_US",
        R.string.template_preset_english_us,
        R.string.template_preset_english_us_detail,
        HookProfiles(language = "en_US", timezone = "America/New_York"),
    ),
    JAPANESE(
        "JAPANESE",
        R.string.template_preset_japanese,
        R.string.template_preset_japanese_detail,
        HookProfiles(language = "ja_JP", timezone = "Asia/Tokyo"),
    ),
    WIFI_NETWORK(
        "WIFI_NETWORK",
        R.string.template_preset_wifi,
        R.string.template_preset_wifi_detail,
        HookProfiles(networkType = NetworkCapabilities.TRANSPORT_WIFI),
    ),
    LTE_NETWORK(
        "LTE_NETWORK",
        R.string.template_preset_lte,
        R.string.template_preset_lte_detail,
        HookProfiles(
            networkType = NetworkCapabilities.TRANSPORT_CELLULAR,
            mobileNetType = TelephonyManager.NETWORK_TYPE_LTE,
        ),
    ),
    NR_NETWORK(
        "NR_NETWORK",
        R.string.template_preset_nr,
        R.string.template_preset_nr_detail,
        HookProfiles(
            networkType = NetworkCapabilities.TRANSPORT_CELLULAR,
            mobileNetType = TelephonyManager.NETWORK_TYPE_NR,
        ),
    ),
    OFFLINE_NETWORK(
        "OFFLINE_NETWORK",
        R.string.template_preset_offline,
        R.string.template_preset_offline_detail,
        HookProfiles(networkType = -1),
    ),
    LOW_BATTERY(
        "LOW_BATTERY",
        R.string.template_preset_low_battery,
        R.string.template_preset_low_battery_detail,
        HookProfiles(batteryLevel = 15),
    ),
    FULL_BATTERY(
        "FULL_BATTERY",
        R.string.template_preset_full_battery,
        R.string.template_preset_full_battery_detail,
        HookProfiles(batteryLevel = 100),
    ),
    CHINA_MOBILE(
        "CHINA_MOBILE",
        R.string.template_preset_china_mobile,
        R.string.template_preset_china_mobile_detail,
        carrierTemplate("46000"),
    ),
    DOCOMO(
        "DOCOMO",
        R.string.template_preset_docomo,
        R.string.template_preset_docomo_detail,
        carrierTemplate("44010"),
    ),
    T_MOBILE_US(
        "T_MOBILE_US",
        R.string.template_preset_t_mobile_us,
        R.string.template_preset_t_mobile_us_detail,
        carrierTemplate("310260"),
    ),
    VODAFONE_UK(
        "VODAFONE_UK",
        R.string.template_preset_vodafone_uk,
        R.string.template_preset_vodafone_uk_detail,
        carrierTemplate("23415"),
    ),
    WIFI_PRIVACY(
        "WIFI_PRIVACY",
        R.string.template_preset_wifi_privacy,
        R.string.template_preset_wifi_privacy_detail,
        HookProfiles(disableWifiLocation = true),
    ),
    CELL_PRIVACY(
        "CELL_PRIVACY",
        R.string.template_preset_cell_privacy,
        R.string.template_preset_cell_privacy_detail,
        HookProfiles(disableCellLocation = true),
    ),
}

private fun carrierTemplate(plmn: String): HookProfiles =
    carrierPresets.single { it.plmn == plmn }.applyTo(HookProfiles.Empty)
