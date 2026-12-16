package com.auramusic.app.ui.tv

import com.auramusic.app.utils.tvAudioFallbacks
import com.auramusic.app.utils.tvCanRecoverAudio
import com.auramusic.app.models.MediaMetadata
import com.auramusic.innertube.models.Artist
import kotlinx.coroutines.runBlocking
import com.auramusic.innertube.models.SongItem
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TvPlaybackSelectionTest {
    @Test fun albumAudioIsNeverPromotedByShelfOrStaleUploadAndSeparateVideoMustMatch() = runBlocking {
        val audio = SongItem("audio", "Instrumental", listOf(Artist("Person", "artist")), duration = 128,
            thumbnail = "", musicVideoType = "MUSIC_VIDEO_TYPE_ATV")
        assertNull(audio.tvVideoKind(true))
        val track = MediaMetadata(audio.id, audio.title, listOf(MediaMetadata.Artist("artist", "Person")),
            128, musicVideoType = audio.musicVideoType)
        val mv = audio.copy(musicVideoType = "MUSIC_VIDEO_TYPE_OMV")
        suspend fun find(row: SongItem) = findTvMusicVideo(track, track.id, { error("Unexpected upload") },
            typeOf = { "MUSIC_VIDEO_TYPE_OMV" }, search = { listOf(row) })
        assertNull(find(mv))
        assertEquals("different", find(mv.copy(id = "different")))
    }

    @Test fun videoFailureKeepsLyricsOrCoverAndDoesNotRepeatOnReturn() {
        val index = TvMvIndex()
        val item = Any()
        val track = TvPlayerPresentation(hasQueue = true).trackChanged("one")
        for (lyrics in listOf(TvLyricsAvailability.Plain, TvLyricsAvailability.None)) {
            val full = track.lyricsResult(track.lyricsRequest, lyrics)
            val failed = full.videoResult(full.videoRequest, TvVideoResult.Unreadable.availability())
            assertTrue(failed.videoFailed)
            assertEquals(if (full.hasLyrics) TvContent.Lyrics else TvContent.Cover, failed.content)
            assertTrue(failed.hasQueue)
            assertEquals(full.track, failed.track)
            assertEquals(full.lyricsRequest, failed.lyricsRequest)
            assertFalse(failed.wantsVideo)
            assertEquals(failed, failed.videoResult(full.videoRequest, TvVideoAvailability.Available))
            assertEquals(TvContent.Queue, failed.choose(TvContent.Queue).content)
            index.rememberFailure(item, failed.video)
            assertEquals(TvVideoAvailability.Failed, index.previousFailure(item))
            assertNull(index.previousFailure(Any()))
        }
        assertEquals(TvVideoAvailability.Unavailable, TvVideoResult.NoMatch.availability())
        assertEquals(TvVideoAvailability.LookupFailed, TvVideoResult.LookupFailed.availability())
        val clicked = TvVideoSelection("one")
        fun media() = TvPlayerMedia(null, null, index).apply { trackChanged(MediaMetadata("one", "T", emptyList(), 128)) }
        assertTrue(media().selectVideo(clicked))
        assertFalse(media().selectVideo(clicked))
        assertTrue(media().selectVideo(TvVideoSelection("one")))
    }

    private val upload = SongItem("x07HqlAufR4", "白虎野の娘 (Enhanced)", emptyList(),
        thumbnail = "cover", musicVideoType = "MUSIC_VIDEO_TYPE_UGC")

    @Test fun selectingVideoRetainsIdentityEvenWhenQueueMetadataLosesType() {
        val index = TvMvIndex()
        index.select(upload, videoShelf = false)
        assertEquals(TvMv.Upload, index.originalVideo(upload.id))
        index.record(upload.id, TvMv.Failed)
        assertEquals(TvMv.Failed, index[upload.id])
        assertEquals(TvMv.Upload, index.originalVideo(upload.id))
        assertNull(index.originalVideo("next"))
        val unknown = upload.copy(id = "missing", musicVideoType = null)
        index.select(unknown, videoShelf = false)
        assertNull(index.originalVideo(unknown.id))
        index.select(unknown, videoShelf = true)
        assertEquals(TvMv.Upload, index.originalVideo(unknown.id))
        index.select(upload.copy(id = "episode", isEpisode = true), videoShelf = true)
        assertNull(index.originalVideo("episode"))
        index.select(upload.copy(id = "official", musicVideoType = "MUSIC_VIDEO_TYPE_OMV"), videoShelf = true)
        assertEquals(TvMv.Official, index.originalVideo("official"))
        index.record("regular", TvMv.Matched)
        assertNull(index.originalVideo("regular"))
    }

    @Test fun sameTrackClickInvalidatesOnlyVideoAndRejectsThePreviousResult() {
        val index = TvMvIndex()
        val media = TvPlayerMedia(null, null, index)
        val song = upload.copy(id = "standalone", musicVideoType = null)
        media.trackChanged(MediaMetadata(song.id, "Other", emptyList(), 230))
        media.choose(TvContent.Cover)
        val before = media.presentation
        index.select(song, videoShelf = false)
        assertFalse(media.selectVideo(index.selection))
        index.select(song, videoShelf = true)
        assertTrue(media.selectVideo(index.selection))
        val after = media.presentation
        assertEquals(before.track, after.track)
        assertEquals(before.lyricsRequest, after.lyricsRequest)
        assertNotEquals(before.videoRequest, after.videoRequest)
        assertNull(after.manual)
        assertEquals(after, after.videoResult(before.videoRequest, TvVideoAvailability.Available))
        index.record(song.id, TvMv.Failed)
        assertFalse(media.selectVideo(index.selection))
        index.select(song, videoShelf = true)
        assertTrue(media.selectVideo(index.selection))
        index.record(song.id, TvMv.Matched)
        assertEquals(TvMv.Upload, index.originalVideo(song.id))
        media.trackChanged(MediaMetadata("next", "Another", emptyList(), 165))
        assertFalse(media.selectVideo(index.selection))
        assertNull(index.originalVideo("next"))
    }

    @Test fun ordinaryAudioAndUnknownTypesAreNotUploads() {
        for (type in listOf(null, "MUSIC_VIDEO_TYPE_ATV", "unknown")) {
            assertNull(upload.copy(musicVideoType = type).tvVideoKind(videoShelf = false))
        }
    }

    @Test fun explicitAndRestoredVideosKeepTheirOriginalIdWithoutSearchingForATitle() = runBlocking {
        val track = MediaMetadata("fresh", "Unique", emptyList(), 145)
        val kinds = mutableListOf<TvMv>()
        val explicit = findTvMusicVideo(track, track.id, { kinds += it },
            typeOf = { error("Unexpected type request") }, search = { error("Unexpected substitution") })
        assertEquals(track.id, explicit)
        val restored = track.copy(musicVideoType = "MUSIC_VIDEO_TYPE_OMV")
        for (type in listOf("MUSIC_VIDEO_TYPE_UGC", "MUSIC_VIDEO_TYPE_OMV", null)) {
            val original = findTvMusicVideo(restored, null, { kinds += it },
                typeOf = { type }, search = { error("Unexpected substitution") })
            assertEquals(if (type == null) null else track.id, original)
        }
        assertEquals(listOf(TvMv.Upload, TvMv.Official), kinds)
    }

    @Test fun ordinarySongsRequireOneVerifiedOfficialVersionOfTheSameRecording() = runBlocking {
        val track = MediaMetadata("a", "Independent", listOf(MediaMetadata.Artist("artist", "A")), 145,
            musicVideoType = "MUSIC_VIDEO_TYPE_ATV")
        val omv = "MUSIC_VIDEO_TYPE_OMV"
        val video = SongItem("mv-a", track.title, listOf(Artist("A", "artist")), duration = 145,
            thumbnail = "cover", musicVideoType = omv)
        suspend fun resolve(vararg rows: SongItem, verifiedType: String? = omv) =
            findTvMusicVideo(track, null, { error("Not an explicit upload") },
                typeOf = { verifiedType }, search = { rows.toList() })
        assertNull(resolve())
        assertNull(resolve(video.copy(artists = listOf(Artist("A", "other")))))
        assertNull(resolve(video.copy(duration = 146)))
        assertNull(resolve(video.copy(musicVideoType = "MUSIC_VIDEO_TYPE_UGC")))
        assertNull(resolve(video.copy(isEpisode = true)))
        assertNull(resolve(video, video.copy(id = "another-version")))
        assertNull(resolve(video, verifiedType = null))
        assertEquals(video.id, resolve(video, video))
    }

    @Test fun switchingBetweenUploadsOfficialAndAudioRejectsLateResultsAcrossVersions() = runBlocking {
        val index = TvMvIndex()
        val media = TvPlayerMedia(null, null, index)
        val items = listOf(upload.copy(id = "independent-upload"),
            upload.copy(id = "official-mv", musicVideoType = "MUSIC_VIDEO_TYPE_OMV"),
            upload.copy(id = "untyped-video", musicVideoType = null),
            upload.copy(id = "audio-only", musicVideoType = "MUSIC_VIDEO_TYPE_ATV"))
        for ((i, item) in items.withIndex()) {
            val before = media.presentation.videoRequest
            val audio = MediaMetadata(item.id, "One title", emptyList(), 100, musicVideoType = item.musicVideoType)
            media.trackChanged(audio)
            index.select(item, videoShelf = i != 3)
            assertEquals(i != 3, media.selectVideo(index.selection))
            val expected = listOf(TvMv.Upload, TvMv.Official, TvMv.Upload, null)[i]
            assertEquals(expected, index.originalVideo(item.id))
            val requested = findTvMusicVideo(audio, item.id.takeIf { expected != null },
                onOriginal = { error("unrelated version") }, typeOf = { null }, search = { emptyList() })
            assertEquals(if (i == 3) null else item.id, requested)
            val current = media.presentation
            assertEquals(current, current.videoResult(before, TvVideoAvailability.Available))
        }
    }

    @Test fun noLyricsMarkerNeverHidesRealWords() {
        assertNull(tvLyricsOrNull("纯音乐，请欣赏"))
        assertNull(tvLyricsOrNull("[ar:Seatbelts]\n[00:00.00] 純音樂，請欣賞。"))
        val real = "[00:00]纯音乐，请欣赏\n[00:06.00]歌声"
        assertEquals(real, tvLyricsOrNull(real))
        assertEquals("Instrumental", tvLyricsOrNull("Instrumental"))
    }

    private fun format(tag: Int, url: String? = null): Format =
        Json { explicitNulls = false }.decodeFromString<Format>(
            """{"itag":$tag,"mimeType":"audio/webm","bitrate":128000,"quality":"tiny","signatureCipher":"test"}"""
        ).copy(url = url)

    @Test fun sessionRecoveryRequiresPermissionForTheRequestedSong() {
        assertTrue(tvCanRecoverAudio("tank", "tank", "OK"))
        assertFalse(tvCanRecoverAudio("tank", "different", "OK"))
        assertFalse(tvCanRecoverAudio("tank", null, "OK"))
        for (status in listOf(null, "LOGIN_REQUIRED", "UNPLAYABLE", "ERROR")) {
            assertFalse(tvCanRecoverAudio("tank", "tank", status))
        }
    }

    @Test fun failedCipherUsesActualOriginalTrackFormatAndNeverASecondSong() {
        val high = format(251).copy(contentLength = 6123456L)
        val low = format(140, "https://media.example/direct").copy(mimeType = "audio/mp4", contentLength = 3900000L)
        val video = format(18, "https://media.example/picture").copy(width = 640, mimeType = "video/mp4")
        val dubbed = format(250).copy(audioTrack = Format.AudioTrack("dub", "dub", true))
        val formats = listOf(high, low, video, dubbed)
        val original = high.copy(url = "https://media.example/original", signatureCipher = null)
        val streams = listOf(video, dubbed.copy(url = "https://media.example/dub"), low,
            original.copy(itag = 999), original)
        assertEquals(listOf(low), tvAudioFallbacks(formats, high))
        val matched = tvAudioFallbacks(formats, high, streams)
        // Do not re-probe the already tried direct URL with StreamInfo's headers.
        assertEquals(listOf(251), matched.map { it.itag })
        assertEquals("https://media.example/original", matched.first().url)
        val other = low.copy(url = "https://media.example/alternate")
        val onlyLower = tvAudioFallbacks(formats, high, listOf(other)).single()
        assertEquals(140, onlyLower.itag)
        assertEquals("audio/mp4", onlyLower.mimeType)
        assertEquals("https://media.example/alternate", onlyLower.url)
        assertTrue(tvAudioFallbacks(listOf(high), high, listOf(other)).isEmpty())
        assertTrue(tvAudioFallbacks(listOf(high), high, listOf(original.copy(url = "file:///other"))).isEmpty())
        assertTrue(tvAudioFallbacks(formats, high, emptyList()).isEmpty())
        val foreign = original.copy(audioTrack = Format.AudioTrack("other", "other", null))
        val wrong = listOf(foreign, original.copy(contentLength = 100), original.copy(contentLength = null),
            original.copy(mimeType = "audio/mp4"))
        assertTrue(tvAudioFallbacks(formats, high, wrong).isEmpty())
        assertTrue(tvAudioFallbacks(formats + high, high, listOf(original)).isEmpty())
        assertEquals(original, tvAudioFallbacks(formats, high, listOf(original, foreign)).single())
    }

    @Test fun fullScreenFollowsOriginalFirstFrameAndIgnoresFailedOrStaleRequests() {
        val first = TvPlayerPresentation().trackChanged(upload.id)
        val pending = first.videoResult(first.videoRequest, TvVideoAvailability.Available)
        val screen = TvPlayerFullscreenState(first.track)
        assertFalse(screen.visible(pending))
        val ready = pending.videoResult(first.videoRequest, TvVideoAvailability.Ready)
        assertTrue(screen.visible(ready))
        assertEquals(TvContent.Video, ready.content)
        assertEquals(TvContent.Cover, ready.choose(TvContent.Cover).content)
        val failed = ready.videoResult(first.videoRequest, TvVideoAvailability.Failed)
        assertEquals(TvContent.Cover, failed.content)
        val retry = failed.newVideoRequest()
        assertEquals(retry, retry.videoResult(first.videoRequest, TvVideoAvailability.Ready))
        val next = retry.trackChanged("next")
        assertEquals(next, next.videoResult(retry.videoRequest, TvVideoAvailability.Available))
    }
}
