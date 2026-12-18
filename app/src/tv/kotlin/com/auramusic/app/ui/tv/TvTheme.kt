/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import com.auramusic.app.ui.screens.settings.DarkMode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.auramusic.app.R
import com.auramusic.app.ui.theme.DefaultThemeColor
import com.auramusic.app.ui.theme.Manrope
import com.auramusic.app.ui.theme.Outfit
import com.auramusic.app.ui.theme.SpaceGrotesk
import com.auramusic.app.ui.theme.extractThemeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalTime

private val tvNightStart = LocalTime.of(22, 0)
private val tvNightEnd = LocalTime.of(5, 0)

internal fun isTvNightTime(time: LocalTime): Boolean = time >= tvNightStart || time < tvNightEnd

internal fun tvDarkTheme(mode: DarkMode, systemNight: Boolean, localNight: Boolean): Boolean = when (mode) {
    DarkMode.AUTO -> systemNight || localNight
    DarkMode.ON -> true
    DarkMode.OFF -> false
}

@Composable
internal fun tvDarkTheme(mode: DarkMode, localNight: Boolean? = null): Boolean {
    val systemNight = isSystemInDarkTheme()
    var observedLocalNight by remember { mutableStateOf(isTvNightTime(LocalTime.now())) }

    if (mode == DarkMode.AUTO && localNight == null) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(context, lifecycleOwner) {
            fun refreshLocalNight() {
                observedLocalNight = isTvNightTime(LocalTime.now())
            }

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: android.content.Context?, intent: Intent?) {
                    refreshLocalNight()
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) refreshLocalNight()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            refreshLocalNight()

            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                context.unregisterReceiver(receiver)
            }
        }
    }

    return tvDarkTheme(mode, systemNight, localNight ?: observedLocalNight)
}

internal object TvSpacing {
    val safeHorizontal = 40.dp
    val safeVertical = 20.dp
    val barHeight = 48.dp
    val gap = 8.dp
    val controlHeight = 36.dp
    val focusWidth = 2.dp
}

internal val TvFocusInk = Color(0xFF0A1626)
internal val TvFocusFill = Color(0xFFF7F1E5)
internal val TvActiveLyric = Color(0xFFFFFDF8)
internal val TvSecondaryText = Color(0xFFD7E0E8)
internal val TvPlayingText = Color(0xFF3FE3CB)
internal val TvPlayingOnFocus = Color(0xFF006A5C)
internal val tvFocusSurface: Color
    @Composable get() = if (MaterialTheme.colorScheme.background == TvFocusFill) TvFocusInk else TvFocusFill
internal val tvFocusContent: Color
    @Composable get() = if (MaterialTheme.colorScheme.background == TvFocusFill) TvFocusFill else TvFocusInk

private val Panel = Color(0xFF14263D)
private val Control = Color(0xFF203853)
private val CoverFallback = Color(0xFF1B3A52)

@Composable
internal fun Modifier.tvTopBarGlass(): Modifier {
    val light = MaterialTheme.colorScheme.background == TvFocusFill
    return drawWithCache {
        val wash = Brush.verticalGradient(
            if (light) listOf(TvFocusFill.copy(alpha = 0.94f), TvFocusFill.copy(alpha = 0.78f))
            else listOf(TvFocusInk.copy(alpha = 0.62f), TvFocusInk.copy(alpha = 0.16f)),
        )
        val edge = (if (light) TvFocusInk else TvFocusFill).copy(alpha = 0.08f)
        onDrawBehind {
            drawRect(wash)
            drawLine(edge, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        }
    }
}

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
                Color.hsv(hsv[0], hsv[1].coerceAtMost(0.45f), 0.26f)
            } ?: CoverFallback
        }
    }
    if (background != Color.Black) {
        val edge = if (background == TvFocusFill) androidx.compose.ui.graphics.lerp(background, tint, 0.08f) else tint
        Box(modifier.fillMaxSize().background(Brush.linearGradient(listOf(edge, background, background))))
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
    val primary = if (accent == DefaultThemeColor) TvPlayingText else accent
    val palette = remember(dark, background, primary) {
        if (!dark) {
            lightColorScheme(
                primary = if (primary == TvPlayingText) TvPlayingOnFocus else primary,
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
            secondary = TvSecondaryText,
            onSecondary = TvFocusInk,
            secondaryContainer = Control,
            onSecondaryContainer = TvFocusFill,
            background = background,
            onBackground = TvFocusFill,
            surface = Panel,
            onSurface = TvFocusFill,
            surfaceVariant = Control,
            onSurfaceVariant = TvSecondaryText,
            surfaceContainer = Panel,
            outline = Color(0xFF4A6583),
            error = Color(0xFFFFA594),
            onError = TvFocusInk,
        )
    }
    val base = MaterialTheme.typography
    val selectedFamily = base.bodyMedium.fontFamily
    val tvFamily = remember(selectedFamily) {
        if (Build.VERSION.SDK_INT < 26) FontFamily.SansSerif
        else when (selectedFamily) {
            Manrope -> TvManrope
            Outfit -> tvVariableFont(R.font.outfit)
            SpaceGrotesk -> tvVariableFont(R.font.space_grotesk, FontWeight.Bold)
            else -> selectedFamily
        }
    }
    fun TextStyle.sized(size: Int, height: Int, minimumWeight: FontWeight = FontWeight.Medium) = copy(
        fontSize = (size * textScale).sp,
        lineHeight = (height * textScale).sp,
        fontFamily = tvFamily,
        fontWeight = (fontWeight ?: minimumWeight).coerceAtLeast(minimumWeight),
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    val typography = remember(base, tvFamily, textScale) {
        base.copy(
            headlineLarge = base.headlineLarge.sized(26, 32, FontWeight.Bold),
            headlineMedium = base.headlineMedium.sized(22, 26, FontWeight.Bold),
            headlineSmall = base.headlineSmall.sized(20, 24, FontWeight.Bold),
            titleLarge = base.titleLarge.sized(18, 22, FontWeight.Bold),
            titleMedium = base.titleMedium.sized(16, 20, FontWeight.Bold),
            titleSmall = base.titleSmall.sized(15, 19, FontWeight.Bold),
            bodyLarge = base.bodyLarge.sized(16, 20),
            bodyMedium = base.bodyMedium.sized(14, 18),
            bodySmall = base.bodySmall.sized(12, 16),
            labelLarge = base.labelLarge.sized(14, 18, FontWeight.SemiBold),
            labelMedium = base.labelMedium.sized(13, 17),
            labelSmall = base.labelSmall.sized(12, 16),
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalTvMotion provides rememberTvMotionEnabled()) {
        MaterialTheme(colorScheme = palette, typography = typography, content = content)
    }
}
