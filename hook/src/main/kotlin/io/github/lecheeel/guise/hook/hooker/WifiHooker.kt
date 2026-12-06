package io.github.lecheeel.guise.hook.hooker

import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.IdentifierFormats
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.net.NetworkInterface

internal class WifiHooker(private val runtime: HookRuntime, private val profiles: HookProfiles) {
    fun install() {
        val ssid = if (profiles.disableWifiLocation) "<unknown ssid>" else profiles.wifiSsid
        val bssid = if (profiles.disableWifiLocation) "02:00:00:00:00:00" else profiles.wifiBssid
        val mac = if (profiles.disableWifiLocation) "02:00:00:00:00:00" else profiles.wifiMac
        ssid?.let { value -> runtime.replace("android.net.wifi.WifiInfo", "getSSID") { if (value == "<unknown ssid>") value else "\"$value\"" } }
        bssid?.let { value -> runtime.replace("android.net.wifi.WifiInfo", "getBSSID") { value } }
        mac?.let { value -> runtime.replace("android.net.wifi.WifiInfo", "getMacAddress") { value } }
        val macBytes = mac
            ?.takeIf { IdentifierFormats.isMacAddress(it) }
            ?.split(':')
            ?.map { it.toInt(16).toByte() }
            ?.toByteArray()
        macBytes?.let { value ->
            runtime.after("java.net.NetworkInterface", "getHardwareAddress") { original, chain ->
                val networkInterface = chain.thisObject as? NetworkInterface ?: return@after original
                if (networkInterface.name.startsWith("wlan") || networkInterface.name.startsWith("wifi")) value.copyOf()
                else original
            }
        }
        if (profiles.networkType == NetworkCapabilities.TRANSPORT_WIFI) {
            runtime.replace("android.net.wifi.WifiManager", "getWifiState") { WifiManager.WIFI_STATE_ENABLED }
        }
    }
}
