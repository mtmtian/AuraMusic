/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.auramusic.app.ui.theme.extractThemeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auramusic.app.ui.theme.DefaultThemeColor

internal object TvSpacing {
    val safeHorizontal = 40.dp
    val safeVertical = 20.dp
    val barHeight = 56.dp
    val gap = 8.dp
    val controlHeight = 36.dp
    val focusWidth = 2.dp
}

internal val TvFocusInk = Color(0xFF0A1626)
internal val TvFocusFill = Color(0xFFF7F1E5)
private val SecondaryText = Color(0xFFC3CCD6)
private val Teal = Color(0xFF3FE3CB)
private val Panel = Color(0xFF14263D)
private val Control = Color(0xFF203853)
private val CoverFallback = Color(0xFF1B3A52)

@Composable
internal fun TvCoverWash(url: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val background = MaterialTheme.colorScheme.background
    val tint by produceState(CoverFallback, url) {
        if (url == null) {
            value = CoverFallback
            return@produceState
        }
        delay(250)
        value = withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
            context.imageLoader.execute(request).image?.toBitmap()?.let { bitmap ->
                val hsv = FloatArray(3)
                val color = bitmap.extractThemeColor()
                android.graphics.Color.RGBToHSV((color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt(), hsv)
                Color.hsv(hsv[0], hsv[1].coerceAtMost(0.45f), 0.30f)
            } ?: CoverFallback
        }
    }
    if (background == TvFocusInk) {
        Box(modifier.fillMaxSize().background(Brush.linearGradient(listOf(tint, background, background))))
    }
}

@Composable
internal fun TvProjectorTheme(
    dark: Boolean,
    pureBlack: Boolean,
    accent: Color,
    textScale: Float,
    content: @Composable () -> Unit,
) {
    val background = if (pureBlack && dark) Color.Black else TvFocusInk
    val primary = if (accent == DefaultThemeColor) Teal else accent
    val palette = remember(dark, background, primary) {
        if (!dark) {
            lightColorScheme(
                primary = if (primary == Teal) Color(0xFF006A5C) else primary,
                background = Color(0xFFF7F1E5),
                onBackground = TvFocusInk,
                surface = Color(0xFFE9E6DF),
                onSurface = TvFocusInk,
                surfaceVariant = Color(0xFFD6DFE8),
                onSurfaceVariant = Color(0xFF44546A),
                outline = Color(0xFF4A6583),
            )
        } else darkColorScheme(
            primary = primary,
            onPrimary = TvFocusInk,
            primaryContainer = Control,
            onPrimaryContainer = TvFocusFill,
            secondary = SecondaryText,
            onSecondary = TvFocusInk,
            secondaryContainer = Control,
            onSecondaryContainer = TvFocusFill,
            background = background,
            onBackground = TvFocusFill,
            surface = Panel,
            onSurface = TvFocusFill,
            surfaceVariant = Control,
            onSurfaceVariant = SecondaryText,
            surfaceContainer = Panel,
            outline = Color(0xFF4A6583),
            error = Color(0xFFFFA594),
            onError = TvFocusInk,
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
            headlineLarge = base.headlineLarge.sized(26, 32),
            headlineMedium = base.headlineMedium.sized(22, 26).copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            headlineSmall = base.headlineSmall.sized(20, 24),
            titleLarge = base.titleLarge.sized(18, 22),
            titleMedium = base.titleMedium.sized(16, 20),
            titleSmall = base.titleSmall.sized(14, 18),
            bodyLarge = base.bodyLarge.sized(16, 20),
            bodyMedium = base.bodyMedium.sized(14, 18),
            bodySmall = base.bodySmall.sized(12, 16),
            labelLarge = base.labelLarge.sized(14, 18),
            labelMedium = base.labelMedium.sized(13, 17),
            labelSmall = base.labelSmall.sized(12, 16),
        )
    }
    MaterialTheme(colorScheme = palette, typography = typography, content = content)
}
