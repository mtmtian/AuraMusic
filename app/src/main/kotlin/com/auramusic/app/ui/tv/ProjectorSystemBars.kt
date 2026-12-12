/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.graphics.Color
import android.os.Build
import android.view.Window
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.auramusic.app.BuildConfig

@Suppress("DEPRECATION") // Older Android versions draw the window's own bar colors.
internal fun Window.hideProjectorSystemBars() {
    if (!BuildConfig.PROJECTOR_BUILD) return
    // On API 28 regaining focus can briefly re-inset the window by a status-bar
    // height. Keep its bounds fixed so bringIntoView does not scroll the focused row.
    WindowCompat.setDecorFitsSystemWindows(this, false)
    // While a dialog owns focus the host decor can paint the status-bar background
    // even with SystemUI hidden. Both windows must be transparent in those insets.
    if (Build.VERSION.SDK_INT < 35) {
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            isStatusBarContrastEnforced = false
            isNavigationBarContrastEnforced = false
        }
    }
    WindowCompat.getInsetsController(this, decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
internal fun KeepProjectorWindowImmersive(window: Window) {
    if (!BuildConfig.PROJECTOR_BUILD) return
    val windowInfo = LocalWindowInfo.current
    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(window, windowInfo, imeInsets, density) {
        // React to window focus and keyboard close. Transient bars use the platform timeout.
        snapshotFlow { windowInfo.isWindowFocused && imeInsets.getBottom(density) == 0 }
            .collect { if (it) window.hideProjectorSystemBars() }
    }
}
