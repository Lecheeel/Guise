package io.github.lecheeel.guise.ui.screen.profile.editor

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import io.github.lecheeel.guise.R
import io.github.lecheeel.guise.data.domain.ProfileSuggest
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo
import io.github.lecheeel.guise.data.repository.profile.ProfilesSuggestRepo_Enum
import io.github.lecheeel.guise.data.repository.profile.isPhoneNumber
import io.github.lecheeel.guise.data.repository.profile.normalizePhoneNumber
import io.github.lecheeel.guise.hook.profile.HookProfiles

typealias Profiles = HookProfiles

sealed class ProfileReviseContract

class ProfileReviseHeader(
    @StringRes val title: Int,
    @StringRes val portalDetail: Int? = null,
) : ProfileReviseContract()

sealed class ProfileReviseEditor(@get:StringRes val title: Int) : ProfileReviseContract() {

    data object None : ProfileReviseEditor(0)
    data object CarrierPreset : ProfileReviseEditor(R.string.profile_carrier_preset)
    data object DevicePreset : ProfileReviseEditor(R.string.device_catalog_title)
    data object FingerprintImport : ProfileReviseEditor(R.string.build_fingerprint_import)

    sealed class Editor<T>(@StringRes title: Int) : ProfileReviseEditor(title) {
        abstract val value: Profiles.() -> T?
        abstract val onValueClear: Profiles.() -> Profiles

        open val display: (T?) -> String = { it.toString() }
        open val validator: (T?) -> Boolean = { true }

        internal abstract fun withValue(profile: Profiles, value: T): Profiles

        internal fun applyTemplate(profile: Profiles, template: Profiles): Profiles =
            value(template)?.takeIf(validator)?.let { withValue(profile, it) } ?: profile


        fun isEdited(profiles: Profiles) = value.invoke(profiles) != null
    }

    data object SimPhoneNumber : Editor<String>(R.string.profile_sim_phone_number) {
        override val value: Profiles.() -> String? = { simPhoneNumber }
        override val onValueClear: Profiles.() -> Profiles = { copy(simPhoneNumber = null) }
        override val validator: (String?) -> Boolean = { it == null || isPhoneNumber(it) }
        override fun withValue(profile: Profiles, value: String): Profiles = profile.copy(simPhoneNumber = normalizePhoneNumber(value))
    }

    class Text(
        @StringRes title: Int,
        override val value: Profiles.() -> String?,
        val onValueChange: Profiles.(String?) -> Profiles,
        val suggestRepo: Profiles.() -> ProfilesSuggestRepo? = { null },
        override val validator: (String?) -> Boolean = { true },
        val multiline: Boolean = false,
        override val onValueClear: Profiles.() -> Profiles = { onValueChange(null) }
    ) : Editor<String>(title) {
        override fun withValue(profile: Profiles, value: String): Profiles = onValueChange(profile, value)
    }

    class TextNumber<T : Number>(
        @StringRes title: Int,
        override val value: Profiles.() -> T?,
        val onValueChange: Profiles.(T?) -> Profiles,
        val stringToNumber: (String) -> T?,
        val suggestRepo: ProfilesSuggestRepo? = null,
        val decimal: Boolean = false,
        override val validator: (T?) -> Boolean = { it != null },
        override val onValueClear: Profiles.() -> Profiles = { onValueChange(null) },
        val supportingText: (@Composable (T) -> Unit)? = null,
    ) : Editor<T>(title) {
        override fun withValue(profile: Profiles, value: T): Profiles = onValueChange(profile, value)
    }

    open class Enum<T>(
        @StringRes title: Int,
        override val value: Profiles.() -> T?,
        override val onValueClear: Profiles.() -> Profiles,
        val options: ProfilesSuggestRepo_Enum.() -> List<ProfileSuggest<T>>,
        open val onSelectedChange: Profiles.(ProfileSuggest<T>) -> Profiles,
        @StringRes val detail: Int? = null,
    ) : Editor<T>(title) {
        override fun withValue(profile: Profiles, value: T): Profiles = onSelectedChange(profile, ProfileSuggest(display(value), value))
    }

    class BooleanEnum(
        @StringRes title: Int,
        override val value: Profiles.() -> Boolean?,
        override val onValueClear: Profiles.() -> Profiles,
        override val onSelectedChange: Profiles.(ProfileSuggest<Boolean>) -> Profiles,
        @StringRes detail: Int? = null,
    ) : Enum<Boolean>(
        title = title,
        value = value,
        onValueClear = onValueClear,
        onSelectedChange = onSelectedChange,
        options = { boolean },
        detail = detail,
    )
}

internal fun List<ProfileReviseEditor.Editor<*>>.applyTemplate(profile: Profiles, template: Profiles): Profiles =
    fold(profile) { result, editor -> editor.applyTemplate(result, template) }
