package com.cleansweep.p0

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.cleansweep.ui.theme.AppColorTheme
import com.cleansweep.ui.theme.AppTheme
import com.cleansweep.ui.theme.WarningColorDark
import com.cleansweep.ui.theme.WarningColorLight
import com.cleansweep.ui.theme.colorThemeScheme
import com.cleansweep.ui.theme.dynamicColorsOnSelect
import com.cleansweep.ui.theme.resolveAppColorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Color themes: migration default, dynamic-on-select semantics and
 * numeric contrast of every palette in light and dark. Pure JVM:
 * ColorScheme/Color are value classes with no Android dependency.
 */
class ColorThemeTest {

    // ---- Migration ----

    @Test
    fun `absent or unknown stored theme resolves to classic`() {
        assertEquals(AppColorTheme.CLASSIC, resolveAppColorTheme(null))
        assertEquals(AppColorTheme.CLASSIC, resolveAppColorTheme(""))
        assertEquals(AppColorTheme.CLASSIC, resolveAppColorTheme("NOPE"))
        assertEquals(AppColorTheme.CLASSIC, resolveAppColorTheme("classic"))
    }

    @Test
    fun `every stored theme name round-trips`() {
        AppColorTheme.entries.forEach { theme ->
            assertEquals(theme, resolveAppColorTheme(theme.name))
        }
    }

    @Test
    fun `only current follows system colors on select`() {
        assertTrue(AppColorTheme.CURRENT.dynamicColorsOnSelect)
        AppColorTheme.entries.filter { it != AppColorTheme.CURRENT }.forEach {
            assertFalse("$it must show its own colors on select", it.dynamicColorsOnSelect)
        }
    }

    @Test
    fun `at least classic current and four curated themes exist`() {
        assertTrue(AppColorTheme.entries.size >= 6)
    }

    // ---- Contrast ----

    private fun luminance(color: Color): Double {
        fun channel(c: Float): Double {
            val v = c.toDouble()
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = max(luminance(a), luminance(b)) to min(luminance(a), luminance(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun assertPair(label: String, fg: Color, bg: Color, minRatio: Double) {
        val ratio = contrast(fg, bg)
        assertTrue("$label contrast $ratio < $minRatio", ratio >= minRatio)
    }

    @Test
    fun `every palette meets text and ui contrast in light and dark`() {
        AppColorTheme.entries.forEach { palette ->
            listOf(false, true).forEach { dark ->
                val s: ColorScheme = colorThemeScheme(palette, dark)
                val at = "$palette dark=$dark"
                // Text pairs: WCAG AA normal text.
                assertPair("$at onPrimary/primary", s.onPrimary, s.primary, 4.5)
                assertPair("$at onPrimaryContainer", s.onPrimaryContainer, s.primaryContainer, 4.5)
                assertPair("$at onSecondary/secondary", s.onSecondary, s.secondary, 4.5)
                assertPair("$at onSecondaryContainer", s.onSecondaryContainer, s.secondaryContainer, 4.5)
                assertPair("$at onTertiary/tertiary", s.onTertiary, s.tertiary, 4.5)
                assertPair("$at onTertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer, 4.5)
                assertPair("$at onError/error", s.onError, s.error, 4.5)
                assertPair("$at onErrorContainer", s.onErrorContainer, s.errorContainer, 4.5)
                assertPair("$at onBackground/background", s.onBackground, s.background, 4.5)
                assertPair("$at onSurface/surface", s.onSurface, s.surface, 4.5)
                assertPair("$at onSurface/containerLow", s.onSurface, s.surfaceContainerLow, 4.5)
                assertPair("$at onSurfaceVariant/surfaceVariant", s.onSurfaceVariant, s.surfaceVariant, 4.5)
                assertPair("$at onSurfaceVariant/containerLow", s.onSurfaceVariant, s.surfaceContainerLow, 4.5)
                // Essential UI / large elements.
                assertPair("$at primary/background", s.primary, s.background, 3.0)
                assertPair("$at error/background", s.error, s.background, 3.0)
                assertPair("$at outline/background", s.outline, s.background, 3.0)
            }
        }
    }

    @Test
    fun `classic schemes keep exact v1_0_2 anchor colors in every mode`() {
        val light = colorThemeScheme(AppColorTheme.CLASSIC, AppTheme.LIGHT, dark = false)
        val dark = colorThemeScheme(AppColorTheme.CLASSIC, AppTheme.DARK, dark = true)
        val darker = colorThemeScheme(AppColorTheme.CLASSIC, AppTheme.DARKER, dark = true)
        val amoled = colorThemeScheme(AppColorTheme.CLASSIC, AppTheme.AMOLED, dark = true)
        assertEquals(Color(0xFF00695F), light.primary)
        assertEquals(Color(0xFFF4F7F6), light.background)
        assertEquals(Color(0xFF4FD8C7), dark.primary)
        assertEquals(Color(0xFF0E1113), dark.background)
        assertEquals(Color(0xFF12181B), dark.surfaceContainerLow)
        assertEquals(Color(0xFF07090B), darker.background)
        assertEquals(Color(0xFF0B0F11), darker.surfaceContainerLow)
        assertEquals(Color(0xFF000000), amoled.background)
        assertEquals(Color(0xFF000000), amoled.surfaceContainerLow)
        assertEquals(Color(0xFFFF8A80), amoled.error)
    }

    @Test
    fun `darker and amoled variants keep contrast in every palette`() {
        AppColorTheme.entries.forEach { palette ->
            listOf(AppTheme.DARKER, AppTheme.AMOLED).forEach { mode ->
                val s = colorThemeScheme(palette, mode, dark = true)
                val at = "$palette $mode"
                assertPair("$at onBackground/background", s.onBackground, s.background, 4.5)
                assertPair("$at onSurface/containerLow", s.onSurface, s.surfaceContainerLow, 4.5)
                assertPair("$at onSurfaceVariant/containerLow", s.onSurfaceVariant, s.surfaceContainerLow, 4.5)
                assertPair("$at primary/background", s.primary, s.background, 3.0)
                assertPair("$at error/background", s.error, s.background, 3.0)
                assertPair("$at outline/background", s.outline, s.background, 3.0)
                if (mode == AppTheme.AMOLED && palette != AppColorTheme.CLASSIC) {
                    assertEquals("$at background must be pure black", Color.Black, s.background)
                    assertEquals("$at surface must be pure black", Color.Black, s.surface)
                }
            }
        }
    }

    @Test
    fun `warning color keeps contrast on every palette surface`() {
        AppColorTheme.entries.forEach { palette ->
            val light = colorThemeScheme(palette, dark = false)
            val dark = colorThemeScheme(palette, dark = true)
            assertPair("$palette warning light/background", WarningColorLight, light.background, 4.5)
            assertPair("$palette warning light/containerLow", WarningColorLight, light.surfaceContainerLow, 4.5)
            assertPair("$palette warning dark/background", WarningColorDark, dark.background, 4.5)
            assertPair("$palette warning dark/containerLow", WarningColorDark, dark.surfaceContainerLow, 4.5)
        }
    }

    @Test
    fun `delete and keep hues stay far apart in every palette`() {
        fun hue(color: Color): Double {
            val r = color.red.toDouble(); val g = color.green.toDouble(); val b = color.blue.toDouble()
            val maxC = max(r, max(g, b)); val minC = min(r, min(g, b))
            if (maxC == minC) return 0.0
            val d = maxC - minC
            val h = when (maxC) {
                r -> ((g - b) / d) % 6.0
                g -> (b - r) / d + 2.0
                else -> (r - g) / d + 4.0
            }
            return (h * 60.0 + 360.0) % 360.0
        }
        AppColorTheme.entries.forEach { palette ->
            listOf(false, true).forEach { dark ->
                val s = colorThemeScheme(palette, dark)
                val diff = kotlin.math.abs(hue(s.primary) - hue(s.error))
                val circular = min(diff, 360.0 - diff)
                assertTrue(
                    "$palette dark=$dark keep/delete hue distance $circular too small",
                    circular >= 60.0
                )
            }
        }
    }
}
