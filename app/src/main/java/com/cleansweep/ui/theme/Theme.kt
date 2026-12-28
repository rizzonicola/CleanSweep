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

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class AppTheme {
    SYSTEM,
    LIGHT,
    DARK,
    DARKER,
    AMOLED
}

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF00695F), onPrimary = Color.White,
    primaryContainer = Color(0xFFB9EBE2), onPrimaryContainer = Color(0xFF00201C),
    secondary = Color(0xFF1E6C34), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC9F2D2), onSecondaryContainer = Color(0xFF0B3316),
    tertiary = Color(0xFF7D5800), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE3A3), onTertiaryContainer = Color(0xFF3A2A00),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF4F7F6), onBackground = Color(0xFF17201E),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF17201E),
    surfaceVariant = Color(0xFFE0E8E6), onSurfaceVariant = Color(0xFF46554F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFF4F2),
    surfaceContainer = Color(0xFFE8EFED), surfaceContainerHigh = Color(0xFFE0E8E6),
    surfaceContainerHighest = Color(0xFFD7E1DE),
    outline = Color(0xFF5C6B66), outlineVariant = Color(0xFFB9C6C2)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF4FD8C7), onPrimary = Color(0xFF00332E),
    primaryContainer = Color(0xFF00594F), onPrimaryContainer = Color(0xFFB9EBE2),
    secondary = Color(0xFF7BD88A), onSecondary = Color(0xFF0B3316),
    secondaryContainer = Color(0xFF14532D), onSecondaryContainer = Color(0xFFC9F2D2),
    tertiary = Color(0xFFFFC857), onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF5C4300), onTertiaryContainer = Color(0xFFFFE3A3),
    error = Color(0xFFFF8A80), onError = Color(0xFF4A0E0A),
    errorContainer = Color(0xFF7A1F1A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1113), onBackground = Color(0xFFE6ECEA),
    surface = Color(0xFF0E1113), onSurface = Color(0xFFE6ECEA),
    surfaceVariant = Color(0xFF21282C), onSurfaceVariant = Color(0xFFB9C6C2),
    surfaceContainerLowest = Color(0xFF090C0E), surfaceContainerLow = Color(0xFF12181B),
    surfaceContainer = Color(0xFF171C1F), surfaceContainerHigh = Color(0xFF1E2529),
    surfaceContainerHighest = Color(0xFF262F34),
    outline = Color(0xFF8A9A96), outlineVariant = Color(0xFF33413D)
)

private val DarkerColorScheme = darkColorScheme(
    primary = Color(0xFF4FD8C7), onPrimary = Color(0xFF00332E),
    primaryContainer = Color(0xFF00594F), onPrimaryContainer = Color(0xFFB9EBE2),
    secondary = Color(0xFF7BD88A), onSecondary = Color(0xFF0B3316),
    secondaryContainer = Color(0xFF14532D), onSecondaryContainer = Color(0xFFC9F2D2),
    tertiary = Color(0xFFFFC857), onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF5C4300), onTertiaryContainer = Color(0xFFFFE3A3),
    error = Color(0xFFFF8A80), onError = Color(0xFF4A0E0A),
    errorContainer = Color(0xFF7A1F1A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF07090B), onBackground = Color(0xFFE6ECEA),
    surface = Color(0xFF07090B), onSurface = Color(0xFFE6ECEA),
    surfaceVariant = Color(0xFF171D20), onSurfaceVariant = Color(0xFFB9C6C2),
    surfaceContainerLowest = Color(0xFF040607), surfaceContainerLow = Color(0xFF0B0F11),
    surfaceContainer = Color(0xFF101619), surfaceContainerHigh = Color(0xFF161D20),
    surfaceContainerHighest = Color(0xFF1D262A),
    outline = Color(0xFF8A9A96), outlineVariant = Color(0xFF33413D)
)

private val AmoledColorScheme = darkColorScheme(
    primary = Color(0xFF4FD8C7), onPrimary = Color(0xFF00332E),
    primaryContainer = Color(0xFF00594F), onPrimaryContainer = Color(0xFFB9EBE2),
    secondary = Color(0xFF7BD88A), onSecondary = Color(0xFF0B3316),
    secondaryContainer = Color(0xFF14532D), onSecondaryContainer = Color(0xFFC9F2D2),
    tertiary = Color(0xFFFFC857), onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF5C4300), onTertiaryContainer = Color(0xFFFFE3A3),
    error = Color(0xFFFF8A80), onError = Color(0xFF4A0E0A),
    errorContainer = Color(0xFF7A1F1A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF000000), onBackground = Color(0xFFE6ECEA),
    surface = Color(0xFF000000), onSurface = Color(0xFFE6ECEA),
    surfaceVariant = Color(0xFF141A1C), onSurfaceVariant = Color(0xFFB9C6C2),
    surfaceContainerLowest = Color(0xFF000000), surfaceContainerLow = Color(0xFF000000),
    surfaceContainer = Color(0xFF050708), surfaceContainerHigh = Color(0xFF0B0F11),
    surfaceContainerHighest = Color(0xFF12181B),
    outline = Color(0xFF8A9A96), outlineVariant = Color(0xFF33413D)
)

val LocalAppTheme = staticCompositionLocalOf { AppTheme.SYSTEM }

val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp) // For dialogs
)

@Composable
fun CleanSweepTheme(
    theme: AppTheme = AppTheme.SYSTEM,
    useDynamicColors: Boolean = true,
    accentColorKey: String = "DEFAULT_BLUE",
    content: @Composable () -> Unit
) {
    val darkTheme = theme.isDark
    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current

    val colorScheme = when {
        // Handle special themes (AMOLED, DARKER) first.
        // If dynamic colors are on, a hybrid theme gets created.
        // combined with dynamic accent colors.
        (theme == AppTheme.AMOLED || theme == AppTheme.DARKER) -> {
            val baseColorScheme = if (theme == AppTheme.AMOLED) AmoledColorScheme else DarkerColorScheme
            if (useDynamicColors && supportsDynamic) {
                val dynamic = dynamicDarkColorScheme(context)
                baseColorScheme.copy(
                    primary = dynamic.primary,
                    onPrimary = dynamic.onPrimary,
                    primaryContainer = dynamic.primaryContainer,
                    onPrimaryContainer = dynamic.onPrimaryContainer,
                    secondary = dynamic.secondary,
                    onSecondary = dynamic.onSecondary,
                    secondaryContainer = dynamic.secondaryContainer,
                    onSecondaryContainer = dynamic.onSecondaryContainer,
                    tertiary = dynamic.tertiary,
                    onTertiary = dynamic.onTertiary,
                    tertiaryContainer = dynamic.tertiaryContainer,
                    onTertiaryContainer = dynamic.onTertiaryContainer
                )
            } else {
                val accentColor = predefinedAccentColors.find { it.key == accentColorKey }
                    ?: predefinedAccentColors.first()
                baseColorScheme.copy(primary = accentColor.darkColor, onPrimary = Color(0xFF003258))
            }
        }

        // For standard themes, fully replace with dynamic colors if enabled.
        useDynamicColors && supportsDynamic -> {
            // Dynamic accents, brand surfaces: identity (dark teal-tinted cards)
            // survives Material You instead of being replaced by it.
            val dynamic = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            val base = if (darkTheme) DarkColorScheme else LightColorScheme
            base.copy(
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
        }

        // For standard themes when dynamic colors are off, use predefined accents.
        else -> {
            val baseColorScheme = when (theme) {
                AppTheme.LIGHT -> LightColorScheme
                AppTheme.DARK -> DarkColorScheme
                // For SYSTEM theme when dynamic colors are off
                else -> if (darkTheme) DarkColorScheme else LightColorScheme
            }
            val accentColor = predefinedAccentColors.find { it.key == accentColorKey }
                ?: predefinedAccentColors.first()
            // Accent/onPrimary pairs are contrast-verified >=4.5:1 (see AccentColors).
            baseColorScheme.copy(
                primary = if (darkTheme) accentColor.darkColor else accentColor.lightColor,
                onPrimary = if (darkTheme) Color(0xFF003258) else Color.White
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars =
                !darkTheme
        }
    }

    CompositionLocalProvider(LocalAppTheme provides theme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = ExpressiveShapes,
            content = content
        )
    }
}

val AppTheme.isDark: Boolean
    @Composable
    @ReadOnlyComposable
    get() = when (this) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK, AppTheme.DARKER, AppTheme.AMOLED -> true
    }