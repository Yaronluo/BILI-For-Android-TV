package com.bili.tv.telemetry

/** Monotonic interval; foreground re-entry cannot turn into a retry storm. */
internal class HeartbeatSchedule {
    private var lastAttempt: Long? = null

    @Synchronized fun claim(nowMs: Long): Boolean {
        val previous = lastAttempt
        if (previous != null && nowMs >= previous && nowMs - previous < INTERVAL_MS) return false
        lastAttempt = nowMs
        return true
    }

    companion object { const val INTERVAL_MS = 60_000L }
}
