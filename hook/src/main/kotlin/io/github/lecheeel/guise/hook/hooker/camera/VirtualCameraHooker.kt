package io.github.lecheeel.guise.hook.hooker.camera

import android.Manifest
import android.app.AppOpsManager
import android.content.pm.PackageManager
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
import android.view.Surface
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import io.github.lecheeel.guise.hook.profile.VirtualCameraSession
import io.github.lecheeel.guise.hook.util.HookRuntime
import java.nio.ByteBuffer
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("DEPRECATION")
internal class VirtualCameraHooker(
    private val runtime: HookRuntime,
    private val session: VirtualCameraSession?,
    private val openFile: (String) -> ParcelFileDescriptor,
    inherited: Any?,
) {
    private val reportedFailure = AtomicBoolean()
    private val testPattern by lazy { CameraFrames(null) }
    private val still by lazy {
        protect {
            val media = session?.remoteFile ?: return@protect testPattern
            openFile(media).use { fd ->
                CameraFrames(checkNotNull(BitmapFactory.decodeFileDescriptor(fd.fileDescriptor)) { "Invalid camera image" })
            }
        }
    }
    private val video = session?.takeIf { it.mediaType == CameraMediaType.VIDEO }?.remoteFile?.let { media ->
        CameraVideoSource({ openFile(media) }, ::reportFailure)
    }
    private val acquiring = ThreadLocal<Boolean>()

    // Only platform objects cross the API 102 module classloader boundary.
    @Suppress("UNCHECKED_CAST")
    private val outputs = (inherited as? Array<*>)?.getOrNull(0) as? WeakHashMap<CameraDevice, Set<Surface>>
        ?: WeakHashMap()
    @Suppress("UNCHECKED_CAST")
    private val replacementBuffers = (inherited as? Array<*>)?.getOrNull(1) as? WeakHashMap<Image.Plane, ByteBuffer>
        ?: WeakHashMap()
    private val previewSize = WeakHashMap<Camera, IntArray>()

    val reloadState: Array<Any> get() = arrayOf(outputs, replacementBuffers)

    fun stopVideo() {
        video?.close()
    }

    fun install() {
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
        runtime.after(SURFACE_PLANE, "getBuffer") { original, chain ->
            synchronized(replacementBuffers) { replacementBuffers[chain.thisObject as? Image.Plane] } ?: original
        }
        if (session == null) return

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
        installCamera1()
    }

    private fun replaceImage(reader: ImageReader, image: Image) {
        if (image.format != ImageFormat.YUV_420_888 && image.format != ImageFormat.JPEG) return
        val surface = reader.surface
        if (!synchronized(outputs) { outputs.values.any { surface in it } } || !cameraAllowed()) return
        val frames = frames() ?: return
        val planes = image.planes
        val replacements = when (image.format) {
            ImageFormat.YUV_420_888 -> frames.yuvPlanes(image.width, image.height, planes)
            ImageFormat.JPEG -> frames.jpeg(image.width, image.height)?.let(::listOf)
            else -> null
        } ?: return
        if (planes.size != replacements.size) return
        synchronized(replacementBuffers) {
            planes.forEachIndexed { index, plane -> replacementBuffers[plane] = replacements[index] }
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
        if (!cameraAllowed()) return
        val frames = frames() ?: return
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
            if (data.size >= replacement.size) replacement.copyInto(data)
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            val jpeg = frames.jpeg(bounds.outWidth, bounds.outHeight) ?: return
            message.obj = ByteArray(jpeg.remaining()).also { jpeg.get(it) }
        }
    }

    private fun cameraAllowed(): Boolean {
        val application = runtime.currentApplication() ?: return false
        if (application.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false
        val appOps = application.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_CAMERA, Process.myUid(), application.packageName)
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }

    private fun frames() = video?.let { it.currentFrame() ?: testPattern } ?: still

    private inline fun <T> protect(operation: () -> T): T? = runCatching(operation).getOrElse { error ->
        reportFailure(error)
        null
    }

    private fun reportFailure(error: Throwable) {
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
