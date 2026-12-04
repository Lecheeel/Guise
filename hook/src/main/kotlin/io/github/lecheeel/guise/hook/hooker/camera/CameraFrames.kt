package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.Image
import android.util.LruCache
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class CameraFrames(private val source: Bitmap?) {
    private data class Size(val width: Int, val height: Int)
    private data class PlaneLayout(val rowStride: Int, val pixelStride: Int, val length: Int)
    private data class YuvLayout(val size: Size, val planes: List<PlaneLayout>)

    private val nv21Frames = object : LruCache<Size, ByteArray>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: Size, value: ByteArray) = value.size
    }
    private val jpegFrames = object : LruCache<Size, ByteBuffer>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: Size, value: ByteBuffer) = value.capacity()
    }
    private val camera2Frames = object : LruCache<YuvLayout, List<ByteBuffer>>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: YuvLayout, value: List<ByteBuffer>) = value.sumOf { it.capacity() }
    }

    @Synchronized
    fun jpeg(width: Int, height: Int): ByteBuffer? {
        if (!validSize(width, height, MAX_JPEG_PIXELS)) return null
        val size = Size(width, height)
        val buffer = jpegFrames[size] ?: render(size) { bitmap ->
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output))
            output.toByteArray().directBuffer()
        }.also { jpegFrames.put(size, it) }
        return buffer.readOnlyView()
    }

    @Synchronized
    fun nv21(width: Int, height: Int): ByteArray? {
        if (!validSize(width, height, MAX_YUV_PIXELS) || width % 2 != 0 || height % 2 != 0) return null
        val size = Size(width, height)
        return nv21Frames[size] ?: render(size) { bitmap ->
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
        }.also { nv21Frames.put(size, it) }
    }

    @Synchronized
    fun yuvPlanes(width: Int, height: Int, planes: Array<Image.Plane>): List<ByteBuffer>? {
        if (planes.size != 3 || !validSize(width, height, MAX_YUV_PIXELS) || width % 2 != 0 || height % 2 != 0) return null
        val layout = YuvLayout(Size(width, height), planes.map { PlaneLayout(it.rowStride, it.pixelStride, it.buffer.remaining()) })
        val buffers = camera2Frames[layout] ?: run {
            val nv21 = checkNotNull(nv21(width, height))
            val size = width * height
            layout.planes.mapIndexed { index, plane ->
                val y = index == 0
                val rows = if (y) height else height / 2
                val columns = if (y) width else width / 2
                val required = (rows - 1L) * plane.rowStride + (columns - 1L) * plane.pixelStride + 1
                if (plane.pixelStride !in 1..4 || plane.rowStride <= 0 ||
                    required > plane.length || plane.length > MAX_PLANE_BYTES
                ) return null
                val bytes = ByteArray(plane.length)
                val offset = when (index) {
                    0 -> 0
                    1 -> size + 1
                    else -> size
                }
                for (row in 0 until rows) {
                    val sourceRow = offset + row * width
                    val destinationRow = row * plane.rowStride
                    if (y && plane.pixelStride == 1) {
                        nv21.copyInto(bytes, destinationRow, sourceRow, sourceRow + columns)
                    } else {
                        for (column in 0 until columns) {
                            val sourceIndex = sourceRow + column * (if (y) 1 else 2)
                            bytes[destinationRow + column * plane.pixelStride] = nv21[sourceIndex]
                        }
                    }
                }
                bytes.directBuffer()
            }.also { camera2Frames.put(layout, it) }
        }
        return buffers.map { it.readOnlyView() }
    }

    private inline fun <T> render(size: Size, encode: (Bitmap) -> T): T {
        val (width, height) = size
        val bitmap = createBitmap(width, height)
        try {
            val canvas = Canvas(bitmap)
            if (source == null) {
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
                val scale = minOf(width.toFloat() / source.width, height.toFloat() / source.height)
                val drawnWidth = (source.width * scale).toInt().coerceAtLeast(1)
                val drawnHeight = (source.height * scale).toInt().coerceAtLeast(1)
                val left = (width - drawnWidth) / 2
                val top = (height - drawnHeight) / 2
                canvas.drawBitmap(
                    source, null, Rect(left, top, left + drawnWidth, top + drawnHeight), Paint(Paint.FILTER_BITMAP_FLAG),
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
        const val MAX_CACHE_BYTES = 12 * 1024 * 1024
        const val MAX_PLANE_BYTES = 12 * 1024 * 1024
        val TEST_COLORS = intArrayOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.GREEN, Color.MAGENTA, Color.RED, Color.BLUE, Color.BLACK)
    }
}
