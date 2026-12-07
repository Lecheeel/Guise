package io.github.lecheeel.guise

import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasContentDescription
import androidx.navigation.NavHostController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateKind
import io.github.lecheeel.guise.data.repository.profile.BuiltInProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.BuiltInTemplateVisibility
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateQr
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplate
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateStore
import io.github.lecheeel.guise.data.repository.profile.ProfileTemplateTransfer
import io.github.lecheeel.guise.data.repository.profile.TemplateQrResult
import io.github.lecheeel.guise.data.repository.profile.assembleTemplateQr
import io.github.lecheeel.guise.data.repository.profile.templateQrPayloads
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import io.github.lecheeel.guise.ui.AppProfileDestination
import io.github.lecheeel.guise.ui.DefaultProfileDestination
import io.github.lecheeel.guise.ui.DeviceProfileDestination
import io.github.lecheeel.guise.ui.GuiseApp
import io.github.lecheeel.guise.ui.ProfileTemplateImportReviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplatePreviewDestination
import io.github.lecheeel.guise.ui.ProfileTemplatesDestination
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfileReviseEditor
import io.github.lecheeel.guise.ui.screen.profile.editor.ProfilesReviseItemsDef
import io.github.lecheeel.guise.ui.screen.profile.editor.SupportedDeviceProfileGroups
import io.github.lecheeel.guise.ui.screen.profile.editor.applyTemplate
import io.github.lecheeel.guise.ui.screen.profile.template.writePng
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.UUID
import java.util.Base64
import kotlin.random.Random

class ProfileTemplateTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun builtInTemplatesApplyThroughTheSupportedEditors() {
        val presets = BuiltInProfileTemplate.entries
        val appEditors = ProfilesReviseItemsDef.flatten().filterIsInstance<ProfileReviseEditor.Editor<*>>()
        val deviceEditors = SupportedDeviceProfileGroups.flatten().filterIsInstance<ProfileReviseEditor.Editor<*>>()
        assertTrue(presets.size > 10)
        assertEquals(presets.size, presets.map { it.id }.distinct().size)
        assertEquals(presets.size, presets.map { it.profile }.distinct().size)
        for (preset in presets) {
            assertEquals(preset.id, preset.profile, appEditors.applyTemplate(HookProfiles.Empty, preset.profile))
        }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            assertTrue(presets.count { deviceEditors.applyTemplate(HookProfiles.Empty, it.profile).isAvailable } > 10)
        }
    }

    @Test
    fun copiesAndHidesABuiltInTemplateThenRestoresItThroughTheBackStack() {
        val services = GlobalContext.get()
        val profiles = services.get<ModuleStore.Hooker>()
        val templates = services.get<ProfileTemplateStore>()
        val visibility = services.get<BuiltInTemplateVisibility>()
        val original = profiles.configuration.value
        val preset = BuiltInProfileTemplate.NEARBY_NETWORK_PRIVACY
        val kind = ProfileTemplateKind.DEVICE
        val wasHidden = preset.id in visibility.hidden.value.getValue(kind)
        val title = label(preset.title)
        val copyName = "Preset ${UUID.randomUUID().toString().take(8)}"
        lateinit var nav: NavHostController
        try {
            compose.runOnIdle { visibility.setHidden(kind, preset, false) }
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DeviceProfileDestination) }
            openTemplates()
            val actions = compose.activity.getString(R.string.template_actions, title)
            fun openActions() {
                compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
                    .performScrollToNode(hasContentDescription(actions))
                compose.onNodeWithContentDescription(actions).performClick()
            }
            openActions()
            compose.onNodeWithText(label(R.string.template_copy_preset)).performClick()
            compose.onNodeWithText(label(R.string.template_name)).performTextReplacement(copyName)
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            val list = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
            list.performScrollToNode(hasText(copyName))
            val saved = runBlocking { templates.list().single { it.name == copyName } }
            assertEquals(HookProfiles(disableWifiLocation = true, disableCellLocation = true), saved.profile)
            assertEquals(kind, saved.kind)

            openActions()
            compose.onNodeWithText(label(R.string.template_hide_preset)).performClick()
            list.performScrollToNode(hasText(label(R.string.template_hidden_presets)))
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.template_hidden_presets)).performClick()
            val restore = compose.onNodeWithContentDescription(compose.activity.getString(R.string.template_restore_named_preset, title))
            restore.assertIsDisplayed()
            val back = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.28f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { back.dispatchOnBackCancelled() }
            restore.assertIsDisplayed().performClick()
            compose.onNodeWithText(label(R.string.template_no_hidden_presets)).assertIsDisplayed()
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.28f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.onBackPressed() }
            list.performScrollToNode(hasText(title))
            compose.onNodeWithText(title).assertIsDisplayed()
            assertEquals(saved, runBlocking { templates.list().single { it.name == copyName } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            compose.runOnIdle { visibility.setHidden(kind, preset, wasHidden) }
            runBlocking { templates.list().filter { it.name == copyName }.forEach { templates.remove(it.id) } }
        }
    }

    @Test
    fun templateLinkRequiresHttpsBeforeDownloading() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            GuiseApp(navController = nav)
        }
        compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
        openTemplates()
        compose.onNode(hasText(label(R.string.template_import)) and isEnabled()).performClick()
        compose.onNodeWithText(label(R.string.template_import_link)).performClick()
        val link = compose.onNodeWithText(label(R.string.template_link_address))
        val review = compose.onNodeWithText(label(R.string.template_link_review)).assertIsNotEnabled()
        link.performTextReplacement("http://example.org/templates.json")
        review.assertIsNotEnabled()
        link.performTextReplacement("https://name@example.org/templates.json")
        review.assertIsNotEnabled()
        link.performTextReplacement("https://example.org/templates.json")
        review.assertIsEnabled()
        compose.onNodeWithText(label(android.R.string.cancel)).performClick()
        compose.onNodeWithText(label(R.string.templates_title)).assertIsDisplayed()
    }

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
    fun predictiveReturnFromPreviewRestoresTheTemplateListPosition() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val prefix = UUID.randomUUID().toString().take(8)
        val fixtures = (1..20).map { index ->
            ProfileTemplate(UUID.randomUUID().toString(), "$prefix Template $index", ProfileTemplateKind.APP, HookProfiles(fontScale = 1.4f))
        }
        val last = fixtures.last()
        lateinit var nav: NavHostController
        try {
            profiles.setDefaultProfile(HookProfiles(timezone = "Etc/UTC"))
            runBlocking { templates.merge(fixtures) }
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            awaitText(fixtures.first().name)
            val list = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
            list.performScrollToNode(hasText(last.name))
            val row = compose.onNodeWithText(last.name).assertIsDisplayed()
            val rowY = row.fetchSemanticsNode().positionInRoot.y
            row.performClick()

            val apply = compose.onNodeWithText(label(R.string.template_apply_draft)).assertIsDisplayed()
            val startX = apply.fetchSemanticsNode().positionInRoot.x
            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.28f, BackEventCompat.EDGE_LEFT)) }
            assertTrue(apply.fetchSemanticsNode().positionInRoot.x > startX)
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<ProfileTemplatePreviewDestination>() == true) }
            apply.assertIsDisplayed()

            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.50f, BackEventCompat.EDGE_RIGHT)) }
            assertTrue(apply.fetchSemanticsNode().positionInRoot.x < startX)
            compose.runOnIdle { dispatcher.onBackPressed() }
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<ProfileTemplatesDestination>() == true) }
            assertEquals(rowY, row.fetchSemanticsNode().positionInRoot.y, 2f)

            row.performClick()
            apply.performClick()
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<DefaultProfileDestination>() == true) }
            assertEquals(HookProfiles(timezone = "Etc/UTC"), profiles.configuration.value.profile)
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            compose.waitUntil(5_000) { profiles.configuration.value.profile == HookProfiles(fontScale = 1.4f, timezone = "Etc/UTC") }
        } finally {
            profiles.updateConfiguration { original }
            runBlocking { fixtures.forEach { templates.remove(it.id) } }
        }
    }

    @Test
    fun savedTemplateCanBeRenamedFromItsRow() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val prefix = UUID.randomUUID().toString().take(8)
        val values = HookProfiles(fontScale = 1.4f)
        val template = runBlocking { templates.add("$prefix Original", ProfileTemplateKind.APP, values).first() }
        val collision = runBlocking { templates.add("$prefix Existing", ProfileTemplateKind.APP, values).first() }
        lateinit var nav: NavHostController
        try {
            compose.setContent {
                nav = rememberNavController()
                GuiseApp(navController = nav)
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            awaitText(template.name)
            compose.onNodeWithContentDescription(compose.activity.getString(R.string.template_actions, template.name)).performClick()
            compose.onNodeWithText(label(R.string.template_rename)).performClick()
            val nameInput = compose.onNodeWithText(label(R.string.template_name))
            val save = compose.onNode(hasText(label(R.string.settings_save)) and isEnabled())
            nameInput.performTextReplacement(collision.name)
            save.performClick()
            awaitText(label(R.string.template_duplicate_name))
            val nextName = "$prefix Updated"
            nameInput.performTextReplacement(nextName)
            save.performClick()
            awaitText(nextName)
            assertEquals(template.copy(name = nextName), runBlocking { templates.list().single { it.id == template.id } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            runBlocking {
                templates.remove(template.id)
                templates.remove(collision.id)
            }
        }
    }

    @Test
    fun savesAndImportsATemplateQrThroughTheFilePicker() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val title = "显示 ${UUID.randomUUID().toString().take(8)}"
        val template = runBlocking { templates.add(title, ProfileTemplateKind.APP, HookProfiles(fontScale = 1.4f)).first() }
        val png = File.createTempFile("guise-template-qr", ".png", compose.activity.cacheDir)
        val picker = TestFilePicker(Uri.fromFile(png), Uri.fromFile(png))
        lateinit var nav: NavHostController
        try {
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    nav = rememberNavController()
                    GuiseApp(navController = nav)
                }
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            awaitText(title)
            val actions = compose.onNodeWithContentDescription(compose.activity.getString(R.string.template_actions, title))
            actions.performClick()
            compose.onNodeWithText(label(R.string.template_qr_show)).performClick()
            val qrImage = compose.onNodeWithContentDescription(label(R.string.template_qr_image))
            compose.waitUntil(10_000) { runCatching { qrImage.assertIsDisplayed() }.isSuccess }
            compose.onNodeWithText(label(R.string.template_qr_save)).performClick()
            compose.waitUntil(5_000) { runCatching { qrImage.assertDoesNotExist() }.isSuccess }
            assertEquals(TemplateQrResult.Complete(template), assembleTemplateQr(sequenceOf(ProfileTemplateQr.read { png.inputStream() })))

            actions.performClick()
            compose.onNodeWithText(label(R.string.template_delete)).performClick()
            compose.onNodeWithText(label(R.string.template_delete)).performClick()
            compose.waitUntil(5_000) { runBlocking { templates.list().none { it.id == template.id } } }
            compose.onNode(hasText(label(R.string.template_import)) and isEnabled()).performClick()
            compose.onNodeWithText(label(R.string.template_import_qr_image)).performClick()
            awaitText(label(R.string.template_import_preview))
            assertEquals(null, runBlocking { templates.list().firstOrNull { it.id == template.id } })
            compose.onNodeWithText(compose.activity.getString(R.string.template_import_counts, 1, 0)).assertIsDisplayed()
            compose.onNode(hasText(label(R.string.template_import_confirm)) and hasClickAction()).assertIsEnabled().performClick()
            awaitImportedTemplate(nav, templates, template.id)
            assertEquals(template, runBlocking { templates.list().single { it.id == template.id } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            png.delete()
            runBlocking { templates.remove(template.id) }
        }
    }

    @Test
    fun importsSeveralQrImagesAcrossSelectionsOnlyAfterReview() {
        val services = GlobalContext.get()
        val templates = services.get<ProfileTemplateStore>()
        val profiles = services.get<ModuleStore.Hooker>()
        val original = profiles.configuration.value
        val template = ProfileTemplate(
            UUID.randomUUID().toString(),
            "多页 ${UUID.randomUUID().toString().take(8)}",
            ProfileTemplateKind.APP,
            HookProfiles(wifiSsid = Base64.getEncoder().encodeToString(Random(81).nextBytes(2900))),
        )
        val pages = templateQrPayloads(template)
        check(pages.size > 1)
        val files = pages.map { contents ->
            File.createTempFile("guise-part", ".png", compose.activity.cacheDir).apply { outputStream().use { writePng(contents, it) } }
        }
        val first = Uri.fromFile(files.last())
        var picks = 0
        val picker = TestFilePicker(first, first) {
            when (picks++) {
                0 -> listOf(first)
                else -> files.asReversed().map(Uri::fromFile)
            }
        }
        lateinit var nav: NavHostController
        try {
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    nav = rememberNavController()
                    GuiseApp(navController = nav)
                }
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            compose.onNode(hasText(label(R.string.template_import)) and isEnabled()).performClick()
            compose.onNodeWithText(label(R.string.template_import_qr_image)).performClick()
            awaitText(compose.activity.getString(R.string.template_qr_import_progress, 1, pages.size))
            compose.onNodeWithText(label(R.string.template_import_preview)).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.template_qr_add_images)).performClick()
            awaitText(label(R.string.template_import_preview))
            assertTrue(runBlocking { templates.list().none { it.id == template.id } })
            compose.onNodeWithText(label(R.string.template_import_confirm)).performClick()
            awaitImportedTemplate(nav, templates, template.id)
            assertEquals(template, runBlocking { templates.list().single { it.id == template.id } })
            assertEquals(original, profiles.configuration.value)
        } finally {
            files.forEach(File::delete)
            runBlocking { templates.remove(template.id) }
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
            val deviceEntry = runBlocking {
                templates.add(collision.name, ProfileTemplateKind.APP, existing)
                templates.add(wrongKind.name, ProfileTemplateKind.DEVICE, existing)
                    .single { it.kind == ProfileTemplateKind.DEVICE && it.name == wrongKind.name }
            }
            val crossKindId = deviceEntry.copy(name = "$prefix Existing ID", kind = ProfileTemplateKind.APP)
            input.outputStream().use { ProfileTemplateTransfer.write(it, listOf(collision, crossKindId, added, wrongKind)) }
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    nav = rememberNavController()
                    GuiseApp(navController = nav)
                }
            }
            compose.runOnIdle { nav.navigate(DefaultProfileDestination) }
            openTemplates()
            fun reviewImport() {
                compose.onNode(hasText(label(R.string.template_import)) and isEnabled()).performClick()
                compose.onNodeWithText(label(R.string.template_import_file)).performClick()
                awaitText(label(R.string.template_import_preview))
                compose.runOnIdle {
                    assertTrue(nav.currentDestination?.hasRoute<ProfileTemplateImportReviewDestination>() == true)
                }
            }
            reviewImport()
            compose.onNodeWithText(compose.activity.getString(R.string.template_import_counts, 1, 2)).assertIsDisplayed()
            compose.onNode(hasText(collision.name) and hasText(label(R.string.template_import_skipped))).assertIsDisplayed()
            compose.onNode(hasText(added.name) and hasClickAction()).performClick()
            val value = compose.onNodeWithText("Imported").assertIsDisplayed()
            val originalX = value.fetchSemanticsNode().positionInRoot.x
            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.28f, BackEventCompat.EDGE_LEFT))
            }
            assertTrue(value.fetchSemanticsNode().positionInRoot.x > originalX)
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            value.assertIsDisplayed()
            assertEquals(null, runBlocking { templates.list().firstOrNull { it.id == added.id } })
            compose.runOnIdle {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.24f, BackEventCompat.EDGE_RIGHT))
            }
            assertTrue(value.fetchSemanticsNode().positionInRoot.x < originalX)
            compose.runOnIdle { dispatcher.onBackPressed() }
            compose.runOnIdle { assertTrue(nav.currentDestination?.hasRoute<ProfileTemplatesDestination>() == true) }
            assertEquals(null, runBlocking { templates.list().firstOrNull { it.id == added.id } })
            reviewImport()
            compose.onNodeWithText(label(R.string.template_import_confirm)).performClick()
            awaitImportedTemplate(nav, templates, added.id)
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

    private fun openTemplates() = compose.onNode(hasText(label(R.string.templates_title)) and hasClickAction())
        .performScrollTo().performClick()

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun awaitImportedTemplate(nav: NavHostController, store: ProfileTemplateStore, id: String) {
        compose.waitUntil(10_000) {
            val returned = compose.runOnIdle { nav.currentDestination?.hasRoute<ProfileTemplatesDestination>() == true }
            returned && runBlocking { store.list().any { it.id == id } }
        }
    }

    private fun label(res: Int): String = compose.activity.getString(res)
}
