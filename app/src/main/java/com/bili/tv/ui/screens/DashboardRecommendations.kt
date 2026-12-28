package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem

/** Imported and Chinese animation share a family; live-action catalogues do not. */
internal fun dashboardMediaFamily(type: Int): Int = when (type) {
    1, 4 -> 1
    2, 3, 5, 7 -> type
    else -> 0
}

internal fun dashboardFamilyLabel(family: Int): String = when (family) {
    1 -> "番剧"
    2 -> "电影"
    3 -> "纪录片"
    5 -> "电视剧"
    7 -> "综艺"
    else -> "作品"
}

internal fun dashboardTasteGenres(video: VideoItem): List<String> = video.genreTags.map(String::trim).distinct()
    .filterNot { it.isBlank() || it in setOf("漫画改", "漫改", "小说改", "轻小说改", "游戏改", "原创",
        "其他", "番剧", "国创", "动画", "动漫", "影视") }

/** Broad labels alone are insufficient evidence, even inside the same media family. */
internal fun dashboardGenreWeight(tag: String): Double = when (tag) {
    "运动", "日常", "社会", "人文", "热血", "励志", "情感" -> .2
    "搞笑", "喜剧", "校园", "恋爱", "战斗", "奇幻", "科幻", "悬疑" -> .6
    else -> 1.0
}

internal data class DashboardPreferenceSignal(val video: VideoItem, val weight: Double)

/** Progress is an interest proxy, not a claim about actual elapsed viewing time. */
internal fun dashboardEffectiveHistory(history: List<VideoItem>, nowDay: Long): List<VideoItem> = history
    .filter { v -> v.seasonId > 0 && (v.progressSeconds >= 180 ||
        (v.progressSeconds >= 30 && v.durationSeconds > 0 && v.progressSeconds.toDouble() / v.durationSeconds >= .2)) &&
        (v.watchedAt <= 0 || nowDay - v.watchedAt / 86_400 in -1..90) }
    .sortedByDescending { it.watchedAt }.distinctBy { it.seasonId }.take(20)

internal fun dashboardPreferenceSignals(history: List<VideoItem>, followed: List<VideoItem>, nowDay: Long): List<DashboardPreferenceSignal> {
    val recent = dashboardEffectiveHistory(history, nowDay)
    val signals = recent.map { v ->
        val age = (nowDay - v.watchedAt / 86_400).coerceAtLeast(0)
        DashboardPreferenceSignal(v, if (v.watchedAt <= 0) 1.5 else 6.0 / (1 + age / 14.0))
    } + followed.filter { it.seasonId > 0 }.distinctBy { it.seasonId }.take(20).map { v ->
        val known = history.filter { it.seasonId == v.seasonId && it.watchedAt > 0 && it.watchedAt / 86_400 <= nowDay + 1 }.maxOfOrNull { it.watchedAt }
        val age = known?.let { (nowDay - it / 86_400).coerceAtLeast(0) }
        DashboardPreferenceSignal(v, if (age == null) 2.5 else 3.0 / (1 + age / 30.0))
    }
    val combined = signals.filter { dashboardMediaFamily(it.video.seasonType) > 0 }
        .groupBy { it.video.seasonId }.map { (_, values) -> values.maxBy { it.weight } }
    val strongest = combined.maxOfOrNull { it.weight } ?: return emptyList()
    return combined.filter { it.weight >= strongest * .2 }
}

internal enum class DashboardHighlightReasonKind { Update, Series, Taste, Discovery }

internal data class DashboardHighlightReason(
    val kind: DashboardHighlightReasonKind, val label: String,
    val seedSeasonId: Long = 0, val matchedGenres: List<String> = emptyList(),
)

/** A reason is assigned when the seat is selected, never reconstructed from the final cards. */
internal data class DashboardBannerSelection(val video: VideoItem, val reason: DashboardHighlightReason)

internal fun dashboardHighlightReasonText(reason: DashboardHighlightReason?): String = when (reason?.kind) {
    DashboardHighlightReasonKind.Update -> "你在追的作品有新一集"
    DashboardHighlightReasonKind.Series -> "与「${reason.label}」同系列"
    DashboardHighlightReasonKind.Taste -> "共同题材：${reason.label}"
    DashboardHighlightReasonKind.Discovery -> "${reason.label}新发现"
    null -> ""
}

private data class DashboardMatch(val reason: DashboardHighlightReason, val strength: Double)

private fun dashboardMatch(video: VideoItem, signal: DashboardPreferenceSignal): DashboardMatch? {
    val other = signal.video
    if (video.seasonId == other.seasonId || dashboardMediaFamily(video.seasonType) == 0 ||
        dashboardMediaFamily(video.seasonType) != dashboardMediaFamily(other.seasonType)) return null
    if (video.pgcSeriesId > 0 && video.pgcSeriesId == other.pgcSeriesId) return DashboardMatch(
        DashboardHighlightReason(DashboardHighlightReasonKind.Series, other.title, other.seasonId), signal.weight * 1.2)
    val genres = dashboardTasteGenres(video)
    val seedGenres = dashboardTasteGenres(other)
    val shared = genres.filter { it in seedGenres }.sortedByDescending(::dashboardGenreWeight)
    val overlap = shared.sumOf(::dashboardGenreWeight)
    val total = genres.sumOf(::dashboardGenreWeight) + seedGenres.sumOf(::dashboardGenreWeight)
    val similarity = if (total > 0) 2 * overlap / total else 0.0
    if (overlap < 1.0 || similarity < .45) return null
    return DashboardMatch(DashboardHighlightReason(DashboardHighlightReasonKind.Taste,
        shared.take(3).joinToString("、"), other.seasonId, shared), similarity * signal.weight)
}

internal fun dashboardRecommendations(
    candidates: List<VideoItem>, history: List<VideoItem>, followed: List<VideoItem>,
    shownRounds: Map<Long, Long>, round: Long,
    nowDay: Long = System.currentTimeMillis() / 86_400_000,
    shownSeries: Map<Long, Long> = emptyMap(),
    allowSeriesFallback: Boolean = true,
): List<DashboardBannerSelection> {
    val pool = candidates.filter { it.seasonId > 0 && it.seasonLandscapeCoverUrl.isNotBlank() }.distinctBy { it.seasonId }
    val signals = dashboardPreferenceSignals(history, followed, nowDay)
    val families = signals.groupBy { dashboardMediaFamily(it.video.seasonType) }
        .mapValues { (_, values) -> values.sumOf { it.weight } }
    val primary = families.maxByOrNull { it.value }?.key
    val matches = pool.associate { v -> v.seasonId to signals.mapNotNull { dashboardMatch(v, it) }.maxByOrNull { it.strength } }
    val known = (dashboardEffectiveHistory(history, nowDay) + followed).map { it.seasonId }.toSet()
    fun popularity(v: VideoItem) = (v.rating.toDoubleOrNull() ?: 7.0).coerceIn(0.0, 10.0) / 10 * .7 +
        if (v.popularRank > 0) .3 / v.popularRank else 0.0
    fun exposure(v: VideoItem): Double {
        val last = maxOf(shownRounds[v.seasonId] ?: 0, dashboardSeriesRound(v, shownSeries))
        return if (last > 0 && round - last in 0..DASHBOARD_SHOWN_ROUNDS)
            .15 * (DASHBOARD_SHOWN_ROUNDS + 1 - (round - last)) / (DASHBOARD_SHOWN_ROUNDS + 1) else 0.0
    }
    val result = mutableListOf<DashboardBannerSelection>()
    fun remaining() = pool.filterNot { v -> result.any { dashboardWorkKey(it.video) == dashboardWorkKey(v) } }
    fun pick(count: Int, accept: (VideoItem) -> Boolean, rank: (VideoItem) -> Double,
        reason: (VideoItem) -> DashboardHighlightReason) {
        repeat(count) {
            if (result.size >= DASHBOARD_HIGHLIGHT_COUNT) return@repeat
            remaining().filter(accept).maxByOrNull(rank)?.let { result += DashboardBannerSelection(it, reason(it)) }
        }
    }
    val update: (VideoItem) -> Boolean = { dashboardHasUnwatchedUpdate(it, followed) }
    pick(DASHBOARD_TIMELY_SEATS, update, { popularity(it) - exposure(it) }) {
        DashboardHighlightReason(DashboardHighlightReasonKind.Update, "", it.seasonId)
    }
    val relevant: (VideoItem) -> Boolean = { it.seasonId !in known && matches[it.seasonId] != null }
    val rank: (VideoItem) -> Double = { (matches[it.seasonId]?.strength ?: 0.0) - exposure(it) + popularity(it) * .02 }
    pick(DASHBOARD_TASTE_SEATS, relevant, rank) { requireNotNull(matches[it.seasonId]).reason }
    // With no usable signals this is explicitly public discovery, balanced across media families.
    val discovery: (VideoItem) -> Boolean = { it.seasonId !in known &&
        (primary == null || dashboardMediaFamily(it.seasonType) == primary) }
    val discoveryRank: (VideoItem) -> Double = { v -> popularity(v) - exposure(v) -
        (if (primary == null) result.count { dashboardMediaFamily(it.video.seasonType) == dashboardMediaFamily(v.seasonType) } * .5 else 0.0) }
    pick(if (primary == null) DASHBOARD_HIGHLIGHT_COUNT else DASHBOARD_EXPLORATION_SEATS,
        discovery, discoveryRank) { DashboardHighlightReason(DashboardHighlightReasonKind.Discovery,
            dashboardFamilyLabel(dashboardMediaFamily(it.seasonType))) }
    // Keep useful matches ahead of the extra discovery seats used to guarantee six.
    pick(DASHBOARD_HIGHLIGHT_COUNT, relevant, rank) { requireNotNull(matches[it.seasonId]).reason }
    fun discoveryReason(video: VideoItem) = DashboardHighlightReason(DashboardHighlightReasonKind.Discovery,
        dashboardFamilyLabel(dashboardMediaFamily(video.seasonType)))
    pick(DASHBOARD_HIGHLIGHT_COUNT, discovery, discoveryRank, ::discoveryReason)
    pick(DASHBOARD_HIGHLIGHT_COUNT, { it.seasonId !in known }, discoveryRank, ::discoveryReason)
    pick(DASHBOARD_HIGHLIGHT_COUNT, { true }, discoveryRank, ::discoveryReason)
    if (allowSeriesFallback && result.size < DASHBOARD_HIGHLIGHT_COUNT) {
        // Only after distinct franchises are exhausted, allow different seasons of one
        // franchise. A season ID is never repeated, and fallback never invents a taste match.
        pool.filter { v -> result.none { it.video.seasonId == v.seasonId } }
            .sortedWith(compareByDescending<VideoItem> {
                primary != null && dashboardMediaFamily(it.seasonType) == primary
            }.thenByDescending(discoveryRank))
            .take(DASHBOARD_HIGHLIGHT_COUNT - result.size)
            .forEach { result += DashboardBannerSelection(it, discoveryReason(it)) }
    }
    return result
}

internal fun dashboardTasteHighlights(
    candidates: List<VideoItem>, history: List<VideoItem>, followed: List<VideoItem>,
    shownRounds: Map<Long, Long>, round: Long,
    nowDay: Long = System.currentTimeMillis() / 86_400_000,
    shownSeries: Map<Long, Long> = emptyMap(),
): List<VideoItem> = dashboardRecommendations(candidates, history, followed, shownRounds, round, nowDay, shownSeries).map { it.video }
