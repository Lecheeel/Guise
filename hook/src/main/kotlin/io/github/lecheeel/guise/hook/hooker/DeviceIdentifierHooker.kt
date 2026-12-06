package io.github.lecheeel.guise.hook.hooker

import android.os.Build
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.profile.telephonyIdentifierFor
import io.github.lecheeel.guise.hook.profile.telephonyIdentifierMethods
import io.github.lecheeel.guise.hook.util.HookRuntime

/** Returns configured identifiers to the explicitly hooked app process. */
internal class DeviceIdentifierHooker(
    private val runtime: HookRuntime,
    private val profile: HookProfiles,
) {
    fun install() {
        if (profile.hasTelephonyIdentifiers) installTelephonyIdentifiers()
        installBluetoothAddress()
        installSerialNumber()
    }

    private fun installTelephonyIdentifiers() {
        val values = telephonyIdentifierMethods.mapNotNull { name ->
            profile.telephonyIdentifierFor(name)?.let { name to it }
        }.toMap()
        if (values.isEmpty()) return
        val names = values.keys.toTypedArray()
        for (type in telephonyTypes) {
            runtime.methods(type, *names).filter { it.returnType == String::class.java }.forEach { method ->
                val value = values.getValue(method.name)
                runtime.around(method) { value }
            }
        }
    }

    private fun installBluetoothAddress() {
        val address = profile.bluetoothMac?.takeIf { IdentifierFormats.isMacAddress(it) } ?: return
        runtime.replace("android.bluetooth.BluetoothAdapter", "getAddress") { address }
    }

    private fun installSerialNumber() {
        val serial = profile.serialNumber?.takeIf { IdentifierFormats.isSerialNumber(it) } ?: return
        runtime.setStaticField(Build::class.java, "SERIAL", serial)
        runtime.replace("android.os.Build", "getSerial") { serial }
    }

    private companion object {
        val telephonyTypes = listOf(
            "android.telephony.TelephonyManager",
            "android.telephony.SubscriptionInfo",
            "com.android.internal.telephony.IPhoneSubInfo\$Stub\$Proxy",
            "com.android.internal.telephony.ITelephony\$Stub\$Proxy",
        )
    }
}
