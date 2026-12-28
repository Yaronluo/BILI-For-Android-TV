package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val SOURCE_MAX_AGE_MS = 15 * 60_000L
private const val EXPIRY_MARGIN_SECONDS = 60L

/** Check only when returning to the foreground; ordinary playback never polls for new URLs. */
internal fun playbackSourceNeedsRefresh(
    source: BiliApiClient.PlaybackSource,
    resolvedAtElapsedMs: Long,
    nowElapsedMs: Long,
    nowEpochMs: Long,
): Boolean {
    val deadlines = listOfNotNull(source.url, source.audioUrl).map { url ->
        url.toHttpUrlOrNull()?.queryParameter("deadline")?.toLongOrNull()?.takeIf { it > 0 }
    }
    if (deadlines.filterNotNull().any { it <= nowEpochMs / 1000 + EXPIRY_MARGIN_SECONDS }) return true
    // Some routes expose no expiry. Bound reuse of those addresses across foreground returns.
    return deadlines.any { it == null } && nowElapsedMs - resolvedAtElapsedMs >= SOURCE_MAX_AGE_MS
}
