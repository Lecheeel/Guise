package io.github.lecheeel.guise.hook.hooker.device

import android.net.NetworkCapabilities
import android.net.TransportInfo
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.os.Binder
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.ReplayWifi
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
    private val scanAccess = ThreadLocal<ScanAccess>()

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
            installScanReplay(host, type.name)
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

    private fun installScanReplay(host: HookRuntime, service: String) {
        val checker = "com.android.server.wifi.util.WifiPermissionsUtil"
        host.findClass(checker)?.takeIf(installed::add)?.let {
            host.methods(checker, "enforceCanAccessScanResults")
                .filter { method -> method.returnType == Void.TYPE }
                .forEach { method ->
                    host.after(method) { original, _ ->
                        scanAccess.get()?.authorized = true
                        original
                    }
                }
        }
        host.methods(service, "getScanResults").filter { List::class.java.isAssignableFrom(it.returnType) }.forEach { method ->
            host.around(method) { chain ->
                val configuration = source.configuration
                val replay = configuration.replay?.wifi
                if (replay == null || Binder.getCallingUid() == Process.myUid()) {
                    val original = chain.proceed()
                    if (original is List<*> && configuration.profile.disableWifiLocation) emptyList<ScanResult>()
                    else original
                } else {
                    val previous = scanAccess.get()
                    val access = ScanAccess()
                    scanAccess.set(access)
                    try {
                        val original = chain.proceed()
                        // Android also returns an empty list for denied callers on some releases.
                        if (original is List<*> && (access.authorized || original.isNotEmpty())) {
                            runCatching { scanResults(replay) }.getOrElse {
                                host.warn("Cannot replay Wi-Fi scan results", it)
                                original
                            }
                        } else original
                    } finally {
                        if (previous == null) scanAccess.remove() else scanAccess.set(previous)
                    }
                }
            }
        }
    }

    private class ScanAccess(var authorized: Boolean = false)

    private val scanResultConstructor by lazy { ScanResult::class.java.getDeclaredConstructor() }
    private val scanSsid by lazy { ScanResult::class.java.getField("wifiSsid") }

    @Suppress("DEPRECATION")
    private fun scanResults(readings: List<ReplayWifi>): List<ScanResult> {
        val timestampMicros = SystemClock.elapsedRealtimeNanos() / 1_000
        return readings.map { reading ->
            scanResultConstructor.newInstance().apply {
                val name = reading.ssid.orEmpty()
                SSID = name
                reading.ssid?.let { ssid ->
                    fromBytes?.invoke(null, ssid.toByteArray())?.let { scanSsid.set(this, it) }
                }
                BSSID = reading.bssid
                frequency = reading.frequencyMhz
                level = reading.rssiDbm
                capabilities = reading.capabilities
                timestamp = timestampMicros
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
