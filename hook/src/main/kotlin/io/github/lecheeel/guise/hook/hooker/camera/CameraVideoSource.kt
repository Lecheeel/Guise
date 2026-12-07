package io.github.lecheeel.guise.hook.hooker.camera

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.ParcelFileDescriptor
import android.os.SystemClock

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
    private val cache: CameraFrames.Cache,
    inherited: Array<*>?,
    private val decoded: ((CameraVideoFrame) -> Unit)? = null,
) {
    private class Decoded(val frame: CameraVideoFrame, val ptsUs: Long, cache: CameraFrames.Cache) {
        val output = CameraFrames(video = frame, cache = cache)
    }

    private val lock = Any()
    @Volatile private var latest: Decoded? = inherited?.let {
        val width = it[0] as Int
        val height = it[1] as Int
        Decoded(CameraVideoFrame(width, height, it[2] as ByteArray), it[3] as Long, cache)
    }
    @Volatile private var lastReadMs = 0L
    @Volatile private var closed = false
    private var worker: Thread? = null
    @Volatile var failed = false
        private set

    fun currentFrame(): CameraFrames? = synchronized(lock) {
        if (failed) return null
        if (closed) return latest?.output
        lastReadMs = SystemClock.elapsedRealtime()
        if (worker == null) {
            worker = Thread(::decode, "Guise camera video").apply {
                isDaemon = true
                start()
            }
        }
        latest?.output
    }

    fun snapshot(): Array<Any>? = latest?.let { it.frame.snapshot(it.ptsUs) }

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
                    val resumeUs = latest?.ptsUs
                    if (resumeUs != null) extractor.seekTo(resumeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    play(extractor, codec, format, rotation, resumeUs)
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
                if (!closed) latest = null
                worker = null
            }
        }
    }

    private fun play(extractor: MediaExtractor, codec: MediaCodec, format: MediaFormat, rotation: Int, resumeUs: Long?) {
        val info = MediaCodec.BufferInfo()
        var inputEnded = false
        var firstPtsUs = Long.MIN_VALUE
        var startMs = 0L
        var lastTimeMs = -1L
        var frameDurationMs = 1_000L / format.getIntegerOrDefault(MediaFormat.KEY_FRAME_RATE, 30).coerceAtLeast(1)
        var minimumPtsUs = resumeUs ?: Long.MIN_VALUE
        var colorStandard = format.getIntegerOrDefault(MediaFormat.KEY_COLOR_STANDARD, 0)
        var fullRange = format.getIntegerOrDefault(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL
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
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val outputFormat = codec.outputFormat
                colorStandard = outputFormat.getIntegerOrDefault(MediaFormat.KEY_COLOR_STANDARD, colorStandard)
                fullRange = outputFormat.getIntegerOrDefault(
                    MediaFormat.KEY_COLOR_RANGE, if (fullRange) MediaFormat.COLOR_RANGE_FULL else MediaFormat.COLOR_RANGE_LIMITED,
                ) == MediaFormat.COLOR_RANGE_FULL
            }
            if (output < 0) continue
            var frame: CameraVideoFrame? = null
            var dueMs = 0L
            try {
                if (info.size > 0 && info.presentationTimeUs >= minimumPtsUs) {
                    if (firstPtsUs == Long.MIN_VALUE) {
                        firstPtsUs = info.presentationTimeUs
                        startMs = SystemClock.elapsedRealtime()
                    }
                    val timeMs = (info.presentationTimeUs - firstPtsUs).coerceAtLeast(0) / 1_000
                    if (lastTimeMs >= 0 && timeMs > lastTimeMs) {
                        frameDurationMs = (timeMs - lastTimeMs).coerceIn(1, 1_000)
                    }
                    lastTimeMs = timeMs
                    dueMs = startMs + timeMs
                    if (inUse() && (latest == null || SystemClock.elapsedRealtime() <= dueMs + 50)) {
                        frame = checkNotNull(codec.getOutputImage(output)) { "Video decoder returned no image" }.use {
                            CameraVideoFrame.from(it, rotation, colorStandard, fullRange, if (decoded == null) 640 else 1280)
                        }
                    }
                }
            } finally {
                codec.releaseOutputBuffer(output, false)
            }
            if (frame != null) {
                while (inUse()) {
                    val remaining = dueMs - SystemClock.elapsedRealtime()
                    if (remaining <= 0) break
                    Thread.sleep(minOf(remaining, 50))
                }
                if (inUse()) {
                    latest = Decoded(frame, info.presentationTimeUs, cache)
                    decoded?.invoke(frame)
                }
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                check(firstPtsUs != Long.MIN_VALUE || resumeUs != null) { "Camera video has no decodable frames" }
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()
                val delay = startMs + lastTimeMs + frameDurationMs - SystemClock.elapsedRealtime()
                if (lastTimeMs >= 0 && delay > 0) Thread.sleep(delay)
                inputEnded = false
                firstPtsUs = Long.MIN_VALUE
                lastTimeMs = -1L
                minimumPtsUs = Long.MIN_VALUE
            }
        }
    }

    private fun inUse() = !closed && SystemClock.elapsedRealtime() - lastReadMs < IDLE_MS

    private fun MediaFormat.getIntegerOrDefault(key: String, fallback: Int): Int =
        if (containsKey(key)) getInteger(key) else fallback

    private companion object {
        const val TIMEOUT_US = 5_000L
        const val IDLE_MS = 4_000L
    }
}
