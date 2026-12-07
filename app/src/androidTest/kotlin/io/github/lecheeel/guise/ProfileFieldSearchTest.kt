package io.github.lecheeel.guise

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.lecheeel.guise.hook.profile.DeviceProfile
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.hook.store.ModuleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext
import kotlin.math.roundToInt

class ProfileFieldSearchTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun systemShuffleReplacesLegacySyntheticValuesInTheDraftAndOnSave() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(
            properties = PropertiesProfile(
                brand = "Guise",
                model = "Guise Phone 1",
                fingerprint = "Guise/guise_phone_1/guise_phone_1:15/ID/123:userdebug/test-keys",
                customProperties = mapOf("ro.product.brand" to "Guise", "ro.example.test" to "Keep"),
            ),
            wifiSsid = "Keep my Wi-Fi",
        )
        try {
            store.setDefaultProfile(initial)
            compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
            val shuffle = compose.activity.getString(R.string.profile_randomize_section, label(R.string.system_properties))
            fieldList.performScrollToNode(hasContentDescription(shuffle))
            compose.onNodeWithContentDescription(shuffle).performClick()
            val save = compose.onNode(hasText(label(R.string.settings_save)) and isEnabled())
            compose.waitUntil(5_000) { runCatching { save.assertIsDisplayed() }.isSuccess }
            assertEquals(initial, store.configuration.value.profile)
            save.performClick()
            compose.waitUntil(5_000) { store.configuration.value.profile != initial }
            val applied = store.configuration.value.profile
            assertTrue(checkNotNull(applied.properties.brand) != "Guise")
            assertTrue(checkNotNull(applied.properties.model) != "Guise Phone 1")
            assertEquals(mapOf("ro.example.test" to "Keep"), applied.properties.customProperties)
            assertEquals(initial.wifiSsid, applied.wifiSsid)
        } finally {
            store.updateConfiguration { original }
        }
    }

    @Test
    fun shuffleKeepsAGroupCollapsedAndFillsTheWholeGroupThroughSearch() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(wifiSsid = "Keep my Wi-Fi")
        try {
            store.setDefaultProfile(initial)
            compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
            val battery = label(R.string.profile_battery)
            val shuffleBattery = compose.activity.getString(R.string.profile_randomize_section, battery)
            val batterySection = hasText(battery) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
            fieldList.performScrollToNode(hasContentDescription(shuffleBattery))
            compose.onNodeWithContentDescription(shuffleBattery).performClick()
            compose.onNode(batterySection)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label(R.string.section_collapsed)))
            compose.onNodeWithText(label(R.string.profile_battery_level)).assertDoesNotExist()
            assertEquals(initial, store.configuration.value.profile)

            fieldList.performScrollToIndex(0)
            val search = compose.onNodeWithText(label(R.string.profile_search_fields)).performScrollTo()
            search.performTextInput(label(R.string.version_name))
            search.performImeAction()
            val shuffle = compose.activity.getString(R.string.profile_randomize_section, label(R.string.app_info))
            fieldList.performScrollToNode(hasContentDescription(shuffle))
            compose.onNodeWithContentDescription(shuffle).performClick()
            compose.onNodeWithText(label(R.string.version_code)).assertDoesNotExist()
            assertEquals(initial, store.configuration.value.profile)

            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            compose.waitUntil(5_000) { store.configuration.value.profile.versionCode != null }
            val applied = store.configuration.value.profile
            val (major, minor, patch) = checkNotNull(applied.versionName).split('.').map(String::toLong)
            assertEquals(major * 10_000 + minor * 100 + patch, applied.versionCode)
            assertTrue(checkNotNull(applied.batteryLevel) in 0..100)
            assertEquals(initial, applied.copy(versionName = null, versionCode = null, batteryLevel = null))
        } finally {
            store.updateConfiguration { original }
        }
    }

    @Test
    fun searchesCollapsedSectionsAndPreservesUnconfirmedInputThroughRecreation() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(wifiSsid = "Keep my Wi-Fi")
        try {
            store.setDefaultProfile(initial)
            compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
            compose.onNodeWithContentDescription(label(R.string.settings_reset_all)).assertIsDisplayed()
            val search = compose.onNodeWithText(label(R.string.profile_search_fields))
            search.performTextInput("ＤＰＩ")
            search.performImeAction()
            val dpi = label(R.string.density_dpi)
            fieldList.performScrollToNode(hasText(dpi))
            if (compose.activity.resources.configuration.screenWidthDp >= 840) {
                assertTrue(compose.onNodeWithText(dpi).fetchSemanticsNode().positionInRoot.x > search.fetchSemanticsNode().positionInRoot.x)
            }
            compose.onNodeWithText(label(R.string.system_properties)).assertDoesNotExist()
            compose.onNodeWithText(dpi).performClick()

            val initialConfiguration = compose.activity.resources.configuration
            fun widthPreview(density: Int): String {
                val width = (initialConfiguration.smallestScreenWidthDp.toDouble() * initialConfiguration.densityDpi / density)
                    .roundToInt().coerceAtLeast(1)
                return compose.activity.getString(R.string.profile_density_smallest_width, width)
            }
            val input = compose.onNode(hasSetTextAction() and !hasText(label(R.string.profile_search_fields), substring = true))
            input.performTextReplacement("344")
            val firstPreview = compose.onNodeWithText(widthPreview(344), useUnmergedTree = true)
            firstPreview.assertIsDisplayed()
            val draftInput = compose.onNode(hasSetTextAction() and hasText("0"))
            input.performTextReplacement("0")
            draftInput.assertIsDisplayed()
            firstPreview.assertDoesNotExist()
            compose.onNodeWithText(label(R.string.profile_invalid_value)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.confirm)).assertIsNotEnabled()
            compose.activityRule.scenario.recreate()
            draftInput.assertIsDisplayed().performTextReplacement("288")
            compose.onNodeWithText(widthPreview(288), useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.confirm)).performClick()

            assertEquals(initial, store.configuration.value.profile)
            search.performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription(label(R.string.profile_clear_field_search)).performClick()
            compose.onNodeWithText(label(R.string.profile_configured_only)).performScrollTo().performClick().assertIsSelected()
            fieldList.performScrollToNode(hasText("Keep my Wi-Fi"))
            compose.onNodeWithText(label(R.string.brand)).assertDoesNotExist()
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) { store.configuration.value.profile == initial.copy(densityDpi = 288) }
        } finally {
            store.updateConfiguration { original }
        }
    }

    @Test
    fun deviceEditorSearchFiltersUnsupportedFieldsAndFindsCarrierPresets() {
        compose.onNodeWithText(label(R.string.device_profile_title)).performScrollTo().performClick()
        compose.onNode(hasText(label(R.string.device_profile_enable)) and isToggleable())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        compose.onNodeWithText(label(R.string.device_profile_scope_title)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.device_profile_scope_offline)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.device_profile_request_scope)).assertDoesNotExist()
        val section = hasText(label(R.string.profile_carrier_title)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        fieldList.performScrollToNode(section)
        compose.onNode(section)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label(R.string.section_expanded)))
            .performClick()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label(R.string.section_collapsed)))
        val search = compose.onNodeWithText(label(R.string.profile_search_fields))
        search.performScrollTo()
        search.performTextInput("DPI")
        search.performImeAction()
        fieldList.performScrollToNode(hasText(label(R.string.profile_no_matching_fields)))
        compose.onNodeWithText(label(R.string.profile_no_matching_fields)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.profile_clear_field_search)).performClick()
        val carrierPreset = label(R.string.profile_carrier_preset)
        search.performTextInput(carrierPreset)
        search.performImeAction()
        val presetRow = hasText(carrierPreset) and !hasSetTextAction()
        fieldList.performScrollToNode(presetRow)
        compose.onNode(presetRow).performClick()
        compose.onNodeWithText(label(R.string.profile_carrier_search)).assertIsDisplayed()
        compose.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    @Test
    fun enablingABatteryProfileShowsTheOfflineScopeStatus() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value.device
        try {
            store.setDeviceProfile(DeviceProfile(profile = HookProfiles(batteryLevel = 37)))
            compose.onNodeWithText(label(R.string.device_profile_title)).performScrollTo().performClick()
            compose.onNodeWithText(label(R.string.device_profile_scope_title)).assertDoesNotExist()
            compose.onNode(hasText(label(R.string.device_profile_enable)) and isToggleable()).performClick()
            compose.onNodeWithText(label(R.string.device_profile_scope_offline)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.device_profile_request_scope)).assertDoesNotExist()

            val search = compose.onNodeWithText(label(R.string.profile_search_fields))
            val battery = label(R.string.profile_battery_level)
            search.performScrollTo().performTextInput(battery)
            search.performImeAction()
            val batteryRow = hasText(battery) and !hasSetTextAction()
            fieldList.performScrollToNode(batteryRow)
            compose.onNode(batteryRow).assertIsDisplayed()
        } finally {
            store.setDeviceProfile(original)
        }
    }

    @Test
    fun deviceEditorRebasesSavedBatteryValueAfterReturningFromTemplates() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value.device
        val first = DeviceProfile(enabled = true, profile = HookProfiles(batteryLevel = 37))
        val updated = DeviceProfile(enabled = true, profile = HookProfiles(batteryLevel = 82))
        val battery = label(R.string.profile_battery_level)
        val batteryRow = hasText(battery) and !hasSetTextAction()
        try {
            store.setDeviceProfile(first)
            compose.onNodeWithText(label(R.string.device_profile_title)).performScrollTo().performClick()

            val search = compose.onNodeWithText(label(R.string.profile_search_fields))
            search.performScrollTo().performTextInput(battery)
            search.performImeAction()
            fieldList.performScrollToNode(batteryRow)
            compose.onNodeWithText("37").assertIsDisplayed()

            compose.onNodeWithText(label(R.string.templates_title)).performScrollTo().performClick()
            store.setDeviceProfile(updated)
            compose.activityRule.scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }

            val returnedSearch = compose.onNodeWithText(label(R.string.profile_search_fields))
            returnedSearch.performScrollTo().performTextReplacement(battery)
            returnedSearch.performImeAction()
            fieldList.performScrollToNode(batteryRow)
            compose.onNodeWithText("82").assertIsDisplayed()
        } finally {
            store.setDeviceProfile(original)
        }
    }

    @Test
    fun recreatingTheTemplatePreviewKeepsItsEditorDraft() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val saved = HookProfiles(densityDpi = 288)
        try {
            store.setDefaultProfile(saved)
            compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
            val search = compose.onNodeWithText(label(R.string.profile_search_fields))
            search.performTextInput("DPI")
            search.performImeAction()
            val dpi = label(R.string.density_dpi)
            val density = hasText(dpi) and !hasSetTextAction()
            fieldList.performScrollToNode(density)
            compose.onNode(density).performClick()
            compose.onNode(hasSetTextAction() and hasText("288")).performTextReplacement("344")
            val input = compose.onNode(hasSetTextAction() and hasText("344"))
            compose.waitUntil(5_000) { runCatching { input.assertIsDisplayed() }.isSuccess }
            input.performImeAction()
            fieldList.performScrollToNode(density and hasText("344"))

            fieldList.performScrollToNode(hasText(label(R.string.templates_title)))
            compose.onNodeWithText(label(R.string.templates_title)).performClick()
            val preset = label(R.string.template_preset_large_text)
            fieldList.performScrollToNode(hasText(preset))
            compose.onNodeWithText(preset).performClick()
            compose.onNodeWithText(label(R.string.template_apply_draft)).assertIsDisplayed()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithText(preset).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()

            assertEquals(saved, store.configuration.value.profile)
            compose.onNode(hasText(label(R.string.settings_save)) and isEnabled()).performClick()
            compose.waitUntil(5_000) { store.configuration.value.profile != saved }
            assertEquals(HookProfiles(densityDpi = 344, fontScale = 1.3f), store.configuration.value.profile)
        } finally {
            store.updateConfiguration { original }
        }
    }

    private val fieldList get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))

    private fun label(id: Int) = compose.activity.getString(id)
}
