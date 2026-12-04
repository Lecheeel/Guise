package io.github.lecheeel.guise

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.repository.profile.BuiltInTemplateVisibility
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.data.repository.profile.templateQrPayloads
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.ui.screen.profile.template.TemplateImport
import io.github.lecheeel.guise.ui.screen.profile.template.TemplateImportType
import io.github.lecheeel.guise.ui.screen.profile.template.TemplateLibraryModel
import io.github.lecheeel.guise.ui.screen.profile.template.readImport
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
import kotlin.random.Random

class TemplateDocumentImportTest {
    @Test
    fun fileImportPreparesTemplatesForReview() = withLibrary { model, directory, context ->
        val template = fixture(HookProfiles(densityDpi = 420))
        val input = File(directory, "incoming.json")
        input.outputStream().use { ProfileTemplateTransfer.write(it, listOf(template)) }
        val request = TemplateImport(TemplateImportType.FILE, Uri.fromFile(input).toString())
        assertEquals(listOf(template), model.readImport(request, context.contentResolver))
        assertEquals(emptyList<ProfileTemplate>(), model.store.list())
    }

    @Test
    fun partialQrImportResumesAndLeavesTheStoreForExplicitConfirmation() = withLibrary { model, directory, context ->
        val content = Base64.getEncoder().encodeToString(Random(3).nextBytes(3_000))
        val template = fixture(HookProfiles(wifiSsid = content))
        val pages = templateQrPayloads(template).mapIndexed { index, payload ->
            val file = File(directory, "page-$index.png")
            val bitmap = ProfileTemplateQr.encode(payload)
            try {
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            Uri.fromFile(file).toString()
        }
        check(pages.size > 1)
        assertNull(model.readImport(TemplateImport(TemplateImportType.QR_IMAGE, pages.last()), context.contentResolver))
        assertEquals(1, model.qrParts?.received)
        val remaining = TemplateImport(TemplateImportType.QR_IMAGE, pages.dropLast(1).asReversed())
        assertEquals(listOf(template), model.readImport(remaining, context.contentResolver))
        assertNull(model.qrParts)
        assertEquals(emptyList<ProfileTemplate>(), model.store.list())
    }

    private fun fixture(profile: HookProfiles) =
        ProfileTemplate(UUID.randomUUID().toString(), "Import fixture", ProfileTemplateKind.APP, profile)

    private fun withLibrary(block: suspend (TemplateLibraryModel, File, Context) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "guise-template-import").toFile()
        val storage = object : ContextWrapper(context) {
            override fun getFilesDir() = directory
        }
        val name = "guise-template-import-${UUID.randomUUID()}"
        val visibility = BuiltInTemplateVisibility(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        val model = TemplateLibraryModel(ProfileTemplateStore(storage), visibility, ProfileTemplateKind.APP, draft = null)
        try {
            block(model, directory, context)
        } finally {
            model.viewModelScope.cancel()
            context.deleteSharedPreferences(name)
            directory.deleteRecursively()
        }
        Unit
    }
}
