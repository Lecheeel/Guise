package io.github.lecheeel.guise

import android.os.Build
import androidx.activity.BackEventCompat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.WindowCompat
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import io.github.lecheeel.guise.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class AppearanceTest {
    @get:Rule(order = 0) val startup = StartupAccessRule()
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun selectingAThemeUpdatesTheSystemBarAndPersistsAcrossActivityRecreation() {
        val preferences = GlobalContext.get().get<AppearancePreferences>()
        val original = preferences.appearance.value
        try {
            compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
            compose.onNodeWithText(label(R.string.appearance_title)).performClick()
            compose.onNodeWithText(label(R.string.appearance_light)).performClick().assertIsSelected()
            compose.runOnIdle { assertTrue(hasDarkStatusBarIcons()) }
            compose.onNodeWithText(label(R.string.appearance_dark)).performClick().assertIsSelected()
            compose.runOnIdle { assertFalse(hasDarkStatusBarIcons()) }
            assertEquals(ThemeMode.DARK, AppearancePreferences(compose.activity).appearance.value.mode)

            compose.activityRule.scenario.recreate()
            compose.onNodeWithText(label(R.string.appearance_dark)).assertIsSelected()
            compose.runOnIdle { assertFalse(hasDarkStatusBarIcons()) }
        } finally {
            compose.runOnIdle { preferences.setMode(original.mode) }
        }
    }

    @Test
    fun reducedMotionCanBeChangedFromAppearanceAndPersistsAcrossActivityRecreation() {
        val preferences = GlobalContext.get().get<AppearancePreferences>()
        val original = preferences.appearance.value
        try {
            compose.runOnIdle { preferences.setReduceNavigationMotion(false) }
            compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
            compose.onNodeWithText(label(R.string.appearance_title)).performClick()
            val toggle = compose.onNodeWithText(label(R.string.appearance_reduce_motion))
            toggle.performScrollTo().assertIsOff().performClick().assertIsOn()
            val stored = AppearancePreferences(compose.activity).appearance.value
            assertEquals(original.copy(reduceNavigationMotion = true), stored)

            compose.activityRule.scenario.recreate()
            toggle.performScrollTo().assertIsOn().performClick().assertIsOff()
        } finally {
            compose.runOnIdle { preferences.setReduceNavigationMotion(original.reduceNavigationMotion) }
        }
    }

    @Test
    fun customColorSavesOnlyAfterConfirmationAndSurvivesRecreation() {
        val preferences = GlobalContext.get().get<AppearancePreferences>()
        val original = preferences.appearance.value
        try {
            compose.runOnIdle {
                preferences.setCustomColor(null)
                preferences.setDynamicColor(true)
            }
            openColorEditor()
            compose.onNodeWithContentDescription(label(R.string.appearance_color_blue)).performClick().assertIsSelected()
            assertEquals(null, preferences.appearance.value.customColor)

            val back = compose.activity.onBackPressedDispatcher
            compose.runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, 0.35f, BackEventCompat.EDGE_RIGHT)) }
            compose.runOnIdle { back.dispatchOnBackCancelled() }
            compose.onNodeWithContentDescription(label(R.string.appearance_color_blue)).assertIsSelected()
            compose.runOnIdle { back.onBackPressed() }
            compose.onNodeWithText(label(R.string.appearance_title)).assertIsDisplayed()
            assertEquals(null, preferences.appearance.value.customColor)

            compose.onNodeWithText(label(R.string.appearance_custom_color)).performClick()
            val field = compose.onNodeWithText(label(R.string.appearance_color_hex))
            val save = compose.onNodeWithText(label(R.string.settings_save))
            field.performTextReplacement("#G756BA")
            compose.onNodeWithText(label(R.string.appearance_color_hex_error)).assertIsDisplayed()
            save.assertIsNotEnabled()
            field.performTextReplacement("#7756ba")
            field.performImeAction()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithContentDescription(label(R.string.appearance_color_violet)).assertIsSelected()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText(label(R.string.settings_save)) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            save.performClick()

            val saved = AppearancePreferences(compose.activity).appearance.value
            assertEquals(0xff7756ba.toInt(), saved.customColor)
            assertFalse(saved.dynamicColor)
            compose.onNodeWithText("#7756BA").assertIsDisplayed()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val dynamic = compose.onNodeWithText(label(R.string.appearance_dynamic_color))
                dynamic.performClick()
                assertTrue(preferences.appearance.value.dynamicColor)
                dynamic.performClick()
                compose.onNodeWithText("#7756BA").assertIsDisplayed()
            }
        } finally {
            compose.runOnIdle {
                preferences.setCustomColor(original.customColor)
                preferences.setDynamicColor(original.dynamicColor)
            }
        }
    }

    private fun openColorEditor() {
        compose.onNodeWithContentDescription(label(R.string.app_settings_title)).performClick()
        compose.onNodeWithText(label(R.string.appearance_title)).performClick()
        compose.onNodeWithText(label(R.string.appearance_custom_color)).performClick()
    }

    private fun label(resId: Int) = compose.activity.getString(resId)

    private fun hasDarkStatusBarIcons(): Boolean {
        val window = compose.activity.window
        return WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
    }
}
