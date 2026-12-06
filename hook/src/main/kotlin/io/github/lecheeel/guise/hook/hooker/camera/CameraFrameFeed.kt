package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import java.io.Closeable
import java.io.File

/** Produces tightly packed, video-range NV21 with the camera decoder's fitted aspect ratio. */
class CameraFrameFeed(file: File, type: CameraMediaType) : Closeable {
    private val cache = CameraFrames.Cache()
    private val image = if (type == CameraMediaType.IMAGE) {
        checkNotNull(BitmapFactory.decodeFile(file.path)) { "Cannot decode camera image" }
    } else null
    private val imageFrames = image?.let { CameraFrames(source = it, cache = cache) }
    @Volatile private var failure: Exception? = null
    private val video = if (type == CameraMediaType.VIDEO) CameraVideoSource(
        { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) },
        { failure = it }, cache, null,
    ) else null
    private val size = image?.let { fitSize(it.width, it.height, 1600) } ?: videoSize(file)
    val width = size.first
    val height = size.second

    fun frame(): ByteArray? {
        failure?.let { throw it }
        return (imageFrames ?: video?.currentFrame())?.nv21(width, height)
    }

    override fun close() {
        video?.close()
        image?.recycle()
    }

    private fun videoSize(file: File): Pair<Int, Int> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            val format = extractor.getTrackFormat(findCameraVideoTrack(extractor))
            val width = format.getInteger(MediaFormat.KEY_WIDTH)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                format.getInteger(MediaFormat.KEY_ROTATION)
            } else 0
            if (rotation == 90 || rotation == 270) fitSize(height, width, 640) else fitSize(width, height, 640)
        } finally {
            extractor.release()
        }
    }

    private fun fitSize(width: Int, height: Int, maximum: Int): Pair<Int, Int> {
        require(width > 0 && height > 0)
        val longest = maxOf(width, height, maximum)
        return ((width * maximum / longest).coerceAtLeast(2) and -2) to
            ((height * maximum / longest).coerceAtLeast(2) and -2)
    }
}
