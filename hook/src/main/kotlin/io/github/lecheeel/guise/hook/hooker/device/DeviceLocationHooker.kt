package io.github.lecheeel.guise.hook.hooker.device

import android.location.Location
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.function.Function

/** Transform a copy before Android applies the caller's fine/coarse location policy. */
internal class DeviceLocationHooker(
    private val runtime: HookRuntime,
    private val source: DeviceProfileSource,
) {
    fun install() {
        val manager = "com.android.server.location.provider.LocationProviderManager"
        val resultType = runtime.findClass("android.location.LocationResult")
        val map = resultType?.getMethod("map", Function::class.java)
        val mock = Location::class.java.getMethod("setMock", Boolean::class.javaPrimitiveType)
        runtime.methods(manager, "getPermittedLocation", "getPermittedLocationResult").forEach { method ->
            val parameter = method.parameterTypes.firstOrNull()
            if (parameter != Location::class.java && parameter != resultType) return@forEach
            runtime.before(method) { chain ->
                val args = chain.args.toTypedArray()
                val profile = source.profile
                val lat = profile.latitude?.takeIf { it in -90.0..90.0 }
                val lon = profile.longitude?.takeIf { it in -180.0..180.0 }
                val original = args.firstOrNull()
                if ((lat == null && lon == null) || original == null) return@before args
                val replace = Function<Location, Location> { location ->
                    Location(location).apply {
                        lat?.let { latitude = it }
                        lon?.let { longitude = it }
                        extras = null
                        mock.invoke(this, true)
                    }
                }
                args[0] = if (original is Location) replace.apply(original)
                else map?.invoke(original, replace) ?: original
                args
            }
        }
    }
}
