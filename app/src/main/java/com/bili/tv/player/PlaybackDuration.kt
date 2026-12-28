package com.bili.tv.player

import com.bili.tv.model.VideoItem

/**
 * Display the official duration of the resolved part, just as its card/episode entry does.
 * PlaybackTail supplies the short official tail only after all media renderers have ended.
 * Preview sources must never inherit a full episode's duration.
 */
internal fun playbackDisplayDurationMs(
    video: VideoItem,
    declaredDurationMs: Long,
    mediaDurationMs: Long,
    isPreview: Boolean = false,
): Long {
    // A preview's actual media range is authoritative even if an endpoint declares the full
    // episode length. Before the timeline is ready, the source declaration is only a fallback.
    if (isPreview) {
        return mediaDurationMs.takeIf { it > 0L } ?: declaredDurationMs.coerceAtLeast(0L)
    }
    // The selected playlist entry's text is fresh part metadata; numeric history fields
    // may have been carried over from an earlier playback checkpoint.
    val seconds = officialDurationTextSeconds(video.duration)
        ?: video.durationSeconds.takeIf { it > 0L && it <= Long.MAX_VALUE / 1000L }
    if (seconds != null) return seconds * 1000L
    return declaredDurationMs.takeIf { it > 0L } ?: mediaDurationMs.coerceAtLeast(0L)
}

private fun officialDurationTextSeconds(text: String): Long? {
    val parts = text.trim().split(':')
    if (parts.size !in 2..3) return null
    val numbers = parts.map { it.toLongOrNull() ?: return null }
    if (numbers.any { it < 0L } || numbers.last() !in 0L..59L) return null
    val seconds = if (numbers.size == 2) {
        if (numbers[0] > Long.MAX_VALUE / 60L) return null
        numbers[0] * 60L + numbers[1]
    } else {
        if (numbers[1] !in 0L..59L || numbers[0] > Long.MAX_VALUE / 3600L) return null
        numbers[0] * 3600L + numbers[1] * 60L + numbers[2]
    }
    return seconds.takeIf { it > 0L && it <= Long.MAX_VALUE / 1000L }
}
