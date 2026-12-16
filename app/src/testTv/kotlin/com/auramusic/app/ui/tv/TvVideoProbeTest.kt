package com.auramusic.app.ui.tv

import com.auramusic.app.video.VideoPlayerSupport
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class TvVideoProbeTest {
    @Test fun failedFirstResponseIsClassifiedOnceWithoutEchoingUrlOrBody() = runBlocking {
        for (code in listOf(401, 403, 429, 451, 503, 200)) {
            var requests = 0
            val client = OkHttpClient.Builder().addInterceptor {
                requests++
                answer(it.request(), code, mp4).newBuilder()
                    .body("private".toResponseBody("text/html".toMediaType())).build()
            }.build()
            val error = runCatching { VideoPlayerSupport.checkPicture(client, url) }.exceptionOrNull()
                as VideoPlayerSupport.PictureFailure
            assertEquals(1, requests)
            assertEquals("TV picture ${if (code == 200) "TYPE" else "STATUS"} http=$code", error.message)
            assertNull(error.cause)
        }
    }

    private val mp4 = byteArrayOf(0, 0, 0, 24, 102, 116, 121, 112)
    private val webm = byteArrayOf(26, 69, -33, -93, 0, 0, 0, 0)
    private val url = "https://media.example/picture"

    private fun answer(request: Request, code: Int, bytes: ByteArray) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
        .body(bytes.toResponseBody()).build()

    @Test fun onlyReadableVideoCanReplaceTheQueueSource() = runBlocking {
        suspend fun check(code: Int, bytes: ByteArray): Boolean {
            val client = OkHttpClient.Builder().addInterceptor {
                val request = it.request()
                assertEquals("identity", request.header("Accept-Encoding"))
                assertNull(request.header("Cookie"))
                assertNull(request.header("Authorization"))
                answer(request, code, bytes)
            }.build()
            return VideoPlayerSupport.checkPicture(client, url)
        }
        assertTrue(check(200, mp4))
        assertTrue(check(206, webm))
        assertFalse(check(200, "<html>no movie</html>".toByteArray()))
        assertFalse(check(200, byteArrayOf()))
        for (status in listOf(404, 410)) assertFalse(check(status, mp4))
        for (status in listOf(401, 403, 429, 451, 503)) {
            assertTrue(runCatching { check(status, mp4) }.exceptionOrNull() is IOException)
        }
    }

    @Test fun cancelledCallCannotInstallLatePictureOrBlockNewTrack() = runBlocking {
        val start = CompletableDeferred<Call>()
        val release = CountDownLatch(1)
        val returned = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (chain.request().url.encodedPath == "/picture") {
                start.complete(chain.call())
                check(release.await(5, TimeUnit.SECONDS))
                returned.complete(Unit)
            }
            answer(chain.request(), 200, mp4)
        }.build()
        var oldAccepted = false
        val old = launch { oldAccepted = VideoPlayerSupport.checkPicture(client, url) }
        try {
            val call = withTimeout(2000) { start.await() }
            old.cancelAndJoin()
            assertTrue(call.isCanceled())
        } finally { release.countDown() }
        withTimeout(2000) { returned.await() }
        assertFalse(oldAccepted)
        assertTrue(VideoPlayerSupport.checkPicture(client, "$url-next"))
    }
}
