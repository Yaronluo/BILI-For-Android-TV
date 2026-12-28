package com.bili.tv.ui.screens

import android.content.Context
import androidx.core.content.edit
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import com.bili.tv.data.AccountLibraryRepository
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.PopularSection
import com.bili.tv.data.popularRankingCategories
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The app owns one loader outside its routes; isolated screen hosts can supply a local one. */
internal val LocalDashboardBannerPreloaded = staticCompositionLocalOf { false }

internal fun dashboardArtworkRequest(context: Context, cover: String, width: Int, height: Int): ImageRequest {
    val sized = if ((cover.contains("hdslb.com/") || cover.contains("biliimg.com/")) && !cover.contains('@'))
        "$cover@${width}w_90q.webp" else cover
    return ImageRequest.Builder(context).data(sized).size(width, height).crossfade(false).build()
}

/** Route changes never cancel this owner. Session changes and leaving the app composition do. */
@Composable
internal fun DashboardBannerPreloader(
    state: DashboardState, auth: BiliAuthStore, session: Int, library: AccountLibraryRepository,
    localHistory: List<VideoItem> = emptyList(), enabled: Boolean = true, sidebarInset: Int = 0,
) {
    val context = LocalContext.current
    val cookie = auth.cookie
    val mid = auth.currentMid
    val profile = if (cookie.isBlank()) "guest" else "account:$mid"
    val currentHistory by rememberUpdatedState(localHistory)
    val viewWidth = LocalView.current.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
    val density = LocalDensity.current
    val width = (viewWidth - with(density) { sidebarInset.dp.roundToPx() }).coerceAtLeast(1)
    val height = with(density) { 436.dp.roundToPx() }
    library.startSession(session, cookie)
    if (state.session != session) state.reset(session)
    LaunchedEffect(state, session, profile, cookie, enabled) {
        if (!enabled) return@LaunchedEffect
        var request: Job? = null
        var previousRevision = state.refreshToken
        var previousEntry = -1
        snapshotFlow { state.refreshToken to state.bannerEntryToken }.collect { (revision, entry) ->
            val manual = revision != previousRevision
            val genuineEntry = entry != previousEntry
            previousRevision = revision
            previousEntry = entry
            // Entry joins existing work; an explicit refresh replaces it, including image warming.
            if (request?.isActive == true) {
                if (!manual) return@collect
                request?.cancelAndJoin()
            }
            if (!dashboardBannerNeedsLoad(state.highlights.isNotEmpty(), state.bannerLoadFinished,
                    state.bannerProfile, profile, state.bannerFailedProfile, state.bannerFailedAtMs,
                    manual = manual, genuineEntry = genuineEntry)) return@collect
            request = launch {
                loadDashboardBanner(state, context, library, cookie, mid, session, currentHistory, width, height)
            }
        }
    }
}

private suspend fun loadDashboardBanner(
    state: DashboardState, context: Context, library: AccountLibraryRepository, cookie: String,
    mid: Long, session: Int, localHistory: List<VideoItem>, imageWidth: Int, imageHeight: Int,
) = coroutineScope {
    val prefs = context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
    val metadataStore = DashboardMetadataStore(context)
    val profile = if (cookie.isBlank()) "guest" else "account:$mid"
    suspend fun followed(type: Int): List<VideoItem> {
        val repository = if (type == 1) library.bangumi else library.drama
        repository.refresh(this, cookie, mid, session)
        val snapshot = repository.snapshot.first {
            it.sessionRevision == session && it.mid == mid && (!it.loading || it.videos.isNotEmpty())
        }
        snapshot.error?.let { error(it) }
        return snapshot.videos
    }
    var artwork = emptyList<VideoItem>()
    val bannerRequest = state.beginBannerLoad()
    // A background re-selection keeps the previous batch on screen; it is replaced on success.
    val backgroundReselection = state.highlights.isNotEmpty()
    val roundKey = "$profile:bannerRound"
    val round = prefs.getLong(roundKey, 0L) + 1L
    state.seasonMetadata.clear()
    try {
        state.seasonMetadata.putAll(metadataStore.read())
        val fetchedMetadata = java.util.concurrent.ConcurrentHashMap<Long, VideoItem>()
        val shownKey = "$profile:bannerShownRounds"
        val shownSeriesKey = "$profile:bannerShownSeriesRounds"
        val shown = dashboardShownHistory(prefs.getString(shownKey, null))
        val shownSeries = dashboardShownHistory(prefs.getString(shownSeriesKey, null))
        suspend fun catalog(type: Int, filters: Map<String, String> = emptyMap()): List<VideoItem> =
            dashboardCatalogSample(type, filters, round, profile.hashCode() xor type xor filters.hashCode()) { seasonType, page, values ->
                BiliApiClient.pgcIndexPage(seasonType, page, DASHBOARD_CATALOG_PAGE_SIZE, values, order = "-1")
            }
        val catalogGroups = mutableListOf<List<VideoItem>>()
        val rankingGroups = mutableListOf<List<VideoItem>>()
        val seasonArtwork = mutableMapOf<Long, String>()
        var preferenceHistory = localHistory
        var preferenceFollows = emptyList<VideoItem>()
        // Public catalogue discovery does not depend on account taste; start it immediately.
        val discoveryJobs = dashboardCatalogTypes.associateWith { type -> async {
            try {
                val conditions = BiliApiClient.pgcIndexConditions(type)
                val latest = conditions.orders.firstOrNull { order ->
                    listOf("最新", "更新", "开播", "上映", "上线", "上架").any { it in order.name }
                }
                val news = if (latest == null) emptyList() else try {
                    BiliApiClient.pgcIndexPage(type, 1, DASHBOARD_CATALOG_PAGE_SIZE,
                        order = latest.field, sort = latest.sort).videos
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
                conditions to news
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        } }
        kotlinx.coroutines.coroutineScope {
            suspend fun safely(load: suspend () -> List<VideoItem>): List<VideoItem> = try { load() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            val historyJob = async { if (cookie.isBlank()) emptyList() else safely { library.history.read { BiliApiClient.historyPage(cookie) }.items } }
            val followsJob = async {
                if (cookie.isBlank() || mid <= 0) emptyList() else {
                    val bangumi = async { safely { followed(1) } }
                    val drama = async { safely { followed(2) } }
                    bangumi.await() + drama.await()
                }
            }
            val jobs = dashboardCatalogTypes.map { type ->
                async {
                    try { catalog(type) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                }
            }
            val artworkJobs = popularRankingCategories.filter { it.seasonType > 0 }.map { category ->
                async {
                    val videos = safely { BiliApiClient.popularCatalog(PopularSection.Ranking, category = category).videos }
                    videos
                }
            }
            val artworkGroups = artworkJobs.map { it.await() }
            jobs.forEach { catalogGroups += it.await() }
            artworkGroups.flatten().filter { it.seasonLandscapeCoverUrl.isNotBlank() }
                .forEach { seasonArtwork[it.seasonId] = it.seasonLandscapeCoverUrl }
            // Rankings also supply candidates whose whole-season artwork is already known.
            // Rankings only fill the tail of the pool: they change once a day and repeat every launch.
            rankingGroups += artworkGroups
            preferenceHistory = (localHistory + historyJob.await()).sortedByDescending { it.watchedAt }.distinctBy { it.seasonId.takeIf { id -> id > 0 }?.toString() ?: it.id }
            preferenceFollows = followsJob.await()
        }
        val metadata = state.seasonMetadata
        suspend fun enrich(videos: List<VideoItem>): List<VideoItem> = kotlinx.coroutines.coroutineScope {
            val gate = Semaphore(DASHBOARD_ENRICH_CONCURRENCY)
            videos.map { original -> async {
                val video = original.copy(seasonLandscapeCoverUrl = seasonArtwork[original.seasonId].orEmpty()
                    .ifBlank { original.seasonLandscapeCoverUrl })
                metadata[video.seasonId]?.let { cached -> dashboardMergeMetadata(video, cached) } ?: gate.withPermit {
                    try {
                        val detail = dashboardPublicMetadata(BiliApiClient.videoDetail(video, cookie))
                        fetchedMetadata[video.seasonId] = detail
                        dashboardMergeMetadata(video, detail)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { video.copy(seasonLandscapeCoverUrl =
                        seasonArtwork[video.seasonId] ?: video.seasonLandscapeCoverUrl) }
                }
            } }.awaitAll().also { values -> values.forEach { metadata[it.seasonId] = dashboardPublicMetadata(it) } }
        }
        // Resolve a bounded set of real season genres; never infer taste from titles or VIP badges.
        val seeds = dashboardEffectiveHistory(preferenceHistory, System.currentTimeMillis() / 86_400_000).take(8) +
            preferenceFollows.filter { it.seasonType in setOf(1, 4) }.take(3) +
            preferenceFollows.filterNot { it.seasonType in setOf(1, 4) }.take(3)
        enrich(seeds.distinctBy { it.seasonId }.filter { it.genreTags.isEmpty() })
        fun resolved(items: List<VideoItem>) = items.map { video ->
            metadata[video.seasonId]?.let { dashboardMergeMetadata(video, it) } ?: video
        }
        val historySignals = resolved(preferenceHistory)
        val followSignals = resolved(preferenceFollows)
        val timely = mutableListOf<List<VideoItem>>()
        val preferred = kotlinx.coroutines.coroutineScope {
            dashboardCatalogTypes.map { type -> async {
                try {
                    val (conditions, news) = discoveryJobs.getValue(type).await()
                        ?: return@async emptyList<VideoItem>() to emptyList<VideoItem>()
                    val filter = dashboardCatalogGenreFilter(conditions, historySignals, followSignals, type)
                    val genre = if (filter == null) emptyList() else {
                        val (field, option) = filter
                        catalog(type, mapOf(field to option.keyword))
                    }
                    genre to news
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList<VideoItem>() to emptyList<VideoItem>() }
            } }.awaitAll().map { (taste, news) -> timely += news; taste }
        }
        val updates = followSignals.filter { dashboardHasUnwatchedUpdate(it, preferenceFollows) }
        val shortlist = dashboardWeightedBannerCandidates(buildList<DashboardCandidateSource> {
            // Taste-filtered shelves lead the round-robin; fixed rankings only fill the tail.
            preferred.forEach { add(DashboardCandidateSource(it, DASHBOARD_TASTE_SOURCE_WEIGHT)) }
            catalogGroups.forEach { add(DashboardCandidateSource(it, DASHBOARD_CATALOG_SOURCE_WEIGHT)) }
            timely.forEach { add(DashboardCandidateSource(it, DASHBOARD_TIMELY_SOURCE_WEIGHT)) }
            add(DashboardCandidateSource(updates, DASHBOARD_FOLLOW_SOURCE_WEIGHT))
            rankingGroups.forEach { add(DashboardCandidateSource(it, DASHBOARD_RANKING_SOURCE_WEIGHT)) }
        }, shown, shownSeries)
        val prepared = shortlist.map { video ->
            val artwork = video.copy(seasonLandscapeCoverUrl = seasonArtwork[video.seasonId].orEmpty()
                .ifBlank { video.seasonLandscapeCoverUrl })
            metadata[video.seasonId]?.let { dashboardMergeMetadata(artwork, it) } ?: artwork
        }
        var selections = dashboardResolveSelections(prepared, historySignals, followSignals, shown, round, shownSeries, ::enrich)
        if (selections.size < DASHBOARD_HIGHLIGHT_COUNT) {
            val reserves = (state.highlights + metadata.values.toList()).map(::dashboardPublicMetadata)
            selections = dashboardRecommendations(selections.map { it.video } + resolved(prepared) + reserves,
                historySignals, followSignals, shown, round, shownSeries = shownSeries)
        }
        val fresh = selections.map { it.video }
        currentCoroutineContext().ensureActive()
        val metadataSnapshot = fetchedMetadata.values.toList()
        launch { metadataStore.update(metadataSnapshot) }
        if (fresh.size == DASHBOARD_HIGHLIGHT_COUNT) {
            state.highlights = fresh
            state.highlightReasons = selections.associate { it.video.seasonId to it.reason }
            state.bannerIndex = 0
            state.bannerLoadedAt = System.currentTimeMillis()
            state.bannerSucceeded(profile)
            val updatedShown = (shown + fresh.associate { it.seasonId to round })
                .entries.sortedByDescending { it.value }.take(DASHBOARD_SHOWN_HISTORY_LIMIT)
            val updatedSeries = (shownSeries + fresh.mapNotNull { video ->
                if (video.pgcSeriesId > 0) video.pgcSeriesId to round else null
            }).entries.sortedByDescending { it.value }.take(DASHBOARD_SHOWN_HISTORY_LIMIT)
            prefs.edit { putLong(roundKey, round)
                putString(shownKey, updatedShown.joinToString(",") { "${it.key}:${it.value}" })
                putString(shownSeriesKey, updatedSeries.joinToString(",") { "${it.key}:${it.value}" }) }
            DiagnosticLogger.event("banner", "selected", mapOf("profile" to profile, "round" to round,
                "background" to backgroundReselection, "count" to fresh.size,
                "seasons" to fresh.joinToString(",") { it.seasonId.toString() },
                "series" to fresh.joinToString(",") { it.pgcSeriesId.toString() },
                "reasons" to fresh.joinToString(",") {
                    "${it.seasonId}:${state.highlightReasons[it.seasonId]?.let { r -> "${r.kind.name}/${r.seedSeasonId}/${r.matchedGenres.joinToString("+")}" } ?: "none"}"
                }))
        } else {
            state.bannerError = "暂未加载齐6张横幅，请稍后刷新重试"
            state.bannerFailed(profile)
            DiagnosticLogger.warning("banner", "empty", mapOf("profile" to profile, "round" to round,
                "background" to backgroundReselection))
        }
        state.bannerLoadFinished = true
        artwork = fresh
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        state.bannerError = e.message ?: "横幅加载失败，请重试"
        state.bannerFailed(profile)
        DiagnosticLogger.error("banner", "failed", e, mapOf("profile" to profile, "round" to round,
            "background" to backgroundReselection))
    }
    finally { state.finishBannerLoad(bannerRequest) }
    // Warm images after publishing data. Image failures never turn a usable selection into an error.
    val images = Semaphore(2)
    artwork.map { video -> async {
        images.withPermit {
            context.imageLoader.execute(dashboardArtworkRequest(context, video.seasonLandscapeCoverUrl, imageWidth, imageHeight))
        }
    } }.awaitAll()
}
