package io.github.lecheeel.guise.hook.hooker.camera

import android.Manifest
import android.app.AppOpsManager
import android.content.pm.PackageManager
import android.app.Application
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.Camera
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.params.OutputConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Message
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import android.view.Surface
import io.github.lecheeel.guise.hook.diagnostics.CameraOutputReport
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.nio.ByteBuffer
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("DEPRECATION")
internal class VirtualCameraHooker(
    private val runtime: HookRuntime,
    private val session: VirtualCameraSession?,
    private val openFile: (String) -> ParcelFileDescriptor,
    inherited: Any?,
    private val preparePreview: Boolean,
) {
    private val reportedFailure = AtomicBoolean()
    private val acceptsFrames = AtomicBoolean()
    private val cache = CameraFrames.Cache()
    private val testPattern by lazy { CameraFrames(cache = cache) }
    private val still by lazy {
        protect {
            val media = session?.remoteFile ?: return@protect testPattern
            openFile(media).use { fd ->
                CameraFrames(
                    checkNotNull(BitmapFactory.decodeFileDescriptor(fd.fileDescriptor)) { "Invalid camera image" }, cache = cache,
                )
            }
        }
    }
    private val sourceId = session?.let { it.remoteFile ?: "pattern" }
    private val sameSource = (inherited as? Array<*>)?.getOrNull(4) == sourceId
    private val video = session?.takeIf { it.mediaType == CameraMediaType.VIDEO }?.remoteFile?.let { media ->
        val previous = (inherited as? Array<*>)?.getOrNull(5) as? Array<*>
        CameraVideoSource({ openFile(media) }, ::reportFailure, cache, previous.takeIf { sameSource })
    }
    private val acquiring = ThreadLocal<Boolean>()
    @Volatile private var application: Application? = null
    private val timeline = LruCache<Long, CameraFrames>(32)
    @Suppress("UNCHECKED_CAST")
    private val observed = (inherited as? Array<*>)?.getOrNull(3)?.takeIf { sameSource } as? ConcurrentHashMap<String, Long>
        ?: ConcurrentHashMap()
    private fun record(path: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - (observed[path] ?: -150L) >= 150) observed[path] = now
    }

    // Only platform objects cross the API 102 module classloader boundary.
    @Suppress("UNCHECKED_CAST")
    private val outputs = (inherited as? Array<*>)?.getOrNull(0) as? WeakHashMap<CameraDevice, Set<Surface>>
        ?: WeakHashMap()
    @Suppress("UNCHECKED_CAST")
    private val replacementBuffers = (inherited as? Array<*>)?.getOrNull(1) as? WeakHashMap<Image.Plane, ByteBuffer>
        ?: WeakHashMap()
    private val previewSize = WeakHashMap<Camera, IntArray>()
    private val inheritedRoutes = (inherited as? Array<*>)?.getOrNull(2)
    private val previewRouter = if (!preparePreview && inheritedRoutes == null) null else runCatching {
        Camera2PreviewRouter(runtime, preparePreview, ::record, { timestamp ->
            replacementFrame(timestamp)?.preview()
        }, inheritedRoutes)
    }.onFailure {
        if (preparePreview) runtime.warn("Camera preview routing unavailable", it)
    }.getOrNull()

    val reloadState: Array<Any?> get() =
        arrayOf(outputs, replacementBuffers, previewRouter?.reloadState, observed, sourceId, video?.snapshot())

    fun outputReport(): CameraOutputReport? {
        if (!preparePreview && session == null && previewRouter?.hasRoutes() != true) return null
        val now = SystemClock.elapsedRealtime()
        val previews = synchronized(outputs) { outputs.values.flatten().distinct() }
            .filter { previewRouter?.hasRoute(it) == true || previewRouter?.isDirectPreview(it) == true }
        val routed = previews.count { previewRouter?.hasRoute(it) == true }
        fun age(path: String) = observed[path]?.let { (now - it).coerceAtLeast(0L) }
        return CameraOutputReport(
            routed, previews.size - routed, age("preview_synthetic"), age("preview_live"), age("yuv_synthetic"),
            age("jpeg_synthetic"), age("nv21_synthetic"), age("camera1_jpeg_synthetic"),
            age("source_error") != null, previewRouter == null || age("preview_error") != null,
        )
    }

    fun prepareForReload(next: VirtualCameraSession?) {
        if (next != session) {
            acceptsFrames.set(false)
            previewRouter?.clearCallbacks()
        }
        video?.close()
    }

    fun install() {
        if (previewRouter != null) {
            previewRouter.install(
                onConfigured = { device, surfaces ->
                    synchronized(outputs) {
                        if (surfaces == null) outputs.remove(device) else outputs[device] = surfaces
                    }
                },
                onFinalized = { device, surfaces ->
                    synchronized(outputs) { outputs[device] = outputs[device].orEmpty() + surfaces }
                },
            )
        } else {
            runtime.after(CAMERA_DEVICE, "configureStreamsChecked") { configured, chain ->
                val device = chain.thisObject as? CameraDevice
                if (configured == true && device != null) {
                    val surfaces = (chain.args.getOrNull(1) as? List<*>).orEmpty()
                        .filterIsInstance<OutputConfiguration>().flatMap { it.surfaces }.toSet()
                    synchronized(outputs) { outputs[device] = surfaces }
                }
                configured
            }
            runtime.after(CAMERA_DEVICE, "close") { result, chain ->
                synchronized(outputs) { outputs.remove(chain.thisObject as? CameraDevice) }
                result
            }
        }
        runtime.after(SURFACE_PLANE, "getBuffer") { original, chain ->
            synchronized(replacementBuffers) { replacementBuffers[chain.thisObject as? Image.Plane] } ?: original
        }
        if (session == null) {
            previewRouter?.attachCallbacks()
            return
        }

        runtime.methods(ImageReader::class.java.name, "acquireNextImage", "acquireLatestImage").forEach { method ->
            runtime.around(method) { chain ->
                // acquireLatestImage itself uses acquireNextImage when draining older frames.
                if (acquiring.get() == true) return@around chain.proceed()
                acquiring.set(true)
                try {
                    val image = chain.proceed()
                    val reader = chain.thisObject as? ImageReader
                    if (reader != null && image is Image) protect { replaceImage(reader, image) }
                    image
                } finally {
                    acquiring.remove()
                }
            }
        }
        try {
            installCamera1()
            installVendorJpeg()
        } finally {
            acceptsFrames.set(true)
            previewRouter?.attachCallbacks()
        }
    }

    private fun replaceImage(reader: ImageReader, image: Image) {
        if (image.format != ImageFormat.YUV_420_888 && image.format != ImageFormat.JPEG) return
        val surface = reader.surface
        if (!synchronized(outputs) { outputs.values.any { surface in it } }) return
        val frames = replacementFrame(image.timestamp) ?: return
        val planes = image.planes
        val replacements = when (image.format) {
            ImageFormat.YUV_420_888 -> frames.yuvPlanes(image.width, image.height, planes)
            ImageFormat.JPEG -> frames.jpeg(image.width, image.height)?.let(::listOf)
            else -> null
        }
        if (replacements == null || planes.size != replacements.size) {
            record("source_error")
            return
        }
        synchronized(replacementBuffers) {
            planes.forEachIndexed { index, plane -> replacementBuffers[plane] = replacements[index] }
        }
        record(if (image.format == ImageFormat.JPEG) "jpeg_synthetic" else "yuv_synthetic")
    }

    private fun installVendorJpeg() {
        if (runtime.packageName != "com.android.camera") return
        val type = runtime.findClass("com.xiaomi.camera.core.ParallelTaskData") ?: return
        val timestamp = type.methods.firstOrNull { it.name == "getTimestamp" && it.parameterCount == 0 } ?: return
        val fillJpeg = runtime.methods(type.name, "fillJpegData").firstOrNull {
            it.parameterTypes.contentEquals(arrayOf(ByteArray::class.java, Int::class.javaPrimitiveType))
        } ?: return
        runtime.before(fillJpeg) { chain ->
            val bytes = chain.args.firstOrNull() as? ByteArray ?: return@before null
            // MIUI's primary JPEG arrives here after its ISP reprocessor.
            if (chain.args.getOrNull(1) != 0) return@before null
            val replacement = protect {
                val captureTimestamp = timestamp.invoke(chain.thisObject) as? Long ?: return@protect null
                if (captureTimestamp <= 0) return@protect null
                val frames = replacementFrame(captureTimestamp) ?: return@protect null
                replaceJpeg(bytes, frames)
            } ?: return@before null
            record("jpeg_synthetic")
            arrayOf(replacement, 0)
        }
    }

    private fun installCamera1() {
        val eventHandler = runtime.findClass(CAMERA_EVENT_HANDLER) ?: return
        val cameraField = eventHandler.getDeclaredField("mCamera").apply { isAccessible = true }
        val handle = eventHandler.getDeclaredMethod("handleMessage", Message::class.java)
        runtime.around(handle) { chain ->
            val message = chain.args.firstOrNull() as? Message
            if (message != null) protect { replaceCallback(cameraField.get(chain.thisObject) as Camera, message) }
            chain.proceed()
        }
        runtime.after(Camera::class.java.name, "setParameters", "release") { result, chain ->
            synchronized(previewSize) { previewSize.remove(chain.thisObject as? Camera) }
            result
        }
    }

    private fun replaceCallback(camera: Camera, message: Message) {
        if (message.what != CAMERA_MSG_PREVIEW_FRAME && message.what != CAMERA_MSG_COMPRESSED_IMAGE) return
        val data = message.obj as? ByteArray ?: return
        val frames = replacementFrame() ?: return
        if (message.what == CAMERA_MSG_PREVIEW_FRAME) {
            val size = synchronized(previewSize) {
                previewSize.getOrPut(camera) {
                    val parameters = camera.parameters
                    val size = parameters.previewSize
                    intArrayOf(size.width, size.height, parameters.previewFormat)
                }
            }
            if (size[2] != ImageFormat.NV21) return
            val replacement = frames.nv21(size[0], size[1]) ?: return
            if (data.size >= replacement.size) {
                replacement.copyInto(data)
                record("nv21_synthetic")
            }
        } else {
            message.obj = replaceJpeg(data, frames) ?: return
            record("camera1_jpeg_synthetic")
        }
    }

    private fun replaceJpeg(data: ByteArray, frames: CameraFrames): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outMimeType != "image/jpeg") return null
        val jpeg = frames.jpeg(bounds.outWidth, bounds.outHeight) ?: return null
        return ByteArray(jpeg.remaining()).also { jpeg.get(it) }
    }

    private fun cameraAllowed(): Boolean {
        val application = application ?: runtime.currentApplication()?.also { application = it } ?: return false
        if (application.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false
        val appOps = application.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_CAMERA, Process.myUid(), application.packageName)
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }

    private fun replacementFrame(timestamp: Long = 0): CameraFrames? {
        if (!acceptsFrames.get() || !cameraAllowed()) return null
        val video = video ?: return still
        if (video.failed) return null
        if (timestamp <= 0L) return video.currentFrame() ?: testPattern
        return synchronized(timeline) {
            timeline[timestamp] ?: (video.currentFrame() ?: testPattern).also { timeline.put(timestamp, it) }
        }
    }

    private inline fun <T> protect(operation: () -> T): T? = runCatching(operation).getOrElse { error ->
        reportFailure(error)
        null
    }

    private fun reportFailure(error: Throwable) {
        record("source_error")
        if (reportedFailure.compareAndSet(false, true)) runtime.warn("Virtual camera output was unavailable", error)
    }

    private companion object {
        const val CAMERA_DEVICE = "android.hardware.camera2.impl.CameraDeviceImpl"
        const val SURFACE_PLANE = "android.media.ImageReader\$SurfaceImage\$SurfacePlane"
        const val CAMERA_EVENT_HANDLER = "android.hardware.Camera\$EventHandler"
        const val CAMERA_MSG_PREVIEW_FRAME = 0x010
        const val CAMERA_MSG_COMPRESSED_IMAGE = 0x100
    }
}
