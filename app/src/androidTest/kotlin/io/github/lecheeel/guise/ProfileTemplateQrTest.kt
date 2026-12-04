package io.github.lecheeel.guise

import android.graphics.Bitmap
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.TemplateQrTooLarge
import io.github.lecheeel.guise.hook.profile.HookProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID

class ProfileTemplateQrTest {
    @Test
    fun pngRoundTripsUnicodeAndTemplateIdentity() {
        val source = ProfileTemplate(
            UUID.randomUUID().toString(),
            "显示字号",
            ProfileTemplateKind.APP,
            HookProfiles(fontScale = 1.4f, wifiSsid = "工作间"),
        )
        val bitmap = ProfileTemplateQr.encode(source)
        val buffer = ByteArrayOutputStream()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer))
        } finally {
            bitmap.recycle()
        }
        val png = buffer.toByteArray()
        assertEquals(listOf(source), ProfileTemplateQr.read { png.inputStream() })
    }

    @Test
    fun rejectsOversizeTemplateAndInvalidImage() {
        val source = ProfileTemplate(
            UUID.randomUUID().toString(),
            "Large",
            ProfileTemplateKind.APP,
            HookProfiles(wifiSsid = "值".repeat(1000)),
        )
        assertThrows(TemplateQrTooLarge::class.java) { ProfileTemplateQr.encode(source) }
        assertThrows(IllegalArgumentException::class.java) { ProfileTemplateQr.read { "invalid".byteInputStream() } }
    }
}
