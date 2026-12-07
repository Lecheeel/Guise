package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.util.LruCache
import android.util.Pair
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class CameraFrames(
    private val source: Bitmap? = null,
    private val video: CameraVideoFrame? = null,
    private val cache: Cache,
) {
    private data class Size(val width: Int, val height: Int)
    private data class JpegLayout(val size: Size)
    private data class PlaneLayout(val rowStride: Int, val pixelStride: Int, val length: Int)
    private data class YuvLayout(val size: Size, val planes: List<PlaneLayout>)

    class Cache {
        private data class Key(val frame: CameraFrames, val layout: Any)
        private data class Encoded(val value: Any, val bytes: Int)
        private val entries = object : LruCache<Key, Encoded>(MAX_CACHE_BYTES) {
            override fun sizeOf(key: Key, value: Encoded) = value.bytes
        }

        @Suppress("UNCHECKED_CAST")
        fun <T : Any> get(frame: CameraFrames, layout: Any, sizeOf: (T) -> Int, encode: () -> T): T {
            val key = Key(frame, layout)
            val existing = entries[key]?.value as? T
            if (existing != null) return existing
            val value = encode()
            val bytes = sizeOf(value)
            if (bytes <= MAX_CACHE_BYTES) entries.put(key, Encoded(value, bytes))
            return value
        }
    }

    private val preview by lazy {
        val bitmap = source ?: video?.bitmap()
        Pair(bitmap ?: Bitmap.createBitmap(TEST_COLORS, TEST_COLORS.size, 1, Bitmap.Config.ARGB_8888), bitmap == null)
    }

    fun preview(): Pair<Bitmap, Boolean> = preview

    @Synchronized
    fun jpeg(width: Int, height: Int): ByteBuffer? {
        if (!validSize(width, height, MAX_JPEG_PIXELS)) return null
        val size = Size(width, height)
        val buffer = cache.get(this, JpegLayout(size), ByteBuffer::capacity) {
            val output = ByteArrayOutputStream()
            if (video != null && width % 2 == 0 && height % 2 == 0) {
                val image = YuvImage(video.jpegNv21(width, height), ImageFormat.NV21, width, height, null)
                check(image.compressToJpeg(Rect(0, 0, width, height), 92, output))
            } else {
                render(size) { bitmap -> check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) }
            }
            output.toByteArray().directBuffer()
        }
        return buffer.readOnlyView()
    }

    @Synchronized
    fun nv21(width: Int, height: Int): ByteArray? {
        if (!validSize(width, height, MAX_YUV_PIXELS) || width % 2 != 0 || height % 2 != 0) return null
        val size = Size(width, height)
        return cache.get(this, size, ByteArray::size) {
            video?.nv21(width, height) ?: renderNv21(size)
        }
    }

    private fun renderNv21(size: Size) = render(size) { bitmap ->
        val (width, height) = size
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val output = ByteArray(pixels.size * 3 / 2)
        for (row in 0 until height) {
            for (column in 0 until width) {
                val index = row * width + column
                val color = pixels[index]
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                output[index] = ((66 * r + 129 * g + 25 * b + 128 shr 8) + 16).toByte()
                if (row % 2 == 0 && column % 2 == 0) {
                    val chroma = pixels.size + row / 2 * width + column
                    output[chroma] = ((112 * r - 94 * g - 18 * b + 128 shr 8) + 128).toByte()
                    output[chroma + 1] = ((-38 * r - 74 * g + 112 * b + 128 shr 8) + 128).toByte()
                }
            }
        }
        output
    }

    @Synchronized
    fun yuvPlanes(width: Int, height: Int, planes: Array<Image.Plane>): List<ByteBuffer>? {
        if (planes.size != 3 || !validSize(width, height, MAX_YUV_PIXELS) || width % 2 != 0 || height % 2 != 0) return null
        val layout = YuvLayout(Size(width, height), planes.map { PlaneLayout(it.rowStride, it.pixelStride, it.buffer.remaining()) })
        val validLayout = layout.planes.withIndex().all { (index, plane) ->
            val (rows, columns) = if (index == 0) height to width else height / 2 to width / 2
            val required = (rows - 1L) * plane.rowStride + (columns - 1L) * plane.pixelStride + 1
            plane.pixelStride in 1..4 && plane.rowStride > 0 && required <= plane.length && plane.length <= MAX_PLANE_BYTES
        }
        if (!validLayout) return null
        val buffers = cache.get(this, layout, { buffers -> buffers.sumOf(ByteBuffer::capacity) }) {
            val nv21 = checkNotNull(nv21(width, height))
            val size = width * height
            layout.planes.mapIndexed { index, plane ->
                val y = index == 0
                val rows = if (y) height else height / 2
                val columns = if (y) width else width / 2
                val buffer = ByteBuffer.allocateDirect(plane.length)
                val offset = when (index) {
                    0 -> 0
                    1 -> size + 1
                    else -> size
                }
                for (row in 0 until rows) {
                    val sourceRow = offset + row * width
                    val destinationRow = row * plane.rowStride
                    if (y && plane.pixelStride == 1) {
                        buffer.position(destinationRow)
                        buffer.put(nv21, sourceRow, columns)
                    } else {
                        for (column in 0 until columns) {
                            val sourceIndex = sourceRow + column * (if (y) 1 else 2)
                            buffer.put(destinationRow + column * plane.pixelStride, nv21[sourceIndex])
                        }
                    }
                }
                buffer.rewind()
                buffer
            }
        }
        return buffers.map { it.readOnlyView() }
    }

    private inline fun <T> render(size: Size, encode: (Bitmap) -> T): T {
        val (width, height) = size
        val bitmap = createBitmap(width, height)
        try {
            val canvas = Canvas(bitmap)
            val picture = source ?: video?.let { preview.first }
            if (picture == null) {
                val paint = Paint()
                TEST_COLORS.forEachIndexed { index, color ->
                    paint.color = color
                    canvas.drawRect(
                        (index * width / TEST_COLORS.size).toFloat(), 0f,
                        ((index + 1) * width / TEST_COLORS.size).toFloat(), height.toFloat(), paint,
                    )
                }
            } else {
                canvas.drawColor(Color.BLACK)
                canvas.drawBitmap(
                    picture, cropCameraFrame(picture.width, picture.height, width, height),
                    Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG),
                )
            }
            return encode(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun ByteArray.directBuffer(): ByteBuffer = ByteBuffer.allocateDirect(size).apply { put(this@directBuffer); rewind() }

    private fun ByteBuffer.readOnlyView() = asReadOnlyBuffer().order(ByteOrder.nativeOrder())

    private fun validSize(width: Int, height: Int, maxPixels: Int) =
        width > 0 && height > 0 && width.toLong() * height <= maxPixels

    private companion object {
        const val MAX_YUV_PIXELS = 4_200_000
        const val MAX_JPEG_PIXELS = 16_000_000
        const val MAX_CACHE_BYTES = 24 * 1024 * 1024
        const val MAX_PLANE_BYTES = 12 * 1024 * 1024
        val TEST_COLORS = intArrayOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.GREEN, Color.MAGENTA, Color.RED, Color.BLUE, Color.BLACK)
    }
}

internal fun cropCameraFrame(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int, alignment: Int = 1): Rect {
    val cropWidth = (sourceHeight.toLong() * width / height).coerceIn(alignment.toLong(), sourceWidth.toLong())
        .toInt() / alignment * alignment
    val cropHeight = (sourceWidth.toLong() * height / width).coerceIn(alignment.toLong(), sourceHeight.toLong())
        .toInt() / alignment * alignment
    val left = (sourceWidth - cropWidth) / 2 / alignment * alignment
    val top = (sourceHeight - cropHeight) / 2 / alignment * alignment
    return Rect(left, top, left + cropWidth, top + cropHeight)
}
