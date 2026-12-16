/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.utils

import com.auramusic.app.utils.YTPlayerUtils.AudioTransport
import com.auramusic.app.utils.YTPlayerUtils.PlaybackData
import com.auramusic.innertube.TvLookupParseFailure
import com.auramusic.innertube.TvStreamDenied
import com.auramusic.innertube.TvStreamMismatch
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** One independent TV lookup. The caller probes candidates using the same engine as the primary path. */
internal suspend fun resolveTvBackup(
    videoId: String,
    mainPlayerResponse: PlayerResponse,
    mainFormat: Format,
    transport: AudioTransport,
    attempt: Int,
    hasPlaylist: Boolean,
    mainParseFailed: Boolean,
    probe: suspend (Format) -> PlaybackData?,
): PlaybackData? {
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
            probe(alternative)?.let { return it }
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
        backup != TvBackup.DENIED && mainPlayerResponse.canOfferTvEmbed(videoId), detail, hasPlaylist, mainParseFailed)
    if (backup == TvBackup.DENIED) throw TvAudioDenied(videoId, TvAudioDenied.Reason.INDEPENDENT)
    return null
}
