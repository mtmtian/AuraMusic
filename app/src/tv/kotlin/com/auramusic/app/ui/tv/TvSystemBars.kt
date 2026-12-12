/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.view.Window
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.auramusic.app.BuildConfig

internal fun Window.hideProjectorSystemBars() {
    if (!BuildConfig.PROJECTOR_BUILD) return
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

@Composable
internal fun KeepProjectorDialogImmersive() {
    if (!BuildConfig.PROJECTOR_BUILD) return
    val dialog = LocalView.current.parent as? DialogWindowProvider ?: return
    KeepProjectorWindowImmersive(dialog.window)
}

@Composable
internal fun TvAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        text = {
            // LocalView inside a dialog belongs to its window, even when the host stays resumed.
            KeepProjectorDialogImmersive()
            text()
        },
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = shape,
        containerColor = containerColor,
    )
}
