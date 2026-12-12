/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auramusic.app.BuildConfig

internal object TvSpacing {
    val safeHorizontal = 48.dp
    val safeVertical = 24.dp
    val gap = 16.dp
    val controlHeight = 48.dp
    val focusWidth = 3.dp
}

private val Navy = Color(0xFF0A1626)
private val WarmWhite = Color(0xFFF7F1E5)
private val SecondaryText = Color(0xFFC3CCD6)
private val Teal = Color(0xFF3FE3CB)
private val Panel = Color(0xFF14263D)
private val Control = Color(0xFF203853)

@Composable
internal fun TvProjectorTheme(
    pureBlack: Boolean,
    textScale: Float,
    content: @Composable () -> Unit,
) {
    if (!BuildConfig.PROJECTOR_BUILD) {
        content()
        return
    }
    val background = if (pureBlack) Color.Black else Navy
    val palette = remember(background) {
        darkColorScheme(
            primary = Teal,
            onPrimary = Navy,
            primaryContainer = Control,
            onPrimaryContainer = WarmWhite,
            secondary = SecondaryText,
            onSecondary = Navy,
            secondaryContainer = Control,
            onSecondaryContainer = WarmWhite,
            background = background,
            onBackground = WarmWhite,
            surface = Panel,
            onSurface = WarmWhite,
            surfaceVariant = Control,
            onSurfaceVariant = SecondaryText,
            surfaceContainer = Panel,
            outline = Color(0xFF6B86A0),
            error = Color(0xFFFFA594),
            onError = Navy,
        )
    }
    val base = MaterialTheme.typography
    fun TextStyle.sized(size: Int, height: Int) = copy(
        fontSize = (size * textScale).sp,
        lineHeight = (height * textScale).sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    val typography = remember(base, textScale) {
        base.copy(
            headlineLarge = base.headlineLarge.sized(48, 60),
            headlineMedium = base.headlineMedium.sized(40, 50),
            headlineSmall = base.headlineSmall.sized(36, 46),
            titleLarge = base.titleLarge.sized(32, 40),
            titleMedium = base.titleMedium.sized(28, 36),
            titleSmall = base.titleSmall.sized(24, 32),
            bodyLarge = base.bodyLarge.sized(26, 34),
            bodyMedium = base.bodyMedium.sized(24, 32),
            bodySmall = base.bodySmall.sized(22, 30),
            labelLarge = base.labelLarge.sized(24, 30),
            labelMedium = base.labelMedium.sized(22, 28),
            labelSmall = base.labelSmall.sized(20, 26),
        )
    }
    MaterialTheme(colorScheme = palette, typography = typography, content = content)
}
