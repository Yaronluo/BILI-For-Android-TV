package com.bili.tv.player

import kotlin.math.abs

/** A monotonic animation clock; player timestamps remain the synchronization reference. */
internal class DanmakuClock {
    private var initialized = false
    private var positionMs = 0.0
    private var lastNanos = 0L
    private var wasPlaying = false
    private var lastSpeed = 1.0

    fun reset() { initialized = false }

    fun step(nowNanos: Long, rawPositionMs: Long, playing: Boolean, speed: Float): Long {
        val raw = rawPositionMs.coerceAtLeast(0L).toDouble()
        val normalizedSpeed = speed.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: 1.0
        if (!initialized) {
            initialized = true
            positionMs = raw
            lastNanos = nowNanos
            wasPlaying = playing
            lastSpeed = normalizedSpeed
            return raw.toLong()
        }
        val elapsedMs = (nowNanos - lastNanos).coerceAtLeast(0L) / 1_000_000.0
        lastNanos = nowNanos
        if (playing && wasPlaying) {
            val advance = elapsedMs * lastSpeed
            positionMs += advance
            val drift = raw - positionMs
            // Ignore ordinary timestamp jitter. Correct persistent drift gently, without a
            // backwards frame or an abrupt velocity change. Explicit seeks reset this clock.
            if (abs(drift) > 120.0) {
                positionMs += drift.coerceIn(-advance * 0.05, advance * 0.05)
            }
        }
        wasPlaying = playing
        lastSpeed = normalizedSpeed
        return positionMs.coerceAtLeast(0.0).toLong()
    }
}
