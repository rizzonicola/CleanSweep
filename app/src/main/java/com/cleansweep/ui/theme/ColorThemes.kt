/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Dynamic-colors hybrid (v1.0.2 behaviour): system accents over the
 * theme's own surfaces. Shared by the theme and the settings previews.
 */
fun ColorScheme.withDynamicAccents(dynamic: ColorScheme): ColorScheme = copy(
    primary = dynamic.primary, onPrimary = dynamic.onPrimary,
    primaryContainer = dynamic.primaryContainer,
    onPrimaryContainer = dynamic.onPrimaryContainer,
    secondary = dynamic.secondary, onSecondary = dynamic.onSecondary,
    secondaryContainer = dynamic.secondaryContainer,
    onSecondaryContainer = dynamic.onSecondaryContainer,
    tertiary = dynamic.tertiary, onTertiary = dynamic.onTertiary,
    tertiaryContainer = dynamic.tertiaryContainer,
    onTertiaryContainer = dynamic.onTertiaryContainer
)

/**
 * Base scheme for [palette] at brightness [mode] ([dark] is the resolved
 * darkness for SYSTEM). CLASSIC keeps its exact v1.0.2 darker/AMOLED
 * schemes; other palettes sink their dark surfaces. Single source used
 * by the theme and by the settings previews.
 */
fun colorThemeScheme(palette: AppColorTheme, mode: AppTheme, dark: Boolean): ColorScheme =
    when (mode) {
        AppTheme.AMOLED ->
            if (palette == AppColorTheme.CLASSIC) ClassicAmoledColorScheme
            else colorThemeScheme(palette, dark = true).sunkVariant(amoled = true)
        AppTheme.DARKER ->
            if (palette == AppColorTheme.CLASSIC) ClassicDarkerColorScheme
            else colorThemeScheme(palette, dark = true).sunkVariant(amoled = false)
        else -> colorThemeScheme(palette, dark)
    }

/**
 * User-selectable color theme (palette), orthogonal to brightness
 * ([AppTheme]: system/light/dark/darker/AMOLED) and to dynamic colors.
 *
 * [CLASSIC] is the pre-redesign CleanSweep palette, byte-for-byte the
 * schemes that shipped in v1.0.2, and the migration default: a stored
 * value that is absent or unknown resolves to it, so existing users keep
 * exactly their colors (and their stored dynamic/accent choices) until
 * they explicitly pick another theme. [CURRENT] is the redesign look,
 * which follows the system (Material You) palette. The remaining themes
 * are curated fixed palettes.
 */
enum class AppColorTheme {
    CLASSIC,
    CURRENT,
    GRAPHITE_TEAL,
    OCEAN,
    FOREST,
    NIGHT_VIOLET,
    WARM_AMBER
}

/** Migration-safe resolution: anything unknown/absent is [AppColorTheme.CLASSIC]. */
fun resolveAppColorTheme(stored: String?): AppColorTheme =
    AppColorTheme.entries.firstOrNull { it.name == stored } ?: AppColorTheme.CLASSIC

/**
 * Dynamic-colors default applied when the user explicitly selects this
 * theme: only [AppColorTheme.CURRENT] follows the system palette; the
 * classic and curated palettes show their own colors. The toggle stays
 * available afterwards and the accent choice is never overwritten.
 */
val AppColorTheme.dynamicColorsOnSelect: Boolean
    get() = this == AppColorTheme.CURRENT

/** Light/dark pair for a curated palette; darker/AMOLED derive from dark. */
internal class ThemePalette(val light: ColorScheme, val dark: ColorScheme)

/**
 * Dedicated warning color, deliberately not a palette role: tertiary is
 * teal/cyan/indigo in some palettes, which would lose the warning
 * meaning. Contrast-verified >= 4.5:1 on every palette background
 * (see ColorThemeTest).
 */
internal val WarningColorLight = Color(0xFF8A5A00)
internal val WarningColorDark = Color(0xFFFFB86F)

/**
 * Base scheme for [palette] at the given brightness, before dynamic-color
 * and accent overrides. The settings previews start from this and apply
 * the same darker/AMOLED sinking and dynamic/accent overrides as the
 * theme itself, so they show what selecting the palette applies.
 */
fun colorThemeScheme(palette: AppColorTheme, dark: Boolean): ColorScheme {
    val schemes = when (palette) {
        AppColorTheme.CLASSIC -> return if (dark) ClassicDarkColorScheme else ClassicLightColorScheme
        AppColorTheme.CURRENT -> ThemePalette(CurrentLightColorScheme, CurrentDarkColorScheme)
        AppColorTheme.GRAPHITE_TEAL -> ThemePalette(GraphiteTealLightColorScheme, GraphiteTealDarkColorScheme)
        AppColorTheme.OCEAN -> ThemePalette(OceanLightColorScheme, OceanDarkColorScheme)
        AppColorTheme.FOREST -> ThemePalette(ForestLightColorScheme, ForestDarkColorScheme)
        AppColorTheme.NIGHT_VIOLET -> ThemePalette(NightVioletLightColorScheme, NightVioletDarkColorScheme)
        AppColorTheme.WARM_AMBER -> ThemePalette(WarmAmberLightColorScheme, WarmAmberDarkColorScheme)
    }
    return if (dark) schemes.dark else schemes.light
}

/**
 * Darker/AMOLED variant of a dark scheme: accents and text colors are
 * preserved, only surfaces sink toward black (AMOLED all the way for
 * background/surface), which can only raise text contrast. CLASSIC does
 * not use this: it keeps its exact v1.0.2 darker/AMOLED schemes.
 */
internal fun ColorScheme.sunkVariant(amoled: Boolean): ColorScheme {
    fun sink(color: Color, keep: Float): Color = lerp(Color.Black, color, keep)
    return if (amoled) {
        copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = sink(surfaceContainer, 0.35f),
            surfaceContainerHigh = sink(surfaceContainerHigh, 0.5f),
            surfaceContainerHighest = sink(surfaceContainerHighest, 0.65f),
            surfaceVariant = sink(surfaceVariant, 0.6f)
        )
    } else {
        copy(
            background = sink(background, 0.55f),
            surface = sink(surface, 0.55f),
            surfaceContainerLowest = sink(surfaceContainerLowest, 0.55f),
            surfaceContainerLow = sink(surfaceContainerLow, 0.65f),
            surfaceContainer = sink(surfaceContainer, 0.7f),
            surfaceContainerHigh = sink(surfaceContainerHigh, 0.75f),
            surfaceContainerHighest = sink(surfaceContainerHighest, 0.8f),
            surfaceVariant = sink(surfaceVariant, 0.75f)
        )
    }
}

// Curated palettes: tonal schemes contrast-verified numerically
// (text pairs >= 4.5:1, outline/background >= 3:1, keep/delete hue
// distance >= 60 degrees; see ColorThemeTest, which re-checks them).

private val CurrentLightColorScheme = lightColorScheme(
    primary = Color(0xFF134DAA), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E1F8), onPrimaryContainer = Color(0xFF061937),
    secondary = Color(0xFF405777), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDE4EE), onSecondaryContainer = Color(0xFF141D29),
    tertiary = Color(0xFF4D4294), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDDBF0), onTertiaryContainer = Color(0xFF15112C),
    error = Color(0xFFAB3321), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8D8D3), onErrorContainer = Color(0xFF350E08),
    background = Color(0xFFF5F7FA), onBackground = Color(0xFF151A23),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF151A23),
    surfaceVariant = Color(0xFFDFE4EC), onSurfaceVariant = Color(0xFF35445F),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF2F4F8),
    surfaceContainer = Color(0xFFECEFF4), surfaceContainerHigh = Color(0xFFE6E9EF),
    surfaceContainerHighest = Color(0xFFDFE4EC), outline = Color(0xFF576B8E),
    outlineVariant = Color(0xFFC1C9D7)
)

private val CurrentDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA8C8FA), onPrimary = Color(0xFF061F47),
    primaryContainer = Color(0xFF183A72), onPrimaryContainer = Color(0xFFD1E1FA),
    secondary = Color(0xFFB8C4D5), onSecondary = Color(0xFF1C2530),
    secondaryContainer = Color(0xFF334257), onSecondaryContainer = Color(0xFFDEE4ED),
    tertiary = Color(0xFFBFB8EA), onTertiary = Color(0xFF17113B),
    tertiaryContainer = Color(0xFF291F6B), onTertiaryContainer = Color(0xFFDAD6F5),
    error = Color(0xFFFFAFA3), onError = Color(0xFF470E06),
    errorContainer = Color(0xFF722418), onErrorContainer = Color(0xFFFAD6D1),
    background = Color(0xFF101319), onBackground = Color(0xFFE7EAEE),
    surface = Color(0xFF101319), onSurface = Color(0xFFE7EAEE),
    surfaceVariant = Color(0xFF353F50), onSurfaceVariant = Color(0xFFC2C9D6),
    surfaceContainerLowest = Color(0xFF080A0C), surfaceContainerLow = Color(0xFF161B22),
    surfaceContainer = Color(0xFF1D222A), surfaceContainerHigh = Color(0xFF262C36),
    surfaceContainerHighest = Color(0xFF303845), outline = Color(0xFF8B99B1),
    outlineVariant = Color(0xFF414D62)
)

private val GraphiteTealLightColorScheme = lightColorScheme(
    primary = Color(0xFF13766D), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3F8F4), onPrimaryContainer = Color(0xFF073631),
    secondary = Color(0xFF3B6D5B), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDDEEE8), onSecondaryContainer = Color(0xFF142921),
    tertiary = Color(0xFF8D6811), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF8EDD3), onTertiaryContainer = Color(0xFF372806),
    error = Color(0xFFAB2F21), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8D7D3), onErrorContainer = Color(0xFF350D08),
    background = Color(0xFFF6F8F9), onBackground = Color(0xFF181D20),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF181D20),
    surfaceVariant = Color(0xFFE2E7E9), onSurfaceVariant = Color(0xFF3D4E57),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF3F5F7),
    surfaceContainer = Color(0xFFEDF1F2), surfaceContainerHigh = Color(0xFFE8ECED),
    surfaceContainerHighest = Color(0xFFE2E7E9), outline = Color(0xFF647882),
    outlineVariant = Color(0xFFC6CED2)
)

private val GraphiteTealDarkColorScheme = darkColorScheme(
    primary = Color(0xFF8DE2DA), onPrimary = Color(0xFF0F3D39),
    primaryContainer = Color(0xFF1C6E66), onPrimaryContainer = Color(0xFFD5F6F3),
    secondary = Color(0xFFB6D8CB), onSecondary = Color(0xFF1B3229),
    secondaryContainer = Color(0xFF305A4A), onSecondaryContainer = Color(0xFFDDEEE8),
    tertiary = Color(0xFFF7DA97), onTertiary = Color(0xFF473306),
    tertiaryContainer = Color(0xFF725718), onTertiaryContainer = Color(0xFFFAEED1),
    error = Color(0xFFFDAAA1), onError = Color(0xFF470C06),
    errorContainer = Color(0xFF722118), onErrorContainer = Color(0xFFFAD5D1),
    background = Color(0xFF121517), onBackground = Color(0xFFE9EBEC),
    surface = Color(0xFF121517), onSurface = Color(0xFFE9EBEC),
    surfaceVariant = Color(0xFF3C4448), onSurfaceVariant = Color(0xFFC7CED1),
    surfaceContainerLowest = Color(0xFF090B0B), surfaceContainerLow = Color(0xFF191D1F),
    surfaceContainer = Color(0xFF202527), surfaceContainerHigh = Color(0xFF2A2F32),
    surfaceContainerHighest = Color(0xFF363C3F), outline = Color(0xFF95A1A7),
    outlineVariant = Color(0xFF4A5459)
)

private val OceanLightColorScheme = lightColorScheme(
    primary = Color(0xFF0C6BA1), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3EAF8), onPrimaryContainer = Color(0xFF062537),
    secondary = Color(0xFF21747D), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5F2F6), onSecondaryContainer = Color(0xFF0B2E32),
    tertiary = Color(0xFF3040A6), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD6DAF5), onTertiaryContainer = Color(0xFF0C1131),
    error = Color(0xFFAD281F), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8D6D3), onErrorContainer = Color(0xFF360B08),
    background = Color(0xFFF5F8FA), onBackground = Color(0xFF151D23),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF151D23),
    surfaceVariant = Color(0xFFDEE7ED), onSurfaceVariant = Color(0xFF344E60),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF2F5F8),
    surfaceContainer = Color(0xFFEBF0F4), surfaceContainerHigh = Color(0xFFE5EBF0),
    surfaceContainerHighest = Color(0xFFDFE7EC), outline = Color(0xFF557891),
    outlineVariant = Color(0xFFC0CED8)
)

private val OceanDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9CD6F7), onPrimary = Color(0xFF062F47),
    primaryContainer = Color(0xFF185172), onPrimaryContainer = Color(0xFFD1EBFA),
    secondary = Color(0xFFA4D9DF), onSecondary = Color(0xFF143539),
    secondaryContainer = Color(0xFF245F66), onSecondaryContainer = Color(0xFFD8F0F3),
    tertiary = Color(0xFFB3BBEF), onTertiary = Color(0xFF0D143F),
    tertiaryContainer = Color(0xFF182472), onTertiaryContainer = Color(0xFFD4D8F7),
    error = Color(0xFFFDA7A1), onError = Color(0xFF470A06),
    errorContainer = Color(0xFF721E18), onErrorContainer = Color(0xFFFAD3D1),
    background = Color(0xFF0E1316), onBackground = Color(0xFFE7EBEE),
    surface = Color(0xFF0E1316), onSurface = Color(0xFFE7EBEE),
    surfaceVariant = Color(0xFF344551), onSurfaceVariant = Color(0xFFC1CED7),
    surfaceContainerLowest = Color(0xFF080B0D), surfaceContainerLow = Color(0xFF161D22),
    surfaceContainer = Color(0xFF1C252B), surfaceContainerHigh = Color(0xFF252F37),
    surfaceContainerHighest = Color(0xFF2F3D46), outline = Color(0xFF89A2B3),
    outlineVariant = Color(0xFF405564)
)

private val ForestLightColorScheme = lightColorScheme(
    primary = Color(0xFF1C784D), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4F7E7), onPrimaryContainer = Color(0xFF0A3320),
    secondary = Color(0xFF496F2F), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3F1DA), onSecondaryContainer = Color(0xFF1C2C11),
    tertiary = Color(0xFF845B15), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF8EAD3), onTertiaryContainer = Color(0xFF362507),
    error = Color(0xFFAD321F), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8D8D3), onErrorContainer = Color(0xFF360E08),
    background = Color(0xFFF5F9F7), onBackground = Color(0xFF16221A),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF16221A),
    surfaceVariant = Color(0xFFE0EBE4), onSurfaceVariant = Color(0xFF375C44),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF2F7F4),
    surfaceContainer = Color(0xFFECF3EF), surfaceContainerHigh = Color(0xFFE6EFE9),
    surfaceContainerHighest = Color(0xFFE0EBE4), outline = Color(0xFF5B8B6B),
    outlineVariant = Color(0xFFC2D6C9)
)

private val ForestDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA6DEC4), onPrimary = Color(0xFF153827),
    primaryContainer = Color(0xFF256547), onPrimaryContainer = Color(0xFFD8F3E6),
    secondary = Color(0xFFC3DAB4), onSecondary = Color(0xFF243319),
    secondaryContainer = Color(0xFF405C2D), onSecondaryContainer = Color(0xFFE4EFDC),
    tertiary = Color(0xFFF5D59E), onTertiary = Color(0xFF462F07),
    tertiaryContainer = Color(0xFF725118), onTertiaryContainer = Color(0xFFFAEBD1),
    error = Color(0xFFFDADA1), onError = Color(0xFF470E06),
    errorContainer = Color(0xFF722418), onErrorContainer = Color(0xFFFAD6D1),
    background = Color(0xFF111813), onBackground = Color(0xFFE8EDEA),
    surface = Color(0xFF111813), onSurface = Color(0xFFE8EDEA),
    surfaceVariant = Color(0xFF374E3F), onSurfaceVariant = Color(0xFFC3D5C9),
    surfaceContainerLowest = Color(0xFF080C0A), surfaceContainerLow = Color(0xFF17211A),
    surfaceContainer = Color(0xFF1E2922), surfaceContainerHigh = Color(0xFF27352C),
    surfaceContainerHighest = Color(0xFF324338), outline = Color(0xFF8EAF99),
    outlineVariant = Color(0xFF445F4D)
)

private val NightVioletLightColorScheme = lightColorScheme(
    primary = Color(0xFF5B2DA9), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE1D5F6), onPrimaryContainer = Color(0xFF190B32),
    secondary = Color(0xFF773C80), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDDBF0), onSecondaryContainer = Color(0xFF28122B),
    tertiary = Color(0xFF157184), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3F2F8), onTertiaryContainer = Color(0xFF072E36),
    error = Color(0xFFAD1F36), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8D3D9), onErrorContainer = Color(0xFF36080F),
    background = Color(0xFFF6F5FA), onBackground = Color(0xFF191523),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF191523),
    surfaceVariant = Color(0xFFE3DFEC), onSurfaceVariant = Color(0xFF41355F),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF4F2F8),
    surfaceContainer = Color(0xFFEEECF4), surfaceContainerHigh = Color(0xFFE9E6F0),
    surfaceContainerHighest = Color(0xFFE3DFEC), outline = Color(0xFF67568F),
    outlineVariant = Color(0xFFC7C0D8)
)

private val NightVioletDarkColorScheme = darkColorScheme(
    primary = Color(0xFFCAAFF8), onPrimary = Color(0xFF1E0647),
    primaryContainer = Color(0xFF391872), onPrimaryContainer = Color(0xFFE0D1FA),
    secondary = Color(0xFFDDB5E3), onSecondary = Color(0xFF331537),
    secondaryContainer = Color(0xFF5C2664), onSecondaryContainer = Color(0xFFEFD9F2),
    tertiary = Color(0xFFA1E4F2), onTertiary = Color(0xFF0A3943),
    tertiaryContainer = Color(0xFF186372), onTertiaryContainer = Color(0xFFD1F3FA),
    error = Color(0xFFFAA8B6), onError = Color(0xFF470611),
    errorContainer = Color(0xFF721827), onErrorContainer = Color(0xFFFAD1D8),
    background = Color(0xFF131019), onBackground = Color(0xFFE9E7EE),
    surface = Color(0xFF131019), onSurface = Color(0xFFE9E7EE),
    surfaceVariant = Color(0xFF3D3450), onSurfaceVariant = Color(0xFFC8C1D7),
    surfaceContainerLowest = Color(0xFF09080D), surfaceContainerLow = Color(0xFF1A1622),
    surfaceContainer = Color(0xFF211D2B), surfaceContainerHigh = Color(0xFF2A2537),
    surfaceContainerHighest = Color(0xFF363046), outline = Color(0xFF968AB2),
    outlineVariant = Color(0xFF4B4063)
)

private val WarmAmberLightColorScheme = lightColorScheme(
    primary = Color(0xFF835E07), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF8EDD3), onPrimaryContainer = Color(0xFF372806),
    secondary = Color(0xFF7D4621), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF6E2D5), onSecondaryContainer = Color(0xFF321B0B),
    tertiary = Color(0xFF1F7564), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD5F6EF), onTertiaryContainer = Color(0xFF0B322A),
    error = Color(0xFF8A144B), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF8D3E4), onErrorContainer = Color(0xFF37061D),
    background = Color(0xFFFAF8F5), onBackground = Color(0xFF241E14),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF241E14),
    surfaceVariant = Color(0xFFEDE7DE), onSurfaceVariant = Color(0xFF614F33),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF8F5F2),
    surfaceContainer = Color(0xFFF4F1EB), surfaceContainerHigh = Color(0xFFF0ECE5),
    surfaceContainerHighest = Color(0xFFECE7DF), outline = Color(0xFF927954),
    outlineVariant = Color(0xFFD9CFBF)
)

private val WarmAmberDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFBCE65), onPrimary = Color(0xFF473306),
    primaryContainer = Color(0xFF725718), onPrimaryContainer = Color(0xFFFAEED1),
    secondary = Color(0xFFEAC0A4), onSecondary = Color(0xFF3E220F),
    secondaryContainer = Color(0xFF703C1A), onSecondaryContainer = Color(0xFFF7E2D4),
    tertiary = Color(0xFFA6DDD2), onTertiary = Color(0xFF153731),
    tertiaryContainer = Color(0xFF266457), onTertiaryContainer = Color(0xFFD9F2ED),
    error = Color(0xFFF8A5CC), onError = Color(0xFF470624),
    errorContainer = Color(0xFF721842), onErrorContainer = Color(0xFFFAD1E4),
    background = Color(0xFF1A150F), onBackground = Color(0xFFEEEBE7),
    surface = Color(0xFF1A150F), onSurface = Color(0xFFEEEBE7),
    surfaceVariant = Color(0xFF524533), onSurfaceVariant = Color(0xFFD8CEC0),
    surfaceContainerLowest = Color(0xFF0D0B08), surfaceContainerLow = Color(0xFF231D16),
    surfaceContainer = Color(0xFF2C251C), surfaceContainerHigh = Color(0xFF383024),
    surfaceContainerHighest = Color(0xFF473D2E), outline = Color(0xFFB4A388),
    outlineVariant = Color(0xFF64553F)
)

