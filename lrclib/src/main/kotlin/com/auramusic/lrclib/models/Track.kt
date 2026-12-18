package com.auramusic.lrclib.models

import kotlinx.serialization.Serializable
import java.text.Normalizer
import kotlin.math.abs

@Serializable
data class Track(
    val id: Int,
    val trackName: String,
    val artistName: String,
    val duration: Double,
    val plainLyrics: String?,
    val syncedLyrics: String?,
)

private val separators = Regex("""[^\p{L}\p{M}\p{N}]+""")

private fun String.identityKey(): String =
    Normalizer.normalize(this, Normalizer.Form.NFKC).lowercase().replace(separators, " ").trim()

// A title-only search is useful for discovery, never proof of who performed the song.
fun matchesRecording(title: String, artist: String, candidateTitle: String, candidateArtist: String): Boolean {
    val titleKey = title.identityKey()
    val artistKey = artist.identityKey()
    return titleKey.isNotBlank() && artistKey.isNotBlank() &&
        titleKey == candidateTitle.identityKey() && artistKey == candidateArtist.identityKey()
}

fun List<Track>.matchingLyrics(title: String, artist: String, duration: Int): Track? =
    asSequence()
        .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
        .filter { matchesRecording(title, artist, it.trackName, it.artistName) }
        .filter { it.duration.isFinite() && it.duration >= 0 && (duration <= 0 || abs(it.duration - duration) <= 5) }
        .minWithOrNull(compareBy<Track> { it.syncedLyrics.isNullOrBlank() }
            .thenBy { if (duration > 0) abs(it.duration - duration) else 0.0 })
