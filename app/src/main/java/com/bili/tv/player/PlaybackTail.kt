package com.bili.tv.player

/** A short, silent tail after all media renderers have ended. Never pads a preview or live stream. */
internal class PlaybackTail {
    var positionMs: Long? = null
        private set
    var endMs: Long = 0L
        private set
    private var lastTickMs = 0L
    private var remainder = 0.0
    val complete: Boolean get() = positionMs?.let { it >= endMs } == true

    fun start(mediaEndMs: Long, officialEndMs: Long, nowMs: Long, enabled: Boolean) {
        if (positionMs != null) return
        val gap = officialEndMs - mediaEndMs
        endMs = if (enabled && gap in 1L..5_000L) officialEndMs else mediaEndMs
        positionMs = mediaEndMs.coerceAtLeast(0L)
        lastTickMs = nowMs
    }

    fun tick(nowMs: Long, playing: Boolean, speed: Float): Long? {
        val position = positionMs ?: return null
        val elapsed = (nowMs - lastTickMs).coerceAtLeast(0L)
        lastTickMs = nowMs
        if (playing && !complete) {
            val advance = elapsed * speed.coerceIn(0.25f, 4f) + remainder
            remainder = advance - advance.toLong()
            positionMs = (position + advance.toLong()).coerceAtMost(endMs)
        }
        return positionMs
    }

    fun seek(position: Long, nowMs: Long) {
        positionMs = position.coerceIn(0L, endMs)
        lastTickMs = nowMs
        remainder = 0.0
    }

    fun finish(officialEndMs: Long, nowMs: Long) {
        endMs = officialEndMs.coerceAtLeast(0L)
        seek(endMs, nowMs)
    }

    fun reset() {
        positionMs = null
        endMs = 0L
        remainder = 0.0
    }
}

/** Only small differences qualify; inconsistent metadata must not create a minutes-long wait. */
internal fun playbackSeekDurationMs(displayMs: Long, mediaMs: Long, declaredMs: Long, enabled: Boolean): Long {
    val actual = maxOf(mediaMs, declaredMs).coerceAtLeast(0L)
    return if (enabled && actual > 0L && displayMs - actual in 0L..5_000L) displayMs else mediaMs.coerceAtLeast(0L)
}
