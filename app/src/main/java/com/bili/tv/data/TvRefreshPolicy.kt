package com.bili.tv.data

/**
 * Refresh rules shared by TV pages.
 *
 * A page is refreshed on a genuine entry, account/session change, or explicit user retry. A
 * back-stack pop restores the previous page snapshot and does not turn an expired TTL into a
 * refresh. There is deliberately no idle timer: a TV screen should remain stable while the user
 * is browsing instead of replacing cards under the remote focus.
 */
internal const val TV_HOME_REFRESH_TTL_MS = 5 * 60_000L
internal const val TV_LIVE_REFRESH_TTL_MS = 45_000L
internal const val TV_DYNAMIC_REFRESH_TTL_MS = 90_000L
internal const val TV_SEARCH_HOT_REFRESH_TTL_MS = 5 * 60_000L
internal const val TV_SEARCH_RESULT_REFRESH_TTL_MS = 5 * 60_000L
internal const val TV_PGC_INDEX_REFRESH_TTL_MS = 10 * 60_000L
internal const val TV_CREATOR_REFRESH_TTL_MS = 5 * 60_000L
internal const val TV_FOLLOWED_CREATORS_REFRESH_TTL_MS = 5 * 60_000L

internal fun popularRefreshTtlMs(section: PopularSection): Long = when (section) {
    PopularSection.All -> TV_HOME_REFRESH_TTL_MS
    PopularSection.Ranking -> 10 * 60_000L
    PopularSection.Weekly, PopularSection.Precious -> 6 * 60 * 60_000L
}

internal fun shouldRefreshTvContent(
    lastSuccessfulAtMs: Long,
    nowMs: Long,
    ttlMs: Long,
): Boolean {
    require(ttlMs >= 0L) { "TV refresh TTL must not be negative" }
    if (lastSuccessfulAtMs <= 0L || nowMs < lastSuccessfulAtMs) return true
    return nowMs - lastSuccessfulAtMs >= ttlMs
}
