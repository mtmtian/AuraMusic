/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.auramusic.app.BuildConfig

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
    shape: Shape = TvShape.panel,
    containerColor: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
) {
    AlertDialog(
        modifier = Modifier.tvArrive(Unit, y = 6.dp),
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
