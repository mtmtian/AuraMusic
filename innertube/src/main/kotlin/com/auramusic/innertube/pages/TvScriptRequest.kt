package com.auramusic.innertube

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The mark of the two requests that TvPlayerScript makes: the iframe resource and base.js. The downloader
 * reads it from a thread-local around its own download. TV StreamInfo also asks for the same resources
 * through NewPipe's player manager. Those requests have no explicit mark and are identified by path.
 * Phone requests have neither a TV lookup nor a mark.
 */
internal object TvScriptRequest {
    enum class Kind { IFRAME, SCRIPT }

    /**
     * What TvPlayerScript is asking for: the exact [url] it built, and the most body it will take. [received] counts
     * the body bytes read so far, a number only, for TvPlayerScript.load.
     */
    class Mark(val kind: Kind, val url: String, val limitBytes: Long) {
        val received = java.util.concurrent.atomic.AtomicLong()
    }

    private const val PRODUCTION_ORIGIN = "https://www.youtube.com"
    private const val IFRAME_LIMIT_BYTES = 256L * 1024

    // The real base.js files are 2.6-3.0 MB; the iframe resource is about 1 KB.
    private const val SCRIPT_LIMIT_BYTES = 8L * 1024 * 1024

    /** The one origin that a marked request may go to. https and exactly www.youtube.com. A seam for tests. */
    internal var origin: String = PRODUCTION_ORIGIN

    /** The most that the iframe resource may be, in bytes. A seam for tests. */
    internal var iframeLimitBytes: Long = IFRAME_LIMIT_BYTES

    /** The most that base.js may be, in bytes. A seam for tests. */
    internal var scriptLimitBytes: Long = SCRIPT_LIMIT_BYTES

    private val current = ThreadLocal<Mark>()

    /** The mark of the request that this thread is making, or null for any other request. */
    fun current(): Mark? = current.get()

    fun forStreamInfo(url: String): Mark? {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: return null
        return when {
            path == "/iframe_api" -> Mark(Kind.IFRAME, url, iframeLimitBytes)
            path.endsWith("/base.js") -> Mark(Kind.SCRIPT, url, scriptLimitBytes)
            else -> null
        }
    }

    /** Runs [block] with [mark] on this thread. The previous mark comes back, whatever [block] does. */
    fun <T> marking(mark: Mark, block: () -> T): T {
        val previous = current.get()
        current.set(mark)
        try {
            return block()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    /** True when [url] is exactly the URL that [mark] names, and it is on [origin]: same scheme, host and port. */
    fun permits(mark: Mark, url: String): Boolean {
        if (url != mark.url) return false
        val actual = url.toHttpUrlOrNull() ?: return false
        val allowed = origin.toHttpUrlOrNull() ?: return false
        return actual.scheme == allowed.scheme && actual.host == allowed.host && actual.port == allowed.port
    }

    /** Back to the production origin and limits. For tests. */
    fun reset() {
        origin = PRODUCTION_ORIGIN
        iframeLimitBytes = IFRAME_LIMIT_BYTES
        scriptLimitBytes = SCRIPT_LIMIT_BYTES
        current.remove()
    }
}
