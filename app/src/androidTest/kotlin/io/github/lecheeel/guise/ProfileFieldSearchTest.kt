package io.github.lecheeel.guise

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.store.ModuleStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class ProfileFieldSearchTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun searchesCollapsedSectionsAndPreservesUnconfirmedInputThroughRecreation() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val initial = HookProfiles(wifiSsid = "Keep my Wi-Fi")
        try {
            store.setDefaultProfile(initial)
            compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
            val search = compose.onNodeWithText(label(R.string.profile_search_fields))
            search.performTextInput("ＤＰＩ")
            search.performImeAction()
            val dpi = label(R.string.density_dpi)
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(dpi))
            compose.onNodeWithText(label(R.string.system_properties)).assertDoesNotExist()
            compose.onNodeWithText(dpi).performClick()

            val draftInput = compose.onNode(hasSetTextAction() and hasText("0"))
            compose.onNode(hasSetTextAction() and !hasText(label(R.string.profile_search_fields), substring = true))
                .performTextReplacement("0")
            draftInput.assertIsDisplayed()
            compose.onNodeWithText(label(R.string.profile_invalid_value)).assertIsDisplayed()
            compose.onNodeWithText(label(R.string.confirm)).assertIsNotEnabled()
            compose.activityRule.scenario.recreate()
            draftInput.assertIsDisplayed().performTextReplacement("288")
            compose.onNodeWithText(label(R.string.confirm)).performClick()

            assertEquals(initial, store.configuration.value.profile)
            search.performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription(label(R.string.profile_clear_field_search)).performClick()
            compose.onNodeWithText(label(R.string.profile_configured_only)).performScrollTo().performClick().assertIsSelected()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Keep my Wi-Fi"))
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
        val search = compose.onNodeWithText(label(R.string.profile_search_fields))
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(label(R.string.profile_search_fields)))
        search.performTextInput("DPI")
        search.performImeAction()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(label(R.string.profile_no_matching_fields)))
        compose.onNodeWithText(label(R.string.profile_no_matching_fields)).assertIsDisplayed()
        compose.onNodeWithContentDescription(label(R.string.profile_clear_field_search)).performClick()
        val carrierPreset = label(R.string.profile_carrier_preset)
        search.performTextInput(carrierPreset)
        search.performImeAction()
        val presetRow = hasText(carrierPreset) and !hasSetTextAction()
        compose.onNode(hasScrollAction()).performScrollToNode(presetRow)
        compose.onNode(presetRow).performClick()
        compose.onNodeWithText(label(R.string.profile_carrier_search)).assertIsDisplayed()
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
