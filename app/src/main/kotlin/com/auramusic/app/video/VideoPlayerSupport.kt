/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.video

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.auramusic.innertube.YouTube
import com.auramusic.app.utils.TvEvidence
import com.auramusic.app.utils.TvEvidence.Stage
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * The video stream cache and the data source built on top of it.
 *
 * The player's own policies - buffers, renderers, track selection - live with the shared
 * music player that now renders video as well; what stays here is the one thing that is
 * genuinely video-specific: a bounded on-disk cache so seeking back and replaying a video
 * does not download the same bytes twice.
 */
@UnstableApi
object VideoPlayerSupport {
    internal class PictureFailure(val reason: Reason, code: Int = 0) :
        IOException("TV picture ${reason.name} http=${code.takeIf { it in 100..599 } ?: 0}") {
        enum class Reason { NETWORK, STATUS, TYPE, READ }
    }

    private const val VIDEO_CACHE_SIZE_BYTES = 256L * 1024L * 1024L
    private const val VIDEO_CACHE_DIR_NAME = "video_cache"

    @Volatile private var videoCache: SimpleCache? = null
    @Volatile private var cacheDatabaseProvider: StandaloneDatabaseProvider? = null

    /**
     * The video stream cache, shared by every playback of the process. Bounded by an LRU
     * evictor so a long session can never fill the disk. Kept for the process lifetime -
     * releasing it between videos would throw away the one thing that makes seeking back and
     * replaying cheap.
     */
    @Synchronized
    fun getOrCreateCache(context: Context): SimpleCache =
        videoCache ?: run {
            val appContext = context.applicationContext
            val db = cacheDatabaseProvider
                ?: StandaloneDatabaseProvider(appContext).also { cacheDatabaseProvider = it }
            SimpleCache(
                File(appContext.filesDir, VIDEO_CACHE_DIR_NAME),
                LeastRecentlyUsedCacheEvictor(VIDEO_CACHE_SIZE_BYTES),
                db,
            ).also { videoCache = it }
        }

    private fun videoClient() = OkHttpClient.Builder()
        .proxy(YouTube.proxy)
        .proxyAuthenticator { _, response ->
            YouTube.proxyAuth?.let { auth ->
                response.request.newBuilder()
                    .header("Proxy-Authorization", auth)
                    .build()
            } ?: response.request
        }
        .build()

    // TV merges the picture into an already playing queue. Check the opening
    // bytes before that swap. Only a missing or invalid format permits another
    // candidate from the same response. A denial stops the whole lookup.
    internal fun tvPictureCheck(attempt: Int): suspend (String) -> Boolean {
        val client = videoClient().newBuilder()
            .callTimeout(3, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
        return { url -> checkPicture(client, url, attempt) }
    }

    internal suspend fun checkPicture(client: Call.Factory, url: String, attempt: Int = 0): Boolean {
        val parsed = url.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: run {
            TvEvidence.event(attempt, Stage.VIDEO_INVALID)
            return false
        }
        val request = Request.Builder().url(parsed).header("Accept-Encoding", "identity").build()
        return suspendCancellableCoroutine { result ->
            val call = client.newCall(request)
            result.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!call.isCanceled()) TvEvidence.event(attempt, Stage.VIDEO_IO)
                    result.resumeWithException(PictureFailure(PictureFailure.Reason.NETWORK))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        TvEvidence.event(attempt, Stage.VIDEO_HEADER, response.code)
                        val valid = response.use { it.hasPictureHeader(attempt) }
                        if (!valid) TvEvidence.event(attempt, Stage.VIDEO_INVALID, response.code)
                        result.resume(valid)
                    } catch (e: IOException) {
                        result.resumeWithException(e as? PictureFailure ?: PictureFailure(PictureFailure.Reason.READ, response.code))
                    }
                }
            })
        }
    }

    private fun Response.hasPictureHeader(attempt: Int): Boolean {
        when (code) {
            404, 410 -> return false
            200, 206 -> Unit
            else -> throw PictureFailure(PictureFailure.Reason.STATUS, code)
        }
        // A sign-in or consent page can also be returned with status 200.
        val type = body.contentType()
        if (type != null && type.type != "video" && type.subtype != "octet-stream") {
            TvEvidence.event(attempt, Stage.VIDEO_TYPE, code)
            throw PictureFailure(PictureFailure.Reason.TYPE, code)
        }
        val source = body.source()
        if (!source.request(8)) return false
        val magic = source.readInt()
        // WebM EBML, or the first MP4 box (ftyp, styp or moov).
        return magic == 0x1A45DFA3 || source.readInt() in setOf(0x66747970, 0x73747970, 0x6D6F6F76)
    }

    internal fun pictureClient(attempt: Int): OkHttpClient {
        val client = videoClient()
        // Only this picture's own requests pass here. The merged audio uses
        // MusicService's separate data source. Never log a request or a URI.
        return if (com.auramusic.app.BuildConfig.TV_ACCEPTANCE && attempt > 0) {
            val reported = java.util.concurrent.atomic.AtomicBoolean()
            client.newBuilder().addInterceptor { chain ->
                val request = chain.request()
                val range = request.header("Range")
                val stage = if (range == null || range.startsWith("bytes=0-")) Stage.VIDEO_READ_START else Stage.VIDEO_READ_LATER
                try {
                    chain.proceed(request).also {
                        if (!it.isSuccessful && reported.compareAndSet(false, true)) TvEvidence.event(attempt, stage, it.code)
                    }
                } catch (failure: IOException) {
                    if (!chain.call().isCanceled() && reported.compareAndSet(false, true)) TvEvidence.event(attempt, stage)
                    throw failure
                }
            }.build()
        } else client
    }

    /** Disk cache in front of the same proxied OkHttp stack used for video checks. */
    fun createDataSourceFactory(context: Context, attempt: Int = 0): DataSource.Factory {
        val appContext = context.applicationContext
        val okHttpClient = pictureClient(attempt)
        val cacheFactory = CacheDataSource.Factory()
            .setCache(getOrCreateCache(appContext))
            .setUpstreamDataSourceFactory(
                DefaultDataSource.Factory(appContext, OkHttpDataSource.Factory(okHttpClient)),
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // TV builds stay streaming-only, mirroring the music cache policy: nothing accumulates
        // on a device whose storage the user cannot inspect.
        if (appContext.packageManager.hasSystemFeature(
                android.content.pm.PackageManager.FEATURE_LEANBACK,
            )
        ) {
            cacheFactory.setCacheWriteDataSinkFactory(null)
        }
        return cacheFactory
    }
}
