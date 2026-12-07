package io.github.lecheeel.guise

import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.hook.store.ModuleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class DeviceCatalogEditorTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun brandFilterAndModelSearchPreviewAnExactVariantBeforeSaving() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(
            properties = PropertiesProfile(brand = "Keep my brand", model = "Keep my model", product = "Keep my product"),
            wifiSsid = "Keep my network",
        )
        val expected = initial.copy(properties = PropertiesProfile(brand = "Samsung", manufacturer = null, model = "SM-S928B", device = "e3q"))
        try {
            store.setDefaultProfile(initial)
            findSamsungVariant()
            pickSamsungVariant()
            profileField(R.string.model).assertIsOn()
            profileField(R.string.brand).assertIsOn()
            profileField(R.string.product).assertIsOn()
            profileField(R.string.profile_custom_properties).assertDoesNotExist()
            val device = profileField(R.string.device).assertIsOn()
            device.performClick().assertIsOff()
            device.performClick().assertIsOn()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()
            assertEquals(initial, store.configuration.value.profile)
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            compose.waitUntil(5_000) { store.configuration.value.profile == expected }
            assertEquals(original.copy(profile = expected), store.configuration.value)
        } finally {
            store.updateConfiguration { original }
        }
    }

    @Test
    fun previewReturnsThroughTheOriginalSearchAndKeepsSelectionsOnCancelAndRecreation() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(properties = PropertiesProfile(model = "Manual model"), densityDpi = 345)
        try {
            store.setDefaultProfile(initial)
            findSamsungVariant()
            pickSamsungVariant()
            profileField(R.string.model).assertIsOn()
            profileField(R.string.device).performClick().assertIsOff()
            val title = compose.onNodeWithText(label(R.string.device_catalog_preview)).assertIsDisplayed()
            val position = title.fetchSemanticsNode().positionInRoot.x
            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_LEFT)) }
            assertTrue(title.fetchSemanticsNode().positionInRoot.x > position)
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            profileField(R.string.model).assertIsOn()
            profileField(R.string.device).assertIsOff()

            compose.activityRule.scenario.recreate()
            awaitText(label(R.string.system_profile_select_fields))
            profileField(R.string.model).assertIsOn()
            profileField(R.string.device).assertIsOff()

            val recreatedBack = compose.activity.onBackPressedDispatcher
            val restoredPosition = title.fetchSemanticsNode().positionInRoot.x
            compose.runOnIdle { recreatedBack.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { recreatedBack.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.45f, BackEventCompat.EDGE_RIGHT)) }
            assertTrue(title.fetchSemanticsNode().positionInRoot.x < restoredPosition)
            compose.runOnIdle { recreatedBack.onBackPressed() }
            awaitText(samsungRow())
            compose.onNodeWithText(label(R.string.device_catalog_search)).assertTextContains("SM-S928B")
            compose.onNodeWithText("Samsung").assertIsDisplayed()
            assertEquals(initial, store.configuration.value.profile)

            pickSamsungVariant()
            profileField(R.string.model).assertIsOn()
            profileField(R.string.brand).performClick().assertIsOff()
            profileField(R.string.device).performClick().assertIsOff()
            compose.onNodeWithText(label(R.string.template_apply_draft)).performClick()
            assertEquals(initial, store.configuration.value.profile)
            compose.onNodeWithText(label(R.string.settings_save)).performClick()
            val expected = initial.copy(properties = initial.properties.copy(model = "SM-S928B"))
            compose.waitUntil(5_000) { store.configuration.value.profile == expected }
            assertEquals(original.copy(profile = expected), store.configuration.value)
        } finally {
            store.updateConfiguration { original }
        }
    }

    private fun findSamsungVariant() {
        compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.device_catalog_title)).performScrollTo().performClick()
        compose.onNodeWithText(label(R.string.device_catalog_all_brands)).performClick()
        compose.onNodeWithText(label(R.string.device_catalog_brand_search)).performTextInput("Samsun")
        awaitText("Samsung")
        compose.onNodeWithText("Samsung").performClick()
        awaitText(label(R.string.device_catalog_search))
        compose.onNodeWithText(label(R.string.device_catalog_search)).performTextInput("SM-S928B")
    }

    private fun pickSamsungVariant() {
        val row = samsungRow()
        awaitText(row)
        compose.onNodeWithText(row).performClick()
        awaitText(label(R.string.system_profile_select_fields))
    }

    private fun profileField(label: Int) = compose.onNode(hasText(this.label(label)) and isToggleable())

    private fun samsungRow() = compose.activity.getString(R.string.device_catalog_line, "Samsung", "SM-S928B", "e3q")

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun label(res: Int): String = compose.activity.getString(res)
}
