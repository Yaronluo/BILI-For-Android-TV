package com.bili.tv.telemetry

/** Monotonic admission delay; foreground transitions cannot reset a rejected request. */
internal class TelemetryBackoff {
    private var next = 0L
    private var failures = 0
    @Synchronized fun ready(now: Long): Boolean = now >= next
    @Synchronized fun result(code: Int, retryAfter: String?, now: Long) {
        if (code in 200..299) { failures = 0; next = 0; return }
        failures = (failures + 1).coerceAtMost(7)
        val exponential = (60L shl (failures - 1)).coerceAtMost(3600)
        val requested = retryAfter?.toLongOrNull()?.coerceIn(0, 86_400) ?: 0
        next = now + maxOf(exponential, requested) * 1000
    }
}
