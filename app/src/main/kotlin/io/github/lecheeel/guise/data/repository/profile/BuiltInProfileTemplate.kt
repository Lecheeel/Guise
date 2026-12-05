package io.github.lecheeel.guise.data.repository.profile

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
}
