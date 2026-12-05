package io.github.lecheeel.guise.ui.theme

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ThemeMode { SYSTEM, LIGHT, DARK }

internal data class Appearance(
    val mode: ThemeMode,
    val dynamicColor: Boolean,
    val customColor: Int?,
    val reduceNavigationMotion: Boolean,
)

internal class AppearancePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("guise.appearance", Context.MODE_PRIVATE)
    private val storedMode = prefs.getString("theme", null)
    private val state = MutableStateFlow(
        Appearance(
            mode = ThemeMode.entries.firstOrNull { it.name == storedMode } ?: ThemeMode.SYSTEM,
            dynamicColor = prefs.getBoolean("dynamicColor", true),
            customColor = prefs.getInt("customColor", 0).takeIf { it ushr 24 == 0xff },
            reduceNavigationMotion = prefs.getBoolean("reduceNavigationMotion", false),
        )
    )
    val appearance = state.asStateFlow()

    fun setMode(mode: ThemeMode) = save(state.value.copy(mode = mode))

    fun setDynamicColor(enabled: Boolean) = save(state.value.copy(dynamicColor = enabled))

    fun setCustomColor(color: Int?) = save(state.value.copy(dynamicColor = false, customColor = color))

    fun setReduceNavigationMotion(enabled: Boolean) {
        prefs.edit { putBoolean("reduceNavigationMotion", enabled) }
        state.value = state.value.copy(reduceNavigationMotion = enabled)
    }

    private fun save(appearance: Appearance) {
        prefs.edit()
            .putString("theme", appearance.mode.name)
            .putBoolean("dynamicColor", appearance.dynamicColor)
            .putInt("customColor", appearance.customColor ?: 0)
            .apply()
        state.value = appearance
    }
}
