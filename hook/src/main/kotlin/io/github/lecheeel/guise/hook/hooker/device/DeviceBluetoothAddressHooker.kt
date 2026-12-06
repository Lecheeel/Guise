package io.github.lecheeel.guise.hook.hooker.device

import android.os.Binder
import android.os.Process
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.util.HookRuntime

/** Serves a configured Bluetooth adapter address through the active system Bluetooth service. */
internal class DeviceBluetoothAddressHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    fun install(systemServer: Boolean = false) {
        val serviceTypes = if (systemServer) listOf(
            "com.android.server.BluetoothManagerService",
            "com.android.server.bluetooth.BluetoothManagerService",
        ) else listOf(
            "com.android.bluetooth.btservice.AdapterService\$AdapterServiceBinder",
            "com.android.bluetooth.BluetoothManagerService",
            "com.android.server.BluetoothManagerService",
            "com.android.server.bluetooth.BluetoothManagerService",
        )
        for (type in serviceTypes) {
            runtime.after(type, "getAddress", "getAddressWithAttributionSource") { original, _ ->
                if (Binder.getCallingUid() == Process.myUid() || original !is String ||
                    original.isBlank() || original.equals("02:00:00:00:00:00", ignoreCase = true)
                ) return@after original
                source.profile.bluetoothMac?.takeIf { IdentifierFormats.isMacAddress(it) } ?: original
            }
        }
    }
}
