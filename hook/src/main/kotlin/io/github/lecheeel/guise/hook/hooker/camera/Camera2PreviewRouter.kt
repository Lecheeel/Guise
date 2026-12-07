package io.github.lecheeel.guise.hook.hooker.camera

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.util.Pair
import android.util.Size
import android.view.Surface
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import java.util.function.Function

// The caller enables this optional route only if these platform members are accessible.
@SuppressLint("SoonBlockedPrivateApi")
internal class Camera2PreviewRouter(
    private val runtime: HookRuntime,
    private val enabled: Boolean,
    private val record: (String) -> Unit,
    private val frame: (Long) -> Pair<Bitmap, Boolean>?,
    inherited: Any?,
) {
    private class StreamConfiguration(val device: CameraDevice, val routeMode: Int?) {
        val added = HashMap<Surface, Array<Any>>()
    }

    // A live stream keeps its EGL worker until the stream closes. Each worker reads only
    // platform-typed callback slots, which are replaced on module reload.
    @Suppress("UNCHECKED_CAST")
    private val routes = ((inherited as? Array<*>)?.getOrNull(0) ?: inherited)
        as? WeakHashMap<CameraDevice, Map<Surface, Array<Any>>> ?: WeakHashMap()
    @Suppress("UNCHECKED_CAST")
    private val previewSessions = (inherited as? Array<*>)?.getOrNull(1) as? WeakHashMap<CameraDevice, Int>
        ?: WeakHashMap()
    private val configuring = ThreadLocal<StreamConfiguration>()
    private val wrapper = runtime.findClass(DEVICE_USER)
    private val configType = OutputConfiguration::class.java
    private val copyConfig = configType.getDeclaredConstructor(configType).apply { isAccessible = true }
    private val surfaceList = configType.getDeclaredField("mSurfaces").apply { isAccessible = true }
    private val configuredSize = configType.getDeclaredField("mConfiguredSize").apply { isAccessible = true }
    private val isShared = configType.getDeclaredField("mIsShared").apply { isAccessible = true }
    private val utils = checkNotNull(runtime.findClass("android.hardware.camera2.utils.SurfaceUtils"))
    private val isPreview = utils.getDeclaredMethod("isSurfaceForPreview", Surface::class.java)
    private val getFormat = utils.getDeclaredMethod("getSurfaceFormat", Surface::class.java)
    private val surfaceType = configType.getDeclaredField("mSurfaceType").apply { isAccessible = true }

    val reloadState: Any get() = arrayOf(routes, previewSessions)

    fun install(onConfigured: (CameraDevice, Set<Surface>?) -> Unit, onFinalized: (CameraDevice, Set<Surface>) -> Unit) {
        runtime.methods(CAMERA_DEVICE, "configureStreamsChecked").forEach { method ->
            runtime.around(method) { chain ->
                val device = chain.thisObject as? CameraDevice ?: return@around chain.proceed()
                val mode = chain.args.getOrNull(2) as? Int
                val routeMode = mode?.takeIf {
                    chain.args[0] == null && (it == NORMAL_MODE || it >= VENDOR_MODE_START)
                }
                val session = StreamConfiguration(device, routeMode.takeIf { enabled })
                val previous = configuring.get()
                configuring.set(session)
                try {
                    val result = chain.proceed()
                    if (result == true) {
                        val configs = (chain.args[1] as? List<*>).orEmpty().filterIsInstance<OutputConfiguration>()
                        val surfaces = configs.flatMap { it.surfaces }.toSet()
                        synchronized(previewSessions) {
                            if (routeMode == null || configs.isEmpty()) {
                                previewSessions.remove(device)
                            } else {
                                previewSessions[device] = routeMode
                            }
                        }
                        val retired = synchronized(routes) {
                            val old = routes[device].orEmpty()
                            val current = old.filterKeys { it in surfaces } + session.added
                            if (current.isEmpty()) routes.remove(device) else routes[device] = current
                            old.filterKeys { it !in current }.values.toList()
                        }
                        session.added.clear()
                        retired.forEach(::close)
                        onConfigured(device, surfaces)
                    }
                    result
                } finally {
                    if (previous != null) configuring.set(previous) else configuring.remove()
                    session.added.values.forEach(::close)
                }
            }
        }
        runtime.after(CAMERA_DEVICE, "close") { result, chain ->
            val device = chain.thisObject as? CameraDevice
            if (device != null) {
                synchronized(previewSessions) { previewSessions.remove(device) }
                synchronized(routes) { routes.remove(device) }?.values?.forEach(::close)
                onConfigured(device, null)
            }
            result
        }
        if (!enabled && synchronized(routes) { routes.isEmpty() }) return
        runtime.methods(DEVICE_USER, "createStream").forEach { method ->
            runtime.before(method) { chain ->
                val session = configuring.get() ?: return@before null
                val config = chain.args[0] as? OutputConfiguration ?: return@before null
                redirect(session, config)?.let { arrayOf(it) }
            }
        }
        runtime.methods(CAMERA_DEVICE, "finalizeOutputConfigs").forEach { method ->
            runtime.around(method) { chain ->
                val device = chain.thisObject as? CameraDevice ?: return@around chain.proceed()
                val routeMode = synchronized(previewSessions) { previewSessions[device] }
                val session = StreamConfiguration(device, routeMode.takeIf { enabled })
                val previous = configuring.get()
                configuring.set(session)
                try {
                    val result = chain.proceed()
                    val configs = (chain.args.firstOrNull() as? List<*>).orEmpty().filterIsInstance<OutputConfiguration>()
                    onFinalized(device, configs.flatMap { it.surfaces }.toSet())
                    result
                } finally {
                    if (previous != null) configuring.set(previous) else configuring.remove()
                }
            }
        }
        runtime.methods(DEVICE_USER, "finalizeOutputConfigurations").forEach { method ->
            runtime.around(method) { chain ->
                val session = configuring.get() ?: return@around chain.proceed()
                val config = chain.args.getOrNull(1) as? OutputConfiguration ?: return@around chain.proceed()
                val surface = config.surface ?: return@around chain.proceed()
                val replacement = redirect(session, config) ?: return@around chain.proceed()
                try {
                    val result = chain.proceed(arrayOf(chain.args[0], replacement))
                    session.added.remove(surface)?.let { route ->
                        synchronized(routes) { routes[session.device] = routes[session.device].orEmpty() + (surface to route) }
                    }
                    result
                } finally {
                    session.added.remove(surface)?.let(::close)
                }
            }
        }
        installBatchConfiguration()
        runtime.methods(CAMERA_DEVICE, "updateOutputConfiguration", "updateOutputConfigurations").forEach { method ->
            runtime.around(method) { chain ->
                val device = chain.thisObject as? CameraDevice ?: return@around chain.proceed()
                val previous = configuring.get()
                configuring.set(StreamConfiguration(device, null))
                try {
                    chain.proceed()
                } finally {
                    if (previous != null) configuring.set(previous) else configuring.remove()
                }
            }
        }
        runtime.methods(DEVICE_USER, "updateOutputConfiguration", "updateOutputConfigurations").forEach { method ->
            runtime.before(method) { chain ->
                val session = configuring.get() ?: return@before null
                val config = chain.args[1]
                val redirected = when (config) {
                    is OutputConfiguration -> redirect(session, config)
                    is Array<*> -> {
                        val configs = config.filterIsInstance<OutputConfiguration>()
                        if (configs.size != config.size) return@before null
                        configs.map { redirect(session, it) ?: it }.toTypedArray()
                    }
                    else -> null
                }
                redirected?.let { arrayOf(chain.args[0], it) }
            }
        }
    }

    fun attachCallbacks() {
        synchronized(routes) { routes.values.flatMap { it.values } }.forEach(::setCallbacks)
    }

    private fun installBatchConfiguration() {
        if (Build.VERSION.SDK_INT < 28) return
        val method = wrapper?.declaredMethods?.firstOrNull { it.name == "configureStreams" } ?: return
        val delta = runCatching {
            method.parameterTypes.single().getDeclaredField("sessionConfigurationDelta").apply { isAccessible = true }
        }.getOrNull() ?: return
        val outputs = runCatching {
            SessionConfiguration::class.java.getDeclaredField("mOutputConfigurations").apply { isAccessible = true }
        }.getOrNull() ?: return
        runtime.around(method) { chain ->
            val session = configuring.get() ?: return@around chain.proceed()
            val batch = chain.args[0] ?: return@around chain.proceed()
            val config = delta.get(batch) as? SessionConfiguration ?: return@around chain.proceed()
            val original = outputs.get(config)
            val replacement = config.outputConfigurations.map { redirect(session, it) ?: it }
            outputs.set(config, replacement)
            try {
                chain.proceed()
            } finally {
                outputs.set(config, original)
            }
        }
    }

    fun isDirectPreview(surface: Surface): Boolean = runCatching {
        getFormat.invoke(null, surface) == ImageFormat.PRIVATE && isPreview.invoke(null, surface) == true
    }.getOrDefault(false)

    fun hasRoute(surface: Surface): Boolean = synchronized(routes) { routes.values.any { surface in it } }

    fun hasRoutes(): Boolean = synchronized(routes) { routes.isNotEmpty() }

    private fun redirect(session: StreamConfiguration, config: OutputConfiguration): OutputConfiguration? {
        val surface = config.surface ?: return null
        val existing = session.added[surface] ?: synchronized(routes) { routes[session.device]?.get(surface) }
        if (existing != null) return substitute(config, surface, existing[0] as Surface)
        // A deferred stream carries the declared consumer type even if the vendor
        // rewrites the bound Surface's format or usage during configuration.
        val mode = session.routeMode ?: return null
        val deferredPreview = surfaceType.getInt(config) in SURFACE_VIEW..SURFACE_TEXTURE
        if ((!deferredPreview && (mode != NORMAL_MODE || !isDirectPreview(surface))) ||
            config.surfaces.size != 1 || config.surfaceGroupId != OutputConfiguration.SURFACE_GROUP_ID_NONE ||
            isShared.getBoolean(config) || (Build.VERSION.SDK_INT >= 33 && config.dynamicRangeProfile != 1L)
        ) return null
        val size = configuredSize.get(config) as Size
        val source = AtomicReference<Function<Long, Pair<Bitmap, Boolean>?>?>()
        val output = AtomicReference<Consumer<String>?>()
        val renderer = CameraPreviewRenderer(surface, size.width, size.height, source, output)
        return try {
            renderer.start()
            val redirected = substitute(config, surface, renderer.input)
            val route = arrayOf(renderer.input, source, output, renderer)
            setCallbacks(route)
            session.added[surface] = route
            redirected
        } catch (error: Exception) {
            renderer.close()
            record("preview_error")
            runtime.warn("Cannot route the camera preview window", error)
            null
        }
    }

    private fun substitute(config: OutputConfiguration, original: Surface, input: Surface): OutputConfiguration =
        copyConfig.newInstance(config).also { copy ->
            surfaceList.set(copy, ArrayList(config.surfaces.map { if (it === original) input else it }))
        }

    @Suppress("UNCHECKED_CAST")
    private fun setCallbacks(route: Array<Any>) {
        (route[1] as AtomicReference<Function<Long, Pair<Bitmap, Boolean>?>?>).set(Function(frame))
        (route[2] as AtomicReference<Consumer<String>?>).set(Consumer(record))
    }

    fun clearCallbacks() {
        synchronized(routes) {
            routes.values.forEach { device ->
                device.values.forEach { route ->
                    (route[1] as AtomicReference<*>).set(null)
                    (route[2] as AtomicReference<*>).set(null)
                }
            }
        }
    }

    private fun close(route: Array<Any>) = (route[3] as AutoCloseable).close()

    private companion object {
        const val CAMERA_DEVICE = "android.hardware.camera2.impl.CameraDeviceImpl"
        const val DEVICE_USER = "android.hardware.camera2.impl.ICameraDeviceUserWrapper"
        const val NORMAL_MODE = 0
        const val VENDOR_MODE_START = 0x8000
        const val SURFACE_VIEW = 0
        const val SURFACE_TEXTURE = 1
    }
}
