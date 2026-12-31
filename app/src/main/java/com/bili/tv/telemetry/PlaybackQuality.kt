package com.bili.tv.telemetry

/** Only aggregate durations; no content ID, position, title, URL or navigation history. */
internal class PlaybackQuality(private val started: Long) {
    private var last = started
    private var playing = false
    private var buffering = false
    // Pause, suppression and an idle error panel are not time spent waiting for video.
    private var waitingForFirstFrame = false
    private var startupMs = 0L
    private var firstAt: Long? = null
    private var failed = false
    private var playingMs = 0L
    private var bufferMs = 0L
    private var finished = false
    private var active = true

    fun markIdleUnstarted() { active = false }

    /** Suspend timing when an engine is replaced during automatic recovery or quality switch. */
    fun pauseForEngineReplacement(now: Long) {
        if (finished) return
        state(now, false, false, false)
    }

    /** Attach a new engine to this target session, or start a fresh session after a background flush. */
    fun resumeEngine(now: Long) {
        if (finished) {
            finished = false
            last = now
            playing = false
            buffering = false
            waitingForFirstFrame = false
            startupMs = 0L
            firstAt = null
            failed = false
            playingMs = 0L
            bufferMs = 0L
        } else {
            last = now
        }
        active = true
    }

    fun state(now: Long, isPlaying: Boolean, isBuffering: Boolean,
        isWaitingForFirstFrame: Boolean = isPlaying || isBuffering) {
        val elapsed = (now - last).coerceAtLeast(0)
        if (firstAt == null && waitingForFirstFrame) startupMs += elapsed
        if (playing) playingMs += elapsed
        if (buffering && firstAt != null) bufferMs += elapsed
        last = now
        playing = isPlaying
        buffering = isBuffering
        waitingForFirstFrame = isWaitingForFirstFrame
    }
    fun firstFrame(now: Long) {
        if (firstAt == null) {
            state(now, playing, buffering, waitingForFirstFrame)
            firstAt = now
        }
    }
    fun failure() { failed = true }
    fun finish(now: Long): Map<String, Long>? {
        if (finished) return null
        finished = true
        active = false
        state(now, false, false)
        return mapOf("attempts" to 1L, "failures" to if (failed) 1L else 0L,
            "firstFrames" to if (firstAt != null) 1L else 0L,
            "firstFrameMs" to (if (firstAt != null) startupMs else 0L).coerceIn(0, MAX_MS),
            "playingMs" to playingMs.coerceIn(0, MAX_MS), "bufferMs" to bufferMs.coerceIn(0, MAX_MS))
    }
    fun finishIfActive(now: Long): Map<String, Long>? = if (active) finish(now) else null
    private companion object { const val MAX_MS = 7 * 86_400_000L }
}
