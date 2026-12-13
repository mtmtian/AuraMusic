/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import androidx.compose.foundation.basicMarquee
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auramusic.app.R

@Composable
internal fun TvCover(
    url: String?,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = TvShape.cover,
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
    mv: TvMv? = null,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (round) androidx.compose.foundation.shape.CircleShape else TvShape.cover
    Column(
        modifier.width(136.dp * ratio).tvResponse(focused)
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
        TvSongTitle(
            title, mv, if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            MaterialTheme.typography.titleSmall, Modifier.padding(start = 3.dp, top = 3.dp, end = 3.dp),
            marquee = if (focused && LocalTvMotion.current) Modifier.basicMarquee(iterations = 1) else Modifier,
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
    mv: TvMv? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val secondary = if (focused) tvFocusContent.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
    val foreground = when {
        current && focused -> if (tvFocusSurface == TvFocusInk) TvPlayingText else TvPlayingOnFocus
        current -> MaterialTheme.colorScheme.primary
        focused -> tvFocusContent
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).tvResponse(focused, wide = true)
            .onFocusChanged { focused = it.isFocused }
            .clip(TvShape.control)
            .background(if (focused) tvFocusSurface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index == null) {
            Box(Modifier.size(36.dp)) {
                TvCover(artwork, Modifier.fillMaxSize())
                if (current) Icon(
                    Icons.Filled.GraphicEq, stringResource(R.string.now_playing),
                    modifier = Modifier.align(Alignment.BottomStart).background(TvFocusInk).size(16.dp),
                    tint = TvPlayingText,
                )
            }
        } else {
            Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                if (current) Icon(
                    Icons.Filled.GraphicEq, stringResource(R.string.now_playing),
                    modifier = Modifier.size(18.dp), tint = foreground,
                ) else Text(index.toString(), color = secondary, style = MaterialTheme.typography.bodySmall)
            }
        }
        Column(Modifier.weight(1f)) {
            TvSongTitle(title, mv, foreground, MaterialTheme.typography.titleSmall, lines = 2)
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
    val shape = TvShape.control

    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFocused) tvFocusSurface else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (isFocused) tvFocusContent else MaterialTheme.colorScheme.onSurface,
        ),
        shape = shape,
        modifier = modifier
            .heightIn(min = TvSpacing.controlHeight).tvResponse(isFocused)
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
    val shape = TvShape.control

    OutlinedButton(
        onClick = onClick,
        border = if (isFocused) null else ButtonDefaults.outlinedButtonBorder(),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isFocused) tvFocusSurface else Color.Transparent,
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        shape = shape,
        modifier = modifier
            .heightIn(min = TvSpacing.controlHeight).tvResponse(isFocused)
            .onFocusChanged { isFocused = it.isFocused },
    ) {
        Text(text = label, color = if (isFocused) tvFocusContent else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun Modifier.tvFocusBorder(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    border(TvSpacing.focusWidth, if (focused) MaterialTheme.colorScheme.onBackground else Color.Transparent, shape)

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
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = TvShape.control
    val foreground = when {
        focused -> tvFocusContent
        selected -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) tvFocusSurface else Color.Transparent,
            contentColor = foreground,
        ),
        shape = shape,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
        modifier = modifier
            .height(34.dp).tvResponse(focused)
            .semantics { this.selected = selected }
            .onFocusChanged { focused = it.isFocused },
    ) {
        Box(Modifier.height(28.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            if (selected && !focused) {
                Box(
                    Modifier.align(Alignment.BottomCenter).width(20.dp).height(2.dp)
                        .background(MaterialTheme.colorScheme.onSurface,
                            RoundedCornerShape(2.dp)),
                )
            }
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
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    LaunchedEffect(value) {
        if (value != input.text) input = TextFieldValue(value, TextRange(value.length))
    }
    fun update(next: TextFieldValue) {
        val changed = input.text != next.text
        input = next
        if (changed) onValueChange(next.text)
    }
    val field = remember { FocusRequester() }
    val erase = remember { FocusRequester() }
    val remote = editing && !keyboardVisible && input.composition == null
    var openingCursor by remember { mutableStateOf<TextFieldValue?>(null) }
    LaunchedEffect(editing, keyboardVisible) {
        if (!editing || !keyboardVisible) openingCursor = null
    }
    TvBackPanel(remote) {
        field.requestFocus()
        onEdit(false)
    }
    LaunchedEffect(editing) {
        if (editing) {
            androidx.compose.runtime.withFrameNanos { }
            keyboard?.show()
        }
    }
    Column(modifier.onFocusChanged { if (!it.hasFocus && editing) onEdit(false) }.focusGroup()) {
        OutlinedTextField(
            value = input,
            onValueChange = { next ->
                // A TV IME can send its initial selection after the insets animation.
                // Consume the callback, not a guessed number of layout frames.
                val anchor = openingCursor
                val accepted = if (anchor == null) next else next.tvRestoreCursor(anchor)
                if (accepted != anchor) openingCursor = null
                update(accepted)
            },
            label = { Text(label) },
            singleLine = true,
            readOnly = !editing,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.fillMaxWidth().focusRequester(field).onPreviewKeyEvent { event ->
                // A single-line editor consumes Down as cursor movement. With the IME
                // closed the remote needs that key to reach the controls below it.
                if (keyboardVisible || input.composition != null || event.type != KeyEventType.KeyDown) false
                else when (event.key) {
                    Key.DirectionDown -> if (remote) erase.requestFocus() else focusManager.moveFocus(FocusDirection.Down)
                    Key.DirectionLeft, Key.DirectionRight -> if (remote) {
                        openingCursor = null
                        update(input.tvMove(event.key == Key.DirectionRight))
                        true
                    } else event.key == Key.DirectionRight && focusManager.moveFocus(FocusDirection.Right)
                    Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                    Key.DirectionCenter, Key.Enter -> {
                        if (event.nativeKeyEvent.repeatCount == 0) {
                            openingCursor = input
                            if (editing) keyboard?.show() else onEdit(true)
                        }
                        true
                    }
                    else -> false
                }
            },
        )
        if (remote) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvSecondaryButton(stringResource(R.string.tv_backspace),
                    Modifier.focusRequester(erase).focusProperties { up = field }) {
                    update(input.tvBackspace())
                    // Refocusing an editable field can reopen the IME by itself.
                    openingCursor = input
                    field.requestFocus()
                }
                Text(stringResource(R.string.tv_cursor_hint), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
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
    val skeletonColor = MaterialTheme.colorScheme.surfaceVariant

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
                        .background(skeletonColor),
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth * 0.8f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(skeletonColor.copy(alpha = 0.8f)),
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth * 0.5f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(skeletonColor.copy(alpha = 0.6f)),
                )
            }
        }
    }
}

/**
 * Static message also works with the system animator disabled.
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
            Text(
                text = message ?: stringResource(R.string.tv_loading),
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
            modifier = Modifier.padding(32.dp).tvArrive(message, y = 4.dp),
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
            .padding(32.dp).tvArrive(message, y = 4.dp),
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
