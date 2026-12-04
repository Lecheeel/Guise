package io.github.lecheeel.guise

import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID

class ProfileTemplateTransferTest {
    @Test
    fun roundTripsUnicodeAndDiscardsAppBindings() {
        val app = template("  实验模板  ", ProfileTemplateKind.APP)
        val device = template("实验模板", ProfileTemplateKind.DEVICE)
        val binding = app.copy(profile = app.profile.copy(packageName = "org.example.fixture"))

        val output = ByteArrayOutputStream()
        ProfileTemplateTransfer.write(output, listOf(binding, device))
        assertEquals(
            listOf(app.copy(name = "实验模板"), device),
            ProfileTemplateTransfer.read(("\uFEFF".encodeToByteArray() + output.toByteArray()).inputStream()),
        )
    }

    @Test
    fun mergeKeepsExistingNamesAndIdsWithoutBlockingOtherKinds() {
        val existing = template("Travel", ProfileTemplateKind.APP)
        val sameName = template("travel", ProfileTemplateKind.APP)
        val sameId = existing.copy(name = "Renamed")
        val otherKind = template("Travel", ProfileTemplateKind.DEVICE)
        assertEquals(listOf(otherKind), ProfileTemplateTransfer.newTemplates(listOf(existing), listOf(sameName, sameId, otherKind)))
        assertEquals(emptyList<ProfileTemplate>(), ProfileTemplateTransfer.newTemplates(listOf(otherKind, existing), listOf(otherKind)))
    }

    @Test
    fun rejectsInvalidVersionsAndRepeatedIds() {
        val versionTwo = """{"format":"guise-profile-templates","version":2,"templates":[]}"""
        assertThrows(IllegalArgumentException::class.java) { ProfileTemplateTransfer.read(versionTwo.byteInputStream()) }
        val first = template("First", ProfileTemplateKind.APP)
        val output = ByteArrayOutputStream()
        ProfileTemplateTransfer.write(output, listOf(first, first.copy(name = "Second")))
        assertThrows(IllegalArgumentException::class.java) { ProfileTemplateTransfer.read(output.toByteArray().inputStream()) }
    }

    private fun template(name: String, kind: ProfileTemplateKind) =
        ProfileTemplate(UUID.randomUUID().toString(), name, kind, HookProfiles(simOperator = "27401", wifiSsid = "研究室"))
}
