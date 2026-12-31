package com.bili.tv.telemetry

/** Bounded technical evidence. Never reads Throwable.message, URLs or media identifiers. */
internal data class PlaybackErrorInfo(val code: Int, val exception: String, val frames: List<String>, val httpStatus: Int) {
    val category: String get() = when (code) {
        in 2000..2999 -> "network"
        in 3000..3999 -> "source"
        in 4000..4999 -> "decoder"
        in 5000..5999 -> "audio"
        in 6000..6999 -> "drm"
        else -> "other"
    }
    companion object {
        fun from(code: Int, error: Throwable, httpStatus: Int = 0): PlaybackErrorInfo {
            val causes = mutableListOf<Throwable>()
            var current: Throwable? = error
            repeat(9) {
                val next = current
                if (next != null && causes.none { it === next }) {
                    causes.add(next)
                    current = next.cause
                } else {
                    current = null
                }
            }
            val root = causes.last()
            val safeClass = Regex("(?:java|javax|android|androidx|kotlin|kotlinx|okhttp3|okio|com\\.bili\\.tv)\\.[A-Za-z0-9_.$]{1,130}")
            val type = root.javaClass.name.takeIf { safeClass.matches(it) } ?: "unknown"
            // Native codec exceptions can have an empty stack. Their wrappers still identify
            // the failing renderer. Keep the same namespace and six-frame privacy bounds.
            val candidates = causes.asReversed().asSequence().flatMap { it.stackTrace.asSequence() }.filter {
                safeClass.matches(it.className) && Regex("[A-Za-z0-9_$<>]{1,80}").matches(it.methodName)
            }.map { "${it.className}#${it.methodName}:${it.lineNumber.coerceIn(-1, 1_000_000)}" }
                .distinct().take(48).toList()
            val useful = candidates.filterNot { it.substringBefore('#') in dispatchClasses }
            val frames = useful.ifEmpty { candidates }.take(6)
            return PlaybackErrorInfo(code.coerceIn(0, 1_000_000), type, frames,
                httpStatus.takeIf { it in 100..599 } ?: 0)
        }
        private val dispatchClasses = setOf("android.os.Handler", "android.os.Looper", "android.os.HandlerThread",
            "java.util.concurrent.ThreadPoolExecutor", "java.util.concurrent.ThreadPoolExecutor\$Worker", "java.lang.Thread")
    }
}

/**
 * Only suppress pure transport errors (no upstream HTTP status) when Android explicitly reports
 * no active internet-capable network. Upstream HTTP responses and decoder/audio/source failures
 * are always retained.
 */
internal fun shouldSuppressOfflinePlaybackError(info: PlaybackErrorInfo, isDeviceOffline: Boolean): Boolean =
    isDeviceOffline && info.category == "network" && info.httpStatus == 0

/** Repeated callbacks are bounded even if a player repeatedly retries the same failure. */
internal class PlaybackErrorGate {
    private val last = mutableMapOf<String, Long>()
    private var accepted = 0
    fun claim(code: Int, exception: String, now: Long, httpStatus: Int = 0): Boolean {
        val key = "$code:$exception:$httpStatus"
        val previous = last[key]
        if (accepted >= 6 || previous != null && now >= previous && now - previous < 60_000L) return false
        accepted++
        last[key] = now
        return true
    }
}
