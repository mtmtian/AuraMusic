package com.auramusic.app.ui.tv

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.auramusic.app.R
import com.auramusic.app.playback.PlayerConnection
import com.auramusic.app.utils.TvEvidence
import com.auramusic.app.utils.TvEvidence.Stage
import com.auramusic.app.utils.tvSignedAudioFailure
import com.auramusic.app.utils.TvBackup
import kotlinx.coroutines.delay

private enum class EmbedStep { Offer, Open, Failed, Closed }

internal fun TvBackup.messageRes() = when (this) {
    TvBackup.EMPTY -> R.string.tv_signed_empty
    TvBackup.TIMEOUT -> R.string.tv_backup_timeout
    TvBackup.NO_MATCH -> R.string.tv_backup_mismatch
    TvBackup.DENIED -> R.string.tv_backup_denied
    TvBackup.LOOKUP_FAILED -> R.string.tv_backup_lookup
    TvBackup.PROBE_FAILED -> R.string.tv_backup_probe
}

@Composable
internal fun TvEmbeddedPlayback(pc: PlayerConnection, failure: PlaybackException, window: Any) {
    val player = pc.player
    val audioFailure = failure.tvSignedAudioFailure()?.takeIf { it.offerEmbed } ?: return
    val id = audioFailure.mediaId
    val item = player.currentMediaItem ?: return
    if (item.mediaId != id || player.playerError !== failure || player.playWhenReady ||
        pc.service.castConnectionHandler?.isCasting?.value == true
    ) return
    var step by remember(player, failure, window) { mutableStateOf(EmbedStep.Offer) }
    if (step == EmbedStep.Closed) return
    if (step == EmbedStep.Open) {
        key(player, failure, window) {
            TvOfficialPlayer(pc, id, item, failure, onClose = { failed ->
                step = if (failed) EmbedStep.Failed else EmbedStep.Closed
            })
        }
        return
    }
    val focus = remember { FocusRequester() }
    val offer = step == EmbedStep.Offer
    TvDialog(
        title = stringResource(if (offer) audioFailure.backup.messageRes() else R.string.tv_embed_failed),
        message = stringResource(if (offer) R.string.tv_embed_offer else R.string.tv_audio_failed),
        onDismiss = { step = EmbedStep.Closed },
        confirmButton = {
            LaunchedEffect(focus) { focus.requestFocus() }
            TvPrimaryButton(stringResource(if (offer) R.string.tv_embed_open else R.string.retry), focusRequester = focus) {
                if (player.currentMediaItem !== item || player.playerError !== failure) return@TvPrimaryButton
                if (offer) step = EmbedStep.Open else {
                    step = EmbedStep.Closed
                    TvPlayback.resumeSelected(pc)
                }
            }
        },
        dismissButton = {
            TvSecondaryButton(stringResource(R.string.close)) { step = EmbedStep.Closed }
        },
    )
}

// No JavaScript bridge, credentials, alternate user agent or background playback.
// The visible YouTube player decides whether this specific video may play.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TvOfficialPlayer(
    pc: PlayerConnection,
    id: String,
    item: MediaItem,
    failure: PlaybackException,
    onClose: (Boolean) -> Unit,
) {
    val player = pc.player
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember {
        runCatching {
            val html = context.assets.open("tv-embedded-player.html").bufferedReader().use { it.readText() }
                .replace("__VIDEO_ID__", id)
                .replace("__START_SECONDS__", (player.currentPosition.coerceAtLeast(0) / 1000).toString())
            WebView(context).apply {
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptEnabled = true
                // A native remote click is not a DOM gesture. The page cues only;
                // playVideo is issued exclusively from a visible user control.
                settings.mediaPlaybackRequiresUserGesture = false
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                        request.isForMainFrame
                }
                loadDataWithBaseURL("https://${context.packageName}/", html, "text/html", "UTF-8", null)
            }
        }.getOrNull()
    }
    val attempt = remember { TvEvidence.next() }
    if (view == null) {
        LaunchedEffect(Unit) {
            TvEvidence.event(attempt, Stage.EMBED_FAILED)
            onClose(true)
        }
        return
    }
    var lastPosition by remember { mutableLongStateOf(-1L) }
    var ready by remember { mutableStateOf(false) }
    var closed by remember { mutableStateOf(false) }
    fun ownsItem() = pc.player === player && player.currentMediaItem === item &&
        player.playerError === failure && !player.playWhenReady && !pc.guestVideoActive.value &&
        pc.service.castConnectionHandler?.isCasting?.value != true
    fun close(failed: Boolean = false, timeout: Boolean = false) {
        if (closed) return
        closed = true
        TvEvidence.event(attempt, when {
            timeout -> Stage.EMBED_TIMEOUT
            failed -> Stage.EMBED_FAILED
            else -> Stage.EMBED_CLOSED
        })
        view.stopLoading()
        view.loadUrl("about:blank")
        view.onPause()
        if (ownsItem() && lastPosition >= 0) player.seekTo(lastPosition)
        onClose(failed)
    }
    fun command(action: String) {
        if (!closed && ownsItem() && view.isShown && view.hasWindowFocus()) {
            view.evaluateJavascript("control('$action')", null)
        }
    }
    DisposableEffect(view, lifecycle) {
        val owner = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) close()
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (!ownsItem()) close()
            }
        }
        lifecycle.addObserver(owner)
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            lifecycle.removeObserver(owner)
            if (!closed) close()
        }
    }
    LaunchedEffect(view) {
        TvEvidence.event(attempt, Stage.EMBED_OPEN)
        while (!closed) {
            if (!ownsItem()) { close(); break }
            view.evaluateJavascript("typeof progress === 'function' ? progress() : -1") { text ->
                if (!closed) {
                    val ms = text?.toLongOrNull() ?: -1L
                    if (ms == -2L) close(true)
                    if (!ready && (ms == -3L || ms >= 0)) {
                        ready = true
                        TvEvidence.event(attempt, Stage.EMBED_READY)
                    }
                    if (ms >= 0) lastPosition = ms
                }
            }
            delay(500)
        }
    }
    LaunchedEffect(view, ready) {
        if (!ready) { delay(15_000L); close(true, timeout = true) }
    }
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        KeepProjectorDialogImmersive()
        Column(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { key ->
            val event = key.nativeKeyEvent
            val action = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "toggle"
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
                KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
                KeyEvent.KEYCODE_MEDIA_REWIND -> "rewind"
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "forward"
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"
                KeyEvent.KEYCODE_MEDIA_NEXT -> "next"
                else -> return@onPreviewKeyEvent false
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !closed) {
                if (action == "previous" || action == "next") {
                    close()
                    TvPlayback.skip(pc, forward = action == "next")
                } else command(action)
            }
            true
        }) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().weight(1f),
                onRelease = { close(); it.destroy() })
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                TvSecondaryButton("−10 s") { command("rewind") }
                TvPrimaryButton(stringResource(if (ready) R.string.tv_embed_toggle else R.string.tv_embed_loading),
                    focusRequester = focus) { command("toggle") }
                TvSecondaryButton("+10 s") { command("forward") }
                TvSecondaryButton(stringResource(R.string.close)) { close() }
            }
            LaunchedEffect(focus) { focus.requestFocus() }
        }
    }
}
