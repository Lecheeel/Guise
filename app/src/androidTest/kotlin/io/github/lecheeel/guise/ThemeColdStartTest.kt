package io.github.lecheeel.guise

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import io.github.lecheeel.guise.ui.theme.ThemeColorSchemes
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.GlobalContext

class ThemeColdStartTest {
    @get:Rule val startup = StartupAccessRule(completed = false)

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun firstContentUsesTheSavedCustomPaletteWhenItIsNotCached() {
        val seed = 0xff89472e.toInt()
        assertNull(ThemeColorSchemes.cached(seed, dark = false))
        assertNull(ThemeColorSchemes.cached(seed, dark = true))
        val preferences = GlobalContext.get().get<AppearancePreferences>()
        val original = preferences.appearance.value
        try {
            preferences.setCustomColor(seed)
            ActivityScenario.launch(MainActivity::class.java).use {
                val setup = compose.onNodeWithTag("startup-setup")
                compose.waitUntil(5_000) { setup.isDisplayed() }
                setup.assertIsDisplayed()
                assertNotNull(ThemeColorSchemes.cached(seed, dark = false) ?: ThemeColorSchemes.cached(seed, dark = true))
            }
        } finally {
            preferences.setCustomColor(original.customColor)
            preferences.setDynamicColor(original.dynamicColor)
        }
    }
}
