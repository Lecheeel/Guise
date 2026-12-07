package io.github.lecheeel.guise

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.lecheeel.guise.hook.profile.HookProfiles
import io.github.lecheeel.guise.hook.profile.item.PropertiesProfile
import io.github.lecheeel.guise.hook.store.ModuleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class BuildFingerprintImportTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun fingerprintPreviewKeepsCheckedFieldsThroughBackCancellationAndRecreation() {
        val store = GlobalContext.get().get<ModuleStore.Hooker>()
        val original = store.configuration.value
        val draft = HookProfiles(
            properties = PropertiesProfile(brand = "Manual brand", model = "Manual model", buildId = "Manual ID"),
            densityDpi = 340,
        )
        val fingerprint = "Example/fixture_global/fixture:16/AB1.234567.001/123:user/release-keys"
        val title = label(R.string.build_fingerprint_import)
        try {
            store.setDefaultProfile(draft)
            compose.onNodeWithText(label(R.string.dashboard_shared_profile)).performScrollTo().performClick()
            val search = compose.onNode(hasText(label(R.string.profile_search_fields)) and hasSetTextAction())
            search.performTextInput(title)
            search.performImeAction()
            val importRow = hasText(title) and hasClickAction() and !hasSetTextAction()
            scrollTo(importRow)
            compose.onNode(importRow).performClick()

            val input = compose.onNode(hasText(label(R.string.build_fingerprint_input)) and hasSetTextAction())
            compose.onNodeWithText(label(R.string.build_fingerprint_use_device)).performClick()
            input.assertTextContains(Build.FINGERPRINT).performTextReplacement("Incomplete")
            compose.onNodeWithText(label(R.string.build_fingerprint_invalid)).assertIsDisplayed()
            val apply = compose.onNodeWithText(label(R.string.template_apply_draft))
            apply.assertIsNotEnabled()
            input.performTextReplacement(fingerprint)
            input.performImeAction()

            val buildId = hasText(label(R.string.android_build_id)) and isToggleable()
            val device = hasText(label(R.string.device)) and isToggleable()
            scrollTo(device)
            compose.onNode(device).assertIsOn().performClick().assertIsOff()
            scrollTo(buildId)
            compose.onNode(buildId).assertIsOff().performClick().assertIsOn()

            val toolbar = compose.onNode(hasText(title) and !hasClickAction())
            val restingPosition = toolbar.fetchSemanticsNode().positionInRoot.x
            val dispatcher = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
            compose.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_LEFT)) }
            assertTrue(toolbar.fetchSemanticsNode().positionInRoot.x > restingPosition)
            compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
            compose.onNode(buildId).assertIsOn()

            compose.activityRule.scenario.recreate()
            scrollTo(device)
            compose.onNode(device).assertIsOff()
            scrollTo(buildId)
            compose.onNode(buildId).assertIsOn()
            apply.performClick()
            assertEquals(draft, store.configuration.value.profile)
            compose.onNodeWithText(label(R.string.settings_save)).performClick()

            val expected = draft.copy(properties = draft.properties.copy(
                product = "fixture_global", androidRelease = "16", buildId = "AB1.234567.001", fingerprint = fingerprint,
            ))
            compose.waitUntil(5_000) { store.configuration.value.profile == expected }
            assertEquals(original.copy(profile = expected), store.configuration.value)
        } finally {
            store.updateConfiguration { original }
        }
    }

    private fun scrollTo(matcher: SemanticsMatcher) {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(matcher)
    }

    private fun label(id: Int) = compose.activity.getString(id)
}
