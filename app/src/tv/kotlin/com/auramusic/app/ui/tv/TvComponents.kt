/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import coil3.compose.AsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random
import com.auramusic.app.R

@Composable
internal fun TvCover(
    url: String?,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(4.dp),
    description: String? = null,
) {
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Icon(Icons.Filled.MusicNote, description, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            AsyncImage(url, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun TvMediaTile(
    title: String,
    subtitle: String,
    thumbnail: String?,
    modifier: Modifier = Modifier,
    ratio: Float = 1f,
    round: Boolean = false,
    current: Boolean = false,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(4.dp)
    Column(
        modifier.width(136.dp * ratio)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().height(136.dp)
                .tvFocusBorder(focused, shape).padding(3.dp),
        ) {
            TvCover(thumbnail, Modifier.fillMaxSize(), shape)
            if (current) {
                Icon(
                    Icons.Filled.GraphicEq, stringResource(R.string.now_playing),
                    modifier = Modifier.align(Alignment.BottomStart).background(TvFocusInk).padding(3.dp).size(18.dp),
                    tint = TvPlayingText,
                )
            }
        }
        Text(
            title, Modifier.padding(start = 3.dp, top = 3.dp, end = 3.dp),
            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle, Modifier.padding(horizontal = 3.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun TvTrackRow(
    title: String,
    subtitle: String,
    artwork: String?,
    duration: String?,
    current: Boolean,
    modifier: Modifier = Modifier,
    index: Int? = null,
    explicit: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val secondary = if (focused) Color(0xFF44546A) else MaterialTheme.colorScheme.onSurfaceVariant
    val foreground = when {
        current && focused -> TvPlayingOnFocus
        current -> MaterialTheme.colorScheme.primary
        focused -> TvFocusInk
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) TvFocusFill else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index == null) TvCover(artwork, Modifier.size(36.dp))
        if (current) Icon(
            Icons.Filled.GraphicEq, stringResource(R.string.now_playing),
            modifier = Modifier.size(18.dp), tint = foreground,
        ) else if (index != null) Text(
            index.toString(), Modifier.width(18.dp), color = secondary, style = MaterialTheme.typography.bodySmall,
        )
        Column(Modifier.weight(1f)) {
            Text(title, color = foreground, style = MaterialTheme.typography.titleSmall, maxLines = if (focused) 2 else 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = secondary, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (explicit) Icon(painterResource(R.drawable.explicit), "Explicit", Modifier.size(14.dp), tint = secondary)
        if (duration != null) Text(duration, color = secondary, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Standard TV-styled "primary" button. Adds a focus border + scale so the
 * remote always shows a clear focus indicator.
 */
@Composable
fun TvPrimaryButton(
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)

    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFocused) TvFocusFill else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (isFocused) TvFocusInk else MaterialTheme.colorScheme.onSurface,
        ),
        shape = shape,
        modifier = modifier
            .heightIn(min = TvSpacing.controlHeight)
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .onFocusChanged { isFocused = it.isFocused },
    ) {
        Text(text = label)
    }
}

/**
 * Outlined variant for secondary actions (Shuffle, Cancel, etc.).
 */
@Composable
fun TvSecondaryButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)

    OutlinedButton(
        onClick = onClick,
        border = if (isFocused) null else ButtonDefaults.outlinedButtonBorder(),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isFocused) TvFocusFill else Color.Transparent,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        shape = shape,
        modifier = modifier
            .heightIn(min = TvSpacing.controlHeight)
            .onFocusChanged { isFocused = it.isFocused },
    ) {
        Text(text = label, color = if (isFocused) TvFocusInk else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun Modifier.tvFocusBorder(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    border(TvSpacing.focusWidth, if (focused) TvFocusFill else Color.Transparent, shape)

@Composable
internal fun TvFocusTitle(
    title: String,
    focused: Boolean,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = style,
        modifier = modifier,
        maxLines = if (focused) 2 else 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun TvTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onGlass: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    val foreground = when {
        focused -> TvFocusInk
        onGlass -> if (selected) TvFocusFill else TvSecondaryText
        selected -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) TvFocusFill else Color.Transparent,
            contentColor = foreground,
        ),
        shape = shape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
        modifier = modifier
            .height(34.dp)
            .semantics { this.selected = selected }
            .onFocusChanged { focused = it.isFocused },
    ) {
        Column(
            modifier = Modifier.drawBehind {
                if (selected && focused) {
                    val offset = 5.dp.toPx()
                    val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) -offset else size.width + offset
                    drawCircle(Color(0xFF006A5C), 2.5.dp.toPx(), androidx.compose.ui.geometry.Offset(x, size.height / 2f))
                }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Box(
                Modifier.width(20.dp).height(2.5.dp).background(
                    if (selected && !focused) TvPlayingText else Color.Transparent, RoundedCornerShape(2.dp),
                ),
            )
        }
    }
}

@Composable
internal fun TvTextField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    editing: Boolean,
    onEdit: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(editing) {
        if (editing) {
            androidx.compose.runtime.withFrameNanos { }
            keyboard?.show()
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        readOnly = !editing,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaterialTheme.colorScheme.onSurface),
        modifier = modifier.onFocusChanged { if (!it.isFocused && editing) onEdit(false) }.onPreviewKeyEvent { event ->
            // A single-line editor consumes Down as cursor movement. With the IME
            // closed the remote needs that key to reach the controls below it.
            if (keyboardVisible || event.type != KeyEventType.KeyDown) false
            else when (event.key) {
                Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                Key.DirectionCenter, Key.Enter -> {
                    if (event.nativeKeyEvent.repeatCount == 0) {
                        if (editing) keyboard?.show() else onEdit(true)
                    }
                    true
                }
                else -> false
            }
        },
    )
}

@Composable
internal fun TvDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    TvAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        shape = RoundedCornerShape(10.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    )
}

@Composable
fun TvLoadingRow(
    modifier: Modifier = Modifier,
    itemCount: Int = 6,
    itemWidth: Dp = 180.dp,
    itemHeight: Dp = 220.dp,
) {
    val shimmerAlpha = 1f

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(itemCount) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(itemHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = shimmerAlpha)
                        ),
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth * 0.8f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = shimmerAlpha * 0.8f)
                        ),
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth * 0.5f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = shimmerAlpha * 0.6f)
                        ),
                )
            }
        }
    }
}

/**
 * Full-screen loading state with a spinner and message.
 */
@Composable
fun TvLoadingScreen(
    message: String? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(48.dp),
                color = MaterialTheme.colorScheme.primary,
            )
            if (message != null) Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Error state with a message and optional retry button.
 */
@Composable
fun TvErrorScreen(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
            if (onRetry != null) {
                TvPrimaryButton(
                    label = stringResource(R.string.retry),
                    onClick = onRetry,
                    focusRequester = focusRequester,
                )
            }
        }
    }
}

/**
 * Empty state shown when a section has no content.
 */
@Composable
fun TvEmptyState(
    message: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }
}
