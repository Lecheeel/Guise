package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import io.github.lecheeel.guise.hook.profile.CameraMediaType
import java.io.Closeable
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** Produces tightly packed, video-range NV21 using the visible dimensions of each frame. */
class CameraFrameFeed(file: File, type: CameraMediaType, videoSize: Int) : Closeable {
    class Frame(val width: Int, val height: Int, val data: ByteArray)

    private val cache = CameraFrames.Cache()
    private val image = if (type == CameraMediaType.IMAGE) {
        checkNotNull(BitmapFactory.decodeFile(file.path)) { "Cannot decode camera image" }
    } else null
    private val imageFrames = image?.let { CameraFrames(source = it, cache = cache) }
    private val frames = ArrayBlockingQueue<CameraVideoFrame>(1)
    @Volatile private var failure: Exception? = null
    private val video = if (type == CameraMediaType.VIDEO) CameraVideoSource(
        { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) },
        { failure = it }, cache, null, videoSize,
        { frame ->
            if (!frames.offer(frame)) {
                frames.poll()
                frames.offer(frame)
            }
        },
    ) else null

    fun frame(): Frame {
        if (image != null) {
            val longest = maxOf(image.width, image.height, 1600)
            val width = (image.width * 1600 / longest).coerceAtLeast(2) and -2
            val height = (image.height * 1600 / longest).coerceAtLeast(2) and -2
            return Frame(width, height, checkNotNull(imageFrames?.nv21(width, height)))
        }
        val source = checkNotNull(video)
        while (true) {
            failure?.let { throw it }
            source.currentFrame()
            val frame = frames.poll(250, TimeUnit.MILLISECONDS) ?: continue
            return Frame(frame.width, frame.height, frame.pixels())
        }
    }

    override fun close() {
        video?.close()
        image?.recycle()
    }

}
