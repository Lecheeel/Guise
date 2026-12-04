package io.github.lecheeel.guise.hook.hooker.device

import android.location.GnssStatus
import android.location.Location
import android.os.Build
import androidx.annotation.RequiresApi
import io.github.lecheeel.guise.hook.profile.DeviceServiceScope
import io.github.lecheeel.guise.hook.util.HookRuntime
import io.github.libxposed.api.XposedInterface
import java.util.function.Function

@RequiresApi(31)
internal class DeviceLocationHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    private val setMock by lazy { Location::class.java.getMethod("setMock", Boolean::class.javaPrimitiveType) }
    private val providerDelivery = ThreadLocal<Boolean>()

    /** Transform a detached result before Android applies the caller's fine/coarse policy. */
    fun installSystem() {
        val manager = "com.android.server.location.provider.LocationProviderManager"
        val resultType = runtime.findClass("android.location.LocationResult")
        val map = resultType?.getMethod("map", Function::class.java)
        val identityType = runtime.findClass("android.location.util.identity.CallerIdentity")
        val packageName = identityType?.getMethod("getPackageName")
        val getIdentity = runtime.methods("$manager\$Registration", "getIdentity")
            .firstOrNull { it.parameterCount == 0 && it.returnType == identityType }?.apply { isAccessible = true }

        fun isProvider(identity: Any?): Boolean = identity != null && runCatching {
            packageName?.invoke(identity) in DeviceServiceScope.fusedPackages
        }.getOrDefault(false)

        fun overlay(chain: XposedInterface.Chain, replace: Function<Location, Location>): Array<Any?>? {
            if (providerDelivery.get() == true) return null
            val original = chain.args.firstOrNull() ?: return null
            val updated = if (original is Location) replace.apply(original) else map?.invoke(original, replace)
            if (updated == null || updated === original) return null
            return chain.args.toTypedArray().also { it[0] = updated }
        }

        // Keep provider-to-provider inputs raw so each provider can maintain its own cache.
        runtime.methods(manager, "getLastLocation").forEach { method ->
            val index = method.parameterTypes.indexOf(identityType)
            if (index >= 0) runtime.around(method) { chain ->
                if (isProvider(chain.args[index])) withoutOverlay(chain) else chain.proceed()
            }
        }
        for (registration in listOf("LocationRegistration", "GetCurrentLocationListenerRegistration")) {
            runtime.methods("$manager\$$registration", "acceptLocationChange")
                .filter { resultType != null && it.parameterTypes.singleOrNull() == resultType }
                .forEach { method ->
                    runtime.around(method) { chain ->
                        val recipient = runCatching { getIdentity?.invoke(chain.thisObject) }.getOrNull()
                        if (isProvider(recipient)) return@around withoutOverlay(chain)
                        val replace = locationOverlay() ?: return@around chain.proceed()
                        val args = runCatching { overlay(chain, replace) }.getOrElse { error ->
                            runtime.warn(method.name, error)
                            null
                        }
                        if (args == null) chain.proceed() else chain.proceed(args)
                    }
                }
        }
        runtime.methods(manager, "getPermittedLocation", "getPermittedLocationResult").forEach { method ->
            val parameter = method.parameterTypes.firstOrNull()
            if (parameter == Location::class.java || (resultType != null && parameter == resultType)) {
                runtime.before(method) { chain -> locationOverlay()?.let { overlay(chain, it) } }
            }
        }
        installSatelliteStatus()
    }

    private fun installSatelliteStatus() {
        val methods = runtime.methods("android.location.IGnssStatusListener\$Stub\$Proxy", "onSvStatusChanged")
            .filter { it.parameterTypes.singleOrNull() == GnssStatus::class.java }
        // The GNSS service has checked the listener's app-op before entering the Binder proxy.
        methods.forEach { method ->
            runtime.before(method) { source.configuration.satelliteStatus?.let { arrayOf(it) } }
        }
        runtime.debug("Matched ${methods.size} GNSS satellite status delivery methods")
    }

    private fun withoutOverlay(chain: XposedInterface.Chain): Any? {
        if (providerDelivery.get() == true) return chain.proceed()
        providerDelivery.set(true)
        return try {
            chain.proceed()
        } finally {
            providerDelivery.remove()
        }
    }

    /** Change the copy reported to Android after the provider computes and caches its fix. */
    fun installFused(): Boolean {
        val owner = when (runtime.packageName) {
            DeviceServiceScope.ANDROID_FUSED -> "android.location.provider.LocationProviderBase"
            DeviceServiceScope.XIAOMI_FUSED -> "com.android.location.provider.LocationProviderBase"
            else -> return false
        }
        val methods = runtime.methods(owner, "reportLocation", "reportLocations").filter { method ->
            method.parameterTypes.singleOrNull() in setOf(Location::class.java, List::class.java)
        }
        val prefix = "${runtime.packageName}."
        methods.forEach { method ->
            runtime.before(method) { chain ->
                val replace = locationOverlay() ?: return@before null
                if (chain.thisObject?.javaClass?.name?.startsWith(prefix) != true) return@before null
                val original = chain.args[0]
                val updated = when (original) {
                    is Location -> replace.apply(original)
                    is List<*> -> original.map { if (it is Location) replace.apply(it) else it }
                    else -> return@before null
                }
                if (updated === original) null else chain.args.toTypedArray().also { it[0] = updated }
            }
        }
        runtime.debug("Matched ${methods.size} fused location report methods in ${runtime.packageName}")
        return methods.isNotEmpty()
    }

    private fun locationOverlay(): Function<Location, Location>? {
        val configuration = source.configuration
        val profile = configuration.profile
        val replay = configuration.replay?.location
        val lat = profile.latitude?.takeIf { it in -90.0..90.0 }
        val lon = profile.longitude?.takeIf { it in -180.0..180.0 }
        if (lat == null && lon == null) return null
        return Function { location ->
            if (replay == null && location.isMock && location.extras == null &&
                (lat == null || location.latitude == lat) && (lon == null || location.longitude == lon)
            ) return@Function location
            Location(location).apply {
                lat?.let { latitude = it }
                lon?.let { longitude = it }
                if (replay != null) {
                    replay.accuracyMeters?.let { accuracy = it }
                    replay.altitudeMeters?.let { altitude = it } ?: removeAltitude()
                    replay.speedMetersPerSecond?.let { speed = it } ?: removeSpeed()
                    replay.bearingDegrees?.let { bearing = it } ?: removeBearing()
                    if (Build.VERSION.SDK_INT >= 33) {
                        removeVerticalAccuracy()
                        removeSpeedAccuracy()
                        removeBearingAccuracy()
                    }
                }
                extras = null
                setMock.invoke(this, true)
            }
        }
    }
}
