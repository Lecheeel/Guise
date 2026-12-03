package io.github.lecheeel.guise.hook.hooker

import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.TimeZone

internal class TimezoneHooker(private val runtime: HookRuntime, private val profile: HookProfiles) {
    fun install() {
        profile.timezone?.let { id ->
            runtime.replace("java.util.TimeZone", "getDefault") { TimeZone.getTimeZone(id) }
            runtime.replace("java.util.TimeZone", "getDefaultRef") { TimeZone.getTimeZone(id) }
        }
    }
}
