package io.github.lecheeel.guise.data.repository.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.InputStream

internal object ProfileTemplateQr {
    private const val QR_SIZE = 768
    private const val MAX_QR_BYTES = 1700
    private const val MAX_IMAGE_SIDE = 1600

    fun encode(template: ProfileTemplate): Bitmap {
        val contents = ProfileTemplateTransfer.compactTemplate(template)
        if (contents.encodeToByteArray().size > MAX_QR_BYTES) throw TemplateQrTooLarge()
        val matrix = QRCodeWriter().encode(contents, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE, mapOf(
            EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        ))
        val bitmap = Bitmap.createBitmap(QR_SIZE, QR_SIZE, Bitmap.Config.RGB_565)
        val row = IntArray(QR_SIZE)
        repeat(QR_SIZE) { y ->
            for (x in row.indices) row[x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            bitmap.setPixels(row, 0, QR_SIZE, 0, y, QR_SIZE, 1)
        }
        return bitmap
    }

    fun read(open: () -> InputStream): List<ProfileTemplate> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while ((longest - 1) / sample + 1 > MAX_IMAGE_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = checkNotNull(open().use { BitmapFactory.decodeStream(it, null, options) })
        try {
            return decode(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(bitmap: Bitmap): List<ProfileTemplate> {
        val width = bitmap.width
        val height = bitmap.height
        require(width <= MAX_IMAGE_SIDE && height <= MAX_IMAGE_SIDE)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val luminance = RGBLuminanceSource(width, height, pixels)
        val hints = mapOf(DecodeHintType.TRY_HARDER to true)
        val text = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(luminance)), hints).text
        return ProfileTemplateTransfer.read(text.byteInputStream()).also { require(it.size == 1) }
    }
}

internal class TemplateQrTooLarge : IllegalArgumentException()
