package io.github.lecheeel.guise.data.repository.profile

import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

internal class TemplateQrFrameReader {
    private var luminance = ByteArray(0)
    private val reader = QRCodeReader()

    fun read(plane: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): String? {
        if (width <= 0 || height <= 0 || width.toLong() * height > 2_500_000L || pixelStride <= 0) return null
        val rowWidth = (width - 1L) * pixelStride + 1
        val needed = (height - 1L) * rowStride + rowWidth
        if (rowStride < rowWidth || needed > plane.remaining()) return null
        val size = width * height
        if (luminance.size != size) luminance = ByteArray(size)
        val start = plane.position()
        val input = plane.duplicate()
        // Camera frames already have luminance in their first plane. The last row can omit padding.
        when {
            pixelStride == 1 && rowStride == width -> input.get(luminance)
            pixelStride == 1 -> {
                repeat(height) { row ->
                    input.position(start + row * rowStride)
                    input.get(luminance, row * width, width)
                }
            }
            else -> {
                repeat(height) { row ->
                    val offset = start + row * rowStride
                    val output = row * width
                    repeat(width) { column -> luminance[output + column] = input[offset + column * pixelStride] }
                }
            }
        }
        val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: ReaderException) {
            null
        }
    }
}
