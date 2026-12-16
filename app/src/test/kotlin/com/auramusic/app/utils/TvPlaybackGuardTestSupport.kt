package com.auramusic.app.utils

import com.auramusic.app.constants.AudioQuality
import com.auramusic.innertube.models.ResponseContext
import com.auramusic.innertube.models.Thumbnails
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import okhttp3.Request

internal class TvPlaybackGuardTransport : YTPlayerUtils.AudioTransport {
    data class PlayerCall(
        val id: String,
        val client: YouTubeClient,
        val token: String?,
        val login: Boolean,
    )

    val calls = mutableListOf<PlayerCall>()
    val signedUrlCalls = mutableListOf<String>()
    val probes = mutableListOf<Request>()
    val independentLookups = mutableListOf<String>()
    var isLoggedIn = true
    var playerResponse: suspend (YouTubeClient, Int) -> PlayerResponse? = { _, _ -> null }
    var signedUrl: suspend () -> String? = { null }
    var independentStreams: suspend (String) -> List<Format> = { emptyList() }
    var status: suspend (Request) -> Int = { 206 }

    override fun loggedIn() = isLoggedIn

    override fun playerScriptLoad() = null

    override suspend fun player(
        id: String,
        playlist: String?,
        client: YouTubeClient,
        token: String?,
        login: Boolean,
    ): PlayerResponse? {
        val count = calls.count { it.client == client } + 1
        calls += PlayerCall(id, client, token, login)
        return playerResponse(client, count)
    }

    override suspend fun signedUrl(format: Format, id: String, response: PlayerResponse): String? {
        signedUrlCalls += id
        return signedUrl()
    }

    override suspend fun streams(id: String): List<Format> {
        independentLookups += id
        return independentStreams(id)
    }

    override suspend fun status(request: Request, expectedLength: Long?): Int {
        probes += request
        return status(request)
    }

    suspend fun resolve(id: String, timeoutMs: Long = 5_000L) =
        YTPlayerUtils.resolveAudio(id, null, AudioQuality.HIGH, { false }, null, this, timeoutMs)
}

internal fun tvPlaybackGuardResponse(
    videoId: String?,
    status: String,
    reason: String? = null,
    withDirectAudio: Boolean = false,
) = PlayerResponse(
    responseContext = ResponseContext(null, null),
    playabilityStatus = PlayerResponse.PlayabilityStatus(status, reason),
    playerConfig = null,
    streamingData = if (withDirectAudio) PlayerResponse.StreamingData(null, listOf(TV_GUARD_DIRECT), 3600) else null,
    captions = null,
    videoDetails = videoId?.let {
        PlayerResponse.VideoDetails(it, "synthetic", null, "synthetic-channel", "60", null, null, Thumbnails(emptyList()))
    },
    playbackTracking = null,
)

private val TV_GUARD_DIRECT = Json { explicitNulls = false }.decodeFromString<Format>(
    """{"itag":140,"url":"https://fixture.googlevideo.com/audio","mimeType":"audio/mp4","bitrate":96000,"contentLength":4000000,"quality":"tiny"}""",
)
