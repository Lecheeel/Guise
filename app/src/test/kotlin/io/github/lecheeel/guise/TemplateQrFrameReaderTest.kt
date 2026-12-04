package io.github.lecheeel.guise

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.lecheeel.guise.data.repository.profile.TemplateQrFrameReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

class TemplateQrFrameReaderTest {
    @Test
    fun readsPaddedCameraFramesWithoutChangingTheSourcePosition() {
        val text = "Guise QR frame"
        val size = 240
        val expected = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val reader = TemplateQrFrameReader()
        for ((pixelStride, padding) in listOf(1 to 0, 1 to 12, 2 to 37)) {
            val start = 11
            val rowStride = size * pixelStride + padding
            val length = rowStride * (size - 1) + pixelStride * (size - 1) + 1
            val plane = ByteBuffer.allocateDirect(start + length)
            repeat(size) { y ->
                repeat(size) { x ->
                    val value: Byte = if (expected[size - 1 - y, x]) 0 else -1
                    plane.put(start + y * rowStride + x * pixelStride, value)
                }
            }
            plane.position(start)
            assertEquals(text, reader.read(plane, size, size, rowStride, pixelStride))
            assertEquals(start, plane.position())
        }
    }

    @Test
    fun truncatedFramesAndBlankImagesDoNotProduceResults() {
        val reader = TemplateQrFrameReader()
        assertNull(reader.read(ByteBuffer.allocate(99), 10, 10, 10, 1))
        assertNull(reader.read(ByteBuffer.allocate(4000), 100_000, 100_000, 100_000, 1))
        assertNull(reader.read(ByteBuffer.allocate(2500), 50, 50, 50, 1))
    }
}
