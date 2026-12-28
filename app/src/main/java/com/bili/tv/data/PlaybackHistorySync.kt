package com.bili.tv.data

import com.bili.tv.model.VideoItem
import com.bili.tv.model.usableBvid
import java.util.Locale

internal const val HISTORY_CLOUD_REFRESH_INTERVAL_MS = 60_000L

internal fun retainHistoryPartMetadata(fresh: VideoItem, existing: VideoItem): VideoItem =
    if (!fresh.isPgc && fresh.cid > 0 && fresh.cid == existing.cid) fresh.copy(
        archiveTitle = fresh.archiveTitle.ifBlank { existing.archiveTitle },
        partTitle = fresh.partTitle.ifBlank { existing.partTitle },
        partNumber = fresh.partNumber.takeIf { it > 0 } ?: existing.partNumber,
    ) else fresh

internal fun historyPartLabel(video: VideoItem): String {
    if (video.isPgc || video.partTitle.isBlank()) return ""
    return listOfNotNull(video.partNumber.takeIf { it > 0 }?.let { "P$it" }, video.partTitle)
        .joinToString(" · ")
}

/**
 * Returns whether a Mine tab's cloud snapshot is stale.
 *
 * The clock is checked when the tab is entered, selected again, or returned to from another
 * route. It is deliberately not a background timer: sitting on a tab does not start a request by
 * itself.
 */
internal fun shouldRefreshMineTab(
    lastCloudSyncAtMs: Long,
    nowMs: Long,
    intervalMs: Long = HISTORY_CLOUD_REFRESH_INTERVAL_MS,
): Boolean = shouldRefreshTvContent(
    lastSuccessfulAtMs = lastCloudSyncAtMs,
    nowMs = nowMs,
    ttlMs = intervalMs,
)

internal fun mergePlaybackIntoHistory(
    currentHistory: List<VideoItem>,
    video: VideoItem,
    positionMs: Long,
    durationMs: Long,
    finished: Boolean,
    watchedAtSeconds: Long = System.currentTimeMillis() / 1000L,
): List<VideoItem> {
    val existing = currentHistory.firstOrNull { sameHistoryVideo(it, video) }
    val base = existing ?: video
    val samePart = if (video.isPgc) video.epId == base.epId else video.cid == base.cid
    val durationSeconds = maxOf(
        durationMs.coerceAtLeast(0L) / 1000L,
        video.durationSeconds,
        if (samePart) base.durationSeconds else 0L,
    )
    val positionSeconds = positionMs.coerceAtLeast(0L) / 1000L
    val progressSeconds = when {
        finished && durationSeconds > 0L -> durationSeconds
        durationSeconds > 0L -> positionSeconds.coerceAtMost(durationSeconds)
        else -> positionSeconds
    }
    val updated = base.copy(
        title = if (video.isPgc || base.isPgc) {
            pgcHistoryTitle(base.title.ifBlank { video.title })
        } else {
            video.archiveTitle.ifBlank { video.title }.ifBlank { base.title }
        },
        subtitle = video.subtitle.ifBlank { base.subtitle },
        description = video.description.ifBlank { base.description },
        duration = video.duration.ifBlank { base.duration },
        category = "观看历史",
        coverUrl = video.coverUrl.ifBlank { base.coverUrl },
        bvid = video.bvid.ifBlank { base.bvid },
        aid = video.aid.takeIf { it > 0L } ?: base.aid,
        cid = video.cid.takeIf { it > 0L } ?: base.cid,
        epId = video.epId.takeIf { it > 0L } ?: base.epId,
        seasonId = video.seasonId.takeIf { it > 0L } ?: base.seasonId,
        seasonType = video.seasonType.takeIf { it > 0 } ?: base.seasonType,
        isPgc = video.isPgc || base.isPgc,
        authorId = video.authorId.takeIf { it > 0L } ?: base.authorId,
        authorAvatarUrl = video.authorAvatarUrl.ifBlank { base.authorAvatarUrl },
        watchedAt = watchedAtSeconds.coerceAtLeast(0L),
        progressSeconds = progressSeconds,
        durationSeconds = durationSeconds,
        historyKey = video.historyKey.ifBlank { base.historyKey },
        archiveTitle = video.archiveTitle.ifBlank { base.archiveTitle },
        partTitle = video.partTitle.ifBlank { if (samePart) base.partTitle else "" },
        partNumber = video.partNumber.takeIf { it > 0 } ?: if (samePart) base.partNumber else 0,
    )

    return buildList(currentHistory.size + if (existing == null) 1 else 0) {
        add(updated)
        collapsePlaybackHistoryInPlace(currentHistory).filterTo(this) { !sameHistoryVideo(it, video) }
    }
}

internal fun mergeFreshHistoryPage(
    currentHistory: List<VideoItem>,
    freshPage: List<VideoItem>,
): List<VideoItem> {
    if (freshPage.isEmpty()) return currentHistory

    val merged = collapsePlaybackHistory(currentHistory).toMutableList()
    freshPage.forEach { fresh ->
        val existingIndex = merged.indexOfFirst { sameHistoryVideo(it, fresh) }
        if (existingIndex < 0) {
            merged += fresh
        } else if (fresh.watchedAt >= merged[existingIndex].watchedAt) {
            merged[existingIndex] = retainHistoryPartMetadata(fresh, merged[existingIndex])
        }
    }
    return merged.sortedByDescending(VideoItem::watchedAt)
}

/**
 * 冻结保序版合并（历史方案B）：播放/刷新期间不改变任何已有条目的索引。
 * [mergePlaybackIntoHistoryFrozen] 对已有 identity 原位更新（进度/watchedAt 等照常合并），
 * 新 identity 只追加到末尾，绝不把更新条目挪到首位。
 */
internal fun mergePlaybackIntoHistoryFrozen(
    currentHistory: List<VideoItem>,
    video: VideoItem,
    positionMs: Long,
    durationMs: Long,
    finished: Boolean,
    watchedAtSeconds: Long = System.currentTimeMillis() / 1000L,
): List<VideoItem> {
    val normalized = collapsePlaybackHistoryInPlace(currentHistory)
    val existingIndex = normalized.indexOfFirst { sameHistoryVideo(it, video) }
    if (existingIndex < 0) {
        // 新 identity：沿用普通合并的字段合并逻辑，结果只追加到末尾。
        return normalized + mergePlaybackIntoHistory(
            currentHistory = emptyList(),
            video = video,
            positionMs = positionMs,
            durationMs = durationMs,
            finished = finished,
            watchedAtSeconds = watchedAtSeconds,
        )
    }
    val merged = mergePlaybackIntoHistory(
        currentHistory = listOf(normalized[existingIndex]),
        video = video,
        positionMs = positionMs,
        durationMs = durationMs,
        finished = finished,
        watchedAtSeconds = watchedAtSeconds,
    ).single()
    return buildList(normalized.size) {
        addAll(normalized.subList(0, existingIndex))
        add(merged)
        addAll(normalized.subList(existingIndex + 1, normalized.size))
    }
}

/**
 * 冻结保序版 fresh 合并（历史方案B）：已有 identity 原位更新（只取 fresh 中更新的记录，
 * 更旧的 fresh 记录不得覆盖本地播放进度），全新条目按 fresh 顺序去重后追加到末尾，
 * 绝不按 watchedAt 重排整个列表。
 */
internal fun mergeFreshHistoryPageFrozen(
    currentHistory: List<VideoItem>,
    freshPage: List<VideoItem>,
): List<VideoItem> {
    if (freshPage.isEmpty()) return currentHistory
    val updated = collapsePlaybackHistoryInPlace(currentHistory).toMutableList()
    freshPage.forEach { fresh ->
        val existingIndex = updated.indexOfFirst { sameHistoryVideo(it, fresh) }
        if (existingIndex >= 0) {
            val existing = updated[existingIndex]
            if (fresh.watchedAt >= existing.watchedAt) {
                updated[existingIndex] = retainHistoryPartMetadata(fresh, existing).copy(id = existing.id)
            }
        } else {
            // 重复的 fresh identity 会命中刚追加的条目并原位更新，天然按首次出现位置去重。
            updated.add(fresh)
        }
    }
    return updated
}

internal fun collapsePlaybackHistory(history: List<VideoItem>): List<VideoItem> = history
    .sortedByDescending(VideoItem::watchedAt)
    .fold(emptyList()) { result, item ->
        if (result.none { sameHistoryVideo(it, item) }) result + item else result
    }

/** Keeps the first card's position/focus identity while selecting its latest watched part. */
private fun collapsePlaybackHistoryInPlace(history: List<VideoItem>): List<VideoItem> {
    val result = mutableListOf<VideoItem>()
    history.forEach { item ->
        val index = result.indexOfFirst { sameHistoryVideo(it, item) }
        if (index < 0) {
            result += item
        } else if (item.watchedAt >= result[index].watchedAt) {
            result[index] = item.copy(id = result[index].id)
        }
    }
    return result
}

internal fun sameHistoryVideo(left: VideoItem, right: VideoItem): Boolean {
    if (left.isPgc != right.isPgc) return false
    if (left.isPgc) {
        val leftSeason = left.seasonId.takeIf { it > 0L }
        val rightSeason = right.seasonId.takeIf { it > 0L }
        if (leftSeason != null && rightSeason != null) return leftSeason == rightSeason

        val leftSeasonKey = left.historyKey.takeIf { it.startsWith("pgc-season:") }
        val rightSeasonKey = right.historyKey.takeIf { it.startsWith("pgc-season:") }
        if (leftSeasonKey != null && rightSeasonKey != null) return leftSeasonKey == rightSeasonKey

        // Older history payloads omit season_id. The normalized title is the only safe fallback
        // in that case; whenever the server provides season_id, the branch above keeps different
        // seasons with the same title separate.
        val leftTitle = pgcHistoryTitle(left.title).lowercase(Locale.ROOT)
        val rightTitle = pgcHistoryTitle(right.title).lowercase(Locale.ROOT)
        return leftTitle.isNotBlank() && leftTitle == rightTitle
    }

    val leftBvid = left.usableBvid
    val rightBvid = right.usableBvid
    if (leftBvid.isNotBlank() && rightBvid.isNotBlank()) {
        // Cloud archive history has one row per BV/AV, even for a multipart video.
        // cid selects the latest watched part; it must not create another history card.
        return leftBvid == rightBvid
    }
    if (left.aid > 0L && right.aid > 0L) {
        return left.aid == right.aid
    }
    return left.id == right.id
}

private fun pgcHistoryTitle(title: String): String = title.substringBefore(" · ").trim()
