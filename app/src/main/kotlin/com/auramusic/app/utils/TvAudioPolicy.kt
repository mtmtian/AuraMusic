/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.utils

import com.auramusic.app.constants.AudioQuality
import com.auramusic.innertube.TvStreamDenied
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.YouTubeClient.Companion.WEB_REMIX
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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

internal fun tvAudioRequestDenied(id: String, client: YouTubeClient, kind: TvStreamDenied.Kind) =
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

internal fun PlayerResponse.hasOnlySignedOriginal(id: String): Boolean {
    if (!tvCanRecoverAudio(id, videoDetails?.videoId, playabilityStatus.status)) return false
    val audio = streamingData?.adaptiveFormats.orEmpty().filter { it.isAudio && it.isOriginal }
    if (streamingData?.adaptiveFormats.orEmpty().any { candidate ->
            audio.any { candidate.confirmedTvAlternateOf(it) }
        }) return false
    return audio.isNotEmpty() && audio.all {
        it.url.isNullOrBlank() && (!it.signatureCipher.isNullOrBlank() || !it.cipher.isNullOrBlank())
    }
}

internal fun Format.sameRecordingAs(other: Format) =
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

// A guest can return a playable response for a different recording. Ignore that candidate in
// the resolver. A refusal or a main response must never authorize another request for a different ID.
internal fun checkTvAudioResponse(videoId: String, response: PlayerResponse, main: Boolean) {
    val id = response.videoDetails?.videoId
    val status = response.playabilityStatus.status
    val mismatched = !id.isNullOrBlank() && id != videoId
    if ((main && (videoId.isBlank() || (status == "OK" && id.isNullOrBlank()))) ||
        (mismatched && (main || status != "OK"))
    ) throw TvAudioDenied(videoId, TvAudioDenied.Reason.MAIN_ID)
    tvAudioStatusDenialReason(status)?.let { throw TvAudioDenied(videoId, it) }
}

internal fun tvAudioCandidates(
    formats: List<Format>,
    preferred: Format?,
    mainFormat: Format?,
    audioQuality: AudioQuality,
    metered: () -> Boolean,
): List<Format> {
    if (preferred == null) {
        // A direct alternate can confirm a known original, never establish one by itself.
        val original = mainFormat ?: return emptyList()
        return tvAudioFallbacks(formats, original).filter { it.confirmedTvAlternateOf(original) }
    }
    val direct = tvAudioFallbacks(formats, preferred)
    // For automatic selection prefer the direct same-track alternative to waiting on a script.
    return if (direct.isNotEmpty() && preferred.url.isNullOrBlank() &&
        !preferred.signatureCipher.isNullOrBlank() && audioQuality == AudioQuality.AUTO && !metered()
    ) direct + preferred else listOf(preferred) + direct
}
