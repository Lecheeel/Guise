package io.github.lecheeel.guise

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppProfileDestination
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.DeviceProfileDestination
import io.github.lecheeel.guise.ui.GuiseApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.UUID

class ProfileTemplateTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun builtInNetworkPresetPreviewsSupportedFieldsWithoutChangingOtherDeviceSettings() {
        val services = GlobalContext.get()
        val profiles = services.get<ModuleStore.Hooker>()
        val templates = services.get<ProfileTemplateStore>()
        val original = profiles.configuration.value
        val originalLibrary = runBlocking { templates.list() }
        val device = original.device.copy(enabled = false, profile = HookProfiles(latitude = 1.2, longitude = 3.4))
        val expected = device.copy(profile = device.profile.copy(disableWifiLocation = true, disableCellLocation = true))
        lateinit var nav: NavHostController
        try {
            profiles.setDeviceProfile(device)
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DeviceProfileDestination) }
            openTemplates()
            compose.onNodeWithText(label(R.string.template_preset_large_text)).assertDoesNotExist()
            awaitText(label(R.string.template_preset_network_privacy))
            compose.onNodeWithText(label(R.string.template_preset_network_privacy)).performClick()
            compose.onNodeWithText(label(R.string.template_preview_detail)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()
            assertEquals(device, profiles.configuration.value.device)
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) { profiles.configuration.value.device == expected }
            assertEquals(originalLibrary, runBlocking { templates.list() })
        } finally {
            profiles.updateConfiguration { original }
        }
    }

    @Test
    fun templateMovesFromSharedProfileToAppDraftAndPreservesOtherFields() {
        val services = GlobalContext.get()
        val profiles = services.get<ModuleStore.Hooker>()
        val templates = services.get<ProfileTemplateStore>()
        val original = profiles.configuration.value
        val packageName = "com.android.settings"
        val title = "Lab ${UUID.randomUUID().toString().take(8)}"
        val source = HookProfiles(wifiSsid = "Template Wi-Fi", simPresent = false)
        val target = HookProfiles(packageName = packageName, timezone = "Etc/UTC")
        val expected = target.copy(wifiSsid = source.wifiSsid, simPresent = false)
        lateinit var nav: NavHostController
        try {
            profiles.setDefaultProfile(source)
            profiles.set(target)
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            compose.onNode(hasText(label(R.string.template_save_current)) and isEnabled()).performClick()
            compose.onNodeWithText(label(R.string.template_name)).performTextInput(title)
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            awaitText(title)
            assertEquals(source, runBlocking { templates.list().single { it.name == title } }.profile)

            Espresso.pressBack()
            compose.runOnIdle { nav.navigate(AppProfileDestination(packageName)) }
            awaitText(label(R.string.templates_title))
            openTemplates()
            awaitText(title)
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithText(label(R.string.template_preview_detail)).assertIsDisplayed()
            compose.onNodeWithText("Template Wi-Fi", substring = true).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()
            assertEquals(target, profiles.configuration.value.overrideFor(packageName))
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) { profiles.configuration.value.overrideFor(packageName) == expected }
            assertEquals(source, profiles.configuration.value.profile)
            assertEquals(original.device, profiles.configuration.value.device)
        } finally {
            profiles.updateConfiguration { original }
            runBlocking {
                templates.list().filter { it.kind == ProfileTemplateKind.APP && it.name == title }.forEach { templates.remove(it.id) }
            }
        }
    }

    @Test
    fun templateFileImportPreviewsNewNamesAndExportsOnlyTheCurrentKind() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val prefix = UUID.randomUUID().toString().take(8)
        val existing = HookProfiles(wifiSsid = "Local")
        val fixture = HookProfiles(wifiSsid = "Imported")
        val collision = ProfileTemplate(UUID.randomUUID().toString(), "$prefix Existing", ProfileTemplateKind.APP, fixture)
        val added = ProfileTemplate(UUID.randomUUID().toString(), "$prefix New", ProfileTemplateKind.APP, fixture)
        val wrongKind = ProfileTemplate(UUID.randomUUID().toString(), "$prefix Device", ProfileTemplateKind.DEVICE, fixture)
        val input = File.createTempFile("guise-templates-import", ".json", compose.activity.cacheDir)
        val output = File.createTempFile("guise-templates-export", ".json", compose.activity.cacheDir)
        val picker = TestFilePicker(Uri.fromFile(input), Uri.fromFile(output))
        lateinit var nav: NavHostController
        try {
            runBlocking {
                templates.add(collision.name, ProfileTemplateKind.APP, existing)
                templates.add(wrongKind.name, ProfileTemplateKind.DEVICE, existing)
            }
            input.outputStream().use { ProfileTemplateTransfer.write(it, listOf(collision, added, wrongKind)) }
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    nav = rememberNavController()
                    GuiseApp(navController = nav)
                }
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            compose.onNode(hasText(label(R.string.template_import)) and isEnabled()).performClick()
            awaitText(label(R.string.template_import_preview))
            compose.onNodeWithText(compose.activity.getString(R.string.template_import_counts, 1, 1)).assertIsDisplayed()
            assertEquals(null, runBlocking { templates.list().firstOrNull { it.id == added.id } })
            compose.onNodeWithText(label(R.string.template_import_confirm)).performClick()
            awaitText(added.name)
            compose.onNode(hasText(label(R.string.template_export)) and isEnabled()).performClick()
            compose.waitUntil(5_000) { output.length() > 0 }
            val exported = output.inputStream().use(ProfileTemplateTransfer::read)
            assertEquals(existing, exported.single { it.name == collision.name }.profile)
            assertEquals(added, exported.single { it.id == added.id })
            assertEquals(emptyList<ProfileTemplate>(), exported.filter { it.kind == ProfileTemplateKind.DEVICE })
            assertEquals(original, profiles.configuration.value)
        } finally {
            input.delete()
            output.delete()
            runBlocking { templates.list().filter { it.name.startsWith(prefix) }.forEach { templates.remove(it.id) } }
        }
    }

    private fun openTemplates() = compose.onNodeWithText(label(R.string.templates_title)).performScrollTo().performClick()

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun label(res: Int): String = compose.activity.getString(res)
}
