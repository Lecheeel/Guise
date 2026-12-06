package io.github.lecheeel.guise.hook.hooker.device

import android.os.Binder
import android.os.Build
import android.os.Process
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.util.HookRuntime

/** Overlays the permission-checked serial service result for device-profile callers. */
internal class DeviceSerialHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    fun install() {
        val service = "com.android.server.os.DeviceIdentifiersPolicyService\$DeviceIdentifiersPolicy"
        runtime.after(service, "getSerial", "getSerialForPackage") { original, _ ->
            if (Binder.getCallingUid() == Process.myUid() || original !is String ||
                original.isBlank() || original == Build.UNKNOWN
            ) return@after original
            source.profile.serialNumber?.takeIf { IdentifierFormats.isSerialNumber(it) } ?: original
        }
    }
}
