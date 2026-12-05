package io.github.lecheeel.guise

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lecheeel.guise.ui.theme.AppearancePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.UUID

class NavigationMotionPreferenceTest {
    @Test
    fun existingAppearancePreferencesKeepTheirValuesWhenChangingNavigationMotion() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "appearance-motion-${UUID.randomUUID()}"
        val prefs = target.getSharedPreferences(name, Context.MODE_PRIVATE)
        val isolated = object : ContextWrapper(target) {
            override fun getSharedPreferences(name: String, mode: Int) = prefs
        }
        try {
            check(prefs.edit().putString("theme", "DARK").putBoolean("dynamicColor", false)
                .putInt("customColor", 0xff7756ba.toInt()).commit())
            val original = prefs.all
            val preferences = AppearancePreferences(isolated)
            assertFalse(preferences.appearance.value.reduceNavigationMotion)

            preferences.setReduceNavigationMotion(true)
            val restarted = AppearancePreferences(isolated)
            assertEquals(original + ("reduceNavigationMotion" to true), prefs.all)
            assertEquals(preferences.appearance.value, restarted.appearance.value)

            restarted.setReduceNavigationMotion(false)
            assertEquals(original + ("reduceNavigationMotion" to false), prefs.all)
        } finally {
            target.deleteSharedPreferences(name)
        }
    }
}
