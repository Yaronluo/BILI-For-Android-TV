package com.bili.tv.ui.screens

import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlin.random.Random

// Anime index with area=-1 covers both imported anime and Chinese animation.
internal val dashboardCatalogTypes = listOf(1, 2, 5, 3, 7)
internal const val DASHBOARD_CATALOG_PAGE_SIZE = 20
/** Distinct deep shelves sampled per launch; the popular head only fills what they leave. */
internal const val DASHBOARD_CATALOG_SAMPLE_PAGES = 2
/** Resolve metadata for a wide first batch, so taste ranks the shelves instead of a popularity head. */
internal const val DASHBOARD_ENRICH_BATCH = 30
internal const val DASHBOARD_ENRICH_REFILL = 10
/** Parallel season-detail requests while resolving a batch; kept low to avoid rate limiting. */
internal const val DASHBOARD_ENRICH_CONCURRENCY = 6
/** Hard cap on resolved candidates per launch: every extra batch costs one round of detail requests. */
internal const val DASHBOARD_ENRICH_LIMIT = 80

/** Keep selection evidence through metadata resolution and publication. */
internal suspend fun dashboardResolveSelections(
    candidates: List<VideoItem>, history: List<VideoItem>, followed: List<VideoItem>,
    shown: Map<Long, Long>, round: Long,
    shownSeries: Map<Long, Long> = emptyMap(),
    enrich: suspend (List<VideoItem>) -> List<VideoItem>,
): List<DashboardBannerSelection> {
    val preferred = dashboardTasteHighlights(candidates, history, followed, shown, round, shownSeries = shownSeries)
    val families = dashboardPreferenceSignals(history, followed, System.currentTimeMillis() / 86_400_000)
        .map { dashboardMediaFamily(it.video.seasonType) }.toSet()
    val queue = (preferred + candidates.sortedBy { if (dashboardMediaFamily(it.seasonType) in families) 0 else 1 })
        .distinctBy { it.seasonId }
    val resolved = mutableListOf<VideoItem>()
    var offset = 0
    var result = emptyList<DashboardBannerSelection>()
    while (offset < queue.size && offset < DASHBOARD_ENRICH_LIMIT && result.size < DASHBOARD_HIGHLIGHT_COUNT) {
        val batch = queue.drop(offset).take(minOf(if (offset == 0) DASHBOARD_ENRICH_BATCH else DASHBOARD_ENRICH_REFILL,
            DASHBOARD_ENRICH_LIMIT - offset))
        resolved += enrich(batch)
        offset += batch.size
        result = dashboardRecommendations(resolved, history, followed, shown, round, shownSeries = shownSeries,
            allowSeriesFallback = false)
    }
    if (result.size == DASHBOARD_HIGHLIGHT_COUNT) return result
    // Detail failure must not discard real official covers already supplied by the
    // catalogue or public cache. Exhaust distinct works before relaxing franchise dedup.
    return dashboardRecommendations(resolved + queue, history, followed, shown, round, shownSeries = shownSeries)
}

/** Distinct deep shelves for one launch: consecutive launches must never open the same shelf. */
internal fun dashboardCatalogSamplePages(total: Int, round: Long, salt: Int, count: Int): List<Int> {
    val pages = ((total.toLong().coerceAtLeast(1) + DASHBOARD_CATALOG_PAGE_SIZE - 1) /
        DASHBOARD_CATALOG_PAGE_SIZE).toInt().coerceAtLeast(1)
    if (pages <= 1) return listOf(1)
    val random = Random(round xor salt.toLong().shl(32))
    val picked = linkedSetOf<Int>()
    val wanted = count.coerceIn(1, pages - 1)
    var attempts = 0
    while (picked.size < wanted && attempts < wanted * 8) {
        picked += random.nextInt(2, pages + 1)
        attempts++
    }
    return picked.toList()
}

/** Read uniformly sampled deep shelves first; the fixed popular head only fills the tail. */
internal suspend fun dashboardCatalogSample(
    seasonType: Int, filters: Map<String, String>, round: Long, salt: Int,
    load: suspend (Int, Int, Map<String, String>) -> BiliApiClient.PgcIndexResultPage,
): List<VideoItem> {
    val first = load(seasonType, 1, filters)
    val total = maxOf(first.total, first.videos.size + if (first.hasMore) DASHBOARD_CATALOG_PAGE_SIZE else 0)
    val sampled = dashboardCatalogSamplePages(total, round, salt, DASHBOARD_CATALOG_SAMPLE_PAGES).flatMap { page ->
        if (page == 1) emptyList() else try { load(seasonType, page, filters).videos }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
    }
    // Spread shortlisting across the sampled shelves, so the same head cannot crowd them out.
    return (0 until maxOf(sampled.size, first.videos.size)).flatMap { index ->
        listOfNotNull(sampled.getOrNull(index), first.videos.getOrNull(index))
    }.filter { it.seasonId > 0 }.distinctBy { it.seasonId }
}

internal fun dashboardCatalogGenreFilter(
    conditions: BiliApiClient.PgcIndexConditions, history: List<VideoItem>, followed: List<VideoItem>, seasonType: Int,
): Pair<String, BiliApiClient.PgcIndexOption>? {
    val weights = mutableMapOf<String, Double>()
    dashboardPreferenceSignals(history, followed, System.currentTimeMillis() / 86_400_000)
        .filter { dashboardMediaFamily(it.video.seasonType) == dashboardMediaFamily(seasonType) && dashboardMediaFamily(seasonType) > 0 }
        .forEach { (video, weight) ->
            val tags = dashboardTasteGenres(video)
            tags.forEach { weights[it] = (weights[it] ?: 0.0) + weight * dashboardGenreWeight(it) / tags.size }
        }
    val filter = conditions.filters.firstOrNull { it.field == "style_id" } ?: return null
    val option = filter.options.filter { it.keyword != "-1" && weights.containsKey(it.name.trim()) }
        .maxByOrNull { weights[it.name.trim()] ?: 0.0 } ?: return null
    return filter.field to option
}
