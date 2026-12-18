package com.auramusic.lyrics

import java.text.Normalizer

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
