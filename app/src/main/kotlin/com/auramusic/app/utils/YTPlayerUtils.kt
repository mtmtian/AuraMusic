/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.utils

import android.net.ConnectivityManager
import com.auramusic.app.utils.TvEvidence.Stage
import androidx.core.net.toUri
import androidx.media3.common.PlaybackException
import com.auramusic.innertube.NewPipeExtractor
import com.auramusic.innertube.TvStreamDenied
import com.auramusic.innertube.TvLookupParseFailure
import com.auramusic.innertube.TvLookupIo
import com.auramusic.innertube.TvLookupNote
import com.auramusic.innertube.TvStreamMismatch
import com.auramusic.innertube.TvScriptLoad
import com.auramusic.innertube.PoTokenProvider
import com.auramusic.innertube.PlayerObservation
import com.auramusic.innertube.YouTubePlayerHttpStatusException
import com.auramusic.innertube.YouTube
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.YouTubeClient.Companion.ANDROID
import com.auramusic.innertube.models.YouTubeClient.Companion.ANDROID_NO_SDK
import com.auramusic.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_65_10
import com.auramusic.innertube.models.YouTubeClient.Companion.ANDROID_VR_NO_AUTH
import com.auramusic.innertube.models.YouTubeClient.Companion.IPADOS
import com.auramusic.innertube.models.YouTubeClient.Companion.VISIONOS
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import com.auramusic.app.constants.AudioQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import timber.log.Timber
import java.util.concurrent.TimeUnit

internal fun shouldUseSlowUrlFallback(
    clientName: String,
    mainClientName: String,
    signatureCipher: String?,
): Boolean = clientName != mainClientName || !signatureCipher.isNullOrBlank()

internal fun tvCanRecoverAudio(requestedId: String, responseId: String?, status: String?) =
    requestedId.isNotBlank() && requestedId == responseId && status == "OK"

internal enum class TvBackup { EMPTY, TIMEOUT, NO_MATCH, DENIED, LOOKUP_FAILED, PROBE_FAILED }

// The original and the independent source are separate facts. Never include
// identifiers or provider exception text in the playback error message.
internal sealed class TvAudioStop(val mediaId: String, message: String) : IOException(message)

internal fun Throwable.tvAudioStop() =
    generateSequence(this) { it.cause }.take(10).filterIsInstance<TvAudioStop>().firstOrNull()

internal class TvAudioDenied(id: String, val reason: Reason) : TvAudioStop(id, "TV audio unavailable (${reason.name})") {
    enum class Reason {
        MAIN_STATUS, MAIN_ID, MAIN_HTTP, MAIN_LOOKUP, ALTERNATE, INDEPENDENT, LIMIT,
        LOGIN_REQUIRED, UNPLAYABLE, AGE_CHECK_REQUIRED, CONTENT_CHECK_REQUIRED,
        EMPTY_STATUS, UNKNOWN_STATUS, GENERAL_ERROR,
    }
}

private fun tvAudioRequestDenied(id: String, client: YouTubeClient, kind: TvStreamDenied.Kind) =
    TvAudioDenied(id, when {
        kind == TvStreamDenied.Kind.CHALLENGE -> TvAudioDenied.Reason.LIMIT
        client == YouTubeClient.WEB_REMIX -> TvAudioDenied.Reason.MAIN_HTTP
        else -> TvAudioDenied.Reason.ALTERNATE
    })

private fun tvAudioStatusDenialReason(status: String?): TvAudioDenied.Reason? = when {
    status.isNullOrBlank() -> TvAudioDenied.Reason.EMPTY_STATUS
    status == "OK" || status == "ERROR" -> null
    status == "LOGIN_REQUIRED" -> TvAudioDenied.Reason.LOGIN_REQUIRED
    status == "UNPLAYABLE" -> TvAudioDenied.Reason.UNPLAYABLE
    status == "AGE_CHECK_REQUIRED" -> TvAudioDenied.Reason.AGE_CHECK_REQUIRED
    status == "CONTENT_CHECK_REQUIRED" -> TvAudioDenied.Reason.CONTENT_CHECK_REQUIRED
    else -> TvAudioDenied.Reason.UNKNOWN_STATUS
}

internal class TvSignedAudioUnavailable(
    mediaId: String,
    val backup: TvBackup,
    val offerEmbed: Boolean,
    detail: String,
    hasPlaylist: Boolean,
    parseFailed: Boolean,
) : TvAudioStop(mediaId, "No readable signed audio (backup=${backup.name} detail=$detail playlist=$hasPlaylist parse=$parseFailed)")

internal fun Throwable.tvSignedAudioFailure() = tvAudioStop() as? TvSignedAudioUnavailable

internal fun Throwable.tvSignedAudioId(): String? = tvSignedAudioFailure()?.mediaId

internal fun PlayerResponse.canOfferTvEmbed(id: String): Boolean =
    playabilityStatus.playableInEmbed == true && id.matches(Regex("[A-Za-z0-9_-]{11}")) &&
        hasOnlySignedOriginal(id)

private fun PlayerResponse.hasOnlySignedOriginal(id: String): Boolean {
    if (!tvCanRecoverAudio(id, videoDetails?.videoId, playabilityStatus.status)) return false
    val audio = streamingData?.adaptiveFormats.orEmpty().filter { it.isAudio && it.isOriginal }
    if (streamingData?.adaptiveFormats.orEmpty().any { candidate ->
            audio.any { candidate.confirmedTvAlternateOf(it) }
        }) return false
    return audio.isNotEmpty() && audio.all {
        it.url.isNullOrBlank() && (!it.signatureCipher.isNullOrBlank() || !it.cipher.isNullOrBlank())
    }
}

private fun Format.sameRecordingAs(other: Format) =
    isAudio && isOriginal && mimeType.startsWith("audio/", ignoreCase = true) && audioTrack?.id == other.audioTrack?.id

// false rules out automatic dubbing, but doesn't establish the original by
// itself. Require a previously accepted original track with an explicit ID.
internal fun Format.confirmedTvAlternateOf(original: Format): Boolean {
    val track = audioTrack ?: return false
    return track.isAutoDubbed == false && !track.id.isNullOrBlank() &&
        original.isAudio && original.isOriginal && original.mimeType.startsWith("audio/", ignoreCase = true) &&
        track.id == original.audioTrack?.id && isAudio && mimeType.startsWith("audio/", ignoreCase = true) &&
        url?.toHttpUrlOrNull()?.isHttps == true
}

private fun Format.matchesRepresentation(other: Format): Boolean {
    if (itag != other.itag || !sameRecordingAs(other)) return false
    if (contentLength == null || contentLength != other.contentLength) return false
    if (!mimeType.substringBefore(';').trim().equals(other.mimeType.substringBefore(';').trim(), ignoreCase = true)) return false
    val codec = other.mimeType.substringAfter("codecs=", "").trim().trim('"')
    if (codec.isNotEmpty() && codec != mimeType.substringAfter("codecs=", "").trim().trim('"')) return false
    if (other.audioSampleRate != null && audioSampleRate != other.audioSampleRate) return false
    if (other.audioChannels != null && audioChannels != other.audioChannels) return false
    return other.lastModified == null || lastModified == null || lastModified == other.lastModified
}

internal fun tvAudioFallbacks(
    formats: List<Format>,
    preferred: Format,
    streams: List<Format>? = null,
): List<Format> {
    return (streams ?: formats).asSequence()
        .filter { it.sameRecordingAs(preferred) && it.url?.toHttpUrlOrNull()?.isHttps == true ||
            streams == null && it.confirmedTvAlternateOf(preferred) }
        .filter { candidate ->
            if (streams == null) candidate.url != preferred.url
            else formats.none { it.url == candidate.url } &&
                formats.singleOrNull { candidate.matchesRepresentation(it) } != null
        }
        .distinctBy { it.url }
        .sortedWith(compareByDescending<Format> { it.itag == preferred.itag }
            .thenBy { kotlin.math.abs(it.bitrate.toLong() - preferred.bitrate) })
        .toList()
}

object YTPlayerUtils {
    private const val logTag = "YTPlayerUtils"

    /**
     * Hard deadline for resolving a playable stream URL (PO token + player
     * requests + signature fallbacks across all clients). Bounded so failures
     * surface quickly into the app's retry/skip logic instead of spinning.
     */
    private const val STREAM_RESOLUTION_TIMEOUT_MS = 30_000L
    private const val TV_PROBE_TIMEOUT_MS = 2_500L
    private const val TV_SIGNED_LOOKUP_TIMEOUT_MS = 4_000L

    /**
     * Everything a signed-in main does in a turn it leads only through its signed shape: the
     * signature lookup, the streaming PO token and both probes. The guests behind it served
     * such songs first before that turn existed, so the turn may cost them this much at most,
     * plus only a signature lookup that waited for the player script (TV_SCRIPT_LOAD_WAIT_MS).
     */
    private const val SIGNED_LEAD_BUDGET_MS = 5_000L

    /**
     * How long a signed main's leading turn may still wait for the player script past
     * TV_SIGNED_LOOKUP_TIMEOUT_MS. A lookup that needs the script fetches it on its own thread (iframe
     * and base.js), then it is evaluated once per process. On the projector the cap fell while the
     * evaluation still ran (r4b), then while the lookup was still loading with no evaluation yet (r5):
     * main gave up and a guest's refusal ended the song, and the cap's cancellation dropped any fetch.
     * The evaluation is shared, so the window runs from its start and a play that comes during it only
     * waits for what is left of it; a fetch is the lookup's own, so the window runs from that lookup's ask.
     */
    private const val TV_SCRIPT_LOAD_WAIT_MS = 18_000L

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .proxy(YouTube.proxy)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // Only IO is replaceable. Ranking, credentials, probes and the deadline
    // are shared with the service, including when exercising recorded inputs.
    internal interface AudioTransport {
        fun loggedIn(): Boolean
        suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse?
        suspend fun signedUrl(format: Format, id: String, response: PlayerResponse): String?
        /** The load of the player script behind [signedUrl]: the running one, else the last one, else null. */
        fun playerScriptLoad(): TvScriptLoad?
        suspend fun streams(id: String): List<Format>
        suspend fun status(request: Request, expectedLength: Long?): Int
    }

    private object NetworkAudio : AudioTransport {
        override fun loggedIn() = YouTube.isLoggedIn()

        override suspend fun player(id: String, playlist: String?, client: YouTubeClient, token: String?, login: Boolean): PlayerResponse? {
            if (com.auramusic.app.BuildConfig.FLAVOR_ui == "tv") {
                return try {
                    check(login == (client == MAIN_CLIENT))
                    YouTube.tvPlayer(id, playlist, token, client)
                } catch (rejection: YouTubePlayerHttpStatusException) {
                    throw rejection
                } catch (stop: TvStreamDenied) {
                    daily()?.refused(stop.kind, note = false)
                    throw tvAudioRequestDenied(id, client, stop.kind)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: SocketTimeoutException) {
                    return null
                } catch (error: IOException) {
                    daily()?.unreadable(error)
                    return null
                } catch (error: Exception) {
                    daily()?.unreadable(error)
                    return null
                }
            }
            return YouTube.player(id, playlist, client, poToken = token, setLogin = login).getOrNull()
        }

        override suspend fun signedUrl(format: Format, id: String, response: PlayerResponse) =
            runInterruptible(Dispatchers.IO) {
                // The legacy adapter can substitute another itag without its metadata.
                if (com.auramusic.app.BuildConfig.FLAVOR_ui == "tv") NewPipeExtractor.tvStreamUrl(format, id)
                else findUrlOrNull(format, id, response)
            }

        // Read only by tvSignedUrl, which only the TV build reaches, past a lookup's cap.
        override fun playerScriptLoad() = NewPipeExtractor.tvPlayerScriptLoad()

        override suspend fun streams(id: String) =
            runInterruptible(Dispatchers.IO) { NewPipeExtractor.tvAudioStreams(id) }

        override suspend fun status(request: Request, expectedLength: Long?): Int = suspendCancellableCoroutine { result ->
            val call = httpClient.newCall(request)
            result.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) = result.resumeWithException(e)
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    result.resume(response.use {
                        val size = when (it.code) {
                            206 -> it.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                            200 -> it.header("Content-Length")?.toLongOrNull()
                            else -> null
                        }
                        if (expectedLength != null && size != null && size != expectedLength) 416 else it.code
                    })
                }
            })
        }
    }

    private val MAIN_CLIENT: YouTubeClient = WEB_REMIX
    data class PlaybackData(
        val audioConfig: PlayerResponse.PlayerConfig.AudioConfig?,
        val videoDetails: PlayerResponse.VideoDetails?,
        val playbackTracking: PlayerResponse.PlaybackTracking?,
        val format: PlayerResponse.StreamingData.Format,
        val streamUrl: String,
        val streamExpiresInSeconds: Int,
        /** Client that produced the stream, for logging/debug. */
        val streamClient: String = "unknown",
        /** Headers that must accompany every request to [streamUrl]. */
        val streamHeaders: Map<String, String> = emptyMap(),
    )
    /**
     * Custom player response intended to use for playback.
     * Metadata like audioConfig and videoDetails are from [MAIN_CLIENT].
     * Format & stream can be from [MAIN_CLIENT] or [STREAM_FALLBACK_CLIENTS].
     *
     * The whole resolution chain (PO token minting + one /player request per
     * fallback client + NewPipe signature work) is bounded by a hard time
     * budget. Without it, a degraded network or an anti-bot outage makes the
     * resolver hang for minutes — the UI shows "loading" forever and the queue
     * never advances, which is exactly the stuck-Next-song report on TV.
     */
    suspend fun playerResponseForPlayback(
        videoId: String,
        playlistId: String? = null,
        audioQuality: AudioQuality,
        connectivityManager: ConnectivityManager,
        poTokenProvider: PoTokenProvider? = null,
    ): Result<PlaybackData> = resolveAudio(
        videoId, playlistId, audioQuality, { connectivityManager.isActiveNetworkMetered }, poTokenProvider, NetworkAudio,
    ).recoverCatching { error ->
        when (error) {
            is SocketTimeoutException -> throw PlaybackException(
                "Stream resolution timed out", error, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            )
            is PlaybackDenied, is TvAudioDenied -> throw PlaybackException(error.message, error, PlaybackException.ERROR_CODE_REMOTE_ERROR)
            else -> throw error
        }
    }

    private class PlaybackDenied(reason: String?) : IOException(reason ?: "Playback unavailable")

    private suspend fun daily() = currentCoroutineContext()[PlayerObservation] as? TvEvidence.Daily

    /** The AuraTvCheck event plus the anonymous projector line for the same stage. */
    private suspend fun observe(attempt: Int, stage: Stage, code: Int = 0) {
        TvEvidence.event(attempt, stage, code)
        daily()?.stage(stage, code)
    }

    internal suspend fun resolveAudio(
        videoId: String,
        playlistId: String?,
        audioQuality: AudioQuality,
        metered: () -> Boolean,
        poTokenProvider: PoTokenProvider?,
        transport: AudioTransport,
        timeoutMs: Long = STREAM_RESOLUTION_TIMEOUT_MS,
    ): Result<PlaybackData> {
        val attempt = TvEvidence.next()
        val result = withTimeoutOrNull(timeoutMs) {
            val resolved = runCatching {
                resolvePlaybackData(videoId, playlistId, audioQuality, metered, poTokenProvider, transport, attempt)
            }
            currentCoroutineContext().ensureActive()
            resolved.onFailure { if (it is CancellationException) throw it }
        } ?: Result.failure(SocketTimeoutException("Stream resolution timed out"))
        daily()?.finish(result.exceptionOrNull())
        return result.onFailure {
            TvEvidence.event(attempt, when (it) {
                is SocketTimeoutException -> Stage.DEADLINE
                is PlaybackDenied, is TvAudioDenied -> Stage.DENIED
                is TvSignedAudioUnavailable -> Stage.SIGNED_ONLY
                else -> Stage.FAILED
            })
        }
    }

    private suspend fun resolvePlaybackData(
        videoId: String,
        playlistId: String?,
        audioQuality: AudioQuality,
        metered: () -> Boolean,
        poTokenProvider: PoTokenProvider?,
        transport: AudioTransport,
        attempt: Int,
    ): PlaybackData {
        val tv = com.auramusic.app.BuildConfig.FLAVOR_ui == "tv"
        if (tv && videoId.isBlank()) throw TvAudioDenied(videoId, TvAudioDenied.Reason.MAIN_ID)
        if (!tv)
            Timber.tag(logTag).d("Fetching player response for videoId: $videoId, playlistId: $playlistId")
        // Device Google-account sign-in (added in 3.2.0) stores an OAuth token instead
        // of a cookie. Counting only cookies treated those users as guests here, which
        // skipped the authenticated clients and left them with no playable stream.
        val isLoggedIn = transport.loggedIn()
        Timber.tag(logTag).d("Session authentication status: ${if (isLoggedIn) "Logged in" else "Not logged in"}")

        Timber.tag(logTag).d("Attempting to get player response using MAIN_CLIENT: ${MAIN_CLIENT.clientName}")

        val mainClientPoToken = poTokenProvider?.getPlayerPoToken(videoId)
        if (mainClientPoToken != null) {
            Timber.tag(logTag).d("Obtained PO token for MAIN_CLIENT (length=${mainClientPoToken.length})")
        }

        daily()?.enter(TvEvidence.Source.MAIN)
        suspend fun requestPlayer(client: YouTubeClient, token: String?, login: Boolean) = try {
            transport.player(videoId, playlistId, client, token, login)
        } catch (rejection: YouTubePlayerHttpStatusException) {
            if (!tv) throw rejection
            daily()?.refused(rejection.rejection.streamKind, note = false)
            throw tvAudioRequestDenied(videoId, client, rejection.rejection.streamKind)
        }

        val mainPlayerResponse = requestPlayer(MAIN_CLIENT, mainClientPoToken, login = true)
        daily()?.main(mainPlayerResponse)
        val mainStatus = mainPlayerResponse?.playabilityStatus?.status
        val mainResponseId = mainPlayerResponse?.videoDetails?.videoId
        val mainMetadata = mainPlayerResponse?.takeIf { !tv || it.playabilityStatus.status == "OK" }
        val audioConfig = mainMetadata?.playerConfig?.audioConfig
        val videoDetails = mainMetadata?.videoDetails
        val playbackTracking = mainMetadata?.playbackTracking
        val permitted = tv && mainPlayerResponse != null &&
            tvCanRecoverAudio(videoId, mainResponseId, mainStatus)
        val mainFormat = if (permitted && mainPlayerResponse?.streamingData != null) {
            findFormat(mainPlayerResponse, audioQuality, metered)
        } else null
        TvEvidence.response(attempt, Stage.MAIN, videoId == mainResponseId, mainPlayerResponse, mainFormat)

        // A client whose stream just died for this song is tried last on the retry, so the
        // retry actually moves to a different source instead of re-serving the same URL. The one
        // exception is a signed-in main with an approved original, which keeps the first turn
        // (see below).
        val recentlyFailed = failedStreamClients[videoId]
            ?.takeIf { System.currentTimeMillis() - it.second < FAILED_CLIENT_TTL_MS }
            ?.first
        fun recentlyFailedMatch(client: YouTubeClient) =
            client.clientName == recentlyFailed?.clientName && client.clientVersion == recentlyFailed.clientVersion
        // The signed-in response is for this song and itself carries an approved original, either
        // directly readable or signature-protected, so resolve and probe it before a guest client
        // can refuse. A format with no usable shape (insecure URL, nothing to sign) does not lead.
        val mainAlternates = mainFormat?.let {
            tvAudioFallbacks(mainPlayerResponse?.streamingData?.adaptiveFormats.orEmpty(), it)
        }.orEmpty()
        val mainFirst = isLoggedIn && mainFormat != null && (
            mainAlternates.isNotEmpty() || mainFormat.url?.toHttpUrlOrNull()?.isHttps == true ||
                (mainFormat.url.isNullOrBlank() &&
                    (!mainFormat.signatureCipher.isNullOrBlank() || !mainFormat.cipher.isNullOrBlank()))
            )
        // Main leads only because its approved original is signature-protected: no direct URL and
        // no direct alternate. A direct main led before this shape did and keeps its handling.
        val signedLead = mainFirst && mainAlternates.isEmpty() && mainFormat.url?.toHttpUrlOrNull()?.isHttps != true

        // Order in which clients are used to build a usable stream URL.
        //
        // Measured live: VISIONOS serves the whole file. ANDROID_VR 1.61 does too but is
        // increasingly bot-checked. ANDROID_VR 1.65 and IPADOS often serve URLs whose first
        // 512 KB downloads and every later range is 403, so they go last among guests; the
        // two-point probe in buildPlaybackData rejects those URLs. WEB_REMIX keeps its
        // session PO token; plain ANDROID URLs are ciphered and need NewPipe. Metadata
        // (loudness/history tracking) always comes from MAIN_CLIENT.
        val streamSources = linkedMapOf(
            VISIONOS to TvEvidence.Source.VISION,
            ANDROID_VR_NO_AUTH to TvEvidence.Source.VR,
            WEB_REMIX to TvEvidence.Source.MAIN,
            ANDROID_VR_1_65_10 to TvEvidence.Source.VR165,
            IPADOS to TvEvidence.Source.IPAD,
            ANDROID_NO_SDK to TvEvidence.Source.ANDROID_NOSDK,
            ANDROID to TvEvidence.Source.ANDROID,
        )

        // The stable sort keeps the order above. A signed-in main with an approved original leads,
        // even right after its own stream failed, so a guest refusal cannot end the retry; any
        // other recently failed client goes last.
        fun leads(client: YouTubeClient) = mainFirst && client == MAIN_CLIENT
        val orderedClients = streamSources.keys.sortedWith(compareBy<YouTubeClient>(
            { !leads(it) },
            { recentlyFailedMatch(it) },
        ))

        if (tv && mainPlayerResponse != null) {
            daily()?.mainAudio(mainPlayerResponse, mainFormat, mainAlternates.size, when {
                orderedClients.first() == MAIN_CLIENT -> TvEvidence.Order.MAIN_FIRST
                orderedClients.last() == MAIN_CLIENT -> TvEvidence.Order.MAIN_LAST
                else -> TvEvidence.Order.GUEST_FIRST
            })
            if (videoId.isBlank() || (!mainResponseId.isNullOrBlank() && mainResponseId != videoId)) {
                throw TvAudioDenied(videoId, TvAudioDenied.Reason.MAIN_ID)
            }
            if (mainStatus == "OK" && mainResponseId.isNullOrBlank()) {
                throw TvAudioDenied(videoId, TvAudioDenied.Reason.MAIN_ID)
            }
            tvAudioStatusDenialReason(mainStatus)?.let { throw TvAudioDenied(videoId, it) }
        }

        // A signed-only main leads, and when that turn runs out of its budget it has not failed, so it
        // gets the slot it had before it led: the sources in their order, only the recently failed one
        // last. That later turn is an ordinary one, with no budget and no script allowance.
        val turns = if (signedLead) listOf(MAIN_CLIENT) +
            streamSources.keys.sortedWith(compareBy<YouTubeClient> { recentlyFailedMatch(it) }) else orderedClients
        var leadTimedOut = false

        var fallbackFailure: String? = null
        var retriedMainGenericError = false
        var mainParseFailed = false
        for ((turnIndex, client) in turns.withIndex()) {
            // Skipped before the turn is logged, so a main with no second turn leaves no second line.
            if (turnIndex > 0 && signedLead && client == MAIN_CLIENT && !leadTimedOut) continue
            currentCoroutineContext().ensureActive()
            if (client.loginRequired && !isLoggedIn) {
                Timber.tag(logTag).d("Skipping client ${client.clientName} - requires login but user is not logged in")
                continue
            }
            daily()?.enter(streamSources.getValue(client))

            val response = if (client == MAIN_CLIENT && mainPlayerResponse != null) {
                mainPlayerResponse
            } else {
                // Keep every guest attempt anonymous, including ANDROID when signed in.
                val clientPoToken = if (client.useWebPoTokens) mainClientPoToken else null
                requestPlayer(client, clientPoToken, login = client == MAIN_CLIENT)
                    ?: run {
                        daily()?.answered(videoId, null)
                        Timber.tag(logTag).d("Skipping client ${client.clientName} - player response failed")
                        continue
                    }
            }
            daily()?.answered(videoId, response)
            if (response === mainPlayerResponse) TvEvidence.event(attempt, Stage.REUSED_MAIN)
            else TvEvidence.response(attempt, Stage.SECONDARY, response.videoDetails?.videoId == videoId, response, mainFormat)
            val responseStatus = response.playabilityStatus.status
            if (!tv) fallbackFailure = response.playabilityStatus.reason
            if (tv) {
                val responseId = response.videoDetails?.videoId
                if (!responseId.isNullOrBlank() && responseId != videoId &&
                    (client == MAIN_CLIENT || responseStatus != "OK")
                ) {
                    throw TvAudioDenied(videoId, TvAudioDenied.Reason.MAIN_ID)
                }
                if (client == MAIN_CLIENT && responseStatus == "OK" && responseId.isNullOrBlank())
                    throw TvAudioDenied(videoId, TvAudioDenied.Reason.MAIN_ID)
                tvAudioStatusDenialReason(responseStatus)?.let { throw TvAudioDenied(videoId, it) }
                if (responseStatus == "ERROR") {
                    if (client == MAIN_CLIENT && response !== mainPlayerResponse) retriedMainGenericError = true
                    continue
                }
            }
            if (responseStatus != "OK") continue
            if (tv && client != MAIN_CLIENT && response.videoDetails?.videoId != videoId) continue
            val formats = response.streamingData?.adaptiveFormats.orEmpty()
            val preferred = findFormat(response, audioQuality, metered, mainFormat)
            // An explicit false can confirm an alternate, but cannot itself
            // serve as the original anchor for the rest of this response.
            val candidates = when {
                preferred != null -> {
                    val direct = if (tv) tvAudioFallbacks(formats, preferred) else emptyList()
                    // An approved same-track URL can play without a script lookup. Don't
                    // spend the automatic selection budget on parsing when it is available.
                    if (direct.isNotEmpty() && preferred.url.isNullOrBlank() &&
                        !preferred.signatureCipher.isNullOrBlank() && audioQuality == AudioQuality.AUTO && !metered()
                    ) direct + preferred else listOf(preferred) + direct
                }
                mainFormat != null -> tvAudioFallbacks(formats, mainFormat).filter { it.confirmedTvAlternateOf(mainFormat) }
                else -> continue
            }
            val signedLeadTurn = signedLead && response === mainPlayerResponse && turnIndex == 0
            // This client's turn: the first candidate that resolves and passes its probes. A refusal
            // throws. Null means the client has nothing usable.
            suspend fun firstUsable(): PlaybackData? {
                for (candidate in candidates) {
                    val candidateStage = if (candidate === preferred) Stage.PRIMARY else Stage.ALTERNATE
                    TvEvidence.event(attempt, candidateStage)
                    daily()?.candidate(candidateStage, candidate)
                    try {
                        val selectedMetadata = if (tv && mainStatus == "ERROR") response else null
                        buildPlaybackData(videoId, response, transport, poTokenProvider,
                            selectedMetadata?.playerConfig?.audioConfig ?: audioConfig,
                            selectedMetadata?.videoDetails ?: videoDetails,
                            selectedMetadata?.playbackTracking ?: playbackTracking,
                            client, candidate, attempt)?.let { return it }
                    } catch (failure: TvLookupParseFailure) {
                        daily()?.lookup(TvEvidence.Lookup.PARSE, failure.note)
                        if (response === mainPlayerResponse) mainParseFailed = true
                    } catch (failure: TvLookupIo) {
                        daily()?.lookup(TvEvidence.Lookup.IO, failure.note)
                        // Keep the established order on transport failure only.
                    } catch (denied: TvStreamDenied) {
                        // An absent player script, or a server error on it, says nothing about the song
                        // (TvLookup.checkScript). Only the signed main's own leading turn gives way to the
                        // guests on it. In every other slot it stops as before.
                        val script = when (denied.note?.problem) {
                            TvLookupNote.Problem.SCRIPT_MISSING -> TvEvidence.Lookup.SCRIPT_MISSING
                            TvLookupNote.Problem.SCRIPT_SERVER -> TvEvidence.Lookup.SCRIPT_SERVER
                            else -> null
                        }
                        if (script != null && signedLeadTurn) {
                            daily()?.lookup(script)
                            continue
                        }
                        daily()?.refused(denied.kind, denied.note != null)
                        if (denied.note == null && denied.kind == TvStreamDenied.Kind.CHALLENGE)
                            throw TvAudioDenied(videoId, TvAudioDenied.Reason.LIMIT)
                        if (denied.note != null) {
                            throw TvAudioDenied(videoId, if (response === mainPlayerResponse)
                                TvAudioDenied.Reason.MAIN_LOOKUP else TvAudioDenied.Reason.ALTERNATE)
                        }
                        if (mainPlayerResponse?.hasOnlySignedOriginal(videoId) == true) {
                            throw TvSignedAudioUnavailable(videoId, TvBackup.DENIED, false,
                                "ALTERNATE_${denied.kind.name}", !playlistId.isNullOrBlank(), mainParseFailed)
                        }
                        throw TvAudioDenied(videoId, TvAudioDenied.Reason.ALTERNATE)
                    }
                }
                return null
            }
            val played = if (signedLeadTurn) {
                // One budget for the whole turn. A refusal raised inside it still throws and stops.
                // When it runs out, main has not refused and the guests keep the order they had.
                // Cancellation and the resolution deadline pass through, because the budget only
                // answers for its own expiry.
                val turn = leadTurn { firstUsable() }
                if (turn == null) {
                    observe(attempt, Stage.LEAD_TIMEOUT)
                    leadTimedOut = true
                }
                turn?.played
            } else firstUsable()
            if (played != null) return played
        }

        // The legacy getNewPipeStreamUrls adapter is empty. Fetch StreamInfo once
        // per resolution, only after all normal sources failed. Its URLs have
        // their own authorization and must not receive the music session token.
        if (mainFormat != null && mainPlayerResponse != null) {
            val signed = mainPlayerResponse.hasOnlySignedOriginal(videoId)
            // This is the last source. Allow a slow lookup only for a signed-only
            // response, still inside the original end-to-end deadline.
            var detail = "INDEPENDENT"
            daily()?.enter(TvEvidence.Source.INDEPENDENT)
            val backup = try {
                val streams = withTimeoutOrNull(if (signed) 10_000L else 5_000L) { transport.streams(videoId) }
                currentCoroutineContext().ensureActive()
                val formats = mainPlayerResponse.streamingData?.adaptiveFormats.orEmpty()
                val independent = tvAudioFallbacks(formats, mainFormat, streams.orEmpty())
                TvEvidence.alternates(attempt, streams.orEmpty().size, independent.size)
                daily()?.independentLookup(streams.orEmpty().size, independent.size)
                for (alternative in independent) {
                    buildPlaybackData(videoId, mainPlayerResponse, transport, null,
                        audioConfig, videoDetails, playbackTracking, YouTubeClient.WEB, alternative, attempt)?.let { return it }
                }
                when {
                    streams == null -> TvBackup.TIMEOUT
                    streams.isEmpty() -> TvBackup.EMPTY
                    independent.isEmpty() -> TvBackup.NO_MATCH
                    else -> TvBackup.PROBE_FAILED
                }
            } catch (denied: TvStreamDenied) {
                daily()?.refused(denied.kind, denied.note != null)
                if (!signed && denied.kind == TvStreamDenied.Kind.CHALLENGE)
                    throw TvAudioDenied(videoId, TvAudioDenied.Reason.LIMIT)
                detail = "INDEPENDENT_${denied.kind.name}"
                TvBackup.DENIED
            } catch (_: TvLookupParseFailure) {
                detail = "INDEPENDENT_PARSE"
                TvBackup.LOOKUP_FAILED
            } catch (_: TvStreamMismatch) {
                TvBackup.NO_MATCH
            } catch (_: SocketTimeoutException) {
                TvBackup.TIMEOUT
            } catch (_: IOException) {
                TvBackup.LOOKUP_FAILED
            }
            currentCoroutineContext().ensureActive()
            if (signed) throw TvSignedAudioUnavailable(videoId, backup,
                backup != TvBackup.DENIED && mainPlayerResponse.canOfferTvEmbed(videoId), detail, !playlistId.isNullOrBlank(), mainParseFailed)
            if (backup == TvBackup.DENIED) throw TvAudioDenied(videoId, TvAudioDenied.Reason.INDEPENDENT)
        }

        if (tv && (mainStatus == "ERROR" || retriedMainGenericError)) {
            daily()?.enter(TvEvidence.Source.MAIN)
            throw TvAudioDenied(videoId, TvAudioDenied.Reason.GENERAL_ERROR)
        }
        daily()?.enter(null)
        val errorReason = fallbackFailure ?: mainPlayerResponse?.playabilityStatus?.reason
        if (mainPlayerResponse?.playabilityStatus?.status != "OK" && errorReason != null) {
            throw PlaybackDenied(errorReason)
        }
        observe(attempt, Stage.EXHAUSTED)
        throw Exception("Could not find stream url")
    }

    /** What a budgeted turn produced. A null in its place can then only mean that the budget ran out. */
    private class LeadTurn(val played: PlaybackData?)

    private const val NANOS_PER_MILLI = 1_000_000L

    /**
     * The end of a signed main's leading turn, SIGNED_LEAD_BUDGET_MS after it began. tvSignedUrl holds it
     * while its lookup runs. A lookup that waited for the player script (its load) gives the turn its
     * whole time back on release, so the streaming token and both probes keep what a warm lookup would
     * have left them; any other lookup counts as before. A signed lead starts with its only lookup
     * (no direct alternates), so holding cannot pause the budget again later. Every change wakes leadTurn.
     */
    private class LeadBudget : AbstractCoroutineContextElement(LeadBudget) {
        companion object Key : CoroutineContext.Key<LeadBudget>

        private var endsAt = System.nanoTime() + SIGNED_LEAD_BUDGET_MS * NANOS_PER_MILLI
        private var held = false
        val changed = Channel<Unit>(Channel.CONFLATED)

        /** Milliseconds left, rounded up. Null while held. */
        @Synchronized fun leftMillis(): Long? =
            if (held) null else (endsAt - System.nanoTime() + NANOS_PER_MILLI - 1) / NANOS_PER_MILLI

        @Synchronized fun hold() {
            held = true
            changed.trySend(Unit)
        }

        @Synchronized fun release(creditNanos: Long) {
            endsAt += creditNanos
            held = false
            changed.trySend(Unit)
        }
    }

    /** [turn] under a LeadBudget. Null when the budget ran out first; a failure of the turn is thrown. */
    private suspend fun leadTurn(turn: suspend () -> PlaybackData?): LeadTurn? = coroutineScope {
        val budget = LeadBudget()
        val work = async(budget) { LeadTurn(turn()) }
        while (!work.isCompleted) {
            val left = budget.leftMillis()
            if (left != null && left <= 0) break
            val next: suspend () -> Unit = {
                select {
                    work.onJoin {}
                    budget.changed.onReceive {}
                }
            }
            if (left == null) next() else withTimeoutOrNull(left) { next() }
        }
        if (work.isCompleted) {
            work.await()
        } else {
            work.cancel()
            null
        }
    }

    // TV signature lookups run outside the caller's Job. Script parsing and a stalled socket read
    // ignore interruption, so a lookup awaited in place holds its turn until that work ends.
    private val tvLookups by lazy { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    // A delayed cap observation must not move the deadline past the original ask plus 22 seconds.
    private fun evaluationWaitMillis(load: TvScriptLoad, sinceAsked: Long) = minOf(
        TV_SCRIPT_LOAD_WAIT_MS - load.stepMillis.coerceAtLeast(0L),
        TV_SIGNED_LOOKUP_TIMEOUT_MS + TV_SCRIPT_LOAD_WAIT_MS - sinceAsked,
    )

    /**
     * A TV signature lookup under a hard cap. The caller stops waiting at the cap, on its own
     * cancellation and at the deadline. The abandoned lookup is cancelled and never joined, and
     * whatever it produces later is dropped. A lookup that ends in time returns or throws as before.
     *
     * In a signed main's leading turn only, a lookup still running at the cap while the player script
     * is loading (being fetched by a lookup, or evaluated) is most likely waiting for that load, and the
     * guests behind main may refuse the song. The turn waits on for it, TV_SCRIPT_LOAD_WAIT_MS from the
     * start of the evaluation when one runs, else from this lookup's ask (if that window ends with an
     * evaluation running, on from its start, up to cap + window after the ask), and its budget does not count
     * such a lookup at all (LeadBudget). Waiting keeps this lookup, and so its own fetch, going; the cap
     * would have cancelled it and dropped what it fetched.
     *
     * Every lookup that runs past the cap leaves a SCRIPT_LOAD line, and one that waited another when the
     * wait ends: where the load was, in closed values and counts only.
     */
    private suspend fun tvSignedUrl(
        transport: AudioTransport, format: Format, videoId: String, response: PlayerResponse, attempt: Int,
    ): String? {
        // The caller's context without its Job and dispatcher, so the diagnostics element stays in reach.
        val caller = currentCoroutineContext().minusKey(Job).minusKey(ContinuationInterceptor)
        val asked = System.nanoTime()
        // When the lookup itself began to run, 0 before: the queue of the IO threads, for the diagnostics.
        val began = java.util.concurrent.atomic.AtomicLong()
        val lookup = tvLookups.async(caller) {
            began.set(System.nanoTime())
            transport.signedUrl(format, videoId, response)
        }
        val lead = currentCoroutineContext()[LeadBudget]
        lead?.hold()
        var waited = false
        fun sinceAsked() = (System.nanoTime() - asked) / NANOS_PER_MILLI
        suspend fun note(at: TvEvidence.ScriptAt, load: TvScriptLoad?) = daily()?.scriptLoad(at, lead != null,
            lookup.isCompleted, sinceAsked(), began.get().takeIf { it != 0L }?.let { (it - asked) / NANOS_PER_MILLI }, load)
        try {
            withTimeoutOrNull(TV_SIGNED_LOOKUP_TIMEOUT_MS) { lookup.join() }
            if (!lookup.isCompleted) {
                val seen = transport.playerScriptLoad()
                note(TvEvidence.ScriptAt.CAP, seen)
                val load = seen?.takeIf { it.step.running }
                val wait = when {
                    lead == null || load == null -> 0L
                    load.step == TvScriptLoad.Step.EVAL -> evaluationWaitMillis(load, sinceAsked())
                    else -> TV_SCRIPT_LOAD_WAIT_MS - sinceAsked()
                }
                if (wait > 0) {
                    observe(attempt, Stage.SCRIPT_WAIT)
                    waited = true
                    withTimeoutOrNull(wait) { lookup.join() }
                    // When the fetch's window ends while an evaluation runs (this lookup's own, or one it will join),
                    // wait on for that evaluation as if it had been running at the cap: 18 s from its start, never
                    // past cap + window from the ask.
                    if (!lookup.isCompleted && load?.step != TvScriptLoad.Step.EVAL) {
                        val more = transport.playerScriptLoad()?.takeIf { it.step == TvScriptLoad.Step.EVAL }?.let {
                            evaluationWaitMillis(it, sinceAsked())
                        } ?: 0L
                        if (more > 0) withTimeoutOrNull(more) { lookup.join() }
                    }
                    note(TvEvidence.ScriptAt.END, transport.playerScriptLoad())
                }
            }
            return if (lookup.isCompleted) lookup.await() else null
        } finally {
            lookup.cancel()
            lead?.release(if (waited) System.nanoTime() - asked else 0L)
        }
    }

    // WebViewPoTokenProvider takes any TimeoutCancellationException for its own 12 s cap: it closes
    // its WebView and backs off from minting for 60 s. The resolution deadline cancels with one, and
    // so does any caller's withTimeout. On TV the call runs in its own Job, so a caller that stops waiting,
    // for whatever reason, ends it with a plain cancellation, as a track change does. A provider
    // that stops when cancelled has finished before the caller moves on; one that does not is
    // waited for at most TV_TOKEN_STOP_GRACE_MS and its late answer is dropped.
    private val tvTokenCalls by lazy { CoroutineScope(SupervisorJob()) }
    private const val TV_TOKEN_STOP_GRACE_MS = 250L

    private suspend fun tvStreamingToken(provider: PoTokenProvider, videoId: String): String? {
        val call = tvTokenCalls.async(currentCoroutineContext().minusKey(Job)) { provider.getStreamingPoToken(videoId) }
        try {
            return call.await()
        } finally {
            if (!call.isCompleted) {
                call.cancel()
                withContext(NonCancellable) { withTimeoutOrNull(TV_TOKEN_STOP_GRACE_MS) { call.join() } }
            }
        }
    }

    private suspend fun buildPlaybackData(
        videoId: String,
        response: PlayerResponse,
        transport: AudioTransport,
        poTokenProvider: PoTokenProvider?,
        audioConfig: PlayerResponse.PlayerConfig.AudioConfig?,
        videoDetails: PlayerResponse.VideoDetails?,
        playbackTracking: PlayerResponse.PlaybackTracking?,
        client: YouTubeClient,
        format: Format,
        attempt: Int,
    ): PlaybackData? {
        val clientName = client.clientName
        val tv = com.auramusic.app.BuildConfig.FLAVOR_ui == "tv"
        currentCoroutineContext().ensureActive()
        // Only web-family clients take a `pot` parameter on their stream URLs;
        // appending one to guest-client URLs can invalidate them.
        // WEB_REMIX commonly returns ciphered URLs. Unlike guest clients, it may
        // still be the only client with a usable authenticated/PO-token response,
        // so let NewPipe resolve its signature instead of discarding the format.
        val url = format.url?.takeIf { it.isNotBlank() } ?: if (
            shouldUseSlowUrlFallback(clientName, MAIN_CLIENT.clientName, format.signatureCipher)
        ) {
            if (tv) tvSignedUrl(transport, format, videoId, response, attempt)
            else transport.signedUrl(format, videoId, response)
        } else null
        val parsed = if (tv) url?.toHttpUrlOrNull() else null
        if (tv && parsed?.isHttps != true) {
            val signed = !format.signatureCipher.isNullOrBlank() || !format.cipher.isNullOrBlank()
            observe(attempt, if (signed) Stage.SIGNED_MISSING else Stage.NO_URL)
            return null
        }
        // A path or query containing a service name does not identify its host.
        val tokenHost = !tv || parsed?.let {
            it.host == "googlevideo.com" || it.host.endsWith(".googlevideo.com") ||
                (it.host == "youtube.com" || it.host.endsWith(".youtube.com")) && it.encodedPath == "/videoplayback"
        } == true
        val streamUrl = url
            ?.let { addStreamingPoTokenIfNeeded(it, videoId, poTokenProvider, appendPot = client.useWebPoTokens && tokenHost) }
            ?: run {
                Timber.tag(logTag).d("Stream URL not found for client: $clientName")
                return null
            }
        if (tv) daily()?.stream("pot" in (streamUrl.toHttpUrlOrNull()?.queryParameterNames.orEmpty()))
        val streamExpiresInSeconds = response.streamingData?.expiresInSeconds
            ?: run {
                Timber.tag(logTag).d("Stream expiration time not found for client: $clientName")
                observe(attempt, Stage.NO_EXPIRY)
                return null
            }

        // Probe the URL before committing to it. YouTube now serves some
        // clients URLs that look valid but 403 at fetch time because they are
        // PO-token gated server-side. Handing such a URL to ExoPlayer
        // surfaces as ERROR_CODE_IO_BAD_HTTP_STATUS (2004) ("temporarily
        // unavailable / rate-limited"). A 1-byte ranged GET with the client's
        // own headers is cheap and lets us fall through to the next client
        // instead.
        val usable = if (tv) {
            // One slow candidate must not consume the deadline for the entire queue item.
            withTimeoutOrNull(TV_PROBE_TIMEOUT_MS) {
                isStreamUrlUsable(streamUrl, client, format.contentLength, transport, strict = true, attempt)
            } ?: run {
                observe(attempt, Stage.PROBE_TIMEOUT)
                false
            }
        } else isStreamUrlUsable(streamUrl, client, format.contentLength, transport, strict = false)
        if (!usable) {
            Timber.tag(logTag).w("Stream URL from $clientName was rejected by the probe (POT-gated/expired), trying next client")
            return null
        }

        Timber.tag(logTag).d("Using stream from $clientName: ${format.mimeType}, bitrate=${format.bitrate}")
        currentCoroutineContext().ensureActive()
        lastStreamClients[videoId] = client
        observe(attempt, Stage.AUDIO_OK)
        return PlaybackData(
            audioConfig,
            videoDetails,
            playbackTracking,
            format,
            streamUrl,
            streamExpiresInSeconds,
            streamClient = clientName,
            streamHeaders = streamHeadersForClient(client),
        )
    }

    /**
     * Headers that must accompany every request to a URL served by [client].
     * googlevideo validates the request fingerprint loosely, but web-family
     * URLs in particular are sensitive to a missing browser-ish User-Agent
     * and Referer/Origin; guest clients want their app UA echoed.
     */
    fun streamHeadersForClient(client: YouTubeClient): Map<String, String> = buildMap {
        put("User-Agent", client.userAgent)
        put("Accept", "*/*")
        put("Accept-Language", "en-US,en;q=0.9")
        when (client.clientName) {
            "WEB_REMIX" -> {
                put("Referer", "https://music.youtube.com/")
                put("Origin", "https://music.youtube.com")
            }
            else -> {
                put("Referer", "https://www.youtube.com/")
                put("Origin", "https://www.youtube.com")
            }
        }
    }
    /**
     * Simple player response intended to use for metadata only.
     * Stream URLs of this response might not work so don't use them.
     */
    suspend fun playerResponseForMetadata(
        videoId: String,
        playlistId: String? = null,
    ): Result<PlayerResponse> {
        Timber.tag(logTag).d("Fetching metadata-only player response for videoId: $videoId using MAIN_CLIENT: ${MAIN_CLIENT.clientName}")
        return YouTube.player(videoId, playlistId, client = WEB_REMIX) // ANDROID_VR does not work with history
            .onSuccess { Timber.tag(logTag).d("Successfully fetched metadata") }
            .onFailure { Timber.tag(logTag).e(it, "Failed to fetch metadata") }
    }

    private fun findFormat(
        playerResponse: PlayerResponse,
        audioQuality: AudioQuality,
        metered: () -> Boolean,
        original: Format? = null,
    ): PlayerResponse.StreamingData.Format? {
        Timber.tag(logTag).d("Finding format with audioQuality: $audioQuality, network metered: ${metered()}")

        val format = playerResponse.streamingData?.adaptiveFormats
            ?.filter { it.isAudio && it.isOriginal && (original == null || it.sameRecordingAs(original)) }
            ?.maxByOrNull {
                it.bitrate * when (audioQuality) {
                    AudioQuality.AUTO -> if (metered()) -1 else 1
                    AudioQuality.HIGH -> 1
                    AudioQuality.LOW -> -1
                } + (if (it.mimeType.startsWith("audio/webm")) 10240 else 0) // prefer opus stream
            }

        if (format != null) {
            Timber.tag(logTag).d("Selected format: ${format.mimeType}, bitrate: ${format.bitrate}")
        } else {
            Timber.tag(logTag).d("No suitable audio format found")
        }

        return format
    }

    /**
     * Find the best video format (with video and audio) for a given videoId
     */
    suspend fun getVideoStreamUrl(
        videoId: String,
        playlistId: String? = null,
        poTokenProvider: PoTokenProvider? = null,
    ): Result<String> = runCatching {
        Timber.tag(logTag).d("Fetching video stream URL for videoId: $videoId")

        val signatureTimestamp = getSignatureTimestampOrNull(videoId)
        val poToken = poTokenProvider?.getPlayerPoToken(videoId)

        // WEB_REMIX video streams are bot-checked (IO_UNSPECIFIED 2000) whether
        // the user is logged in or not. Prefer the non-auth guest clients first
        // so video keeps working regardless of session state; MAIN_CLIENT is used
        // for metadata and as a last resort for age-restricted content.
        val guestClients = arrayOf(VISIONOS, ANDROID_VR_1_65_10, ANDROID_VR_NO_AUTH, IPADOS, ANDROID_NO_SDK, ANDROID)
        for (client in guestClients) {
            val guestResponse = YouTube.player(
                videoId,
                playlistId,
                client,
                poToken = null,
                setLogin = false,
            ).getOrNull() ?: continue
            val guestMuxed = guestResponse.streamingData?.formats?.filter { it.isVideo }?.maxByOrNull { it.bitrate }
            val guestFormat = guestMuxed ?: guestResponse.streamingData?.adaptiveFormats
                ?.filter { it.isVideo }?.maxByOrNull { it.bitrate } ?: continue
            // Guests never take a `pot` parameter.
            val guestUrl = findUrlOrNull(guestFormat, videoId, guestResponse)
            if (guestUrl != null) {
                Timber.tag(logTag).d("Found video stream from guest client ${client.clientName}")
                return@runCatching guestUrl
            }
        }

        val mainPlayerResponse = YouTube.player(videoId, playlistId, MAIN_CLIENT, signatureTimestamp, poToken).getOrNull()

        // Try muxed formats first (contain both video and audio in one stream)
        val muxedFormats = mainPlayerResponse?.streamingData?.formats ?: emptyList()
        val muxedFormat = muxedFormats
            .filter { it.isVideo }
            .maxByOrNull { it.bitrate }

        if (muxedFormat != null && mainPlayerResponse != null) {
            val url = findUrlOrNull(muxedFormat, videoId, mainPlayerResponse)
                ?.let { addStreamingPoTokenIfNeeded(it, videoId, poTokenProvider, appendPot = true) }
            if (url != null) {
                Timber.tag(logTag).d("Found muxed video format: ${muxedFormat.mimeType}, resolution: ${muxedFormat.height}p")
                return@runCatching url
            }
        }

        // Fallback: video-only adaptive format (will have NO audio)
        val adaptiveFormats = mainPlayerResponse?.streamingData?.adaptiveFormats ?: emptyList()
        val videoOnlyFormat = adaptiveFormats
            .filter { it.isVideo }
            .maxByOrNull { it.bitrate }

        if (videoOnlyFormat != null && mainPlayerResponse != null) {
            val url = findUrlOrNull(videoOnlyFormat, videoId, mainPlayerResponse)
                ?.let { addStreamingPoTokenIfNeeded(it, videoId, poTokenProvider, appendPot = true) }
            if (url != null) {
                Timber.tag(logTag).d("Found video-only format (no audio): ${videoOnlyFormat.mimeType}, resolution: ${videoOnlyFormat.height}p")
                return@runCatching url
            }
        }

        throw Exception("No video stream available for videoId: $videoId")
    }

    /**
     * Cheap check if a video has video playback available without resolving stream URLs.
     */
    suspend fun hasVideoPlayback(videoId: String): Boolean {
        return try {
            val playerResponse = YouTube.player(videoId, null, MAIN_CLIENT).getOrNull()
            val streamingData = playerResponse?.streamingData ?: return false
            val hasMuxed = streamingData.formats?.any { it.isVideo } == true
            val hasAdaptiveVideo = streamingData.adaptiveFormats.any { it.isVideo }
            hasMuxed || hasAdaptiveVideo
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Liveness probe for a GVS stream URL, using ranged GETs (HEAD is sometimes rejected by
     * googlevideo while ranged GETs succeed). Only 2xx/206 counts as usable.
     *
     * Probes the start AND a point past the first chunk. Some guest clients (seen with
     * ANDROID_VR 1.65 and IPADOS) are served URLs where the first 512 KB is free but every
     * later range is 403 — the song starts, then dies a few seconds in with
     * IO_BAD_HTTP_STATUS, usually while the app is in the background. A start-only probe
     * passes those URLs.
     */
    private suspend fun isStreamUrlUsable(
        url: String, client: YouTubeClient, contentLength: Long?, transport: AudioTransport, strict: Boolean,
        attempt: Int = 0,
    ): Boolean {
        if (!strict && !url.contains("googlevideo.com") && !url.contains("youtube.com/videoplayback")) {
            // Not a GVS URL (e.g. local/other source) — accept as-is.
            return true
        }
        val stated = url.toHttpUrlOrNull()?.queryParameter("clen")?.toLongOrNull()
        if (strict && contentLength != null && stated != null && stated != contentLength) {
            observe(attempt, Stage.AUDIO_START, 416)
            return false
        }
        val length = contentLength ?: stated
        val deepOffset = length?.let { (it / 2).coerceAtLeast(0L) }?.takeIf { it > PROBE_FREE_PREFIX_BYTES }

        // Keep the phone's permissive policy. TV needs a positive response
        // before dropping the remaining formats for this client.
        suspend fun accepts(offset: Long): Boolean = when (
            probeRange(transport, url, client, offset, length.takeIf { strict }, attempt, strict)
        ) {
            ProbeResult.OK -> true
            ProbeResult.LIMIT -> throw TvStreamDenied(TvStreamDenied.Kind.CHALLENGE)
            ProbeResult.DENIED -> throw TvStreamDenied(
                if (offset == 0L) TvStreamDenied.Kind.PROBE_START else TvStreamDenied.Kind.PROBE_RANGE
            )
            ProbeResult.BLOCKED -> false
            ProbeResult.INCONCLUSIVE -> !strict
        }
        return accepts(0L) && (deepOffset == null || accepts(deepOffset))
    }

    private enum class ProbeResult {
        LIMIT,
        DENIED,
        /** 2xx: the URL serves audio. */
        OK,
        /** Gated or expired URL on an existing source. */
        BLOCKED,
        /** Could not tell either way (network error, proxy/VPN, 5xx, redirect). */
        INCONCLUSIVE,
    }

    private suspend fun probeRange(
        transport: AudioTransport, url: String, client: YouTubeClient, offset: Long, expectedLength: Long?,
        attempt: Int, stopOnDenial: Boolean,
    ): ProbeResult = try {
        val requestBuilder = okhttp3.Request.Builder()
            .url(url)
            .header("Range", "bytes=$offset-$offset")
        streamHeadersForClient(client).forEach { (name, value) ->
            requestBuilder.header(name, value)
        }
        val status = transport.status(requestBuilder.build(), expectedLength)
        observe(attempt, if (offset == 0L) Stage.AUDIO_START else Stage.AUDIO_RANGE, status)
        when {
            stopOnDenial && status == 429 -> ProbeResult.LIMIT
            stopOnDenial && status in setOf(401, 403, 451) -> ProbeResult.DENIED
            status in setOf(401, 403, 404, 410) -> ProbeResult.BLOCKED
            status in 200..299 -> ProbeResult.OK
            else -> ProbeResult.INCONCLUSIVE
        }
    } catch (e: IOException) {
        observe(attempt, if (offset == 0L) Stage.AUDIO_START else Stage.AUDIO_RANGE)
        Timber.tag(logTag).w("Stream probe at $offset inconclusive")
        ProbeResult.INCONCLUSIVE
    }

    /** googlevideo serves this much of a gated URL before it starts answering 403. */
    private const val PROBE_FREE_PREFIX_BYTES = 1024L * 1024L

    private fun getSignatureTimestampOrNull(videoId: String): Int? {
        Timber.tag(logTag).d("Getting signature timestamp for videoId: $videoId")
        return NewPipeExtractor.getSignatureTimestamp(videoId)
            .onSuccess { Timber.tag(logTag).d("Signature timestamp obtained: $it") }
            .onFailure {
                Timber.tag(logTag).e(it, "Failed to get signature timestamp")
                reportException(it)
            }
            .getOrNull()
    }

    private fun findUrlOrNull(
        format: PlayerResponse.StreamingData.Format,
        videoId: String,
        playerResponse: PlayerResponse,
        allowSlowFallback: Boolean = true,
    ): String? {
        Timber.tag(logTag).d("Finding stream URL for format: ${format.mimeType}, videoId: $videoId")

        // First check if format already has a URL from newPipePlayer
        if (!format.url.isNullOrEmpty()) {
            Timber.tag(logTag).d("Using URL from format directly")
            return format.url
        }
        if (!allowSlowFallback) {
            Timber.tag(logTag).d("Skipping slow URL fallback on primary playback path")
            return null
        }

        // Try to get URL using NewPipeExtractor signature deobfuscation
        val deobfuscatedUrl = NewPipeExtractor.getStreamUrl(format, videoId)
        if (deobfuscatedUrl != null) {
            Timber.tag(logTag).d("Stream URL obtained via deobfuscation")
            return deobfuscatedUrl
        }

        // Fallback: try to get URL from StreamInfo
        Timber.tag(logTag).d("Trying StreamInfo fallback for URL")
        val streamUrls = YouTube.getNewPipeStreamUrls(videoId)
        if (streamUrls.isNotEmpty()) {
            val streamUrl = streamUrls.find { it.first == format.itag }?.second
            if (streamUrl != null) {
                Timber.tag(logTag).d("Stream URL obtained from StreamInfo")
                return streamUrl
            }

            // If exact itag not found, try to find any audio stream
            val audioStream = streamUrls.find { urlPair ->
                playerResponse.streamingData?.adaptiveFormats?.any {
                    it.itag == urlPair.first && it.isAudio
                } == true
            }?.second

            if (audioStream != null) {
                Timber.tag(logTag).d("Audio stream URL obtained from StreamInfo (different itag)")
                return audioStream
            }
        }

        Timber.tag(logTag).e("Failed to get stream URL")
        return null
    }

    private suspend fun addStreamingPoTokenIfNeeded(
        streamUrl: String,
        videoId: String,
        poTokenProvider: PoTokenProvider?,
        appendPot: Boolean,
    ): String {
        if (!appendPot || poTokenProvider == null) return streamUrl
        if (!streamUrl.contains("googlevideo.com") && !streamUrl.contains("youtube.com/videoplayback")) {
            return streamUrl
        }
        // TV reads the query without android.net.Uri, so this step also runs in JVM tests.
        val tv = com.auramusic.app.BuildConfig.FLAVOR_ui == "tv"
        val hasPot = if (tv) {
            "pot" in streamUrl.toHttpUrlOrNull()?.queryParameterNames.orEmpty()
        } else streamUrl.toUri().getQueryParameter("pot") != null
        if (hasPot) {
            return streamUrl
        }

        val streamingPoToken = if (tv) tvStreamingToken(poTokenProvider, videoId)
        else poTokenProvider.getStreamingPoToken(videoId)
        if (streamingPoToken.isNullOrBlank()) {
            Timber.tag(logTag).w("No streaming PO token available for $videoId; using unmodified GVS URL")
            return streamUrl
        }

        Timber.tag(logTag).d("Appending streaming PO token to GVS URL (length=${streamingPoToken.length})")
        return streamUrl.toUri().buildUpon()
            .appendQueryParameter("pot", streamingPoToken)
            .build()
            .toString()
    }

    /** Client whose stream failed mid-play, per song, with when it failed. */
    private val failedStreamClients = java.util.concurrent.ConcurrentHashMap<String, Pair<YouTubeClient, Long>>()
    private val lastStreamClients = java.util.concurrent.ConcurrentHashMap<String, YouTubeClient>()
    private const val FAILED_CLIENT_TTL_MS = 10 * 60_000L

    /**
     * Called when playback of [videoId] failed: remembers which client served the stream so
     * the next resolution prefers a different one, unless it was a signed-in main with an
     * approved original on TV, which keeps the first turn.
     */
    fun forceRefreshForVideo(videoId: String) {
        Timber.tag(logTag).d("Force refreshing for videoId: $videoId")
        lastStreamClients[videoId]?.let { failedStreamClients[videoId] = it to System.currentTimeMillis() }
    }
}
