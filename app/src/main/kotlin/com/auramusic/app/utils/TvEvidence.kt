package com.auramusic.app.utils

import com.auramusic.app.utils.TvEvidence.Stage
import kotlinx.coroutines.currentCoroutineContext
import android.util.Log
import androidx.media3.common.Player
import com.auramusic.app.BuildConfig
import com.auramusic.app.models.MediaMetadata
import com.auramusic.app.playback.queues.ListQueue
import com.auramusic.app.playback.queues.Queue
import com.auramusic.app.playback.queues.YouTubeQueue
import com.auramusic.innertube.TvLookupNote
import com.auramusic.innertube.TvScriptLoad
import com.auramusic.innertube.TvStreamDenied
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_ATV
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_OMV
import com.auramusic.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_UGC
import com.auramusic.innertube.models.response.PlayerResponse
import com.auramusic.innertube.models.response.PlayerResponse.StreamingData.Format
import java.util.concurrent.atomic.AtomicInteger
import com.auramusic.innertube.PlayerObservation
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Process-local counters only. No media identifiers, exception text, URLs or persistent state. */
internal object TvEvidence {
    // R15 only. Count user commands separately from Media3 loads and request builds.
    // Never read Player from the IO thread. A queue transition invalidates old loads
    // even if the same recording comes back before its first response arrives.
    class Window(
        val op: Int, val until: Long, val current: String?,
        val entry: Entry = Entry.OTHER, val item: Item? = null,
        val origin: Origin = Origin.UNKNOWN,
    )
    @Volatile private var window = Window(0, 0, null)
    private val loads = AtomicInteger()
    private val tag = Tag()
    private val albums = Baseline { android.os.SystemClock.elapsedRealtime() }

    /** The user command that started the current play. Closed values, never a queue, title or id. */
    enum class Entry { WATCH, RADIO, LIST, NEXT, PREVIOUS, RESUME, QUEUE, OTHER }

    /** The screen that started the current queue. UNKNOWN unless a call site tagged the play. */
    enum class Origin { SEARCH, ALBUM, PLAYLIST, ARTIST, UNKNOWN }

    /** Whether this request is the recording an album pick asked for. UNKNOWN means no baseline. */
    enum class Ref { BASE, SAME, DIFF, UNKNOWN }

    /** Closed category of a music video type. NONE means the type was absent. */
    enum class Kind { SONG, OFFICIAL, UPLOAD, EPISODE, NONE, OTHER }

    /** What the queued item says about itself. The duration stays in memory and is never printed. */
    class Item(val kind: Kind, val album: Boolean, val seconds: Int)

    fun entryOf(queue: Queue): Entry = when (queue) {
        is ListQueue -> Entry.LIST
        is YouTubeQueue -> if (queue.startPlaylistId.isNullOrBlank()) Entry.WATCH else Entry.RADIO
        else -> Entry.OTHER
    }

    fun kindOf(musicVideoType: String?): Kind = when (musicVideoType) {
        null -> Kind.NONE
        MUSIC_VIDEO_TYPE_ATV -> Kind.SONG
        MUSIC_VIDEO_TYPE_OMV -> Kind.OFFICIAL
        MUSIC_VIDEO_TYPE_UGC -> Kind.UPLOAD
        "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" -> Kind.EPISODE
        else -> Kind.OTHER
    }

    fun itemOf(metadata: MediaMetadata?): Item? =
        metadata?.let { Item(kindOf(it.musicVideoType), it.album != null, it.duration) }

    /** Tags the plays a synchronous block starts. Any other play sees UNKNOWN. */
    class Tag {
        private val current = ThreadLocal<Origin?>()

        fun get(): Origin = current.get() ?: Origin.UNKNOWN

        fun <T> scoped(origin: Origin, block: () -> T): T {
            val outer = current.get()
            current.set(origin)
            try {
                return block()
            } finally {
                if (outer == null) current.remove() else current.set(outer)
            }
        }
    }

    /**
     * Ids that album picks asked for, kept in memory only. Holds the newest [CAP] for at most [TTL] ms.
     * The ids are compared and dropped, never printed or stored anywhere else.
     */
    class Baseline(private val clock: () -> Long) {
        private val seen = LinkedHashMap<String, Long>()

        @Synchronized
        fun judge(id: String, origin: Origin): Ref {
            if (origin == Origin.ALBUM) {
                val now = clock()
                expire(now)
                seen.remove(id)
                seen[id] = now
                while (seen.size > CAP) seen.remove(seen.keys.first())
                return Ref.BASE
            }
            if (seen.isEmpty()) return Ref.UNKNOWN
            expire(clock())
            return when {
                seen.isEmpty() -> Ref.UNKNOWN
                id in seen -> Ref.SAME
                else -> Ref.DIFF
            }
        }

        private fun expire(now: Long) {
            seen.values.removeAll { now - it > TTL }
        }

        companion object {
            const val CAP = 16
            const val TTL = 2 * 60 * 60 * 1000L
        }
    }

    /** The window after one user command. A null [origin] stays in the same queue, so it keeps the old one. */
    fun commanded(prev: Window, entry: Entry, origin: Origin?, now: Long): Window {
        val kept = origin ?: prev.origin
        if (prev.op >= 16) return Window(16, 0, null, entry, origin = kept)
        return Window(prev.op + 1, now + 45_000, prev.current, entry, prev.item, kept)
    }

    /**
     * The window after a queue was replaced by something other than a tagged play. The origin belonged to the
     * queue that is gone, so it goes. This is no user command: the op count, the 45 s span, the entry, the
     * current id and the item stay. A window with no origin is returned as it is.
     */
    fun withoutOrigin(prev: Window): Window =
        if (prev.origin == Origin.UNKNOWN) prev
        else Window(prev.op, prev.until, prev.current, prev.entry, prev.item, Origin.UNKNOWN)

    fun transitioned(prev: Window, id: String?, automatic: Boolean, item: Item?): Window? =
        if (prev.op < 16 || prev.until != 0L)
            Window(prev.op, if (automatic) 0 else prev.until, id, prev.entry, item, prev.origin)
        else null

    fun command(entry: Entry, origin: Origin? = null) {
        if (!BuildConfig.PROJECTOR_BUILD) return
        window = commanded(window, entry, origin, android.os.SystemClock.elapsedRealtime())
    }

    /** A new queue starts here. It takes the tag of the screen that is playing, or UNKNOWN. */
    fun play(queue: Queue) {
        if (BuildConfig.PROJECTOR_BUILD) command(entryOf(queue), tag.get())
    }

    /**
     * The queue is being replaced by a path that does not go through [play] (the Radio button, a media
     * session, the alarm, a restored queue, Listen Together). Its picks do not come from the screen that
     * started the old queue.
     */
    fun untagged() {
        if (BuildConfig.PROJECTOR_BUILD) window = withoutOrigin(window)
    }

    /** Marks plays that [block] starts on this thread. Runs the block untagged outside the projector build. */
    fun <T> from(origin: Origin, block: () -> T): T =
        if (BuildConfig.PROJECTOR_BUILD) tag.scoped(origin, block) else block()

    fun transition(id: String?, automatic: Boolean, item: Item?) {
        if (BuildConfig.PROJECTOR_BUILD) transitioned(window, id, automatic, item)?.let { window = it }
    }

    fun load(id: String): CoroutineContext {
        val start = window
        if (start.op == 0 || android.os.SystemClock.elapsedRealtime() >= start.until) return EmptyCoroutineContext
        val n = loads.incrementAndGet()
        if (n > 32) return EmptyCoroutineContext
        return Daily(id, n, start)
    }

    /** Which source category answered or refused. Never a client version, host or URL. */
    enum class Source { MAIN, VISION, VR, VR165, IPAD, ANDROID_NOSDK, ANDROID, INDEPENDENT }

    enum class Order { MAIN_FIRST, GUEST_FIRST, MAIN_LAST }

    /** How a signature lookup ended when the resolver goes on to the next candidate or source. */
    enum class Lookup { PARSE, IO, SCRIPT_MISSING, SCRIPT_SERVER }

    private enum class Url { DIRECT, SIGNED }

    private fun urlKind(format: Format): Url? = when {
        format.url?.toHttpUrlOrNull()?.isHttps == true -> Url.DIRECT
        format.url.isNullOrBlank() && (!format.signatureCipher.isNullOrBlank() || !format.cipher.isNullOrBlank()) -> Url.SIGNED
        else -> null
    }

    private fun statusName(response: PlayerResponse?) = when (val s = response?.playabilityStatus?.status) {
        "OK", "LOGIN_REQUIRED", "UNPLAYABLE", "CONTENT_CHECK_REQUIRED", "AGE_CHECK_REQUIRED", "ERROR" -> s
        null, "" -> "MISSING"
        else -> "UNKNOWN"
    }

    private fun audioCounts(response: PlayerResponse?): String {
        val audio = response?.streamingData?.adaptiveFormats.orEmpty().filter { it.isAudio }
        val original = audio.filter { it.isOriginal }
        return "audio=${audio.size} original=${original.size}" +
            " direct=${original.count { urlKind(it) == Url.DIRECT }}" +
            " signed=${original.count { urlKind(it) == Url.SIGNED }}"
    }

    class Daily(
        private val id: String,
        private val n: Int,
        private val start: Window,
        /** The window as it is now. Tests pass their own; the process uses the shared one. */
        private val live: () -> Window = { window },
        private val baseline: Baseline = albums,
        private val sink: (String) -> Unit = { Log.println(Log.INFO, "AuraDaily15", it) },
    ) : PlayerObservation() {
        private var attempt = 0
        private var source: Source? = null
        private val src get() = source?.name ?: "NONE"
        private fun write(fields: String, now: Window = live()) {
            val current = now.current?.let { it == id }
            sink("op=${start.op} n=$n try=$attempt current=$current unchanged=${now === start} $fields")
        }

        /** Set before a request is made, so a refusal thrown by the request is attributed to it. */
        fun enter(next: Source?) {
            source = next
        }

        override fun built(login: Boolean, auth: Boolean, proofField: Boolean, proofNonBlank: Boolean) {
            attempt++
            write("stage=BUILD login=$login auth=$auth proofField=$proofField proofNonBlank=$proofNonBlank")
        }
        override fun returned(auth: Boolean) = write("stage=RETURN auth=$auth")

        fun main(response: PlayerResponse?) {
            val status = statusName(response)
            val actual = response?.videoDetails?.videoId?.takeIf { it.isNotBlank() }
            val request = actual?.let { it == id }
            val now = live()
            val queue = if (actual == null) null else now.current?.let { it == actual }
            // The queued item is the one requested only while the queue still points at this id.
            // A refusal may omit videoDetails; the item still says what the user picked.
            val item = now.item.takeIf { now.current == id }
            val playability = response?.playabilityStatus
            val ref = if (now.current == id) baseline.judge(id, now.origin) else Ref.UNKNOWN
            write("stage=MAIN status=$status request=$request queue=$queue entry=${now.entry.name}" +
                " item=${item?.kind?.name ?: "UNKNOWN"} album=${item?.album}" +
                " dur=${duration(item, response).name}" +
                " kind=${kindOf(response?.videoDetails?.musicVideoType).name}" +
                " reason=${!playability?.reason.isNullOrBlank()} embed=${playability?.playableInEmbed}" +
                " data=${response?.streamingData != null} from=${now.origin.name} ref=${ref.name}", now)
        }

        private enum class Dur { MATCH, MISMATCH, UNKNOWN }

        private fun duration(item: Item?, response: PlayerResponse?): Dur {
            val queued = item?.seconds?.takeIf { it > 0 }
            val main = response?.videoDetails?.lengthSeconds?.toIntOrNull()?.takeIf { it > 0 }
            return when {
                queued == null || main == null -> Dur.UNKNOWN
                kotlin.math.abs(queued - main) <= 2 -> Dur.MATCH
                else -> Dur.MISMATCH
            }
        }

        fun mainAudio(response: PlayerResponse, picked: Format?, alternates: Int, order: Order) {
            val pick = if (picked == null) "NONE" else urlKind(picked)?.name ?: "OTHER"
            write("stage=MAIN_AUDIO ${audioCounts(response)} pick=$pick alt=$alternates order=${order.name}")
        }

        /** One line per client the loop reaches. A null response means the transport returned nothing. */
        fun answered(requested: String, response: PlayerResponse?) {
            val status = if (response == null) "NONE" else statusName(response)
            val same = response?.let { it.videoDetails?.videoId == requested }
            write("stage=SOURCE src=$src status=$status same=$same ${audioCounts(response)}")
        }

        fun candidate(stage: Stage, format: Format) =
            write("stage=CANDIDATE src=$src kind=${stage.name} url=${urlKind(format)?.name ?: "NONE"}")

        fun stream(pot: Boolean) = write("stage=STREAM src=$src pot=$pot")

        fun stage(stage: Stage, code: Int) {
            val http = if (stage == Stage.AUDIO_START || stage == Stage.AUDIO_RANGE) " http=${http(code)}" else ""
            write("stage=${stage.name} src=$src$http")
        }

        /**
         * A signed lookup past its cap ([ScriptAt.CAP]), or the end of a wait for the player script ([ScriptAt.END]).
         * [lead]: in a signed main's leading turn. [done]: the lookup had finished. [lookupMs]: since it was asked.
         * [queuedMs]: from the ask until it began to run, null when it had not. [load]: the script's load
         * (TvPlayerScript.load): its step (DONE or FAILED for the last one), how long in all and per step, the KiB of
         * base.js, how many lookups were fetching; null when nothing was ever evaluated and nothing loads.
         */
        fun scriptLoad(at: ScriptAt, lead: Boolean, done: Boolean, lookupMs: Long, queuedMs: Long?, load: TvScriptLoad?) =
            write("stage=SCRIPT_LOAD src=$src at=${at.name} lead=$lead done=$done lookupMs=$lookupMs" +
                " queuedMs=${queuedMs ?: "NONE"} step=${load?.step?.name ?: "NONE"} fetching=${load?.loading ?: "NONE"}" +
                " loadMs=${load?.millis ?: "NONE"} heapCheckMs=${load?.heapMillis ?: "NONE"}" +
                " iframeMs=${load?.iframeMillis ?: "NONE"} scriptMs=${load?.scriptMillis ?: "NONE"}" +
                " evalMs=${load?.evalMillis ?: "NONE"} scriptKib=${load?.scriptKib ?: "NONE"}")

        /** Closed enums and one boolean from the note. Nothing from the failure itself. */
        fun lookup(result: Lookup, note: TvLookupNote? = null) {
            val detail = note?.let {
                " phase=${it.phase.name} cause=${it.cause.name} repeat=${it.repeat} wire=${it.wire.name}" +
                    if (result == Lookup.IO) " problem=${it.problem.name}" else ""
            }.orEmpty()
            write("stage=LOOKUP src=$src result=${result.name}$detail")
        }

        fun refused(kind: TvStreamDenied.Kind, note: Boolean) =
            write("stage=REFUSED src=$src kind=${kind.name} note=$note")

        fun independentLookup(candidates: Int, eligible: Int) =
            write("stage=INDEPENDENT_LOOKUP src=$src candidates=$candidates eligible=$eligible")

        fun unreadable(error: Exception) {
            if (missingStatus(error)) write("stage=DECODE status=MISSING")
        }

        fun finish(failure: Throwable?) {
            val stage = when (failure) {
                null -> "SELECTED"
                is TvAudioDenied -> failure.reason.name
                is TvSignedAudioUnavailable -> "SIGNED_STOP"
                else -> "RESOLVE_FAILED"
            }
            write("stage=$stage src=$src")
        }
    }

    private val serial = AtomicInteger()
    fun next() = if (BuildConfig.TV_ACCEPTANCE) serial.incrementAndGet() else 0

    /** When a SCRIPT_LOAD line is written: at a signed lookup's cap, or when the wait for the player script ends. */
    enum class ScriptAt { CAP, END }

    enum class Stage {
        MAIN, SECONDARY, REUSED_MAIN, PRIMARY, ALTERNATE, INDEPENDENT,
        SIGNED_MISSING, NO_URL, NO_EXPIRY, AUDIO_START, AUDIO_RANGE, AUDIO_OK, PROBE_TIMEOUT, LEAD_TIMEOUT, SCRIPT_WAIT,
        DENIED, SIGNED_ONLY, EXHAUSTED, DEADLINE, FAILED,
        VIDEO_LOOKUP, VIDEO_LOCAL, VIDEO_HEADER, VIDEO_TYPE, VIDEO_INVALID, VIDEO_READY,
        VIDEO_MISMATCH, VIDEO_DENIED, VIDEO_IO, VIDEO_UNAVAILABLE, VIDEO_TIMEOUT,
        NO_SWAP, ATTACHED, VIDEO_READ_START, VIDEO_READ_LATER, MERGED_ERROR,
        AUDIO_RESTORED, PLAYER_ERROR, OBSERVE, RELEASE, QUEUE, STATE, FIRST_FRAME, AUDIO_OUTPUT, PROGRESS,
        EMBED_OPEN, EMBED_READY, EMBED_FAILED, EMBED_TIMEOUT, EMBED_CLOSED,
        CLOCK_ON, CLOCK_OFF,
    }

    private inline fun write(n: Int, message: () -> String) {
        if (BuildConfig.TV_ACCEPTANCE && n > 0) Log.println(Log.INFO, "AuraTvCheck", "n=$n ${message()}")
    }

    private fun http(code: Int) = when (code) {
        200, 206, 401, 403, 404, 410, 416, 429, 451 -> code
        in 500..599 -> 500
        else -> 0
    }

    fun event(n: Int, stage: Stage, code: Int = 0) = write(n) {
        val same = when (stage) {
            Stage.VIDEO_HEADER -> " same=true"
            Stage.VIDEO_MISMATCH -> " same=false"
            else -> ""
        }
        "stage=${stage.name}$same http=${http(code)}"
    }

    fun error(n: Int, stage: Stage, error: Int, code: Int?) = write(n) {
        val category = if (error in 1000..6999) error else 0
        "stage=${stage.name} error=$category http=${http(code ?: 0)}"
    }

    fun response(n: Int, stage: Stage, same: Boolean, response: PlayerResponse?, anchor: Format?) = write(n) {
        val status = when (response?.playabilityStatus?.status) {
            "OK" -> "ok"
            "LOGIN_REQUIRED" -> "login"
            "UNPLAYABLE" -> "unplayable"
            null -> "missing"
            else -> "denied"
        }
        val formats = response?.streamingData?.adaptiveFormats.orEmpty().filter { it.isAudio }
        val original = formats.filter { it.isOriginal || (anchor != null && it.confirmedTvAlternateOf(anchor)) }
        val track = anchor?.audioTrack?.id?.takeIf { it.isNotBlank() }
        "stage=${stage.name} same=$same allow=$status audio=${formats.size} original=${original.size}" +
            " direct=${original.count { !it.url.isNullOrBlank() }}" +
            " signed=${original.count { !it.signatureCipher.isNullOrBlank() || !it.cipher.isNullOrBlank() }}" +
            " anchor=${track != null} match=${original.count { track != null && it.audioTrack?.id == track }}" +
            " noTrack=${formats.count { it.audioTrack?.id.isNullOrBlank() }}" +
            " explicitFalse=${formats.count { it.audioTrack?.isAutoDubbed == false }}" +
            " dubbed=${formats.count { it.audioTrack?.isAutoDubbed == true }}"
    }

    fun alternates(n: Int, supplied: Int, matched: Int) = write(n) {
        "stage=INDEPENDENT candidates=$supplied eligible=$matched"
    }

    fun video(n: Int, same: Boolean) = write(n) { "stage=VIDEO_LOOKUP sameAsAudio=$same" }

    fun snapshot(n: Int, stage: Stage, player: Player) = write(n) {
        val count = player.mediaItemCount
        "stage=${stage.name} queue=${count > 0} count=$count paused=${!player.playWhenReady}" +
            " playing=${player.isPlaying} sec=${player.currentPosition.coerceAtLeast(0) / 1000}"
    }

    enum class Mode { AUTO, ON, OFF, SYSTEM }

    fun drawn(n: Int, hour: Int, mode: Mode, systemDark: Boolean, dark: Boolean, light: Int) = write(n) {
        "stage=DRAW hour=$hour mode=${mode.name} systemDark=$systemDark dark=$dark bgMilli=$light"
    }
}

internal suspend fun tvDailyObservation() = currentCoroutineContext()[PlayerObservation] as? TvEvidence.Daily

/** The AuraTvCheck event plus the anonymous projector line for the same stage. */
internal suspend fun observeTvPlayback(attempt: Int, stage: Stage, code: Int = 0) {
    TvEvidence.event(attempt, stage, code)
    tvDailyObservation()?.stage(stage, code)
}
