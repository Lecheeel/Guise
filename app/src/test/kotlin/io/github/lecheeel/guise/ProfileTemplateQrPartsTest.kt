package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.DifferentTemplateQr
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.TemplateQrResult
import io.github.lecheeel.guise.data.repository.profile.assembleTemplateQr
import io.github.lecheeel.guise.data.repository.profile.templateQrPayloads
import io.github.lecheeel.guise.hook.profile.HookProfiles
import java.util.Base64
import java.util.UUID
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProfileTemplateQrPartsTest {
    @Test
    fun retainsOnlyUniquePartsAndRejectsAnotherTransfer() {
        val template = fixture(3)
        val parts = templateQrPayloads(template)
        check(parts.size > 2)
        val progress = assembleTemplateQr(sequenceOf(parts.last(), parts.last())) as TemplateQrResult.Incomplete
        assertEquals(1, progress.parts.received)
        assertThrows(DifferentTemplateQr::class.java) {
            assembleTemplateQr(sequenceOf(parts[0], templateQrPayloads(fixture(8))[1]), progress.parts)
        }
        assertEquals(1, progress.parts.received)
        assertEquals(TemplateQrResult.Complete(template), assembleTemplateQr(parts.dropLast(1).asSequence(), progress.parts))
    }

    @Test
    fun rejectsCorruptedPayloadAndConflictingDuplicate() {
        val parts = templateQrPayloads(fixture(5))
        val first = parts.first()
        val boundary = first.lastIndexOf(':') + 1
        val replacement = if (first[boundary] == 'A') "B" else "A"
        val corrupted = first.replaceRange(boundary, boundary + 1, replacement)
        assertThrows(IllegalArgumentException::class.java) { assembleTemplateQr(sequenceOf(first, corrupted)) }
        assertThrows(IllegalArgumentException::class.java) {
            assembleTemplateQr(sequenceOf(corrupted) + parts.drop(1).asSequence())
        }
    }

    @Test
    fun compressibleTemplateFitsOneCodeAndExistingJsonCodesStillRead() {
        val large = fixture(9).copy(profile = HookProfiles(wifiSsid = "测试".repeat(1000)))
        val small = large.copy(profile = HookProfiles(fontScale = 1.4f))
        for (template in listOf(large, small)) {
            val payload = templateQrPayloads(template).single()
            assertEquals(TemplateQrResult.Complete(template), assembleTemplateQr(sequenceOf(payload)))
        }
    }

    private fun fixture(seed: Int) = ProfileTemplate(
        UUID.randomUUID().toString(),
        "模板",
        ProfileTemplateKind.APP,
        HookProfiles(wifiSsid = Base64.getEncoder().encodeToString(Random(seed).nextBytes(4200))),
    )
}
