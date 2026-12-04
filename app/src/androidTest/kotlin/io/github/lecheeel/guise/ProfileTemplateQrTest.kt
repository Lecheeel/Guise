package io.github.lecheeel.guise

import android.graphics.Bitmap
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.TemplateQrTooLarge
import io.github.lecheeel.guise.data.repository.profile.TemplateQrResult
import io.github.lecheeel.guise.data.repository.profile.assembleTemplateQr
import io.github.lecheeel.guise.data.repository.profile.templateQrPayloads
import io.github.lecheeel.guise.hook.profile.HookProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.Base64
import kotlin.random.Random

class ProfileTemplateQrTest {
    @Test
    fun pngRoundTripsUnicodeAndTemplateIdentity() {
        val source = ProfileTemplate(
            UUID.randomUUID().toString(),
            "显示字号",
            ProfileTemplateKind.APP,
            HookProfiles(fontScale = 1.4f, wifiSsid = "工作间"),
        )
        val payload = pngRoundTrip(templateQrPayloads(source).single())
        assertEquals(TemplateQrResult.Complete(source), assembleTemplateQr(sequenceOf(payload)))
    }

    @Test
    fun readsOutOfOrderPngPagesWithoutCountingDuplicates() {
        repeat(12) { index ->
            val source = ProfileTemplate(
                UUID.nameUUIDFromBytes("qr-$index".encodeToByteArray()).toString(),
                "显示字号",
                ProfileTemplateKind.APP,
                HookProfiles(wifiSsid = Base64.getEncoder().encodeToString(Random(index).nextBytes(2800))),
            )
            val payloads = templateQrPayloads(source).map(::pngRoundTrip)
            check(payloads.size > 1)
            val progress = assembleTemplateQr(sequenceOf(payloads.last(), payloads.last())) as TemplateQrResult.Incomplete
            assertEquals(1, progress.parts.received)
            assertEquals(payloads.size, progress.parts.total)
            assertEquals(TemplateQrResult.Complete(source), assembleTemplateQr(payloads.dropLast(1).asReversed().asSequence(), progress.parts))
        }
    }

    private fun pngRoundTrip(contents: String): String {
        val bitmap = ProfileTemplateQr.encode(contents)
        val buffer = ByteArrayOutputStream()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer))
        } finally {
            bitmap.recycle()
        }
        val png = buffer.toByteArray()
        return ProfileTemplateQr.read { png.inputStream() }
    }

    @Test
    fun rejectsOversizeTemplateAndInvalidImage() {
        val source = ProfileTemplate(
            UUID.randomUUID().toString(),
            "Large",
            ProfileTemplateKind.APP,
            HookProfiles(wifiSsid = Base64.getEncoder().encodeToString(Random(1).nextBytes(90_000))),
        )
        assertThrows(TemplateQrTooLarge::class.java) { templateQrPayloads(source) }
        assertThrows(IllegalArgumentException::class.java) { ProfileTemplateQr.read { "invalid".byteInputStream() } }
    }
}
