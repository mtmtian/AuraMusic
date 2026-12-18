package com.auramusic.lrclib

import com.auramusic.lrclib.models.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingSearchTest {
    @Test fun wrongResultsDoNotHideLaterArtistMatches() = runBlocking {
        val expected = Track(1, "Blue", "乙", 225.0, "right", null)
        val wrong = expected.copy(id = 2, artistName = "甲", syncedLyrics = "wrong")
        val calls = mutableListOf<List<String?>>()
        val result = LrcLib.findRecording("Blue", "乙", 225, "Album") { title, artist, album, query ->
            calls += listOf(title, artist, album, query)
            when (calls.size) {
                1 -> emptyList()
                2 -> List(20) { wrong }
                else -> listOf(wrong, expected)
            }
        }
        assertEquals(expected, result)
        assertEquals(listOf(
            listOf("Blue", "乙", "Album", null),
            listOf("Blue", "乙", null, null),
            listOf(null, null, null, "乙 Blue"),
        ), calls)
    }
}
