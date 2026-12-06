package io.github.lecheeel.guise.hook.hooker

import android.provider.Settings.Secure
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime

internal class SettingsSecureHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    fun install() {
        if (profile.ssaid.isNullOrBlank() && !profile.isLocationAvailable) return
        runtime.after("android.provider.Settings\$Secure", "getString", "getStringForUser") { original, chain ->
            secureValue(chain.args.getOrNull(1) as? String, original)
        }
        if (!profile.ssaid.isNullOrBlank()) {
            runtime.after("android.provider.Settings\$System", "getString", "getStringForUser") { original, chain ->
                if (chain.args.getOrNull(1) == Secure.ANDROID_ID) profile.ssaid else original
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun secureValue(name: String?, original: Any?): Any? = when (name) {
        Secure.ANDROID_ID -> profile.ssaid?.takeIf(String::isNotBlank) ?: original
        Secure.LOCATION_MODE -> if (profile.isLocationAvailable) Secure.LOCATION_MODE_HIGH_ACCURACY.toString() else original
        else -> original
    }
}
