package io.github.lecheeel.guise

import android.content.ContextWrapper
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.BuiltInTemplateVisibility
import io.github.lecheeel.guise.data.repository.profile.DuplicateProfileTemplateName
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Locale
import java.util.UUID

class ProfileTemplateStoreTest {
    @Test
    fun hiddenPresetIdsPersistInTheirOwnLibraryAndRestoreIndividually() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "guise-template-visibility-test-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val preset = BuiltInProfileTemplate.NEARBY_NETWORK_PRIVACY
        val other = BuiltInProfileTemplate.UTC
        val app = ProfileTemplateKind.APP
        val device = ProfileTemplateKind.DEVICE
        try {
            val visibility = BuiltInTemplateVisibility(preferences)
            assertEquals(emptySet<String>(), visibility.hidden.value.getValue(app))
            instrumentation.runOnMainSync {
                visibility.setHidden(app, preset, true)
                visibility.setHidden(app, other, true)
            }
            val reopened = BuiltInTemplateVisibility(preferences)
            assertEquals(setOf(preset.id, other.id), reopened.hidden.value.getValue(app))
            assertEquals(emptySet<String>(), reopened.hidden.value.getValue(device))
            instrumentation.runOnMainSync {
                reopened.setHidden(device, preset, true)
                reopened.setHidden(app, preset, false)
            }
            val restored = BuiltInTemplateVisibility(preferences).hidden.value
            assertEquals(setOf(other.id), restored.getValue(app))
            assertEquals(setOf(preset.id), restored.getValue(device))
        } finally {
            preferences.edit().clear().commit()
            context.deleteSharedPreferences(name)
        }
    }

    @Test
    fun updatingValuesPreservesTemplateIdentityAndRejectsStaleOrEmptyEdits() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(target.cacheDir.toPath(), "guise-template-values-test").toFile()
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = directory
        }
        val store = ProfileTemplateStore(context)
        try {
            val values = HookProfiles(densityDpi = 288, timezone = "Etc/UTC")
            val template = store.add("Values", ProfileTemplateKind.APP, values).first()
            val other = store.add("Other", ProfileTemplateKind.DEVICE, HookProfiles(wifiSsid = "Test")).first()
            store.rename(template.id, "Renamed")
            val changed = values.copy(densityDpi = 344)
            val after = listOf(other, template.copy(name = "Renamed", profile = changed))
            assertEquals(after, store.replaceProfile(template.id, values, changed.copy(packageName = "example.test")))
            assertTrue(runCatching { store.replaceProfile(template.id, values, values.copy(densityDpi = 400)) }.isFailure)
            assertTrue(runCatching { store.replaceProfile(template.id, changed, HookProfiles.Empty) }.isFailure)
            assertEquals(after, ProfileTemplateStore(context).list())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun renamingKeepsTemplateIdentityOrderAndData() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(target.cacheDir.toPath(), "guise-template-rename-test").toFile()
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = directory
        }
        val store = ProfileTemplateStore(context)
        try {
            val values = HookProfiles(fontScale = 1.4f)
            val first = store.add("First", ProfileTemplateKind.APP, values).first()
            store.add("Existing", ProfileTemplateKind.APP, values)
            store.add("Renamed", ProfileTemplateKind.DEVICE, values)
            val before = store.list()
            val duplicate = runCatching { store.rename(first.id, "existing") }
            assertTrue(duplicate.exceptionOrNull() is DuplicateProfileTemplateName)
            assertEquals(before, store.list())
            val renamed = before.map { if (it.id == first.id) it.copy(name = "Renamed") else it }
            assertEquals(renamed, store.rename(first.id, " Renamed "))
            assertEquals(renamed, ProfileTemplateStore(context).list())
        } finally {
            directory.deleteRecursively()
        }
        Unit
    }

    @Test
    fun templatesPersistWithoutAnAppBindingAndNamesAreUniqueWithinTheirKind() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(target.cacheDir.toPath(), "guise-template-test").toFile()
        val context = object : ContextWrapper(target) {
            override fun getFilesDir(): File = directory
        }
        val first = ProfileTemplateStore(context)
        val original = first.list()
        val name = "模板-${UUID.randomUUID()}"
        val source = HookProfiles(packageName = "example.test", simOperator = "234015", simPresent = false)
        try {
            first.add(" $name ", ProfileTemplateKind.APP, source)
            val second = ProfileTemplateStore(context)
            val app = second.list().single { it.name == name }
            assertNull(app.profile.packageName)
            assertEquals(source.copy(packageName = null), app.profile)
            val duplicate = runCatching { first.add(name.uppercase(Locale.ROOT), ProfileTemplateKind.APP, source) }
            assertTrue(duplicate.exceptionOrNull() is DuplicateProfileTemplateName)
            second.add(name, ProfileTemplateKind.DEVICE, source.copy(simPresent = null))
            assertEquals(setOf(ProfileTemplateKind.APP, ProfileTemplateKind.DEVICE), first.list().filter { it.name == name }.map { it.kind }.toSet())
            val collision = app.copy(id = UUID.randomUUID().toString(), profile = app.profile.copy(wifiSsid = "ignored"))
            val added = ProfileTemplate(UUID.randomUUID().toString(), "$name imported", ProfileTemplateKind.APP, app.profile)
            val export = ByteArrayOutputStream()
            ProfileTemplateTransfer.write(export, listOf(collision, added))
            val incoming = ProfileTemplateTransfer.read(export.toByteArray().inputStream())
            first.merge(incoming)
            first.merge(incoming)
            assertEquals(added, second.list().single { it.name == added.name })
            assertEquals(app, second.list().single { it.kind == ProfileTemplateKind.APP && it.name == name })
            first.list().filter { it.name.startsWith(name) }.forEach { first.remove(it.id) }
            assertEquals(original, second.list())
        } finally {
            directory.deleteRecursively()
        }
    }
}
