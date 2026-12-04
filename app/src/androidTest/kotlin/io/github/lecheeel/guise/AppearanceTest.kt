package io.github.lecheeel.guise

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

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

    private fun label(resId: Int) = compose.activity.getString(resId)

    private fun hasDarkStatusBarIcons(): Boolean {
        val window = compose.activity.window
        return WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars
    }
}
