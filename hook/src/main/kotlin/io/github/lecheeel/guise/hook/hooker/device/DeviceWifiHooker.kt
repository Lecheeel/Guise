package io.github.lecheeel.guise.hook.hooker.device

import android.net.NetworkCapabilities
import android.net.TransportInfo
import android.net.wifi.WifiInfo
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.concurrent.ConcurrentHashMap

/** Patch the service's redacted copies, leaving the connected access point and scan cache intact. */
@RequiresApi(31)
internal class DeviceWifiHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
    private val serviceLoaders: MutableSet<ClassLoader>,
) {
    private val installed = ConcurrentHashMap.newKeySet<Class<*>>()

    fun install() {
        attach(runtime)
        serviceLoaders.forEach { attach(runtime.withClassLoader(it)) }
        runtime.after("com.android.server.SystemServiceManager", "startServiceFromJar", "startService") { original, _ ->
            val loader = original?.javaClass?.classLoader ?: return@after original
            if (serviceLoaders.add(loader)) attach(runtime.withClassLoader(loader))
            original
        }
    }

    private fun attach(host: HookRuntime) {
        host.findClass("com.android.server.wifi.WifiServiceImpl")?.takeIf(installed::add)?.let { type ->
            host.after(type.name, "getConnectionInfo") { original, _ ->
                val profile = source.profile
                if (profile.overlaysWifi && original is WifiInfo) overlay(original, profile) else original
            }
            host.after(type.name, "getScanResults") { original, _ ->
                if (original is List<*> && source.profile.disableWifiLocation) emptyList<Any>() else original
            }
        }
        host.findClass("com.android.server.ConnectivityService")?.takeIf(installed::add)?.let { type ->
            host.after(type.name, "createWithLocationInfoSanitizedIfNecessaryWhenParceled",
                "getRedactedNetworkCapabilitiesForPackage", "getNetworkCapabilities") { original, _ ->
                val profile = source.profile
                if (!profile.overlaysWifi) return@after original
                val capabilities = original as? NetworkCapabilities ?: return@after original
                val info = capabilities.transportInfo as? WifiInfo ?: return@after original
                val update = overlay(info, profile)
                if (update === info) return@after original
                NetworkCapabilities(capabilities).apply { setTransportInfo.invoke(this, update) }
            }
        }
    }

    private val ssidClass by lazy { runtime.findClass("android.net.wifi.WifiSsid") }
    private val fromBytes by lazy {
        ssidClass?.methods?.firstOrNull {
            it.name in setOf("fromBytes", "createFromByteArray") && it.parameterTypes.contentEquals(arrayOf(ByteArray::class.java))
        }
    }
    private val setSsid by lazy { ssidClass?.let { WifiInfo::class.java.getMethod("setSSID", it) } }
    private val setBssid by lazy { WifiInfo::class.java.getMethod("setBSSID", String::class.java) }
    private val setMac by lazy { WifiInfo::class.java.getMethod("setMacAddress", String::class.java) }
    private val setTransportInfo by lazy {
        NetworkCapabilities::class.java.getMethod("setTransportInfo", TransportInfo::class.java)
    }

    private val HookProfiles.overlaysWifi: Boolean
        get() = disableWifiLocation || wifiSsid != null || wifiBssid != null || wifiMac != null

    private fun overlay(info: WifiInfo, profile: HookProfiles): WifiInfo {
        val unknown = "<unknown ssid>"
        val masked = "02:00:00:00:00:00"
        val ssid = profile.wifiSsid?.toByteArray()?.takeIf { it.size in 1..32 && info.ssid != unknown }
        val bssid = profile.wifiBssid?.takeIf { info.bssid != null && info.bssid != masked }
        val mac = profile.wifiMac?.takeIf { info.macAddress != null && info.macAddress != masked }
        if (!profile.disableWifiLocation && ssid == null && bssid == null && mac == null) return info
        val copy = info.makeCopy(0)
        if (profile.disableWifiLocation) {
            setSsid?.invoke(copy, null)
            setBssid.invoke(copy, masked)
            setMac.invoke(copy, masked)
        } else {
            ssid?.let { fromBytes?.invoke(null, it)?.let { name -> setSsid?.invoke(copy, name) } }
            bssid?.let { setBssid.invoke(copy, it) }
            mac?.let { setMac.invoke(copy, it) }
        }
        return copy
    }
}
