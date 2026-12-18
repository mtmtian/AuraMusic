package com.auramusic.lrclib.models

import com.auramusic.lyrics.matchesRecording
import kotlinx.serialization.Serializable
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

fun List<Track>.matchingLyrics(title: String, artist: String, duration: Int): Track? =
    asSequence()
        .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
        .filter { matchesRecording(title, artist, it.trackName, it.artistName) }
        .filter { it.duration.isFinite() && it.duration >= 0 && (duration <= 0 || abs(it.duration - duration) <= 5) }
        .minWithOrNull(compareBy<Track> { it.syncedLyrics.isNullOrBlank() }
            .thenBy { if (duration > 0) abs(it.duration - duration) else 0.0 })
