package com.bili.tv.data

import android.content.Context
import android.content.SharedPreferences
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.model.usableBvid
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The event kind used by Bilibili's playback heartbeat fields. */
internal enum class PlaybackReportEventType(
    val playType: Int,
) {
    START(playType = 1),
    PROGRESS(playType = 0),
    PAUSE(playType = 2),
    END(playType = 4),
    EXIT(playType = 2),
}

/** The stable server identity for one playable part. Titles are deliberately not part of it. */
internal data class PlaybackReportTarget(
    val videoId: String,
    val bvid: String,
    val aid: Long,
    val cid: Long,
    val epId: Long,
    val seasonId: Long,
    val isPgc: Boolean,
) {
    companion object {
        fun from(video: VideoItem): PlaybackReportTarget = PlaybackReportTarget(
            videoId = video.id,
            bvid = video.usableBvid,
            aid = video.aid.coerceAtLeast(0L),
            cid = video.cid.coerceAtLeast(0L),
            epId = video.epId.coerceAtLeast(0L),
            seasonId = video.seasonId.coerceAtLeast(0L),
            isPgc = video.isPgc || video.epId > 0L || video.seasonId > 0L,
        )
    }

    val storageKey: String
        get() = if (isPgc) {
            "pgc:${seasonId.takeIf { it > 0L } ?: videoId}:$epId:$cid"
        } else {
            "archive:${bvid.ifBlank { aid.toString() }}:$cid"
        }

    fun toVideoItem(): VideoItem = VideoItem(
        id = videoId,
        title = "",
        subtitle = "",
        description = "",
        duration = "",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = bvid,
        aid = aid,
        cid = cid,
        epId = epId,
        seasonId = seasonId,
        isPgc = isPgc,
    )
}

/** One durable playback report. Cookies are never persisted in this object. */
internal data class PlaybackReportEvent(
    val profileId: String,
    val target: PlaybackReportTarget,
    val positionMs: Long,
    val durationMs: Long,
    val startedAtSeconds: Long,
    val realtimeSeconds: Long,
    val eventType: PlaybackReportEventType,
    val checkpointId: Long,
    val sequence: Long,
    val sessionId: String,
    val createdAtMs: Long,
) {
    val isTerminal: Boolean
        get() = eventType == PlaybackReportEventType.END
}

/** Small persistence abstraction so the ordering/coalescing logic can be tested without Android. */
internal interface PlaybackOutboxStore {
    fun read(): List<PlaybackReportEvent>

    fun write(events: List<PlaybackReportEvent>)
}

private const val PLAYBACK_OUTBOX_PREFERENCES = "bili_playback_sync"
private const val PLAYBACK_OUTBOX_KEY = "pending_reports"

private class SharedPreferencesPlaybackOutboxStore(
    context: Context,
) : PlaybackOutboxStore {
    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PLAYBACK_OUTBOX_PREFERENCES,
        Context.MODE_PRIVATE,
    )

    override fun read(): List<PlaybackReportEvent> = decodePlaybackReportEvents(
        preferences.getString(PLAYBACK_OUTBOX_KEY, "").orEmpty(),
    )

    override fun write(events: List<PlaybackReportEvent>) {
        // The dispatcher runs on its own IO scope in production. commit() makes the outbox
        // durable before a request is attempted, which is the important force-kill boundary.
        val written = preferences.edit()
            .putString(PLAYBACK_OUTBOX_KEY, encodePlaybackReportEvents(events))
            .commit()
        if (!written) DiagnosticLogger.warning("storage", "outbox_write_failed", mapOf("pending" to events.size))
    }
}

/**
 * One ordered sender for the whole application process.
 *
 * The active account is only a send selector. Events retain their original profile id, so an
 * account switch can never send account A's event with account B's cookie. A failed request stops
 * the worker without spinning; the event remains on disk for the next foreground/flush attempt.
 */
internal class PlaybackReportDispatcher(
    private val scope: CoroutineScope,
    private val store: PlaybackOutboxStore,
    private val send: suspend (PlaybackReportEvent, cookie: String) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val mutex = Mutex()
    private val pending = store.read().sortedBy(PlaybackReportEvent::sequence).toMutableList()
    private val acknowledgedState = MutableSharedFlow<PlaybackReportEvent>(
        replay = 32,
        extraBufferCapacity = 32,
    )
    private var nextSequence = (pending.maxOfOrNull(PlaybackReportEvent::sequence) ?: 0L) + 1L
    private var activeProfileId: String? = null
    private var activeCookie: String = ""
    private var drainJob: Job? = null
    private val sendAttempts = mutableMapOf<Long, Int>()

    val acknowledged: SharedFlow<PlaybackReportEvent> = acknowledgedState

    fun updateSession(profileId: String, cookie: String) {
        scope.launch {
            mutex.withLock {
                activeProfileId = profileId
                activeCookie = cookie
                DiagnosticLogger.event("playback_sync", "session_selected", mapOf("profile" to profileId,
                    "authenticated" to cookie.isNotBlank(), "pending" to pending.size))
                startDrainLocked()
            }
        }
    }

    fun migrateProfile(fromProfileId: String, toProfileId: String) {
        if (fromProfileId == toProfileId) return
        scope.launch {
            mutex.withLock {
                var changed = false
                pending.indices.forEach { index ->
                    if (pending[index].profileId == fromProfileId) {
                        pending[index] = pending[index].copy(profileId = toProfileId)
                        changed = true
                    }
                }
                if (changed) store.write(pending)
                startDrainLocked()
            }
        }
    }

    fun enqueue(
        profileId: String,
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        startedAtSeconds: Long,
        realtimeSeconds: Long,
        eventType: PlaybackReportEventType,
        checkpointId: Long,
        sessionId: String,
    ) {
        if (profileId == PlaybackProfile.Guest.storageId) return
        scope.launch {
            mutex.withLock {
                val event = PlaybackReportEvent(
                    profileId = profileId,
                    target = PlaybackReportTarget.from(video),
                    positionMs = positionMs.coerceAtLeast(0L),
                    durationMs = durationMs.coerceAtLeast(0L),
                    startedAtSeconds = startedAtSeconds.coerceAtLeast(0L),
                    realtimeSeconds = realtimeSeconds.coerceAtLeast(0L),
                    eventType = eventType,
                    checkpointId = checkpointId,
                    sequence = nextSequence++,
                    sessionId = sessionId,
                    createdAtMs = nowMs().coerceAtLeast(0L),
                )
                coalesceAndAppendLocked(event)
                DiagnosticLogger.event("playback_sync", "enqueued", mapOf("profile" to profileId, "sequence" to event.sequence,
                    "event" to eventType.name, "pending" to pending.size, "positionMs" to event.positionMs))
                store.write(pending)
                startDrainLocked()
            }
        }
    }

    fun flush() {
        scope.launch {
            mutex.withLock { startDrainLocked() }
        }
    }

    suspend fun pendingEvents(): List<PlaybackReportEvent> = mutex.withLock { pending.toList() }

    private fun coalesceAndAppendLocked(event: PlaybackReportEvent) {
        // Only non-terminal events from the same player session may replace each other. END is
        // retained as a barrier, so a later session can never erase the previous session's end.
        if (!event.isTerminal) {
            val replaceIndex = pending.indexOfLast { existing ->
                existing.profileId == event.profileId &&
                    existing.target.storageKey == event.target.storageKey &&
                    existing.sessionId == event.sessionId &&
                    !existing.isTerminal
            }
            if (replaceIndex >= 0) {
                sendAttempts.remove(pending[replaceIndex].sequence)
                DiagnosticLogger.event("playback_sync", "coalesced", mapOf("oldSequence" to pending[replaceIndex].sequence,
                    "newSequence" to event.sequence, "reason" to "same_session_nonterminal"))
                pending[replaceIndex] = event
                pending.sortBy(PlaybackReportEvent::sequence)
                return
            }
        }
        pending += event
        pending.sortBy(PlaybackReportEvent::sequence)
    }

    private var draining = false

    private fun startDrainLocked() {
        if (draining) return
        draining = true
        drainJob = scope.launch { drain() }
    }

    private suspend fun drain() {
        var released = false
        try {
            while (true) {
                val next = mutex.withLock {
                    val profileId = activeProfileId
                    val item = if (profileId.isNullOrBlank() || activeCookie.isBlank()) {
                        null
                    } else {
                        pending.firstOrNull { it.profileId == profileId }
                            ?.let { it to activeCookie }
                    }
                    if (item == null) {
                        draining = false
                        drainJob = null
                        released = true
                    }
                    item
                } ?: return

                val (event, cookie) = next
                val attempt = mutex.withLock { ((sendAttempts[event.sequence] ?: 0) + 1).also { sendAttempts[event.sequence] = it } }
                val sendAt = System.nanoTime()
                DiagnosticLogger.event("playback_sync", "send_start", mapOf("profile" to event.profileId,
                    "sequence" to event.sequence, "attemptInProcess" to attempt, "queueAgeMs" to nowMs() - event.createdAtMs))
                try {
                    send(event, cookie)
                } catch (error: CancellationException) {
                    DiagnosticLogger.event("playback_sync", "send_cancelled", mapOf("sequence" to event.sequence))
                    throw error
                } catch (error: Throwable) {
                    DiagnosticLogger.error(
                        category = "playback_sync",
                        name = "report_failed",
                        throwable = error,
                        fields = mapOf(
                            "profile" to event.profileId,
                            "target" to event.target.storageKey,
                            "sequence" to event.sequence,
                            "event" to event.eventType.name,
                            "attemptInProcess" to attempt,
                            "elapsedMs" to (System.nanoTime() - sendAt) / 1_000_000,
                        ),
                    )
                    mutex.withLock {
                        draining = false
                        drainJob = null
                        released = true
                    }
                    return
                }

                mutex.withLock {
                    pending.removeAll { it.sequence == event.sequence }
                    sendAttempts.remove(event.sequence)
                    store.write(pending)
                }
                acknowledgedState.tryEmit(event)
                DiagnosticLogger.event("playback_sync", "acknowledged", mapOf("profile" to event.profileId, "sequence" to event.sequence,
                    "elapsedMs" to (System.nanoTime() - sendAt) / 1_000_000, "pending" to mutex.withLock { pending.size }))
            }
        } finally {
            // A failure or cancellation leaves the event in the outbox. Release the gate only if
            // this coroutine still owns it so a freshly spawned worker is never overwritten.
            if (!released) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    mutex.withLock {
                        draining = false
                        drainJob = null
                    }
                }
            }
        }
    }
}

/** App-scoped facade used by the player and by BiliApp's foreground/session lifecycle. */
internal class PlaybackSyncRepository(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val dispatcher = PlaybackReportDispatcher(
        scope = scope,
        store = SharedPreferencesPlaybackOutboxStore(context),
        send = { event, cookie ->
            BiliApiClient.reportPlayback(
                video = event.target.toVideoItem(),
                cookie = cookie,
                positionMs = event.positionMs,
                durationMs = event.durationMs,
                startedAtSeconds = event.startedAtSeconds,
                realtimeSeconds = event.realtimeSeconds,
                eventType = event.eventType,
            )
        },
    )

    val acknowledged: SharedFlow<PlaybackReportEvent>
        get() = dispatcher.acknowledged

    fun updateSession(profile: PlaybackProfile, cookie: String) {
        dispatcher.updateSession(profile.storageId, cookie)
    }

    fun migratePendingProfile(accountMid: Long) {
        if (accountMid <= 0L) return
        dispatcher.migrateProfile(
            fromProfileId = PlaybackProfile.LegacyPending.storageId,
            toProfileId = PlaybackProfile.Account(accountMid).storageId,
        )
    }

    fun enqueue(
        profile: PlaybackProfile,
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        startedAtSeconds: Long,
        realtimeSeconds: Long,
        eventType: PlaybackReportEventType,
        checkpointId: Long,
        sessionId: String,
    ) {
        if (profile == PlaybackProfile.Guest) return
        dispatcher.enqueue(
            profileId = profile.storageId,
            video = video,
            positionMs = positionMs,
            durationMs = durationMs,
            startedAtSeconds = startedAtSeconds,
            realtimeSeconds = realtimeSeconds,
            eventType = eventType,
            checkpointId = checkpointId,
            sessionId = sessionId,
        )
    }

    fun flush() = dispatcher.flush()
}

internal fun encodePlaybackReportEvents(events: List<PlaybackReportEvent>): String {
    val array = JSONArray()
    events.sortedBy(PlaybackReportEvent::sequence).forEach { event ->
        array.put(
            JSONObject()
                .put("profile", event.profileId)
                .put("video_id", event.target.videoId)
                .put("bvid", event.target.bvid)
                .put("aid", event.target.aid)
                .put("cid", event.target.cid)
                .put("ep_id", event.target.epId)
                .put("season_id", event.target.seasonId)
                .put("pgc", event.target.isPgc)
                .put("position_ms", event.positionMs)
                .put("duration_ms", event.durationMs)
                .put("started_at", event.startedAtSeconds)
                .put("realtime", event.realtimeSeconds)
                .put("event", event.eventType.name)
                .put("checkpoint", event.checkpointId)
                .put("sequence", event.sequence)
                .put("session", event.sessionId)
                .put("created_at", event.createdAtMs),
        )
    }
    return array.toString()
}

internal fun decodePlaybackReportEvents(json: String): List<PlaybackReportEvent> {
    if (json.isBlank()) return emptyList()
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    return buildList(array.length()) {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val profile = item.optString("profile").trim()
            val videoId = item.optString("video_id").trim()
            val cid = item.optLong("cid")
            if (profile.isBlank() || videoId.isBlank() || cid <= 0L) continue
            val eventType = runCatching {
                PlaybackReportEventType.valueOf(item.optString("event"))
            }.getOrDefault(PlaybackReportEventType.PROGRESS)
            add(
                PlaybackReportEvent(
                    profileId = profile,
                    target = PlaybackReportTarget(
                        videoId = videoId,
                        bvid = item.optString("bvid"),
                        aid = item.optLong("aid").coerceAtLeast(0L),
                        cid = cid,
                        epId = item.optLong("ep_id").coerceAtLeast(0L),
                        seasonId = item.optLong("season_id").coerceAtLeast(0L),
                        isPgc = item.optBoolean("pgc"),
                    ),
                    positionMs = item.optLong("position_ms").coerceAtLeast(0L),
                    durationMs = item.optLong("duration_ms").coerceAtLeast(0L),
                    startedAtSeconds = item.optLong("started_at").coerceAtLeast(0L),
                    realtimeSeconds = item.optLong("realtime").coerceAtLeast(0L),
                    eventType = eventType,
                    checkpointId = item.optLong("checkpoint"),
                    sequence = item.optLong("sequence").coerceAtLeast(0L),
                    sessionId = item.optString("session").ifBlank { UUID.randomUUID().toString() },
                    createdAtMs = item.optLong("created_at").coerceAtLeast(0L),
                ),
            )
        }
    }.sortedBy(PlaybackReportEvent::sequence)
}
