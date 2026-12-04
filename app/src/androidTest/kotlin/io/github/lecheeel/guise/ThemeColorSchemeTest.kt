package io.github.lecheeel.guise

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.lecheeel.guise.ui.theme.ThemeColorSchemes
import io.github.lecheeel.guise.ui.theme.defaultGuiseColorScheme
import io.github.lecheeel.guise.ui.theme.parseThemeColor
import io.github.lecheeel.guise.ui.theme.themeColorHex
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeColorSchemeTest {
    @Test
    fun parsesOnlyOpaqueSixDigitColors() {
        val blue = 0xff0032ab.toInt()
        assertEquals(blue, parseThemeColor("  #0032ab "))
        assertEquals(blue, parseThemeColor("0032AB"))
        assertEquals("#0032AB", themeColorHex(blue))
        listOf("", "#", "#123", "#00000000", "+F0000", "-00001", "FG0000").forEach {
            assertNull(it, parseThemeColor(it))
        }
    }

    @Test
    fun materialPalettesUseDifferentLightAndDarkColorsAndReadableText() = runBlocking {
        val colors = listOf("#000000", "#FFFFFF", "#FF0000", "#00FF00", "#00FFFF", "#3568BD", "#7756BA")
        colors.forEach { hex ->
            val seed = requireNotNull(parseThemeColor(hex))
            val light = ThemeColorSchemes.load(seed, dark = false)
            val dark = ThemeColorSchemes.load(seed, dark = true)
            assertSame(light, ThemeColorSchemes.cached(seed, dark = false))
            assertNotEquals(hex, light.surface, dark.surface)
            assertNotEquals(hex, light.primary, defaultGuiseColorScheme(dark = false).primary)
            listOf(light, dark).forEach { scheme ->
                listOf(
                    scheme.primary to scheme.onPrimary,
                    scheme.primaryContainer to scheme.onPrimaryContainer,
                    scheme.secondaryContainer to scheme.onSecondaryContainer,
                    scheme.tertiaryContainer to scheme.onTertiaryContainer,
                    scheme.surfaceContainerLow to scheme.onSurface,
                    scheme.surfaceContainerLow to scheme.onSurfaceVariant,
                    scheme.error to scheme.onError,
                ).forEach { (background, foreground) ->
                    val contrast = contrast(background, foreground)
                    assertTrue("$hex: $background / $foreground has contrast $contrast", contrast >= 4.5f)
                }
            }
        }
    }

    private fun contrast(background: Color, foreground: Color): Float {
        val first = background.luminance()
        val second = foreground.luminance()
        return (max(first, second) + 0.05f) / (min(first, second) + 0.05f)
    }
}
