package io.github.lecheeel.guise.hook.hooker.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaFormat

/** A decoder frame copied into tightly packed, limited-range BT.601 NV21. */
internal class CameraVideoFrame(
    val width: Int,
    val height: Int,
    private val data: ByteArray,
) {
    fun snapshot(ptsUs: Long): Array<Any> = arrayOf(width, height, data, ptsUs)

    fun jpegNv21(width: Int, height: Int): ByteArray {
        val limited = nv21(width, height)
        val ySize = width * height
        // The JPEG encoder consumes full-range YCbCr, while camera analysis uses video range.
        val full = ByteArray(limited.size)
        for (index in 0 until ySize) full[index] = FULL_LUMA[limited[index].toInt() and 255]
        for (index in ySize until full.size) full[index] = FULL_CHROMA[limited[index].toInt() and 255]
        return full
    }

    fun bitmap(): Bitmap {
        val size = width * height
        val colors = IntArray(size)
        for (row in 0 until height) {
            val rowOffset = row * width
            val uvOffset = size + row / 2 * width
            for (column in 0 until width) {
                val index = rowOffset + column
                val chroma = uvOffset + (column and -2)
                val y = ((data[index].toInt() and 255) - 16) * 298
                val v = (data[chroma].toInt() and 255) - 128
                val u = (data[chroma + 1].toInt() and 255) - 128
                colors[index] = Color.rgb(
                    rgbComponent(y + 409 * v), rgbComponent(y - 100 * u - 208 * v), rgbComponent(y + 516 * u),
                )
            }
        }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
    }

    fun nv21(outputWidth: Int, outputHeight: Int): ByteArray {
        if (width == outputWidth && height == outputHeight) return data
        val size = outputWidth * outputHeight
        val rect = fitCameraFrame(width, height, outputWidth, outputHeight, alignment = 2)
        val result = ByteArray(size + size / 2)
        result.fill(16, 0, size)
        result.fill(128.toByte(), size)
        val sourceColumns = IntArray(rect.width()) { it * width / rect.width() }
        for (row in 0 until rect.height()) {
            val destination = (rect.top + row) * outputWidth + rect.left
            val source = row * height / rect.height() * width
            if (row > 0 && source == (row - 1) * height / rect.height() * width) {
                result.copyInto(result, destination, destination - outputWidth, destination - outputWidth + rect.width())
            } else {
                sourceColumns.forEachIndexed { col, x -> result[destination + col] = data[source + x] }
            }
        }
        val chromaColumns = IntArray(rect.width() / 2) { it * (width / 2) / (rect.width() / 2) * 2 }
        for (row in 0 until rect.height() / 2) {
            val destination = size + (rect.top / 2 + row) * outputWidth + rect.left
            val source = width * height + (row * (height / 2) / (rect.height() / 2)) * width
            chromaColumns.forEachIndexed { column, x ->
                result[destination + column * 2] = data[source + x]
                result[destination + column * 2 + 1] = data[source + x + 1]
            }
        }
        return result
    }

    private fun rgbComponent(value: Int) = ((value + 128) shr 8).coerceIn(0, 255)

    private class Plane(plane: Image.Plane) {
        private val buffer = plane.buffer
        private val start = buffer.position()
        private val rowStride = plane.rowStride
        private val pixelStride = plane.pixelStride

        fun sample(x: Int, y: Int) = buffer.get(start + y * rowStride + x * pixelStride).toInt() and 255
    }

    companion object {
        private const val DECODED_SIDE = 640
        private val FULL_LUMA = ByteArray(256) { (((it - 16) * 255 + 109) / 219).coerceIn(0, 255).toByte() }
        private val FULL_CHROMA = ByteArray(256) { (((it - 16) * 255 + 112) / 224).coerceIn(0, 255).toByte() }

        fun from(image: Image, rotation: Int, colorStandard: Int, fullRange: Boolean): CameraVideoFrame {
            check(image.format == ImageFormat.YUV_420_888)
            val crop = image.cropRect
            check(crop.width() >= 2 && crop.height() >= 2)
            val scale = minOf(1.0, DECODED_SIDE.toDouble() / maxOf(crop.width(), crop.height()))
            val width = (crop.width() * scale).toInt().coerceAtLeast(2) and -2
            val height = (crop.height() * scale).toInt().coerceAtLeast(2) and -2
            val rotated = rotation == 90 || rotation == 270
            val outputWidth = if (rotated) height else width
            val outputHeight = if (rotated) width else height
            val size = width * height
            val data = ByteArray(size + size / 2)
            val (luma, u, v) = image.planes.map(::Plane)
            // Fixed-point coefficients for converting other decoder primaries to BT.601.
            val matrix = when (colorStandard) {
                MediaFormat.COLOR_STANDARD_BT709 -> intArrayOf(102, 196, 1014, -113, -74, 1007)
                MediaFormat.COLOR_STANDARD_BT2020 -> intArrayOf(118, 106, 1019, -61, -86, 1000)
                else -> null
            }
            val chromaWidth = width / 2
            val chromaHeight = height / 2
            val sourceX = IntArray(width) { crop.left + it * crop.width() / width }
            val sourceY = IntArray(height) { crop.top + it * crop.height() / height }
            for (row in 0 until chromaHeight) for (column in 0 until chromaWidth) {
                val x = sourceX[column * 2] / 2
                val y = sourceY[row * 2] / 2
                val rawU = u.sample(x, y) - 128
                val rawV = v.sample(x, y) - 128
                val limitedU = if (fullRange) rawU * 224 / 255 else rawU
                val limitedV = if (fullRange) rawV * 224 / 255 else rawV
                val yShift = if (matrix == null) 0 else (matrix[0] * limitedU + matrix[1] * limitedV + 512) shr 10
                val chroma = size + 2 * rotatedIndex(column, row, chromaWidth, chromaHeight, rotation)
                val outputU = if (matrix == null) limitedU else (matrix[2] * limitedU + matrix[3] * limitedV + 512) shr 10
                val outputV = if (matrix == null) limitedV else (matrix[4] * limitedU + matrix[5] * limitedV + 512) shr 10
                data[chroma] = (outputV + 128).coerceIn(16, 240).toByte()
                data[chroma + 1] = (outputU + 128).coerceIn(16, 240).toByte()
                for (dy in 0..1) for (dx in 0..1) {
                    val lumaX = column * 2 + dx
                    val lumaY = row * 2 + dy
                    val sample = luma.sample(sourceX[lumaX], sourceY[lumaY])
                    val limited = if (fullRange) (sample * 219 + 127) / 255 + 16 else sample
                    data[rotatedIndex(lumaX, lumaY, width, height, rotation)] = (limited + yShift).coerceIn(16, 235).toByte()
                }
            }
            return CameraVideoFrame(outputWidth, outputHeight, data)
        }

        private fun rotatedIndex(x: Int, y: Int, width: Int, height: Int, rotation: Int): Int = when (rotation) {
            90 -> x * height + height - y - 1
            180 -> (height - y - 1) * width + width - x - 1
            270 -> (width - x - 1) * height + y
            else -> y * width + x
        }
    }
}
