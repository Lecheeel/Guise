package io.github.lecheeel.guise.ui.theme

import android.util.LruCache
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.material3.dynamicColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val rgbHex = Regex("[0-9a-fA-F]{6}")

internal object ThemeColorSchemes {
    private data class Key(val seed: Int, val dark: Boolean)

    private val cache by lazy { LruCache<Key, ColorScheme>(16) }

    fun cached(seed: Int?, dark: Boolean): ColorScheme? =
        if (seed == null) defaultGuiseColorScheme(dark) else cache.get(Key(seed, dark))

    suspend fun load(seed: Int?, dark: Boolean): ColorScheme {
        if (seed == null) return defaultGuiseColorScheme(dark)
        val key = Key(seed, dark)
        return cache.get(key) ?: withContext(Dispatchers.Default) {
            cache.get(key) ?: dynamicColorScheme(seedColor = Color(seed), isDark = dark).also { cache.put(key, it) }
        }
    }
}

internal fun parseThemeColor(input: String): Int? {
    val hex = input.trim().removePrefix("#")
    return hex.takeIf(rgbHex::matches)?.toInt(16)?.or(0xff000000.toInt())
}

internal fun themeColorHex(color: Int): String =
    "#" + (color and 0xffffff).toString(16).padStart(6, '0').uppercase()
