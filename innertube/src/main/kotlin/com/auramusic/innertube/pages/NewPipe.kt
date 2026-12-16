package com.auramusic.innertube

import com.auramusic.innertube.TvLookupNote.Cause
import com.auramusic.innertube.TvLookupNote.Phase
import com.auramusic.innertube.models.YouTubeClient
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import io.ktor.http.URLBuilder
import io.ktor.http.parseQueryString
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.asResponseBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import okio.Buffer
import java.io.IOException
import java.net.Proxy

class TvStreamDenied(val kind: Kind = Kind.UNAVAILABLE) : IOException("TV audio source denied") {
    var note: TvLookupNote? = null
        internal set
    enum class Kind { CHALLENGE, SIGN_IN_CHECK, UNAVAILABLE, PROBE_START, PROBE_RANGE }
}
class TvLookupParseFailure(val note: TvLookupNote? = null) : IOException("TV audio response unreadable")
class TvStreamMismatch : IOException("No matching TV audio track")

class NewPipeDownloaderImpl(
    proxy: Proxy?,
    proxyAuth: String? = null,
) : Downloader() {
    private val client =
        OkHttpClient
            .Builder()
            .proxy(proxy)
            .proxyAuthenticator { _, response ->
                proxyAuth?.let { auth ->
                    response.request.newBuilder()
                        .header("Proxy-Authorization", auth)
                        .build()
                } ?: response.request
            }
            .build()

    // Both TV player resource paths use the same pool and settings, without redirects.
    private val scriptClient = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val mark = TvScriptRequest.current()
        val lookup = TvLookup.active()
            ?: return if (mark == null) exchange(request, null) else exchangeScript(request, null, mark)
        lookup.beforeRequest()
        return try {
            val resource = mark ?: if (lookup.isStreamInfo) TvScriptRequest.forStreamInfo(request.url()) else null
            if (resource == null) exchange(request, lookup) else exchangeScript(request, lookup, resource)
        } catch (e: IOException) {
            lookup.io(e)
            throw e
        }
    }

    private fun buildRequest(request: Request): okhttp3.Request {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBuilder =
            okhttp3.Request
                .Builder()
                .method(httpMethod, dataToSend?.toRequestBody())
                .url(url)
                .addHeader("User-Agent", YouTubeClient.USER_AGENT_WEB)

        headers.forEach { (headerName, headerValueList) ->
            if (headerValueList.size > 1) {
                requestBuilder.removeHeader(headerName)
                headerValueList.forEach { headerValue ->
                    requestBuilder.addHeader(headerName, headerValue)
                }
            } else if (headerValueList.size == 1) {
                requestBuilder.header(headerName, headerValueList[0])
            }
        }
        return requestBuilder.build()
    }

    private fun exchange(request: Request, lookup: TvLookup?): Response {
        val url = request.url()
        val okRequest = buildRequest(request)

        val response = client.newCall(okRequest).execute()

        try {
            lookup?.response(response.code)
        } catch (denied: TvStreamDenied) {
            response.close()
            throw denied
        }
        if (response.code == 429) {
            response.close()
            throw ReCaptchaException("reCaptcha Challenge requested", url)
        }

        val responseBodyToReturn = response.body.string()
        if (lookup != null && okRequest.url.encodedPath.endsWith("/base.js")) {
            lookup.checkScript(response.code, responseBodyToReturn,
                response.header("Content-Type")?.substringBefore(';')?.trim().equals("text/html", true),
                redirected = response.priorResponse != null)
        }
        val latestUrl = response.request.url.toString()
        return Response(response.code, response.message, response.headers.toMultimap(), responseBodyToReturn, latestUrl)
    }

    /**
     * The two player resources of TvPlayerScript and TV StreamInfo: the iframe resource and base.js. They go to one
     * origin and nowhere else, follow no redirect, and are read up to a size limit and no further. What
     * [exchange] does for a lookup is done here too: the wire and the latching of a refusal, the 429, the
     * check of base.js. No URL, host or body goes into any message, and the response is closed on every path.
     */
    private fun exchangeScript(request: Request, lookup: TvLookup?, mark: TvScriptRequest.Mark): Response {
        val url = request.url()
        if (!TvScriptRequest.permits(mark, url)) {
            throw TvScriptFailure(Cause.SOURCE, "The player script request is not for the expected source")
        }
        val isScript = mark.kind == TvScriptRequest.Kind.SCRIPT

        scriptClient.newCall(buildRequest(request)).execute().use { response ->
            lookup?.response(response.code)
            if (response.code == 429) throw ReCaptchaException("reCaptcha Challenge requested", url)
            if (response.code in 300..399) {
                // base.js: a refusal, as every redirected failure is. The iframe resource: not a refusal, but
                // not the source either. Nothing else is requested after a redirect.
                if (isScript) lookup?.checkScript(response.code, "", html = false, redirected = true)
                throw TvScriptFailure(Cause.SOURCE, "The player script request was redirected")
            }

            val body = boundedBody(response, mark)
            if (isScript) {
                lookup?.checkScript(response.code, body,
                    response.header("Content-Type")?.substringBefore(';')?.trim().equals("text/html", true),
                    redirected = false)
            }
            return Response(response.code, response.message, response.headers.toMultimap(), body, response.request.url.toString())
        }
    }

    // The body as text, if it is no longer than the mark's limit. What has come in is counted on the mark.
    private fun boundedBody(response: okhttp3.Response, mark: TvScriptRequest.Mark): String {
        val limit = mark.limitBytes
        val body = response.body
        // A length that is declared over the limit is refused before a byte of the body is read.
        if (body.contentLength() > limit) {
            throw TvScriptFailure(Cause.SIZE, "The player script response is larger than allowed")
        }
        // Otherwise read one byte more than allowed at most: enough to know that it is over, never the rest. The
        // reads go through Okio, which honours an interrupt, as the plain exchange does.
        val bounded = Buffer()
        val source = body.source()
        while (bounded.size <= limit) {
            val read = source.read(bounded, minOf(8192L, limit + 1 - bounded.size))
            if (read == -1L) break
            mark.received.addAndGet(read)
        }
        if (bounded.size > limit) throw TvScriptFailure(Cause.SIZE, "The player script response is larger than allowed")
        // Decoded as body.string() decodes: the charset of the content type, else UTF-8, a byte order mark first.
        return bounded.asResponseBody(body.contentType(), bounded.size).string()
    }
}

class NewPipeUtils(
    downloader: Downloader,
) {
    init {
        NewPipe.init(downloader)
    }

    fun getSignatureTimestamp(videoId: String): Result<Int> =
        runCatching {
            YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId)
        }

    fun getStreamUrl(
        format: PlayerResponse.StreamingData.Format,
        videoId: String,
    ): String? = resolveUrl(format, videoId, tv = false)

    /**
     * The phone path (tv = false) asks NewPipeExtractor's player manager for both the signature and the n
     * parameter, as it always did. The TV path asks TvPlayerScript: NewPipeExtractor 0.26.5 cannot read
     * current players.
     */
    internal fun resolveUrl(format: Format, videoId: String, tv: Boolean): String? =
        try {
            val lookup = if (tv) TvLookup.active() else null
            val url =
                format.url ?: format.signatureCipher?.let { signatureCipher ->
                    lookup?.at(Phase.PARAMS)
                    val params = parseQueryString(signatureCipher)
                    lookup?.at(Phase.SIGN_FIELD)
                    val obfuscatedSignature =
                        params["s"]
                            ?: throw TvFieldFailure("Could not parse cipher signature")
                    lookup?.at(Phase.PARAM_FIELD)
                    val signatureParam =
                        params["sp"]
                            ?: throw TvFieldFailure("Could not parse cipher signature parameter")
                    lookup?.at(Phase.URL_FIELD)
                    val url =
                        params["url"]?.let { lookup?.at(Phase.ADDRESS); URLBuilder(it) }
                            ?: throw TvFieldFailure("Could not parse cipher url")
                    lookup?.at(Phase.SIGNATURE)
                    url.parameters[signatureParam] =
                        if (tv) TvPlayerScript.signature(obfuscatedSignature)
                        else YoutubeJavaScriptPlayerManager.deobfuscateSignature(
                            videoId,
                            obfuscatedSignature,
                        )
                    url.toString()
                } ?: throw TvFieldFailure("Could not find format url")

            lookup?.at(Phase.THROTTLE)
            if (tv) TvPlayerScript.throttled(url)
            else YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(
                videoId,
                url,
            )
        } catch (e: Exception) {
            if (tv) throw e
            e.printStackTrace()
            null
        }
}

object NewPipeExtractor {
    private var newPipeDownloader: NewPipeDownloaderImpl? = null
    private var newPipeUtils: NewPipeUtils? = null
    private var isInitialized = false

    fun init() {
        if (!isInitialized) {
            newPipeDownloader = NewPipeDownloaderImpl(
                proxy = YouTube.proxy,
                proxyAuth = YouTube.proxyAuth
            )
            newPipeUtils = NewPipeUtils(newPipeDownloader!!)
            isInitialized = true
        }
    }

    fun getSignatureTimestamp(videoId: String): Result<Int> {
        init()
        return newPipeUtils?.getSignatureTimestamp(videoId)
            ?: Result.failure(Exception("NewPipeUtils not initialized"))
    }

    fun getStreamUrl(
        format: PlayerResponse.StreamingData.Format,
        videoId: String
    ): String? {
        init()
        return newPipeUtils?.getStreamUrl(format, videoId)
    }

    /** TV playback only. Do not mix in video, translated tracks or a redirected item. */
    fun tvStreamUrl(format: Format, videoId: String): String? {
        init()
        return TvLookup(Phase.FORMAT).run { newPipeUtils?.resolveUrl(format, videoId, tv = true) }
    }

    /**
     * TV playback only. The load of the player script of [tvStreamUrl]: the running one, else the last one that
     * ended, else null (see [TvScriptLoad.Step.running]). Reads state only: never fetches, never starts an evaluation.
     */
    fun tvPlayerScriptLoad(): TvScriptLoad? = TvPlayerScript.load()

    fun tvAudioStreams(videoId: String): List<Format> {
        // getStreamInfo intentionally returns null for other consumers. Here a
        // failed lookup must stay distinct from a successful empty response.
        val info = TvLookup(Phase.STREAM_INFO).run {
            StreamInfo.getInfo(service(), watchUrl(videoId))
        }
        if (info.id != videoId) throw TvStreamMismatch()
        val streams = info.audioStreams.mapNotNull { audio ->
            if (!audio.isUrl || audio.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP ||
                (audio.audioTrackType != null && audio.audioTrackType != AudioTrackType.ORIGINAL)
            ) return@mapNotNull null
            val item = audio.itagItem ?: return@mapNotNull null
            val mime = audio.format?.mimeType ?: return@mapNotNull null
            val codec = audio.codec?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (item.contentLength <= 0 || item.bitrate <= 0) return@mapNotNull null
            // This URL names a distinct representation. Never borrow its length,
            // codec, track or sample rate from a different client's response.
            Format(
                itag = item.id, url = audio.content, mimeType = "$mime; codecs=\"$codec\"",
                bitrate = item.bitrate, width = null, height = null, contentLength = item.contentLength,
                quality = item.quality.orEmpty(), fps = null, qualityLabel = null, averageBitrate = null,
                audioQuality = null, approxDurationMs = item.approxDurationMs.takeIf { it > 0 }?.toString(),
                audioSampleRate = item.sampleRate.takeIf { it > 0 }, audioChannels = item.audioChannels.takeIf { it > 0 },
                loudnessDb = null, lastModified = item.lastModified.takeIf { it > 0 },
                signatureCipher = null, cipher = null,
                audioTrack = audio.audioTrackId?.let { Format.AudioTrack(audio.audioTrackName, it, null) },
            )
        }
        if (streams.isEmpty() && info.audioStreams.isNotEmpty()) throw TvStreamMismatch()
        return streams
    }

    fun newPipePlayer(videoId: String): List<Pair<Int, String>> {
        init()
        return try {
            val streamInfo = StreamInfo.getInfo(
                NewPipe.getService(0),
                "https://www.youtube.com/watch?v=$videoId"
            )
            val streamsList = streamInfo.audioStreams + streamInfo.videoStreams + streamInfo.videoOnlyStreams
            streamsList.mapNotNull {
                (it.itagItem?.id ?: return@mapNotNull null) to it.content
            }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    // One checked extraction. A failure here must not look like an empty response.
    fun tvGuestInfo(videoId: String): StreamInfo = TvLookup(Phase.STREAM_INFO).run {
        StreamInfo.getInfo(service(), watchUrl(videoId))
    }

    fun getStreamInfo(videoId: String): StreamInfo? {
        init()
        return try {
            StreamInfo.getInfo(
                NewPipe.getService(0),
                "https://www.youtube.com/watch?v=$videoId",
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // ------------------------------------------------------------------
    // Comments & channel metadata
    // ------------------------------------------------------------------

    data class VideoComment(
        val commentId: String,
        val authorName: String,
        val authorThumbnail: String?,
        val content: String,
        val publishedTime: String,
        val likeCount: Long,
        val replyCount: Int,
        /** Channel URL the comment is credited to; used to backfill a missing avatar. */
        val authorChannelRef: String? = null,
        /** Continuation for this comment's replies, when it has any. */
        val repliesToken: NextPage? = null,
        val isPinned: Boolean = false,
    )

    /** Opaque wrapper for a NewPipe [Page] token, so the app module never needs
     * NewPipe on its classpath. */
    class NextPage(val page: Page?) {
        val hasMore: Boolean get() = page != null
    }

    data class VideoCommentsResult(
        val comments: List<VideoComment> = emptyList(),
        val nextPage: NextPage? = null,
    )

    fun getComments(videoId: String): VideoCommentsResult =
        try {
            val info = CommentsInfo.getInfo(service(), watchUrl(videoId))
            VideoCommentsResult(
                comments = info.relatedItems
                    .filterIsInstance<CommentsInfoItem>()
                    .map { it.toVideoComment() },
                nextPage = info.nextPage?.let { NextPage(it) },
            )
        } catch (e: Exception) {
            e.printStackTrace()
            VideoCommentsResult()
        }

    fun getMoreComments(videoId: String, token: NextPage): VideoCommentsResult =
        try {
            val more = CommentsInfo.getMoreItems(service(), watchUrl(videoId), token.page)
            VideoCommentsResult(
                comments = more.items
                    .filterIsInstance<CommentsInfoItem>()
                    .map { it.toVideoComment() },
                nextPage = more.nextPage?.let { NextPage(it) },
            )
        } catch (e: Exception) {
            e.printStackTrace()
            VideoCommentsResult()
        }

    /** Replies for one comment. Reuses the watch page's continuation endpoint. */
    fun getCommentReplies(videoId: String, token: NextPage): VideoCommentsResult =
        try {
            val more = CommentsInfo.getMoreItems(service(), watchUrl(videoId), token.page)
            VideoCommentsResult(
                comments = more.items
                    .filterIsInstance<CommentsInfoItem>()
                    .map { it.toVideoComment() },
                nextPage = more.nextPage?.let { NextPage(it) },
            )
        } catch (e: Exception) {
            e.printStackTrace()
            VideoCommentsResult()
        }

    /**
     * Channel header: name, avatar, banner, subscriber count, description. Backstops
     * the watch-page owner block, which Google reparents between renderers almost
     * every version, and fills the channel page when the Innertube browse response
     * comes back without its header fields.
     */
    data class ChannelMetadata(
        val name: String,
        val avatarUrl: String?,
        val subscriberCount: Long,
        val description: String?,
        val bannerUrl: String?,
    )

    fun getChannelMetadata(channelId: String): ChannelMetadata? =
        try {
            val info = ChannelInfo.getInfo(service(), channelUrl(channelId))
            ChannelMetadata(
                name = info.name.orEmpty(),
                avatarUrl = info.avatars.bestImageUrl(),
                subscriberCount = info.subscriberCount,
                description = info.description?.takeIf { it.isNotBlank() },
                bannerUrl = info.banners.bestImageUrl(),
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    /**
     * NewPipe's service registry is only populated once the downloader wrapper is
     * constructed. Fetching metadata before any stream extraction used to race that
     * order and throw, so every entry point guarantees the init happened.
     */
    private fun service(): org.schabi.newpipe.extractor.StreamingService {
        init()
        return NewPipe.getService(0)
    }
    private fun watchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"
    /**
     * Accepts either a bare UC… channel id or an @handle. Some watch payloads
     * hand back a handle where the code expected an id, and the /channel/ form
     * 404s on those, which is how the channel row goes blank.
     */
    private fun channelUrl(channelId: String): String =
        if (channelId.startsWith("@")) {
            "https://www.youtube.com/$channelId"
        } else {
            "https://www.youtube.com/channel/$channelId"
        }

    /**
     * Avatar for a comment author, taken from the channel page. YouTube leaves
     * the avatar empty on many comment payloads (replies especially), so the
     * top-level list backfills from the author's own channel URL.
     *
     * @param ref a channel URL or handle the comment credits the author with.
     */
    fun fetchCommentAvatar(ref: String?): String? {
        if (ref.isNullOrBlank()) return null
        // NewPipe hands back absolute URLs; only a bare id/handle needs building.
        val url = if (ref.startsWith("http://") || ref.startsWith("https://")) {
            ref
        } else {
            channelUrl(ref)
        }
        return try {
            ChannelInfo.getInfo(service(), url).avatars.bestImageUrl()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun CommentsInfoItem.toVideoComment() = VideoComment(
        commentId = commentId
            ?: commentText.content.hashCode().toString(),
        authorName = uploaderName.orEmpty(),
        authorThumbnail = uploaderAvatars.bestImageUrl(),
        content = commentText.content,
        publishedTime = textualUploadDate.orEmpty(),
        likeCount = likeCount.toLong(),
        replyCount = replyCount,
        authorChannelRef = uploaderUrl?.takeIf { it.isNotBlank() },
        repliesToken = replies?.let { NextPage(it) },
        isPinned = isPinned,
    )

    /** Largest of any available dimension; YouTube comment avatars often ship
     * only a width, so height alone would pick nothing at all. */
    private fun List<Image>?.bestImageUrl(): String? =
        this.orEmpty().maxByOrNull { maxOf(it.width, it.height) }?.url
            ?: this?.firstOrNull()?.url
}
