/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal object TvShape {
    val cover = RoundedCornerShape(6.dp)
    val control = RoundedCornerShape(8.dp)
    val panel = RoundedCornerShape(14.dp)
}

internal object TvMotion {
    const val press = 64
    const val settle = 116
    const val panel = 168
    const val lyric = 240
    val ease = LinearOutSlowInEasing
}

internal val LocalTvMotion = staticCompositionLocalOf { true }

@Composable
internal fun tvControlOpacity(visible: Boolean): State<Float> {
    val duration = if (!LocalTvMotion.current) 0 else if (visible) 150 else 240
    return animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = tween(duration, easing = TvMotion.ease),
        label = "transport",
    )
}

@Composable
internal fun rememberTvMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    fun enabled() = Settings.Global.getFloat(resolver, key, 1f) >= 1f
    var enabled by remember(resolver) { mutableStateOf(enabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { enabled = enabled() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        enabled = enabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

// The clickable remains the only owner of activation. Dropping focus disposes the layer
// and its press state even if the key-up is delivered to a different destination.
@Composable
internal fun Modifier.tvResponse(focused: Boolean, wide: Boolean = false): Modifier {
    if (!focused || !LocalTvMotion.current) return this
    // Moving across a shelf should never start an animation or allocate a layer.
    // Null is idle, false is an interrupted or released press returning to rest.
    var press by remember { mutableStateOf<Boolean?>(null) }
    val input = onPreviewKeyEvent { event ->
        when (event.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> when (event.type) {
                KeyEventType.KeyDown -> press = true
                KeyEventType.KeyUp -> if (press == true) press = false
            }
        }
        false
    }
    val down = press ?: return input
    val depth = remember { Animatable(1f) }
    LaunchedEffect(down) {
        depth.animateTo(
            if (down) 0.965f else 1f,
            tween(if (down) TvMotion.press else TvMotion.settle, easing = TvMotion.ease),
        )
        if (!down && press == false) press = null
    }
    return input.graphicsLayer {
        scaleX = if (wide) 1f else depth.value
        scaleY = depth.value
    }
}

// One incoming layer, never a second page, player, list or dialog.
@Composable
internal fun Modifier.tvArrive(identity: Any?, x: Dp = 0.dp, y: Dp = 0.dp): Modifier {
    if (!LocalTvMotion.current) return this
    val progress = remember(identity) { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f, tween(TvMotion.panel, easing = TvMotion.ease))
    }
    return graphicsLayer {
        val remaining = 1f - progress.value
        translationX = x.toPx() * remaining
        translationY = y.toPx() * remaining
        alpha = 1f - 0.14f * remaining
    }
}

@Composable
internal fun Modifier.tvPanelGlass(surface: Color): Modifier = drawWithCache {
    val wash = Brush.verticalGradient(
        listOf(surface.copy(alpha = 0.98f), surface.copy(alpha = 0.94f)),
    )
    val light = Brush.linearGradient(
        listOf(TvFocusFill.copy(alpha = 0.085f), Color.Transparent),
        end = Offset(size.width * 0.55f, size.height * 0.32f),
    )
    onDrawBehind {
        drawRect(wash)
        drawRect(light)
    }
}
