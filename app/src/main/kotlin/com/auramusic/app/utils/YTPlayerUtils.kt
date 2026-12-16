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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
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

object YTPlayerUtils {
    private const val logTag = "YTPlayerUtils"

    /**
     * Hard deadline for resolving a playable stream URL (PO token + player
     * requests + signature fallbacks across all clients). Bounded so failures
     * surface quickly into the app's retry/skip logic instead of spinning.
     */
    private const val STREAM_RESOLUTION_TIMEOUT_MS = 30_000L
    private const val TV_PROBE_TIMEOUT_MS = 2_500L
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
                    tvDailyObservation()?.refused(stop.kind, note = false)
                    throw tvAudioRequestDenied(id, client, stop.kind)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: SocketTimeoutException) {
                    return null
                } catch (error: IOException) {
                    tvDailyObservation()?.unreadable(error)
                    return null
                } catch (error: Exception) {
                    tvDailyObservation()?.unreadable(error)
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
        tvDailyObservation()?.finish(result.exceptionOrNull())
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

        tvDailyObservation()?.enter(TvEvidence.Source.MAIN)
        suspend fun requestPlayer(client: YouTubeClient, token: String?, login: Boolean) = try {
            transport.player(videoId, playlistId, client, token, login)
        } catch (rejection: YouTubePlayerHttpStatusException) {
            if (!tv) throw rejection
            tvDailyObservation()?.refused(rejection.rejection.streamKind, note = false)
            throw tvAudioRequestDenied(videoId, client, rejection.rejection.streamKind)
        }

        val mainPlayerResponse = requestPlayer(MAIN_CLIENT, mainClientPoToken, login = true)
        tvDailyObservation()?.main(mainPlayerResponse)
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
            tvDailyObservation()?.mainAudio(mainPlayerResponse, mainFormat, mainAlternates.size, when {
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
            tvDailyObservation()?.enter(streamSources.getValue(client))

            val response = if (client == MAIN_CLIENT && mainPlayerResponse != null) {
                mainPlayerResponse
            } else {
                // Keep every guest attempt anonymous, including ANDROID when signed in.
                val clientPoToken = if (client.useWebPoTokens) mainClientPoToken else null
                requestPlayer(client, clientPoToken, login = client == MAIN_CLIENT)
                    ?: run {
                        tvDailyObservation()?.answered(videoId, null)
                        Timber.tag(logTag).d("Skipping client ${client.clientName} - player response failed")
                        continue
                    }
            }
            tvDailyObservation()?.answered(videoId, response)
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
                    tvDailyObservation()?.candidate(candidateStage, candidate)
                    try {
                        val selectedMetadata = if (tv && mainStatus == "ERROR") response else null
                        buildPlaybackData(videoId, response, transport, poTokenProvider,
                            selectedMetadata?.playerConfig?.audioConfig ?: audioConfig,
                            selectedMetadata?.videoDetails ?: videoDetails,
                            selectedMetadata?.playbackTracking ?: playbackTracking,
                            client, candidate, attempt)?.let { return it }
                    } catch (failure: TvLookupParseFailure) {
                        tvDailyObservation()?.lookup(TvEvidence.Lookup.PARSE, failure.note)
                        if (response === mainPlayerResponse) mainParseFailed = true
                    } catch (failure: TvLookupIo) {
                        tvDailyObservation()?.lookup(TvEvidence.Lookup.IO, failure.note)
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
                            tvDailyObservation()?.lookup(script)
                            continue
                        }
                        tvDailyObservation()?.refused(denied.kind, denied.note != null)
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
                val turn = TvAudioTiming.leadTurn { firstUsable() }
                if (turn == null) {
                    observeTvPlayback(attempt, Stage.LEAD_TIMEOUT)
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
            tvDailyObservation()?.enter(TvEvidence.Source.INDEPENDENT)
            val backup = try {
                val streams = withTimeoutOrNull(if (signed) 10_000L else 5_000L) { transport.streams(videoId) }
                currentCoroutineContext().ensureActive()
                val formats = mainPlayerResponse.streamingData?.adaptiveFormats.orEmpty()
                val independent = tvAudioFallbacks(formats, mainFormat, streams.orEmpty())
                TvEvidence.alternates(attempt, streams.orEmpty().size, independent.size)
                tvDailyObservation()?.independentLookup(streams.orEmpty().size, independent.size)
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
                tvDailyObservation()?.refused(denied.kind, denied.note != null)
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
            tvDailyObservation()?.enter(TvEvidence.Source.MAIN)
            throw TvAudioDenied(videoId, TvAudioDenied.Reason.GENERAL_ERROR)
        }
        tvDailyObservation()?.enter(null)
        val errorReason = fallbackFailure ?: mainPlayerResponse?.playabilityStatus?.reason
        if (mainPlayerResponse?.playabilityStatus?.status != "OK" && errorReason != null) {
            throw PlaybackDenied(errorReason)
        }
        observeTvPlayback(attempt, Stage.EXHAUSTED)
        throw Exception("Could not find stream url")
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
            if (tv) TvAudioTiming.tvSignedUrl(transport, format, videoId, response, attempt)
            else transport.signedUrl(format, videoId, response)
        } else null
        val parsed = if (tv) url?.toHttpUrlOrNull() else null
        if (tv && parsed?.isHttps != true) {
            val signed = !format.signatureCipher.isNullOrBlank() || !format.cipher.isNullOrBlank()
            observeTvPlayback(attempt, if (signed) Stage.SIGNED_MISSING else Stage.NO_URL)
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
        if (tv) tvDailyObservation()?.stream("pot" in (streamUrl.toHttpUrlOrNull()?.queryParameterNames.orEmpty()))
        val streamExpiresInSeconds = response.streamingData?.expiresInSeconds
            ?: run {
                Timber.tag(logTag).d("Stream expiration time not found for client: $clientName")
                observeTvPlayback(attempt, Stage.NO_EXPIRY)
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
                observeTvPlayback(attempt, Stage.PROBE_TIMEOUT)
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
        observeTvPlayback(attempt, Stage.AUDIO_OK)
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
            observeTvPlayback(attempt, Stage.AUDIO_START, 416)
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
        observeTvPlayback(attempt, if (offset == 0L) Stage.AUDIO_START else Stage.AUDIO_RANGE, status)
        when {
            stopOnDenial && status == 429 -> ProbeResult.LIMIT
            stopOnDenial && status in setOf(401, 403, 451) -> ProbeResult.DENIED
            status in setOf(401, 403, 404, 410) -> ProbeResult.BLOCKED
            status in 200..299 -> ProbeResult.OK
            else -> ProbeResult.INCONCLUSIVE
        }
    } catch (e: IOException) {
        observeTvPlayback(attempt, if (offset == 0L) Stage.AUDIO_START else Stage.AUDIO_RANGE)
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

        val streamingPoToken = if (tv) TvAudioTiming.tvStreamingToken(poTokenProvider, videoId)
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
