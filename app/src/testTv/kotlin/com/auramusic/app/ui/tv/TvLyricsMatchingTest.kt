package com.auramusic.app.ui.tv

import com.auramusic.app.lyrics.lyricsDurationSeconds
import com.auramusic.app.lyrics.selectedLyricsId
import com.auramusic.app.models.MediaMetadata
import com.auramusic.lrclib.models.Track
import com.auramusic.lrclib.models.matchingLyrics
import com.auramusic.lyrics.matchesRecording
import org.junit.Assert.*
import org.junit.Test

class TvLyricsMatchingTest {
    private val other = Track(1, "晴天", "甲", 225.0, null, "[00:01.00]other")
    private val right = Track(2, "晴天", "乙", 226.0, "right", null)

    @Test fun wrongArtistNeverWinsByDurationOrderOrSync() {
        for (duration in listOf(-1, 0, 225)) {
            assertNull(listOf(other).matchingLyrics("晴天", "乙", duration))
            for (list in listOf(listOf(other, right), listOf(right, other))) {
                assertEquals(right, list.matchingLyrics("晴天", "乙", duration))
                assertNull(list.matchingLyrics("阴天", "乙", duration))
            }
        }
    }

    @Test fun identitySurvivesNormalizationButBlankOrPartialKeysDoNotMatch() {
        assertTrue(matchesRecording("Ａ Song!", "Björk", "a song", "BJÖRK"))
        assertFalse(matchesRecording("天", "甲", "天", "甲乙"))
        assertFalse(matchesRecording("天", "甲", "晴天", "甲"))
        assertFalse(matchesRecording("天", "", "天", ""))
        assertFalse(matchesRecording("...", "甲", "!", "甲"))
        assertFalse(matchesRecording("Blue", "A", "Blue", "B"))
    }

    @Test fun englishTitleCannotStandInForMissingChineseArtistEvidence() {
        val unrelated = other.copy(trackName = "Together", artistName = "Group", duration = 233.0)
        val expected = unrelated.copy(id = 3, artistName = "乙", syncedLyrics = null, plainLyrics = "plain")
        for (duration in listOf(-1, 233)) {
            assertNull(listOf(unrelated).matchingLyrics("TOGETHER", "乙", duration))
            assertEquals(expected, listOf(unrelated, expected).matchingLyrics("TOGETHER", "乙", duration))
        }
    }

    @Test fun lineTimingSurvivesWithoutWordTimestamps() {
        val ttml = """<tt><body><div><p begin="00:00:12.500">one</p><p begin="00:00:20.000">two</p></div></body></tt>"""
        val lyrics = com.auramusic.rush.RushLyrics.parseTimedLyrics(ttml)
        assertFalse(lyrics.hasWordSync)
        assertEquals(listOf("[00:12.50]one", "[00:20.00]two"), lyrics.lrc.trim().lines())
    }

    @Test fun preferTimedOnlyWithinTheValidatedWindow() {
        val timed = right.copy(duration = 230.0, syncedLyrics = "timed")
        assertEquals(timed, listOf(right, timed).matchingLyrics("晴天", "乙", 225))
        for (bad in listOf(-1.0, 0.0, 230.1, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(listOf(right.copy(duration = bad)).matchingLyrics("晴天", "乙", 225))
        }
        assertNull(listOf(right.copy(plainLyrics = " ")).matchingLyrics("晴天", "乙", 225))
    }

    @Test fun preserveSecondsAndRejectNextQueueEntryForFallback() {
        val song = MediaMetadata("first", "晴天", emptyList(), 225)
        assertEquals(225, song.lyricsDurationSeconds())
        assertEquals(-1, song.copy(duration = 0).lyricsDurationSeconds())
        assertEquals(-1, song.copy(duration = -1).lyricsDurationSeconds())
        assertTrue(selectedLyricsId(song.id, "first"))
        assertFalse(selectedLyricsId(song.id, "second"))
        assertFalse(selectedLyricsId(song.id, null))
    }
}
