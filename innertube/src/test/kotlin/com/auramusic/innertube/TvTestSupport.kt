package com.auramusic.innertube

import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The heap of the lookup under test. Free heap is max - (total - free), the lookup's own formula. */
internal class FakeHeap(var max: Long, var total: Long, var free: Long) : TvHeap {
    /** How many times the lookup asked for a collection. */
    var collections = 0

    /** What a collection does to the heap, so that a test can have one give memory back. */
    var onCollect: () -> Unit = {}

    override fun max() = max
    override fun total() = total
    override fun free() = free
    override fun gc() {
        collections++
        onCollect()
    }

    /** What the lookup sees as free: the heap that is not in use, whether or not it is committed yet. */
    val available get() = max - (total - free)

    companion object {
        const val MIB = 1024L * 1024

        /** A heap of [max] bytes of which [freeBytes] are free. */
        fun withFree(freeBytes: Long, max: Long = 1024 * MIB) = FakeHeap(max, max, freeBytes)

        /** More than any test needs. */
        fun roomy() = withFree(900 * MIB)
    }
}

/** A monotonic clock that only the test moves. */
internal class FakeClock(var nanos: Long = 5_000_000_000_000L) : () -> Long {
    override fun invoke() = nanos
    fun advanceSeconds(seconds: Long) {
        nanos += seconds * 1_000_000_000L
    }
}

/**
 * A web server on a loopback socket, for tests of the real downloader. One thread per connection, so that a
 * route can block. Every route closes its connection after the one answer. Nothing leaves the machine.
 */
internal class LoopbackServer : AutoCloseable {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port get() = server.localPort
    val host = "127.0.0.1"
    val origin = "http://127.0.0.1:${server.localPort}"

    /** "GET /path" for every request that arrived, in order. */
    val requests = CopyOnWriteArrayList<String>()

    /** What a route may throw on the server side. Empty when the test is sound. */
    val failures = CopyOnWriteArrayList<Throwable>()

    private val routes = HashMap<String, (OutputStream) -> Unit>()
    private val open = CopyOnWriteArrayList<Socket>()

    @Volatile private var closed = false

    init {
        thread(isDaemon = true, name = "loopback-accept-${server.localPort}") {
            while (!closed) {
                val socket = try { server.accept() } catch (e: IOException) { break }
                open += socket
                thread(isDaemon = true, name = "loopback-connection") { serve(socket) }
            }
        }
    }

    @Synchronized fun route(path: String, answer: (OutputStream) -> Unit) {
        routes[path] = answer
    }

    /** A plain answer with its length declared. */
    fun answer(path: String, status: Int, body: String, headers: List<String> = emptyList()) =
        route(path) { out -> respond(out, status, headers, body.toByteArray(Charsets.UTF_8)) }

    @Synchronized private fun routeFor(path: String) = routes[path]

    private fun serve(socket: Socket) {
        try {
            val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val line = input.readLine() ?: return
            while (true) { if (input.readLine().isNullOrEmpty()) break }
            val path = line.split(' ')[1]
            requests += "${line.substringBefore(' ')} $path"
            val out = socket.getOutputStream()
            (routeFor(path) ?: { o -> respond(o, 404, emptyList(), ByteArray(0)) })(out)
            out.flush()
        } catch (e: IOException) {
            // The client went away, as it does when it has seen enough.
        } catch (e: Throwable) {
            failures += e
        } finally {
            try { socket.close() } catch (e: IOException) { }
        }
    }

    override fun close() {
        closed = true
        try { server.close() } catch (e: IOException) { }
        open.forEach { try { it.close() } catch (e: IOException) { } }
    }

    companion object {
        private fun head(out: OutputStream, status: Int, headers: List<String>) {
            val text = StringBuilder("HTTP/1.1 $status Synthetic\r\nConnection: close\r\n")
            headers.forEach { text.append(it).append("\r\n") }
            text.append("\r\n")
            out.write(text.toString().toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }

        /** The status, the headers, a Content-Length of [declared] (the real size by default), then the body. */
        fun respond(
            out: OutputStream, status: Int, headers: List<String>, body: ByteArray, declared: Long = body.size.toLong(),
        ) {
            head(out, status, headers + "Content-Length: $declared")
            out.write(body)
            out.flush()
        }

        /** The status and the headers of a chunked answer. The chunks follow. */
        fun startChunked(out: OutputStream, status: Int, headers: List<String> = emptyList()) =
            head(out, status, headers + "Transfer-Encoding: chunked")

        fun chunk(out: OutputStream, bytes: ByteArray) {
            out.write((Integer.toHexString(bytes.size) + "\r\n").toByteArray(Charsets.ISO_8859_1))
            out.write(bytes)
            out.write("\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }

        fun endChunked(out: OutputStream) {
            out.write("0\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }

        /** Headers, then nothing until [release] opens (or ten seconds pass): the body is never sent in time. */
        fun hold(release: java.util.concurrent.CountDownLatch) {
            release.await(10, TimeUnit.SECONDS)
        }
    }
}

/** The evaluation threads of TvPlayerScript that are still alive. */
internal fun evaluationThreadsAlive(): List<Thread> =
    Thread.getAllStackTraces().keys.filter { it.name == "tv-player-evaluation" && it.isAlive }
