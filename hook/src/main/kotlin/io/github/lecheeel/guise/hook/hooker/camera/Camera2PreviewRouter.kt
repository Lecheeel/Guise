package io.github.lecheeel.guise.hook.hooker.camera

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

internal class Camera2PreviewRouter(
    private val runtime: HookRuntime,
    private val enabled: Boolean,
    private val record: (String) -> Unit,
    private val frame: (Long) -> Pair<Bitmap, Boolean>?,
    inherited: Any?,
) {
    private class StreamConfiguration(val device: CameraDevice, val mode: Int, val canRoute: Boolean) {
        val added = HashMap<Surface, Array<Any>>()
    }

    // A live stream keeps its EGL worker until the stream closes. Each worker reads only
    // platform-typed callback slots, which are replaced on module reload.
    @Suppress("UNCHECKED_CAST")
    private val routes = inherited as? WeakHashMap<CameraDevice, Map<Surface, Array<Any>>> ?: WeakHashMap()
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
    private val getUsage = utils.getDeclaredMethod("getSurfaceUsage", Surface::class.java)
    private val getSize = utils.getDeclaredMethod("getSurfaceSize", Surface::class.java)
    private val isEncoder = utils.getDeclaredMethod("isSurfaceForHwVideoEncoder", Surface::class.java)

    val reloadState: Any get() = routes

    fun install(onConfigured: (CameraDevice, Set<Surface>?) -> Unit) {
        runtime.methods(CAMERA_DEVICE, "configureStreamsChecked").forEach { method ->
            runtime.around(method) { chain ->
                val device = chain.thisObject as? CameraDevice ?: return@around chain.proceed()
                val mode = chain.args.getOrNull(2) as? Int ?: -1
                val session = StreamConfiguration(device, mode, enabled && chain.args[0] == null)
                val previous = configuring.get()
                configuring.set(session)
                try {
                    val result = chain.proceed()
                    if (result == true) {
                        val surfaces = (chain.args[1] as? List<*>).orEmpty()
                            .filterIsInstance<OutputConfiguration>().flatMap { it.surfaces }.toSet()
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
        installBatchConfiguration()
        runtime.methods(CAMERA_DEVICE, "updateOutputConfiguration", "updateOutputConfigurations").forEach { method ->
            runtime.around(method) { chain ->
                val device = chain.thisObject as? CameraDevice ?: return@around chain.proceed()
                val previous = configuring.get()
                configuring.set(StreamConfiguration(device, -1, false))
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
        val outputs = SessionConfiguration::class.java.getDeclaredField("mOutputConfigurations").apply { isAccessible = true }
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
        val preview = isDirectPreview(surface)
        runtime.debug(
            "Camera output mode=${session.mode} format=${runCatching { getFormat.invoke(null, surface) }.getOrNull()} " +
                "usage=0x${runCatching { getUsage.invoke(null, surface) }.getOrNull()?.let { (it as Number).toLong().toString(16) }} " +
                "size=${runCatching { getSize.invoke(null, surface) }.getOrNull()} preview=$preview " +
                "encoder=${runCatching { isEncoder.invoke(null, surface) }.getOrNull()} " +
                "shared=${isShared.getBoolean(config)} profile=${if (Build.VERSION.SDK_INT >= 33) config.dynamicRangeProfile else -1L}",
        )
        if (!session.canRoute || session.mode == CONSTRAINED_HIGH_SPEED_MODE) {
            runtime.debug("Camera preview skipped because the session operating mode is ${session.mode}")
            return null
        }
        if (!preview) {
            runtime.debug("Camera preview skipped because the Surface is not a direct preview")
            return null
        }
        if (config.surfaces.size != 1 || config.surfaceGroupId != OutputConfiguration.SURFACE_GROUP_ID_NONE ||
            isShared.getBoolean(config) || (Build.VERSION.SDK_INT >= 33 && config.dynamicRangeProfile != 1L)
        ) {
            runtime.debug(
                "Camera preview skipped because the output configuration is shared or has a non-default profile " +
                    "surfaces=${config.surfaces.size} group=${config.surfaceGroupId} shared=${isShared.getBoolean(config)} " +
                    "dynamic=${if (Build.VERSION.SDK_INT >= 33) config.dynamicRangeProfile else -1L}",
            )
            return null
        }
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
        const val CONSTRAINED_HIGH_SPEED_MODE = 1
    }
}
