package io.github.lecheeel.guise.hook.hooker

import android.provider.Settings.Secure
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime

internal class SettingsSecureHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    @Suppress("DEPRECATION")
    fun install() {
        if (profile.ssaid.isNullOrBlank() && !profile.isLocationAvailable) return
        runtime.after("android.provider.Settings\$Secure", "getString", "getStringForUser") { original, chain ->
            when (chain.args.getOrNull(1)) {
                Secure.ANDROID_ID -> profile.ssaid?.takeIf { it.isNotBlank() } ?: original
                Secure.LOCATION_MODE -> if (profile.isLocationAvailable) Secure.LOCATION_MODE_HIGH_ACCURACY.toString() else original
                else -> original
            }
        }
    }
}
