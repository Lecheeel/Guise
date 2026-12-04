package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import kotlin.math.roundToInt

fun findCameraVideoTrack(extractor: MediaExtractor): Int {
    for (index in 0 until extractor.trackCount) {
        val format = extractor.getTrackFormat(index)
        if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") != true) continue
        val width = format.getInteger(MediaFormat.KEY_WIDTH)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        val validSize = width > 0 && height > 0 && width.toLong() * height <= 4_200_000
        if (validSize && cameraVideoDecoder(format) != null) return index
    }
    throw IllegalArgumentException("No supported video track")
}

private fun cameraVideoDecoder(format: MediaFormat): String? {
    format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
    return MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format)
}

internal class CameraVideoSource(
    private val open: () -> ParcelFileDescriptor,
    private val reportFailure: (Exception) -> Unit,
) {
    private val lock = Any()
    @Volatile private var latest: CameraFrames? = null
    @Volatile private var lastReadMs = 0L
    @Volatile private var closed = false
    private var worker: Thread? = null
    private var failed = false

    fun currentFrame(): CameraFrames? = synchronized(lock) {
        if (closed || failed) return null
        lastReadMs = SystemClock.elapsedRealtime()
        if (worker == null) {
            worker = Thread(::decode, "Guise camera video").apply {
                isDaemon = true
                start()
            }
        }
        latest
    }

    fun close() {
        val thread = synchronized(lock) {
            closed = true
            worker?.also { it.interrupt() }
        }
        thread?.join(300)
    }

    private fun decode() {
        try {
            val extractor = MediaExtractor()
            try {
                open().use { extractor.setDataSource(it.fileDescriptor) }
                val track = findCameraVideoTrack(extractor)
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
                val codec = MediaCodec.createByCodecName(checkNotNull(cameraVideoDecoder(format)))
                try {
                    codec.configure(format, null, null, 0)
                    codec.start()
                    play(extractor, codec, rotation)
                } finally {
                    codec.release()
                }
            } finally {
                extractor.release()
            }
        } catch (_: InterruptedException) {
            // Reload or stop requested.
        } catch (error: Exception) {
            if (!closed) {
                synchronized(lock) { failed = true }
                reportFailure(error)
            }
        } finally {
            synchronized(lock) {
                latest = null
                worker = null
            }
        }
    }

    private fun play(extractor: MediaExtractor, codec: MediaCodec, rotation: Int) {
        val info = MediaCodec.BufferInfo()
        var inputEnded = false
        var firstPtsUs = Long.MIN_VALUE
        var startMs = 0L
        var nextFrameMs = 0L
        while (inUse()) {
            if (!inputEnded) {
                val input = codec.dequeueInputBuffer(TIMEOUT_US)
                if (input >= 0) {
                    val buffer = checkNotNull(codec.getInputBuffer(input))
                    val size = extractor.readSampleData(buffer, 0)
                    inputEnded = size < 0
                    if (inputEnded) {
                        codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        codec.queueInputBuffer(input, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val output = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (output < 0) continue
            try {
                if (info.size > 0) {
                    if (firstPtsUs == Long.MIN_VALUE) {
                        firstPtsUs = info.presentationTimeUs
                        startMs = SystemClock.elapsedRealtime()
                    }
                    val timeMs = (info.presentationTimeUs - firstPtsUs).coerceAtLeast(0) / 1_000
                    while (inUse()) {
                        val remaining = startMs + timeMs - SystemClock.elapsedRealtime()
                        if (remaining <= 0) break
                        Thread.sleep(minOf(remaining, 50))
                    }
                    if (inUse() && timeMs >= nextFrameMs) {
                        val bitmap = checkNotNull(codec.getOutputImage(output)) { "Video decoder returned no image" }.use {
                            cameraBitmap(it, rotation)
                        }
                        latest = CameraFrames(bitmap)
                        nextFrameMs = timeMs + FRAME_INTERVAL_MS
                    }
                }
            } finally {
                codec.releaseOutputBuffer(output, false)
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                check(firstPtsUs != Long.MIN_VALUE) { "Camera video has no decodable frames" }
                val delay = startMs + nextFrameMs - SystemClock.elapsedRealtime()
                if (delay in 1..FRAME_INTERVAL_MS) Thread.sleep(delay)
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()
                inputEnded = false
                firstPtsUs = Long.MIN_VALUE
                nextFrameMs = 0L
            }
        }
    }

    private fun inUse() = !closed && SystemClock.elapsedRealtime() - lastReadMs < IDLE_MS

    private fun cameraBitmap(image: Image, rotation: Int): Bitmap {
        check(image.format == ImageFormat.YUV_420_888)
        val planes = image.planes.map(::VideoPlane)
        val crop = image.cropRect
        val scale = minOf(1.0, DECODED_SIDE.toDouble() / maxOf(crop.width(), crop.height()))
        val width = (crop.width() * scale).roundToInt().coerceAtLeast(1)
        val height = (crop.height() * scale).roundToInt().coerceAtLeast(1)
        val swapSides = rotation == 90 || rotation == 270
        val outputWidth = if (swapSides) height else width
        val outputHeight = if (swapSides) width else height
        val pixels = IntArray(width * height)
        for (row in 0 until height) {
            val y = crop.top + row * crop.height() / height
            for (column in 0 until width) {
                val x = crop.left + column * crop.width() / width
                val luma = (planes[0].sample(x, y) - 16).coerceAtLeast(0) * 298
                val u = planes[1].sample(x / 2, y / 2) - 128
                val v = planes[2].sample(x / 2, y / 2) - 128
                val outputIndex = when (rotation) {
                    90 -> column * outputWidth + height - row - 1
                    180 -> pixels.lastIndex - row * width - column
                    270 -> (width - column - 1) * outputWidth + row
                    else -> row * width + column
                }
                pixels[outputIndex] = Color.rgb(
                    rgbComponent(luma + 409 * v), rgbComponent(luma - 100 * u - 208 * v), rgbComponent(luma + 516 * u),
                )
            }
        }
        return Bitmap.createBitmap(pixels, outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
    }

    private fun rgbComponent(value: Int) = ((value + 128) shr 8).coerceIn(0, 255)

    private class VideoPlane(plane: Image.Plane) {
        private val buffer = plane.buffer
        private val start = buffer.position()
        private val rowStride = plane.rowStride
        private val pixelStride = plane.pixelStride

        fun sample(x: Int, y: Int) = buffer.get(start + y * rowStride + x * pixelStride).toInt() and 255
    }

    private companion object {
        const val TIMEOUT_US = 5_000L
        const val FRAME_INTERVAL_MS = 60L
        const val IDLE_MS = 4_000L
        const val DECODED_SIDE = 640
    }
}
