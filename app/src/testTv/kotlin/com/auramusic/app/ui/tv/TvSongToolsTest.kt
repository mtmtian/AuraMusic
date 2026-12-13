package com.auramusic.app.ui.tv

import com.auramusic.app.models.MediaMetadata
import com.auramusic.innertube.models.MusicResponsiveListItemRenderer
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.pages.SearchPage
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TvSongToolsTest {
    @Test fun distinctCreditsOnlyUseExactChannelIds() {
        val id = "UC" + "x".repeat(22)
        val band = MediaMetadata.Artist(id, "Band")
        val noId = MediaMetadata.Artist(null, "Guest")
        val credits = tvCredits(listOf(band, band, noId, MediaMetadata.Artist(null, " ")))
        assertEquals(listOf(band, noId), credits)
        assertEquals(TvDestination.Artist(id), band.destination())
        assertEquals(TvDestination.ArtistSearch("Guest"), noId.destination())
        assertEquals(noId.destination(), noId.copy(id = "other").destination())
    }

    @Test fun filterVideoRetainsOfficialTypeButTitlesDoNotProveAvailability() {
        val response = """{
            "navigationEndpoint":{"watchEndpoint":{"videoId":"official","watchEndpointMusicSupportedConfigs":{
                "watchEndpointMusicConfig":{"musicVideoType":"MUSIC_VIDEO_TYPE_OMV"}}}},
            "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Title"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Band"}]}}}
            ],
            "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"cover","width":64,"height":64}]}}}
        }"""
        val renderer = Json { ignoreUnknownKeys = true; explicitNulls = false }
            .decodeFromString<MusicResponsiveListItemRenderer>(response)
        val song = SearchPage.toYTItem(renderer) as SongItem
        assertEquals("MUSIC_VIDEO_TYPE_OMV", song.musicVideoType)
        val index = TvMvIndex()
        for (type in listOf(null, "MUSIC_VIDEO_TYPE_ATV", "MUSIC_VIDEO_TYPE_UGC")) {
            index.observe(song.copy(title = "Official MV", musicVideoType = type))
            assertNull(index[song.id])
        }
        index.observe(song)
        assertEquals(TvMv.Official, index[song.id])
        index.record("audio", TvMv.Matched)
        index.record(song.id, TvMv.Failed)
        index.observe(song)
        assertEquals(TvMv.Failed, index[song.id])
        assertEquals(TvMv.Matched, index["audio"])
    }
}
