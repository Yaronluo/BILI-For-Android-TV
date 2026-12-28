package com.bili.tv.ui.screens

import com.bili.tv.ui.components.rememberRequestCoverFrame
import androidx.core.content.edit

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import com.bili.tv.data.*
import com.bili.tv.model.VideoItem
import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FollowedCreator
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first

internal enum class DashboardRail(val title: String) {
    Continue("继续播放"), Bangumi("我的追番"), Drama("我的追剧"), Later("稍后再看"), Creators("最爱的UP主"), Favorites("收藏夹")
}

internal data class DashboardLayout(
    val order: List<DashboardRail> = DashboardRail.entries.toList(),
    val hidden: Set<DashboardRail> = DashboardRail.entries.toSet(),
    val banner: Boolean = true,
)

internal fun dashboardLayout(order: String?, hidden: Set<String>?, banner: Boolean): DashboardLayout {
    val saved = order.orEmpty().split(',').mapNotNull { name -> DashboardRail.entries.find { it.name == name } }.distinct()
    return DashboardLayout(saved + DashboardRail.entries.filterNot { it in saved },
        hidden?.let { values -> DashboardRail.entries.filter { it.name in values }.toSet() }
            ?: DashboardRail.entries.toSet(), banner)
}

internal fun continueWatching(videos: List<VideoItem>, previous: List<VideoItem> = emptyList()): List<VideoItem> = collapsePlaybackHistory(videos)
    .filter { it.liveRoomId == 0L && it.progressSeconds > 0 &&
        (it.durationSeconds <= 0 || it.progressSeconds < it.durationSeconds - 5) }
    .take(20)
    .map { video ->
        // Playback resolves archive cards into part/episode ids. Keep the dashboard's
        // existing lazy-item and focus identity while accepting the latest playback fields.
        previous.firstOrNull { sameHistoryVideo(it, video) }?.let { video.copy(id = it.id) } ?: video
    }

internal fun dashboardRetainedOrder(previous: List<VideoItem>, fresh: List<VideoItem>): List<VideoItem> {
    val byId = fresh.associateBy { it.id }
    val ids = previous.map { it.id }.toSet()
    return previous.mapNotNull { byId[it.id] } + fresh.filterNot { it.id in ids }
}

internal fun dashboardShownHistory(encoded: String?): Map<Long, Long> = encoded.orEmpty().split(',')
    .mapNotNull { entry ->
        val parts = entry.split(':')
        val id = parts.getOrNull(0)?.toLongOrNull()
        val time = parts.getOrNull(1)?.toLongOrNull()
        if (parts.size == 2 && id != null && id > 0 && time != null && time > 0) id to time else null
    }.toMap()

internal const val DASHBOARD_HIGHLIGHT_COUNT = 6
/** Six seats: four evidence-backed works, one followed update, one same-family discovery. */
internal const val DASHBOARD_TASTE_SEATS = 4
internal const val DASHBOARD_EXPLORATION_SEATS = 1
internal const val DASHBOARD_TIMELY_SEATS = 1
/** Recent season/series exposure receives a soft penalty for this many selections. */
internal const val DASHBOARD_SHOWN_ROUNDS = 6
/** Past exposures remembered per profile; must stay far above rounds x seats. */
internal const val DASHBOARD_SHOWN_HISTORY_LIMIT = 400
internal fun dashboardBannerShouldRefresh(hasContent: Boolean, loadFinished: Boolean): Boolean =
    !hasContent && !loadFinished

/** The displayed batch was selected for another profile: re-select in the background while the
 *  previous batch stays on screen, and replace it only when the new batch is ready. */
internal fun dashboardBannerProfileStale(selectionProfile: String?, currentProfile: String): Boolean =
    selectionProfile != null && selectionProfile != currentProfile

internal const val DASHBOARD_BANNER_RETRY_MS = 60_000L

/** Successful batches stay fixed. Failed attempts retry only on entry after a cooldown or manually. */
internal fun dashboardBannerNeedsLoad(hasContent: Boolean, loadFinished: Boolean,
    selectionProfile: String?, currentProfile: String,
    failedProfile: String? = null, failedAtMs: Long = 0L,
    manual: Boolean = false, genuineEntry: Boolean = false,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    if (manual) return true
    val needsLoad = dashboardBannerShouldRefresh(hasContent, loadFinished) ||
        dashboardBannerProfileStale(selectionProfile, currentProfile) ||
        (!hasContent && failedProfile != null)
    if (!needsLoad) return false
    if (failedProfile != currentProfile) return true
    return manual || (genuineEntry &&
        (nowMs < failedAtMs || nowMs - failedAtMs >= DASHBOARD_BANNER_RETRY_MS))
}

/** Tracks the initial request batch independently of visible/interactable content. */
internal class DashboardLoadBatch(val waitForPage: Boolean, signedIn: Boolean, banner: Boolean,
    rails: Set<DashboardRail> = DashboardRail.entries.toSet()) {
    var pending by mutableStateOf(if (waitForPage) buildSet {
        if (banner) add("banner")
        if (signedIn) addAll(rails.map { it.name })
    } else emptySet())
        private set
    fun complete(key: String) { pending = pending - key }
}

internal fun dashboardWorkKey(v: VideoItem): String =
    if (v.pgcSeriesId > 0) "series:${v.pgcSeriesId}" else "season:${v.seasonId}"

/** Preserve every source's chance to reach metadata resolution, with fresh pages first. */
internal const val DASHBOARD_SHORTLIST_SIZE = 120
/** Draws per round-robin cycle. Taste-filtered shelves lead; fixed rankings only fill the tail. */
internal const val DASHBOARD_TASTE_SOURCE_WEIGHT = 3
internal const val DASHBOARD_CATALOG_SOURCE_WEIGHT = 2
internal const val DASHBOARD_TIMELY_SOURCE_WEIGHT = 2
internal const val DASHBOARD_RANKING_SOURCE_WEIGHT = 1
internal const val DASHBOARD_FOLLOW_SOURCE_WEIGHT = 1

/** One candidate shelf plus how many draws it gets in every round-robin cycle. */
internal data class DashboardCandidateSource(val videos: List<VideoItem>, val weight: Int = 1)

/** Weighted round-robin across shelves: no single fixed ranking can own the shortlist. */
internal fun dashboardWeightedBannerCandidates(sources: List<DashboardCandidateSource>, shown: Map<Long, Long>,
    shownSeries: Map<Long, Long> = emptyMap(),
): List<VideoItem> {
    // Fresh shelves lead every queue; a series id is known for works resolved within the metadata TTL.
    val queues = sources.map { source -> source.videos.sortedBy { video ->
        maxOf(shown[video.seasonId] ?: 0L, dashboardSeriesRound(video, shownSeries))
    } }
    val cycle = sources.indices.flatMap { index -> List(sources[index].weight.coerceAtLeast(1)) { index } }
    val cursors = IntArray(sources.size)
    val picked = LinkedHashMap<Long, VideoItem>()
    var progressed = true
    while (picked.size < DASHBOARD_SHORTLIST_SIZE && progressed) {
        progressed = false
        for (index in cycle) {
            while (cursors[index] < queues[index].size) {
                val video = queues[index][cursors[index]++]
                // Index cards can lack a horizontal cover until their season detail is resolved.
                if (video.seasonId <= 0) continue
                if (picked.containsKey(video.seasonId)) continue
                picked[video.seasonId] = video
                progressed = true
                break
            }
            if (picked.size >= DASHBOARD_SHORTLIST_SIZE) break
        }
    }
    return picked.values.toList()
}

private fun dashboardEpisodeNumber(text: String): Int? =
    Regex("(?:第|至|全)?\\s*(\\d+)\\s*[话集期]").find(text)?.groupValues?.get(1)?.toIntOrNull()
        ?: text.trim().toIntOrNull()

internal fun dashboardHasUnwatchedUpdate(v: VideoItem, followed: List<VideoItem>): Boolean {
    val saved = followed.firstOrNull { it.seasonId == v.seasonId } ?: return false
    val watched = dashboardEpisodeNumber(saved.watchedEpisodeLabel) ?: return false
    val latest = dashboardEpisodeNumber(v.seasonEpisodeText) ?: return false
    return v.seasonEpisodeText.contains("更新") && latest > watched
}

/** Round a series was last exposed, so one franchise cannot rotate through its seasons and dubs. */
internal fun dashboardSeriesRound(video: VideoItem, shownSeries: Map<Long, Long>): Long =
    if (video.pgcSeriesId > 0) shownSeries[video.pgcSeriesId] ?: 0L else 0L

internal fun dashboardEpisodeText(video: VideoItem): String = when {
    video.seasonType == 2 -> ""
    Regex("\\d+\\s*[话集期]").containsMatchIn(video.seasonEpisodeText) -> video.seasonEpisodeText
    video.seasonEpisodeText.isNotBlank() && video.episodeCount > 0 ->
        "${video.episodeCount}${if (video.seasonType == 1 || video.seasonType == 4) "话" else "集"}  ·  ${video.seasonEpisodeText}"
    video.seasonEpisodeText.isNotBlank() -> video.seasonEpisodeText
    video.episodeCount > 0 -> "${video.episodeCount}${if (video.seasonType == 1 || video.seasonType == 4) "话" else "集"}"
    else -> ""
}

@Stable
internal class DashboardState {
    val localUpdates = DashboardLocalUpdates()
    private var latestLocalHistory = emptyList<VideoItem>()
    private val playedSeasons = mutableMapOf<DashboardRail, Long>()
    private var entryPlayedSeasons = emptyMap<DashboardRail, Long>()
    var tabEntryActivationSequence: Long? = null
        private set
    fun markTabEntry(sequence: Long) { tabEntryActivationSequence = sequence }
    var selectedCreatorIds: List<Long>? = null
    var selectedFolderIds: List<Long> = emptyList()

    fun enter() {
        val history = rails[DashboardRail.Continue].orEmpty()
        if (latestLocalHistory.isNotEmpty()) rails = rails + (DashboardRail.Continue to
            continuePreview(history))
        entryPlayedSeasons = playedSeasons.toMap()
        playedSeasons.forEach { (rail, seasonId) ->
            val videos = rails[rail].orEmpty()
            rails = rails + (rail to (videos.filter { it.seasonId == seasonId } + videos.filterNot { it.seasonId == seasonId }))
        }
        playedSeasons.clear()
    }

    fun continuePreview(videos: List<VideoItem>): List<VideoItem> =
        continueWatching(latestLocalHistory + videos, rails[DashboardRail.Continue].orEmpty())

    fun entryOrder(rail: DashboardRail, videos: List<VideoItem>): List<VideoItem> {
        val seasonId = entryPlayedSeasons[rail] ?: return videos
        return videos.filter { it.seasonId == seasonId } + videos.filterNot { it.seasonId == seasonId }
    }

    fun localMembership(rail: DashboardRail, video: VideoItem, included: Boolean, revision: Int) {
        if (session != revision) return
        localUpdates.membership(rail, video, included)
        val previous = rails[rail].orEmpty()
        rails = rails + (rail to dashboardRetainedOrder(previous, localUpdates.videos(rail, previous)))
    }

    fun localFavorite(video: VideoItem, previous: Set<Long>, selected: Set<Long>, revision: Int) {
        if (session != revision) return
        localUpdates.favorite(video, previous, selected, favoriteFolders)
        favoriteFolders = localUpdates.folders(favoriteFolders)
        rails = rails + (DashboardRail.Favorites to dashboardChosenFolders(favoriteFolders, selectedFolderIds).map(::dashboardFolderVideo))
    }
    var refreshToken by mutableIntStateOf(0)
    var session = -1
    val railSuccessfulAt = mutableMapOf<DashboardRail, Long>()
    var pendingRails by mutableStateOf<Set<DashboardRail>>(emptySet())
    private val dirtyVersions = mutableMapOf<DashboardRail, Int>()
    var invalidationToken by mutableIntStateOf(0)
    var requestedRevision = 0
    var wasActive = false
    var lastActivationSequence = -1L
    var updatesPending = true
    val uploadMutex = kotlinx.coroutines.sync.Mutex()
    var updatesToken by mutableIntStateOf(0)
    var updatesHandledCreatorToken = -1
    var updatesHandledRevision = -1
    fun invalidate(rail: DashboardRail) {
        dirtyVersions[rail] = (dirtyVersions[rail] ?: 0) + 1
        if (rail == DashboardRail.Creators) requestUploadCheck()
        invalidationToken++
    }
    fun dirtyVersion(rail: DashboardRail) = dirtyVersions[rail]
    fun refreshed(rail: DashboardRail, version: Int?) {
        railSuccessfulAt[rail] = System.currentTimeMillis()
        if (dirtyVersions[rail] == version) {
            dirtyVersions.remove(rail)
            pendingRails = pendingRails - rail
        }
    }
    fun failed(rail: DashboardRail) {
        if (rail !in railSuccessfulAt) railSuccessfulAt[rail] = 0L
        pendingRails = pendingRails - rail
    }
    fun requestUploadCheck() { updatesPending = true; updatesToken++ }
    fun recordLocalPlayback(video: VideoItem, positionMs: Long, durationMs: Long, finished: Boolean, revision: Int) {
        if (session != revision) return
        val previous = rails[DashboardRail.Continue].orEmpty()
        val merged = continueWatching(mergePlaybackIntoHistory(previous, video, positionMs, durationMs, finished), previous)
        latestLocalHistory = mergePlaybackIntoHistory(latestLocalHistory, video, positionMs, durationMs, finished).take(20)
        if (video.isPgc && video.seasonId > 0) {
            val rail = if (video.seasonType in setOf(1, 4)) DashboardRail.Bangumi else DashboardRail.Drama
            playedSeasons[rail] = video.seasonId
        }
        rails = rails + (DashboardRail.Continue to dashboardRetainedOrder(previous, merged))
        // The local checkpoint is already visible. Cloud reconciliation follows its acknowledgement.
    }
    var highlights by mutableStateOf<List<VideoItem>>(emptyList())
    /** Why each seated work is shown; only reasons backed by a real signal are stored. */
    var highlightReasons by mutableStateOf<Map<Long, DashboardHighlightReason>>(emptyMap())
    var rails by mutableStateOf<Map<DashboardRail, List<VideoItem>>>(emptyMap())
    var errors by mutableStateOf<Map<DashboardRail, String>>(emptyMap())
    var loading by mutableStateOf<Set<DashboardRail>>(emptySet())
    var bannerError by mutableStateOf<String?>(null)
    private var bannerRequest by mutableStateOf<Any?>(null)
    val bannerLoading get() = bannerRequest != null
    // An empty first frame or a cancelled request is still waiting, not a failed attempt.
    val bannerRetryVisible get() = !bannerLoading && bannerError != null
    fun beginBannerLoad(): Any = Any().also { request ->
        bannerRequest = request
        bannerError = null
    }
    fun finishBannerLoad(request: Any) {
        // A cancelled effect can finish after its replacement has already started.
        if (bannerRequest === request) bannerRequest = null
    }
    var pageLoaded = false
    var pageRevision = -1
    var bannerLoadedAt = 0L
    var bannerEntryToken by mutableIntStateOf(0)
    // Lives with the application HomeScreenState, independently of route/account refreshes.
    var bannerLoadFinished = false
    /** Owner of the last successful batch; a failed attempt must not transfer its ownership. */
    var bannerProfile: String? = null
    var bannerFailedProfile: String? = null
    var bannerFailedAtMs = 0L
    fun bannerSucceeded(profile: String) {
        bannerProfile = profile
        bannerLoadFinished = true
        bannerFailedProfile = null
        bannerFailedAtMs = 0L
    }
    fun bannerFailed(profile: String, nowMs: Long = System.currentTimeMillis()) {
        bannerLoadFinished = true
        bannerFailedProfile = profile
        bannerFailedAtMs = nowMs
    }
    val seasonMetadata = java.util.concurrent.ConcurrentHashMap<Long, VideoItem>()
    var favoriteFolders by mutableStateOf<List<FavoriteFolder>>(emptyList())
    var followedCreators by mutableStateOf<List<FollowedCreator>>(emptyList())
    var creatorUploads by mutableStateOf<Map<Long, Long>>(emptyMap())
    var creatorSeen by mutableStateOf<Map<Long, Long>>(emptyMap())
    var creatorRefreshToken by mutableIntStateOf(0)
    var creatorFollowsLoadedAt = 0L
    var creatorLoadedRevision = -1
    fun creatorFollowsChanged(mid: Long, following: Boolean, creator: FollowedCreator? = null) {
        val value = creator ?: followedCreators.firstOrNull { it.mid == mid } ?: FollowedCreator(mid, "", "")
        if (!following || value.name.isNotBlank()) localUpdates.creator(value, following)
        followedCreators = localUpdates.creators(followedCreators)
        rails = rails + (DashboardRail.Creators to dashboardRetainedOrder(rails[DashboardRail.Creators].orEmpty(),
            dashboardChosenCreators(followedCreators, selectedCreatorIds).map(::dashboardCreatorVideo)))
        creatorFollowsLoadedAt = 0L
        creatorRefreshToken++
        invalidate(DashboardRail.Creators)
    }
    var bannerIndex by mutableIntStateOf(0)
    var selectedKey: String? = null
    var preferredColumn = .1f
    var columnIndex = 0
    var columnOffset = 0
    val rowPositions = mutableMapOf<DashboardRail, Pair<Int, Int>>()
    fun reset(revision: Int) {
        session = revision
        localUpdates.clear(); latestLocalHistory = emptyList(); playedSeasons.clear(); entryPlayedSeasons = emptyMap()
        tabEntryActivationSequence = null
        selectedCreatorIds = null; selectedFolderIds = emptyList()
        railSuccessfulAt.clear(); dirtyVersions.clear(); pendingRails = emptySet(); requestedRevision = refreshToken
        wasActive = false; lastActivationSequence = -1L
        updatesPending = true; updatesHandledCreatorToken = -1; updatesHandledRevision = -1
        pageLoaded = false
        pageRevision = -1
        bannerRequest = null
        highlightReasons = emptyMap()
        // bannerProfile intentionally survives: it is how the new profile detects a stale batch.
        // Public artwork stays for this launch; never retain the previous account's progress.
        highlights = highlights.map { it.copy(watchedAt = 0, progressSeconds = 0,
            watchedEpisodeLabel = "", watchProgressResolved = false, historyKey = "") }
        rails = emptyMap(); errors = emptyMap(); loading = emptySet()
        selectedKey = null
        preferredColumn = .1f; columnIndex = 0; columnOffset = 0; rowPositions.clear(); seasonMetadata.clear()
        favoriteFolders = emptyList(); followedCreators = emptyList(); creatorUploads = emptyMap(); creatorSeen = emptyMap(); creatorFollowsLoadedAt = 0L; creatorLoadedRevision = -1
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonalDashboard(
    state: DashboardState, focus: HomeTabFocusState, auth: BiliAuthStore, session: Int,
    pgc: PgcPlaybackState, top: FocusRequester, navigation: FocusRequester?,
    open: (VideoItem) -> Unit, play: (VideoItem) -> Unit, detail: (VideoItem) -> Unit,
    localHistory: List<VideoItem> = emptyList(),
    onOpenCreator: (FollowedCreator) -> Unit = {},
    onOpenFavorites: (FavoriteFolder) -> Unit = {},
    onLoginClick: () -> Unit = {},
    railPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val active = LocalRouteActive.current
    val activation = LocalRouteActivation.current
    val scope = rememberCoroutineScope()
    val library = LocalAccountLibrary.current ?: remember { pgc.accountLibrary }
    library.startSession(session, auth.cookie)
    // Reset before composing the first frame of a different account.
    if (state.session != session) state.reset(session)
    // Switching Home tabs does not create a new route activation. An explicit Main
    // tab entry ends the previous player-return freeze for this activation only.
    val refreshOnEntry = activation.shouldRefreshStaleContent || state.tabEntryActivationSequence == activation.sequence
    DisposableEffect(state) { onDispose { state.wasActive = false } }
    val prefs = remember { context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE) }
    val profile = if (auth.cookie.isBlank()) "guest" else "account:${auth.currentMid}"
    var layout by remember(profile) { mutableStateOf(dashboardLayout(
        prefs.getString("$profile:order", null), prefs.getStringSet("$profile:hidden", null),
        prefs.getBoolean("$profile:banner", true))) }
    var editing by remember { mutableStateOf(false) }
    var pickingCreators by remember(profile) { mutableStateOf(false) }
    var creatorSelection by remember(profile) { mutableStateOf(prefs.getString("$profile:creators", null)?.let(::dashboardCreatorIds)) }
    val pickerRequester = remember { FocusRequester() }
    var pickerFocused by remember { mutableStateOf(false) }
    val editRequester = remember { FocusRequester() }
    val favoritesRequester = remember { FocusRequester() }
    var favoritesFocused by remember { mutableStateOf(false) }
    var pickingFavorites by remember(profile) { mutableStateOf(false) }
    val loginRequester = remember { FocusRequester() }
    var loginPromptFocused by remember { mutableStateOf(false) }
    var favoriteSelection by remember(profile) { mutableStateOf(dashboardCreatorIds(prefs.getString("$profile:folders", "").orEmpty())) }
    SideEffect { state.selectedCreatorIds = creatorSelection; state.selectedFolderIds = favoriteSelection }
    val heroRequester = remember { FocusRequester() }
    val column = rememberLazyListState(state.columnIndex, state.columnOffset)
    val viewportAtTop = !column.canScrollBackward
    SideEffect { focus.viewportAtTop = viewportAtTop }
    LaunchedEffect(focus.selectedTabIsFocused) {
        if (focus.selectedTabIsFocused) column.scrollToItem(0)
    }
    val targets = remember(session) { mutableMapOf<String, FocusRequester>() }
    DisposableEffect(loginRequester, auth.cookie) {
        if (auth.cookie.isBlank()) targets["login"] = loginRequester
        onDispose { targets.remove("login") }
    }
    var heroFocused by remember { mutableStateOf(false) }
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val dashboardBringIntoViewSpec = remember(defaultBringIntoViewSpec) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (heroFocused) 0f else defaultBringIntoViewSpec.calculateScrollDistance(offset, size, containerSize)
        }
    }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var removedFocusKey by remember(session) { mutableStateOf<String?>(null) }
    var removedFocusColumn by remember(session) { mutableFloatStateOf(.1f) }
    var editFocused by remember { mutableStateOf(false) }
    val cookie = auth.cookie
    val revision = state.refreshToken
    val (refreshPlan, forceRefresh, _) = remember(active, session, revision, activation.sequence, state.invalidationToken) {
        val manual = revision != state.requestedRevision
        val genuineEntry = active && (!state.wasActive || state.lastActivationSequence != activation.sequence)
        if ((genuineEntry || manual) && refreshOnEntry) state.enter()
        if (genuineEntry && refreshOnEntry) state.bannerEntryToken++
        state.wasActive = active
        if (active) state.lastActivationSequence = activation.sequence
        if (active) state.requestedRevision = revision
        val plan = if (!active || cookie.isBlank()) emptyMap() else DashboardRail.entries.filter { rail ->
            dashboardRailNeedsRefresh(state.railSuccessfulAt[rail] ?: 0L.takeIf { state.pageLoaded },
                genuineEntry && refreshOnEntry, manual, state.dirtyVersion(rail) != null) || rail in state.pendingRails
        }.associateWith { state.dirtyVersion(it) }.also { state.pendingRails = it.keys }
        Triple(plan, manual, genuineEntry && refreshOnEntry)
    }
    val loadBatch = remember(session, revision, activation.sequence, refreshPlan) {
        DashboardLoadBatch(!state.pageLoaded,
            cookie.isNotBlank(), layout.banner &&
                dashboardBannerShouldRefresh(state.highlights.isNotEmpty(), state.bannerLoadFinished), refreshPlan.keys)
    }
    // Completion is bookkeeping only; slow rails and images never gate the page.
    val pageLoading = loadBatch.pending.isNotEmpty()
    SideEffect { if (active && !pageLoading) { state.pageLoaded = true; state.pageRevision = revision } }
    val historyLoad = remember(session, revision, activation.sequence, state.invalidationToken) {
        scope.async(start = CoroutineStart.LAZY) { runCatching {
            library.history.read(force = (state.pageLoaded && forceRefresh) || state.dirtyVersion(DashboardRail.Continue) != null) {
                BiliApiClient.historyPage(auth.cookie)
            }.items
        } }
    }
    val followedLoads = remember(session, revision, activation.sequence, state.invalidationToken) {
        listOf(1, 2).associateWith { type -> scope.async(start = CoroutineStart.LAZY) { runCatching {
            val mid = auth.currentMid.takeIf { it > 0 } ?: BiliApiClient.account(auth.cookie)?.mid ?: error("请重新登录")
            val repository = if (type == 1) library.bangumi else library.drama
            val rail = if (type == 1) DashboardRail.Bangumi else DashboardRail.Drama
            repository.refresh(pgc.followedBangumiScope ?: scope, auth.cookie, mid, session,
                force = (state.pageLoaded && forceRefresh) || state.dirtyVersion(rail) != null)
            val snapshot = repository.snapshot.first {
                it.sessionRevision == session && it.mid == mid && (!it.loading || it.videos.isNotEmpty())
            }
            snapshot.error?.let { error(it) }
            snapshot.videos
        } } }
    }
    DisposableEffect(historyLoad, followedLoads) {
        onDispose { historyLoad.cancel(); followedLoads.values.forEach { it.cancel() } }
    }
    LaunchedEffect(session, localHistory) {
        if (localHistory.isNotEmpty()) {
            val previous = state.rails[DashboardRail.Continue].orEmpty()
            val fresh = state.continuePreview(localHistory + previous)
            state.rails = state.rails + (DashboardRail.Continue to
                if (focus.restoreVideoFocus || !refreshOnEntry) dashboardRetainedOrder(previous, fresh) else fresh)
        }
    }

    fun saveLayout(value: DashboardLayout) {
        prefs.edit { putString("$profile:order", value.order.joinToString(",") { it.name }); putStringSet("$profile:hidden", value.hidden.map { it.name }.toSet()); putBoolean("$profile:banner", value.banner) }
        layout = value
    }
    fun leave(key: String, action: () -> Unit) {
        state.selectedKey = key
        state.columnIndex = column.firstVisibleItemIndex
        state.columnOffset = column.firstVisibleItemScrollOffset
        focus.restoreVideoFocus = true
        action()
    }
    fun publishRail(rail: DashboardRail, incoming: List<VideoItem>) {
        val identified = if (rail == DashboardRail.Later) incoming.map { video ->
            state.rails[rail].orEmpty().firstOrNull { sameHistoryVideo(it, video) }?.let { video.copy(id = it.id) } ?: video
        } else incoming
        val fresh = state.localUpdates.videos(rail, identified)
        val cards = if (focus.restoreVideoFocus || !active || !refreshOnEntry)
            dashboardRetainedOrder(state.rails[rail].orEmpty(), fresh) else state.entryOrder(rail, fresh)
        val key = focusedKey
        if (active && key != null && state.rails[rail].orEmpty().any { "${rail.name}:${it.id}" == key } &&
            cards.none { "${rail.name}:${it.id}" == key }) {
            // Compose can temporarily move focus to another rail when this node disappears.
            // Keep the intended rail independently of that automatic focus callback.
            removedFocusKey = key
            removedFocusColumn = state.preferredColumn
            state.columnIndex = column.firstVisibleItemIndex
            state.columnOffset = column.firstVisibleItemScrollOffset
            focus.restoreVideoFocus = true
        }
        state.rails = state.rails + (rail to cards)
    }

    // Full-page reads also update these previews; observing a snapshot never starts a request.
    fun sharedError(rail: DashboardRail, error: String?, successful: Boolean) {
        if (error != null) state.errors = state.errors + (rail to error)
        else if (successful) state.errors = state.errors - rail
    }
    LaunchedEffect(library, session, active, localHistory, creatorSelection, favoriteSelection) {
        kotlinx.coroutines.coroutineScope {
            launch { library.history.snapshot.collect { snapshot ->
                sharedError(DashboardRail.Continue, snapshot.error, !snapshot.loading && snapshot.successfulAtMs > 0L)
                if (snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L) return@collect
                snapshot.value?.let { page ->
                    val fresh = state.continuePreview(localHistory + page.items)
                    publishRail(DashboardRail.Continue, if (focus.restoreVideoFocus || !active || !refreshOnEntry)
                        dashboardRetainedOrder(state.rails[DashboardRail.Continue].orEmpty(), fresh) else fresh)
                    state.refreshed(DashboardRail.Continue, state.dirtyVersion(DashboardRail.Continue))
                    state.railSuccessfulAt[DashboardRail.Continue] = snapshot.successfulAtMs
                }
            } }
            listOf(DashboardRail.Bangumi to library.bangumi, DashboardRail.Drama to library.drama).forEach { (rail, repository) ->
                launch { repository.snapshot.collect { snapshot ->
                    if (snapshot.sessionRevision != session || snapshot.mid <= 0L) return@collect
                    pgc.reconcileRemote(snapshot.resolvedProgress, session, snapshot.progressFetchedAtMs)
                    sharedError(rail, snapshot.error, snapshot.complete)
                    state.loading = if (snapshot.loading) state.loading + rail else state.loading - rail
                    val fresh = snapshot.videos.take(5)
                    publishRail(rail, if (focus.restoreVideoFocus || !active)
                        dashboardRetainedOrder(state.rails[rail].orEmpty(), fresh) else fresh)
                    if (snapshot.complete && snapshot.error == null && snapshot.successfulAtMs > 0L) {
                        state.refreshed(rail, state.dirtyVersion(rail))
                        state.railSuccessfulAt[rail] = snapshot.successfulAtMs
                    }
                } }
            }
            launch { library.watchLater.snapshot.collect { snapshot ->
                if (snapshot.sessionRevision != session) return@collect
                sharedError(DashboardRail.Later, snapshot.error, !snapshot.loading && snapshot.successfulAtMs > 0L)
                if (!snapshot.loaded && snapshot.resources.isEmpty()) return@collect
                val fresh = snapshot.resources.filter { it.isPlayable }.mapNotNull { it.video }.take(20)
                publishRail(DashboardRail.Later, if (focus.restoreVideoFocus || !active)
                    dashboardRetainedOrder(state.rails[DashboardRail.Later].orEmpty(), fresh) else fresh)
                if (!snapshot.loading && snapshot.error == null && snapshot.successfulAtMs > 0L) {
                    state.refreshed(DashboardRail.Later, state.dirtyVersion(DashboardRail.Later))
                    state.railSuccessfulAt[DashboardRail.Later] = snapshot.successfulAtMs
                }
            } }
            launch { library.folders.snapshot.collect { snapshot ->
                sharedError(DashboardRail.Favorites, snapshot.error, !snapshot.loading && snapshot.successfulAtMs > 0L)
                if (snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L) return@collect
                snapshot.value?.let { folders ->
                    state.favoriteFolders = state.localUpdates.folders(folders.map { folder -> folder.copy(coverUrl = folder.coverUrl.ifBlank {
                        state.favoriteFolders.find { it.id == folder.id }?.coverUrl.orEmpty()
                    }) })
                    publishRail(DashboardRail.Favorites, dashboardChosenFolders(state.favoriteFolders, favoriteSelection).map(::dashboardFolderVideo))
                    state.refreshed(DashboardRail.Favorites, state.dirtyVersion(DashboardRail.Favorites))
                    state.railSuccessfulAt[DashboardRail.Favorites] = snapshot.successfulAtMs
                }
            } }
            launch { library.folderCovers.collect { covers ->
                state.favoriteFolders = state.localUpdates.folders(state.favoriteFolders.map { folder ->
                    folder.copy(coverUrl = covers[folder.id] ?: folder.coverUrl)
                })
                publishRail(DashboardRail.Favorites, dashboardChosenFolders(state.favoriteFolders, favoriteSelection).map(::dashboardFolderVideo))
            } }
            launch { library.creatorPage().snapshot.collect { snapshot ->
                sharedError(DashboardRail.Creators, snapshot.error, !snapshot.loading && snapshot.successfulAtMs > 0L)
            } }
            launch { library.creators.collect { snapshot ->
                if (snapshot.loadedPages > 0 && snapshot.successfulAtMs > 0L) {
                    val known = state.followedCreators
                    state.followedCreators = state.localUpdates.creators(snapshot.items + if (snapshot.complete) emptyList() else
                        known.drop(snapshot.loadedPages * 30).filterNot { previous -> snapshot.items.any { it.mid == previous.mid } })
                    publishRail(DashboardRail.Creators, dashboardChosenCreators(state.followedCreators, creatorSelection).map(::dashboardCreatorVideo))
                    if (snapshot.complete && snapshot.successfulAtMs > 0L) {
                        state.refreshed(DashboardRail.Creators, state.dirtyVersion(DashboardRail.Creators))
                        state.railSuccessfulAt[DashboardRail.Creators] = snapshot.successfulAtMs
                    }
                }
            } }
        }
    }

    if (!LocalDashboardBannerPreloaded.current) {
        DashboardBannerPreloader(state, auth, session, library, localHistory, enabled = active)
    }
    LaunchedEffect(state.bannerLoading, state.bannerError, state.highlights, loadBatch) {
        if (!state.bannerLoading && state.bannerLoadFinished) loadBatch.complete("banner")
    }
    // Requests run in parallel; each rail becomes usable independently.
    LaunchedEffect(active, session, revision, activation.sequence, state.invalidationToken, refreshPlan) {
        if (!active || cookie.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            refreshPlan.keys.filterNot { it == DashboardRail.Creators || it == DashboardRail.Favorites }.forEach { rail -> launch {
                state.loading = state.loading + rail
                state.errors = state.errors - rail
                try {
                    val fresh = when (rail) {
                        DashboardRail.Continue -> state.continuePreview(localHistory + historyLoad.await().getOrThrow())
                        DashboardRail.Later -> {
                            library.watchLater.refresh(session, cookie,
                                force = (state.pageLoaded && forceRefresh) || state.dirtyVersion(rail) != null)
                            val snapshot = library.watchLater.snapshot.value
                            snapshot.error?.let { error(it) }
                            snapshot.resources.filter { it.isPlayable }.mapNotNull { it.video }.take(20)
                        }
                        DashboardRail.Bangumi, DashboardRail.Drama -> {
                            val cards = followedLoads.getValue(if (rail == DashboardRail.Bangumi) 1 else 2).await().getOrThrow().take(5)
                            publishRail(rail, if (focus.restoreVideoFocus || !refreshOnEntry)
                                dashboardRetainedOrder(state.rails[rail].orEmpty(), cards) else cards)
                            cards
                        }
                        DashboardRail.Creators, DashboardRail.Favorites -> emptyList()
                    }
                    val previous = state.rails[rail].orEmpty()
                    // Back must not reorder the rail underneath its saved focus.
                    val ordered = if (!refreshOnEntry && previous.isNotEmpty())
                        dashboardRetainedOrder(previous, fresh) else fresh
                    publishRail(rail, ordered)
                    state.refreshed(rail, refreshPlan[rail])
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    state.failed(rail)
                    state.errors = state.errors + (rail to (e.message ?: "加载失败，请重试"))
                }
                finally { state.loading = state.loading - rail; loadBatch.complete(rail.name) }
            } }
        }
    }
    LaunchedEffect(active, session, revision, activation.sequence, state.invalidationToken, refreshPlan, creatorSelection) {
        if (!active || cookie.isBlank()) return@LaunchedEffect
        if (DashboardRail.Creators !in refreshPlan) return@LaunchedEffect
        state.loading = state.loading + DashboardRail.Creators
        try {
            val mid = auth.currentMid.takeIf { it > 0 } ?: BiliApiClient.account(cookie)?.mid ?: error("请重新登录")
            state.followedCreators = state.localUpdates.creators(library.followedCreators(cookie, mid,
                force = (state.pageLoaded && forceRefresh) || state.dirtyVersion(DashboardRail.Creators) != null))
            state.creatorFollowsLoadedAt = System.currentTimeMillis()
            state.creatorLoadedRevision = revision
            val chosen = dashboardChosenCreators(state.followedCreators, creatorSelection)
            publishRail(DashboardRail.Creators, chosen.map(::dashboardCreatorVideo))
            state.errors = state.errors - DashboardRail.Creators
            state.refreshed(DashboardRail.Creators, refreshPlan[DashboardRail.Creators])
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            state.failed(DashboardRail.Creators)
            state.errors = state.errors + (DashboardRail.Creators to (e.message ?: "关注列表加载失败"))
        }
        finally { state.loading = state.loading - DashboardRail.Creators; loadBatch.complete(DashboardRail.Creators.name) }
    }
    LaunchedEffect(active, pageLoading, session, state.followedCreators, creatorSelection, state.creatorRefreshToken, revision, state.updatesToken,
        DashboardRail.Creators in state.loading, DashboardRail.Creators in state.pendingRails) {
        if (!active || pageLoading || cookie.isBlank() || DashboardRail.Creators in state.loading) return@LaunchedEffect
        if (!state.updatesPending && state.updatesHandledCreatorToken == state.creatorRefreshToken &&
            state.updatesHandledRevision == revision) return@LaunchedEffect
        refreshDashboardCreatorUploads(state, context, auth, session, creatorSelection)
    }
    LaunchedEffect(active, pageLoading, heroFocused, editing, state.highlights.size) {
        if (!active || pageLoading || heroFocused || editing || state.highlights.size < 2) return@LaunchedEffect
        while (true) {
            delay(8_000)
            if (column.firstVisibleItemIndex == 0) state.bannerIndex = (state.bannerIndex + 1) % state.highlights.size
        }
    }
    var pendingVerticalKey by remember { mutableStateOf<String?>(null) }
    var navigating by remember { mutableStateOf(false) }
    fun navigate(action: suspend () -> Unit) {
        if (navigating) return
        scope.launch { navigating = true; try { action() } finally { pendingVerticalKey = null; navigating = false } }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    LaunchedEffect(active, session, revision, activation.sequence, state.invalidationToken, refreshPlan) {
        if (!active || cookie.isBlank() || DashboardRail.Favorites !in refreshPlan) return@LaunchedEffect
        state.loading = state.loading + DashboardRail.Favorites
        try {
            val mid = auth.currentMid.takeIf { it > 0 } ?: BiliApiClient.account(cookie)?.mid ?: error("请重新登录")
            state.favoriteFolders = state.localUpdates.folders(library.folders.read(
                force = (state.pageLoaded && forceRefresh) || state.dirtyVersion(DashboardRail.Favorites) != null,
            ) { BiliApiClient.favoriteFolders(cookie, mid) }.map { folder ->
                folder.copy(coverUrl = folder.coverUrl.ifBlank {
                    state.favoriteFolders.find { it.id == folder.id }?.coverUrl.orEmpty() })
            })
            publishRail(DashboardRail.Favorites, dashboardChosenFolders(state.favoriteFolders, favoriteSelection).map(::dashboardFolderVideo))
            val covers = kotlinx.coroutines.coroutineScope {
                dashboardChosenFolders(state.favoriteFolders, favoriteSelection).filter { it.coverUrl.isBlank() }.map { folder -> async {
                    folder.id to try {
                        library.readFolderCover(cookie, folder.id)
                    }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { "" }
                } }.awaitAll().toMap()
            }
            state.favoriteFolders = state.localUpdates.folders(state.favoriteFolders.map { it.copy(coverUrl = covers[it.id]?.takeIf(String::isNotBlank) ?: it.coverUrl) })
            state.rails = state.rails + (DashboardRail.Favorites to dashboardChosenFolders(state.favoriteFolders, favoriteSelection).map(::dashboardFolderVideo))
            state.errors = state.errors - DashboardRail.Favorites
            state.refreshed(DashboardRail.Favorites, refreshPlan[DashboardRail.Favorites])
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            state.failed(DashboardRail.Favorites)
            state.errors = state.errors + (DashboardRail.Favorites to (e.message ?: "收藏夹加载失败"))
        }
        finally { state.loading = state.loading - DashboardRail.Favorites; loadBatch.complete(DashboardRail.Favorites.name) }
    }
    val continueColumns = if ((maxWidth - 12.dp - 18.dp * 4) / 5 >= 160.dp) 5 else 4
    fun columns(rail: DashboardRail) = when (rail) {
        DashboardRail.Continue -> continueColumns
        DashboardRail.Bangumi, DashboardRail.Drama, DashboardRail.Creators, DashboardRail.Favorites -> 5
        DashboardRail.Later -> 5
    }
    val visibleRails = layout.order.filterNot { it in layout.hidden }
    val displayedRails = visibleRails.filter { cookie.isNotBlank() || (it == DashboardRail.Continue && state.rails[it].orEmpty().isNotEmpty()) }
    val previews = displayedRails.associateWith { rail ->
        if (rail == DashboardRail.Creators || rail == DashboardRail.Favorites) state.rails[rail].orEmpty().ifEmpty { listOf(dashboardCreatorPickerVideo()) }
        else pgc.applyTo(state.rails[rail].orEmpty(), session).take(columns(rail))
    }
    val railStartIndex = if (layout.banner) 1 else 0
    val footerIndex = railStartIndex + displayedRails.size
    suspend fun focusContent(key: String, itemIndex: Int): Boolean {
        // Transfer focus before scrolling away the current card, otherwise the root
        // sidebar can claim the temporary focus vacancy during the scroll.
        if (key == "hero") {
            targets[key]?.let { requester ->
                if (requestFocusConfirmed(requester, { focusedKey == key })) {
                    column.scrollToItem(0)
                    return true
                }
            }
        }
        if (key == "hero" || key == "login" || targets[key] == null) {
            column.scrollToItem(itemIndex.coerceIn(0, column.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1))
            withFrameNanos { }
            withFrameNanos { }
        }
        repeat(12) {
            withFrameNanos { }
            val requester = targets[key]
            if (requester != null) return requestFocusConfirmed(requester, { focusedKey == key })
        }
        return false
    }
    suspend fun restore(): Boolean {
        if (focus.returnToSelectedTab && removedFocusKey == null) return requestFocusConfirmed(top, { focus.selectedTabIsFocused })
        val key = removedFocusKey ?: state.selectedKey
        if (key == "login" && cookie.isBlank()) return focusContent("login", footerIndex)
        val pickerRail = displayedRails.find { key == "${it.name}:pick" }
        if (pickerRail != null) return focusContent(key!!, railStartIndex + displayedRails.indexOf(pickerRail))
        val rail = displayedRails.find { key?.startsWith("${it.name}:") == true }
        if (rail != null && previews[rail].orEmpty().any { "${rail.name}:${it.id}" == key })
            return focusContent(key!!, railStartIndex + displayedRails.indexOf(rail))
        if (rail != null && previews[rail].orEmpty().isNotEmpty()) {
            val cards = previews.getValue(rail)
            val preferred = if (removedFocusKey != null) removedFocusColumn else state.preferredColumn
            val nearest = (preferred * columns(rail)).toInt().coerceIn(cards.indices)
            return focusContent("${rail.name}:${cards[nearest].id}", railStartIndex + displayedRails.indexOf(rail))
        }
        if (key == "edit") {
            column.scrollToItem(railStartIndex + displayedRails.size)
            withFrameNanos { }
            withFrameNanos { }
            return requestFocusConfirmed(editRequester, { editFocused })
        }
        if (layout.banner && state.highlights.isNotEmpty()) return focusContent("hero", 0)
        val first = displayedRails.firstOrNull { previews[it].orEmpty().isNotEmpty() }
        if (first != null) return focusContent("${first.name}:${previews.getValue(first).first().id}", railStartIndex + displayedRails.indexOf(first))
        if (cookie.isBlank()) return focusContent("login", footerIndex)
        return requestFocusConfirmed(top, { focus.selectedTabIsFocused })
    }
    suspend fun enterRail(rail: DashboardRail) {
        val cards = previews.getValue(rail)
        val index = (state.preferredColumn * columns(rail)).toInt().coerceIn(cards.indices)
        val key = "${rail.name}:${cards[index].id}"
        pendingVerticalKey = key
        focusContent(key, railStartIndex + displayedRails.indexOf(rail))
    }
    suspend fun moveVertical(rail: DashboardRail, down: Boolean) {
        val current = displayedRails.indexOf(rail)
        val candidates = if (down) displayedRails.drop(current + 1) else displayedRails.take(current).asReversed()
        val next = candidates.firstOrNull { previews[it].orEmpty().isNotEmpty() }
        if (next != null) {
            enterRail(next)
        } else if (!down) {
            if (layout.banner && state.highlights.isNotEmpty()) focusContent("hero", 0)
            else requestFocusConfirmed(top, { focus.selectedTabIsFocused })
        } else if (cookie.isBlank()) {
            focusContent("login", footerIndex)
        } else {
            column.scrollToItem(railStartIndex + displayedRails.size)
            withFrameNanos { }
            withFrameNanos { }
            requestFocusConfirmed(editRequester, { editFocused })
        }
    }
    SideEffect {
        focus.requestSelectedVideoFocus = { restore() }
        focus.requestContentFromTabs = content@ {
            column.scrollToItem(0)
            withFrameNanos { }
            if (layout.banner && state.highlights.isNotEmpty()) focusContent("hero", 0)
            else {
                val first = displayedRails.firstOrNull { previews[it].orEmpty().isNotEmpty() }
                if (first != null) focusContent("${first.name}:${previews.getValue(first).first().id}",
                    railStartIndex + displayedRails.indexOf(first))
                else if (cookie.isBlank()) focusContent("login", footerIndex)
                else requestFocusConfirmed(editRequester, { editFocused })
            }
        }
    }
    LaunchedEffect(active, pageLoading, state.highlights.isNotEmpty(), state.rails, focus.restoreVideoFocus) {
        if (active && focus.restoreVideoFocus) {
            column.scrollToItem(state.columnIndex.coerceAtMost(column.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1), state.columnOffset)
            withFrameNanos { }
            if (restore()) { removedFocusKey = null; focus.restoreVideoFocus = false }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            state.columnIndex = column.firstVisibleItemIndex
            state.columnOffset = column.firstVisibleItemScrollOffset
            focus.requestSelectedVideoFocus = { false }
            focus.requestContentFromTabs = { false }
        }
    }
    // Keep the whole hero visible while its lower detail button is focused; retain
    // normal TV focus scrolling for the rails below it.
    CompositionLocalProvider(LocalBringIntoViewSpec provides dashboardBringIntoViewSpec) {
    key(Unit) {
    LazyColumn(state = column, verticalArrangement = Arrangement.spacedBy(0.dp),
        contentPadding = PaddingValues(top = if (layout.banner) 0.dp else 68.dp, bottom = 36.dp),
        modifier = Modifier.fillMaxSize().testTag("dashboard-content")) {
        if (layout.banner) item("hero") {
            val video = state.highlights.getOrNull(state.bannerIndex)
            if (video != null) {
                key(profile, session) { DashboardHero(video, state.bannerIndex, state.highlights.size, heroRequester, top, navigation,
                    reason = state.highlightReasons[video.seasonId],
                    onFocus = { heroFocused = it; if (!it && focusedKey == "hero") focusedKey = null },
                    contentStartInset = railPadding.calculateLeftPadding(LocalLayoutDirection.current) + 6.dp,
                    onDetail = { displayed ->
                        state.highlights.indexOfFirst { it.seasonId == displayed.seasonId }
                            .takeIf { it >= 0 }?.let { state.bannerIndex = it }
                        leave("hero") { detail(displayed) }
                    },
                    onDown = { navigate {
                        val first = displayedRails.firstOrNull { previews[it].orEmpty().isNotEmpty() }
                        if (first != null) enterRail(first)
                        else if (cookie.isBlank()) {
                            focusContent("login", footerIndex)
                        } else {
                            column.scrollToItem(footerIndex)
                            withFrameNanos { }; requestFocusConfirmed(editRequester, { editFocused })
                        }
                    } },
                    previous = { state.bannerIndex = (state.bannerIndex + state.highlights.size - 1) % state.highlights.size },
                    next = { state.bannerIndex = (state.bannerIndex + 1) % state.highlights.size },
                    register = { key, requester -> if (requester == null) targets.remove(key) else targets[key] = requester },
                    selected = { state.selectedKey = it; focusedKey = it; focus.returnToSelectedTab = false }) }
            } else Box(Modifier.fillMaxWidth().height(400.dp),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (state.bannerRetryVisible) state.bannerError.orEmpty() else "正在挑选适合你的番剧与影视…", color = Color.White)
                    if (state.bannerRetryVisible) FocusButton("重试", {
                        state.bannerLoadFinished = false
                        state.refreshToken++
                    })
                }
            }
        }
        displayedRails.forEach { rail -> item(rail.name) {
            val videos = previews.getValue(rail)
            val position = state.rowPositions[rail] ?: (0 to 0)
            val row = rememberLazyListState(position.first, position.second)
            DisposableEffect(rail) { onDispose { state.rowPositions[rail] = row.firstVisibleItemIndex to row.firstVisibleItemScrollOffset } }
            Column(Modifier.padding(top = if (layout.banner && cookie.isNotBlank() && rail == displayedRails.first()) 8.dp else 20.dp)
                .padding(railPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.width(3.dp).height(28.dp).clip(RoundedCornerShape(3.dp))
                        .background(Brush.verticalGradient(listOf(BiliPink, Color(0xFF9C87D8)))))
                    Text(rail.title, color = Color(0xFFF1EFF8), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    if (rail == DashboardRail.Creators || rail == DashboardRail.Favorites) {
                        val selectRequester = if (rail == DashboardRail.Creators) pickerRequester else favoritesRequester
                        val selectKey = "${rail.name}:pick"
                        DisposableEffect(selectRequester) {
                            targets[selectKey] = selectRequester
                            onDispose { targets.remove(selectKey) }
                        }
                        DashboardCreatorSelectButton({ if (rail == DashboardRail.Creators) pickingCreators = true else pickingFavorites = true },
                        label = if (rail == DashboardRail.Creators) "选择 UP 主" else "选择收藏夹",
                        focusRequester = selectRequester, onFocusStateChanged = {
                            if (rail == DashboardRail.Creators) pickerFocused = it else favoritesFocused = it
                            if (it) { state.selectedKey = selectKey; focusedKey = selectKey; focus.returnToSelectedTab = false }
                            else if (focusedKey == selectKey) focusedKey = null
                        }, modifier = Modifier.onPreviewKeyEvent { event ->
                            when (event.key) {
                                Key.DirectionUp -> { if (event.type == KeyEventType.KeyDown) navigate { moveVertical(rail, false) }; true }
                                Key.DirectionDown -> { if (event.type == KeyEventType.KeyDown) navigate {
                                    if (videos.first().id != "pick") enterRail(rail) else moveVertical(rail, true)
                                }; true }
                                Key.DirectionRight -> { if (event.type == KeyEventType.KeyDown && videos.first().id != "pick") navigate { enterRail(rail) }; true }
                                else -> false
                            }
                        }.focusProperties { left = navigation ?: FocusRequester.Default })
                    }
                }
                if (state.errors[rail] != null) {
                    Text(state.errors.getValue(rail), color = BiliTextSecondary, fontSize = 14.sp, maxLines = 2)
                    FocusButton("重试${rail.title}", { state.invalidate(rail) }, primary = false)
                }
                if (videos.isEmpty() && (rail in state.loading || rail.name in loadBatch.pending)) {
                    BiliLoadingIndicator(message = "正在加载${rail.title}…",
                        modifier = Modifier.fillMaxWidth().height(140.dp))
                }
                if (videos.isEmpty() && rail !in state.loading && rail.name !in loadBatch.pending && state.errors[rail] == null)
                    Text(when (rail) {
                        DashboardRail.Continue -> "暂无未看完的内容"
                        DashboardRail.Bangumi -> "追番后，喜欢的作品会显示在这里"
                        DashboardRail.Drama -> "追剧后，喜欢的作品会显示在这里"
                        DashboardRail.Later -> "将视频加入稍后再看，就能在这里找到"
                        DashboardRail.Creators -> "从关注列表选择最多 5 位 UP 主"
                        DashboardRail.Favorites -> "选择常用收藏夹，快速打开收藏内容"
                    }, color = BiliTextSecondary, fontSize = 16.sp)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = columns(rail)
                val cardWidth = (maxWidth - 12.dp - 18.dp * (columns - 1)) / columns
                LazyRow(state = row, contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    itemsIndexed(videos.filterNot { it.id == "pick" }, key = { _, v -> "${rail.name}:${v.id}" }) { index, video ->
                        val key = "${rail.name}:${video.id}"
                        val requester = remember(key) { FocusRequester() }
                        DisposableEffect(key) { targets[key] = requester; onDispose { targets.remove(key) } }
                        val cardModifier = Modifier.width(cardWidth).focusRequester(requester)
                            .onPreviewKeyEvent { event ->
                                if (event.key == Key.DirectionUp || event.key == Key.DirectionDown) {
                                    if (event.type == KeyEventType.KeyDown) navigate {
                                        if ((rail == DashboardRail.Creators || rail == DashboardRail.Favorites) && event.key == Key.DirectionUp)
                                            focusContent("${rail.name}:pick", railStartIndex + displayedRails.indexOf(rail))
                                        else moveVertical(rail, event.key == Key.DirectionDown)
                                    }
                                    true
                                } else if (event.key == Key.DirectionRight && index == videos.lastIndex) true
                                else false
                            }
                            .focusProperties { left = if (videos.first().id == video.id) navigation ?: FocusRequester.Default else FocusRequester.Default; if (!layout.banner && rail == visibleRails.first()) up = top }
                            .onFocusChanged {
                                if (it.isFocused) { if (pendingVerticalKey != key) state.preferredColumn = (index + .5f) / columns; state.selectedKey = key; focusedKey = key; focus.returnToSelectedTab = false }
                                else if (focusedKey == key) focusedKey = null
                            }
                        val onClick = {
                            state.rowPositions[rail] = row.firstVisibleItemIndex to row.firstVisibleItemScrollOffset
                            leave(key) {
                                if (rail == DashboardRail.Continue) {
                                    play(video)
                                } else if (rail == DashboardRail.Creators) {
                                    val latest = state.creatorUploads[video.authorId] ?: 0L
                                    if (latest > 0) {
                                        prefs.edit { putLong("$profile:creatorSeen:${video.authorId}", latest) }
                                        state.creatorSeen = state.creatorSeen + (video.authorId to latest)
                                    }
                                    onOpenCreator(FollowedCreator(video.authorId, video.title, video.coverUrl))
                                } else if (rail == DashboardRail.Favorites) {
                                    state.favoriteFolders.find { it.id == video.authorId }?.let(onOpenFavorites)
                                } else {
                                    open(video)
                                }
                            }
                        }
                        when (rail) {
                            DashboardRail.Continue -> HistoryVideoCard(video, onClick, modifier = cardModifier)
                            DashboardRail.Bangumi, DashboardRail.Drama -> PosterVideoCard(video,
                                onClick = onClick, modifier = cardModifier)
                            DashboardRail.Favorites -> DashboardFolderCard(video, cardModifier, onClick)
                            DashboardRail.Later -> VideoCard(video, onClick, modifier = cardModifier, width = null)
                            DashboardRail.Creators -> DashboardCreatorAvatar(video,
                                (state.creatorUploads[video.authorId] ?: 0L) > (state.creatorSeen[video.authorId]
                                    ?: prefs.getLong("$profile:creatorSeen:${video.authorId}", 0L)),
                                cardModifier, onClick)
                        }
                    }
                }
                }
            }
        } }
        item("edit") {
            Row(Modifier.fillMaxWidth()
                .heightIn(min = if (cookie.isNotBlank()) 0.dp else if (displayedRails.isEmpty())
                    (maxHeight - (if (layout.banner) 400.dp else 68.dp) - 36.dp).coerceAtLeast(100.dp)
                    else 100.dp)
                .padding(railPadding).padding(top = if (cookie.isBlank()) 32.dp else 20.dp,
                    bottom = if (cookie.isBlank()) 12.dp else 0.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                if (cookie.isBlank()) DashboardLoginPrompt(
                    focused = loginPromptFocused,
                    focusRequester = loginRequester,
                    onFocusChanged = { focused ->
                        loginPromptFocused = focused
                        if (focused) {
                            focusedKey = "login"
                            state.selectedKey = "login"
                            focus.returnToSelectedTab = false
                        } else if (focusedKey == "login") focusedKey = null
                    },
                    onLoginClick = onLoginClick,
                    onMoveUp = { navigate {
                        val last = displayedRails.lastOrNull { previews[it].orEmpty().isNotEmpty() }
                        if (last != null) enterRail(last)
                        else if (layout.banner && state.highlights.isNotEmpty()) focusContent("hero", 0)
                        else requestFocusConfirmed(top, { focus.selectedTabIsFocused })
                    } },
                    onMoveRight = { navigate { requestFocusConfirmed(editRequester, { editFocused }) } },
                    navigation = navigation,
                ) else Spacer(Modifier.weight(1f))
                Row(Modifier.focusRequester(editRequester)
                    .onPreviewKeyEvent { event ->
                        when (event.key) {
                            Key.DirectionUp -> { if (event.type == KeyEventType.KeyDown) navigate {
                                val last = displayedRails.lastOrNull { previews[it].orEmpty().isNotEmpty() }
                                if (last != null) enterRail(last)
                                else if (layout.banner && state.highlights.isNotEmpty()) focusContent("hero", 0)
                                else requestFocusConfirmed(top, { focus.selectedTabIsFocused })
                            }; true }
                            Key.DirectionLeft -> if (cookie.isBlank()) {
                                if (event.type == KeyEventType.KeyDown) navigate { focusContent("login", footerIndex) }
                                true
                            } else false
                            Key.DirectionDown, Key.DirectionRight -> true
                            else -> false
                        }
                    }
                    .focusProperties { left = navigation ?: FocusRequester.Default }
                    .onFocusChanged { editFocused = it.isFocused
                        if (it.isFocused) { focusedKey = "edit"; state.selectedKey = "edit"; targets["edit"] = editRequester; focus.returnToSelectedTab = false }
                        else if (focusedKey == "edit") focusedKey = null
                    }
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (editFocused) BiliPink.copy(alpha = .18f) else Color(0xFF161D2C))
                    .border(1.dp, if (editFocused) BiliPink else Color(0xFF384155), RoundedCornerShape(20.dp))
                    .clickable { editing = true }.padding(horizontal = 16.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("☷", color = if (editFocused) BiliPink else Color(0xFFA49ABC), fontSize = 16.sp)
                    Text("编辑主页", color = if (editFocused) Color.White else Color(0xFFB9C0D0), fontSize = 13.sp)
                }
            }
        }
    }
    }
    }
    if (pickingFavorites) DashboardCreatorPicker(
        state.favoriteFolders.map { FollowedCreator(it.id, it.title, "") }, dashboardChosenFolders(state.favoriteFolders, favoriteSelection).map { it.id },
        loading = DashboardRail.Favorites in state.loading, title = "选择主页收藏夹", folderMode = true,
        onRetry = { state.invalidate(DashboardRail.Favorites) },
        onDismiss = { pickingFavorites = false; scope.launch { withFrameNanos { }; requestFocusConfirmed(favoritesRequester, { favoritesFocused }) } },
        onSave = { ids ->
            favoriteSelection = ids
            state.invalidate(DashboardRail.Favorites)
            prefs.edit { putString("$profile:folders", ids.joinToString(",")) }
            state.rails = state.rails + (DashboardRail.Favorites to dashboardChosenFolders(state.favoriteFolders, ids).map(::dashboardFolderVideo))
            pickingFavorites = false
            scope.launch { withFrameNanos { }; requestFocusConfirmed(favoritesRequester, { favoritesFocused }) }
        })
    if (pickingCreators) DashboardCreatorPicker(state.followedCreators,
        dashboardChosenCreators(state.followedCreators, creatorSelection).map { it.mid },
        loading = DashboardRail.Creators in state.loading,
        onRetry = { state.invalidate(DashboardRail.Creators) },
        onDismiss = { pickingCreators = false; scope.launch { withFrameNanos { }; requestFocusConfirmed(pickerRequester, { pickerFocused }) } },
        onSave = { ids ->
            creatorSelection = ids
            state.rails = state.rails + (DashboardRail.Creators to dashboardChosenCreators(state.followedCreators, ids).map(::dashboardCreatorVideo))
            prefs.edit { putString("$profile:creators", ids.joinToString(",")) }
            pickingCreators = false; state.creatorRefreshToken++
            scope.launch { withFrameNanos { }; requestFocusConfirmed(pickerRequester, { pickerFocused }) }
        })
    }
    if (editing) DashboardEditor(layout, onDismiss = {
        editing = false; scope.launch { withFrameNanos { }; requestFocusConfirmed(editRequester, { editFocused }) }
    }, onChange = ::saveLayout)
}

@Composable
private fun DashboardLoginPrompt(
    focused: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onLoginClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveRight: () -> Unit,
    navigation: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.widthIn(max = 390.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("登录，接着看", color = Color(0xFFD8DEEA), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("同步观看记录与追番追剧", color = BiliTextSecondary.copy(alpha = .8f), fontSize = 12.sp)
        }
        Box(
            modifier = Modifier.focusRequester(focusRequester).onPreviewKeyEvent { event ->
                val action = when (event.key) {
                    Key.DirectionUp -> onMoveUp
                    Key.DirectionRight -> onMoveRight
                    Key.DirectionDown -> ({})
                    else -> null
                }
                if (action == null) false else {
                    if (event.type == KeyEventType.KeyDown) action()
                    true
                }
            }.focusProperties { left = navigation ?: FocusRequester.Default }
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .clip(RoundedCornerShape(20.dp))
                .background(if (focused) Color(0xFFF0F3FA) else Color.White.copy(alpha = .07f))
                .border(1.dp, if (focused) Color.White else Color.White.copy(alpha = .18f), RoundedCornerShape(20.dp))
                .clickable(onClick = onLoginClick)
                .padding(horizontal = 20.dp, vertical = 9.dp)
                .testTag("dashboard-login-button"),
            contentAlignment = Alignment.Center,
        ) {
            Text("登录", color = if (focused) Color(0xFF161D2C) else Color(0xFFD8DEEA),
                fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

private data class DashboardHeroFrame(
    val video: VideoItem,
    val reason: DashboardHighlightReason?,
    val painter: Painter? = null,
    val aspectRatio: Float = 16f / 9f,
) {
    val key get() = video.seasonId to video.seasonLandscapeCoverUrl
}

@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
private fun DashboardHero(video: VideoItem, index: Int, count: Int, requester: FocusRequester,
    top: FocusRequester, navigation: FocusRequester?, onFocus: (Boolean) -> Unit,
    onDetail: (VideoItem) -> Unit, onDown: () -> Unit, previous: () -> Unit, next: () -> Unit,
    register: (String, FocusRequester?) -> Unit, selected: (String) -> Unit,
    contentStartInset: Dp, reason: DashboardHighlightReason?,
) {
    var focused by remember { mutableStateOf(false) }
    val requestHostFrame = rememberRequestCoverFrame()
    val hostView = LocalView.current
    DisposableEffect(requester) { register("hero", requester); onDispose { register("hero", null) } }
    BoxWithConstraints(Modifier.fillMaxWidth().height(400.dp).testTag("dashboard-hero")) {
        val artworkWidthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val artworkHeightPx = with(LocalDensity.current) { 436.dp.roundToPx() }
        val context = LocalContext.current
        val imageRequest = remember(video.seasonLandscapeCoverUrl, artworkWidthPx, artworkHeightPx, context) {
            // Compose owns the whole transition, including memory-cache hits. A second Coil
            // fade would otherwise use a different clock and skip memory-cache hits.
            dashboardArtworkRequest(context, video.seasonLandscapeCoverUrl, artworkWidthPx, artworkHeightPx)
                .newBuilder().crossfade(false).build()
        }
        val imageState = rememberAsyncImagePainter(imageRequest).state
        var frame by remember { mutableStateOf(DashboardHeroFrame(video, reason)) }
        LaunchedEffect(video, reason, imageRequest, imageState) {
            when (imageState) {
                is AsyncImagePainter.State.Success -> if (imageState.result.request.data == imageRequest.data) {
                    val drawable = imageState.result.drawable
                    val aspect = if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0)
                        drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight else 16f / 9f
                    frame = DashboardHeroFrame(video, reason, imageState.painter, aspect)
                }
                is AsyncImagePainter.State.Error -> if (imageState.result.request.data == imageRequest.data) {
                    // Failed artwork must not leave the previous work's image under a new title.
                    frame = DashboardHeroFrame(video, reason)
                }
                else -> Unit // Keep the last complete slide while its replacement loads.
            }
        }
        val transition = updateTransition(frame, label = "dashboardHero")
        LaunchedEffect(transition.targetState) {
            // Some TV renderers need host invalidation while offscreen layers animate.
            // Follow the actual transition, including late images and interrupted fades.
            do { withFrameNanos { hostView.postInvalidateOnAnimation() } }
            while (transition.isRunning || transition.currentState != transition.targetState)
        }
        transition.Crossfade(animationSpec = tween(550), contentKey = { it.key },
            modifier = Modifier.fillMaxSize().wrapContentHeight(Alignment.Top, unbounded = true)
                .height(436.dp).testTag("dashboard-hero-artwork")) { displayed ->
            DashboardHeroContent(displayed, contentStartInset)
        }
        // The focused control survives transitions; confirmation opens the slide that has
        // actually been presented, even when the requested next image is still loading.
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth(.34f)
            .padding(start = contentStartInset, end = 12.dp, top = 48.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.height(212.dp))
            Box(Modifier.height(36.dp).testTag("dashboard-hero-detail").focusRequester(requester)
                .focusProperties { up = top }
                .onPreviewKeyEvent { event ->
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                if (event.key == Key.DirectionLeft) previous() else next()
                            }
                            true
                        }
                        Key.DirectionDown -> { if (event.type == KeyEventType.KeyDown) onDown(); true }
                        else -> false
                    }
                }
                .onFocusChanged {
                    focused = it.isFocused
                    onFocus(it.isFocused)
                    if (it.isFocused) { selected("hero") }
                    requestHostFrame()
                }
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) BiliPink else Color.White.copy(alpha = .08f))
                .border(if (focused) 1.5.dp else 1.dp,
                    if (focused) Color.White else Color.White.copy(alpha = .25f), RoundedCornerShape(10.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                    role = androidx.compose.ui.semantics.Role.Button, onClick = { onDetail(frame.video) })
                .semantics { contentDescription = "${frame.video.title}，左右切换，确认查看详情" }
                .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text("了解详细", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).offset(y = 36.dp)
            .testTag("dashboard-hero-indicators").padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            repeat(count) { dot -> Box(Modifier.testTag("dashboard-hero-dot").size(if (dot == index) 8.dp else 5.dp).clip(RoundedCornerShape(8.dp))
                .background(if (dot == index) { if (focused) BiliPink else Color.White } else Color.White.copy(alpha = .4f))) }
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardHeroContent(frame: DashboardHeroFrame, contentStartInset: Dp) {
    val video = frame.video
    BoxWithConstraints(Modifier.fillMaxSize().testTag("dashboard-hero-slide-${video.seasonId}")) {
        val metadataWidth = maxWidth - contentStartInset - 12.dp
        val textWidth = maxWidth * .34f - contentStartInset - 12.dp
        val titleWidthPx = with(LocalDensity.current) { textWidth.toPx() }
        var titleOverflows by remember(video.title) { mutableStateOf(false) }
        frame.painter?.let { painter ->
            val artworkAspectRatio = frame.aspectRatio
            Image(painter, null, contentScale = ContentScale.FillHeight, alignment = Alignment.CenterEnd,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        // Scale only by height and keep the right edge anchored. Fade from
                        // the artwork's own left edge instead of cropping it to a fixed column.
                        val artworkWidth = size.height * artworkAspectRatio
                        val artworkLeft = size.width - artworkWidth
                        val sideFade = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.White),
                            startX = artworkLeft.coerceAtLeast(0f),
                            endX = (artworkLeft + artworkWidth * .08f).coerceAtLeast(1f),
                        )
                        val bottomFade = Brush.verticalGradient(0f to Color.White,
                            .92f to Color.White, 1f to Color.Transparent)
                        onDrawWithContent {
                            drawContent()
                            drawRect(sideFade, blendMode = BlendMode.DstIn)
                            drawRect(bottomFade, blendMode = BlendMode.DstIn)
                        }
                    })
        }
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth(.34f)
            .padding(start = contentStartInset, end = 12.dp, top = 48.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                Text(video.title, color = Color.Transparent, fontSize = 34.sp, lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth().height(44.dp).testTag("dashboard-hero-title"))
                Box(Modifier.matchParentSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        val edge = 16.dp.toPx().coerceAtMost(size.width / 2)
                        val fade = Brush.horizontalGradient(0f to Color.Transparent,
                            edge / size.width to Color.White, (1 - edge / size.width) to Color.White,
                            1f to Color.Transparent)
                        onDrawWithContent {
                            drawContent()
                            if (titleOverflows) drawRect(fade, blendMode = BlendMode.DstIn)
                        }
                    }) {
                    Text(video.title, color = Color(0xFFF6F3FA), fontSize = 34.sp,
                        lineHeight = 38.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Clip,
                        onTextLayout = { titleOverflows = it.size.width > titleWidthPx },
                        modifier = Modifier.clearAndSetSemantics { }
                            .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1000))
                }
            }
            Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(metadataWidth)
                    .height(160.dp)) {
                val dateParts = Regex("(\\d{4})年(\\d{1,2})月(\\d{1,2})日").find(video.publishedText)?.groupValues
                val releaseDate = if (dateParts != null)
                    "${dateParts[1]}-${dateParts[2].padStart(2, '0')}-${dateParts[3].padStart(2, '0')}"
                    else video.publishedText.substringBefore(' ').ifBlank { "暂无" }
                val types = (listOf(video.category) + video.genreTags).map { it.trim() }.filter { it.isNotBlank() }.distinct()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().height(26.dp).testTag("dashboard-hero-metadata"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        dashboardHighlightReasonText(frame.reason).takeIf { it.isNotBlank() }?.let { text ->
                            Text(text, color = Color(0xFFFFB3D1), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 260.dp).testTag("dashboard-hero-reason"))
                        }
                        Text(video.rating.takeIf { it.isNotBlank() }?.let { "★ $it 分" } ?: "评分暂无",
                            color = Color(0xFFFFD782), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        dashboardEpisodeText(video).takeIf { it.isNotBlank() }?.let { episodes ->
                            Text(episodes, color = Color(0xFF8DDFC9), fontSize = 13.sp,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                        }
                        Text(releaseDate, color = Color(0xFFB6BCCD), fontSize = 13.sp,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, modifier = Modifier.testTag("dashboard-hero-date"))
                    }
                    Text(types.joinToString(" / ").ifBlank { "类型暂无" }, color = Color(0xFFC8B8D9),
                        fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(textWidth).height(18.dp).testTag("dashboard-hero-types"))
                    Text(video.description.ifBlank { "简介暂无" }, color = Color(0xFFB6BCCD), fontSize = 14.sp,
                        lineHeight = 20.sp, maxLines = 5, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(textWidth).height(100.dp).testTag("dashboard-hero-description"))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DashboardEditor(initial: DashboardLayout, onDismiss: () -> Unit, onChange: (DashboardLayout) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var moving by remember { mutableStateOf<DashboardRail?>(null) }
    var beforeMove by remember { mutableStateOf(initial.order) }
    var longPressHandled by remember { mutableStateOf(false) }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val bannerRequester = remember { FocusRequester() }
    val editorScroll = rememberScrollState()
    var editorViewportHeight by remember { mutableIntStateOf(0) }
    val editorRowStep = with(LocalDensity.current) { 62.dp.roundToPx() }
    val editorRowHeight = with(LocalDensity.current) { 52.dp.roundToPx() }
    val requesters = remember { DashboardRail.entries.associateWith { FocusRequester() } }
    val scope = rememberCoroutineScope()
    val requestParentFrame = rememberRequestCoverFrame()
    fun commit(value: DashboardLayout) { draft = value; onChange(value) }
    fun startMove(rail: DashboardRail) {
        if (moving == null) { beforeMove = draft.order; moving = rail }
    }
    fun cancelOrClose() {
        if (moving != null) { draft = draft.copy(order = beforeMove); moving = null }
        else onDismiss()
    }
    Dialog(onDismissRequest = ::cancelOrClose) {
        val requestDialogFrame = rememberRequestCoverFrame()
        LaunchedEffect(focusedKey, moving, draft) { requestParentFrame(); requestDialogFrame() }
        Column(Modifier.width(520.dp).heightIn(max = 480.dp)
            .onPreviewKeyEvent { requestParentFrame(); requestDialogFrame(); false }
            .clip(RoundedCornerShape(20.dp)).background(Color(0xFF141B29)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("编辑主页", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text(if (moving != null) "↑ ↓ 移动栏目 · 确认完成排序 · 返回取消" else "长按栏目排序 · 点击切换显示或隐藏",
                color = BiliTextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(2.dp))
            Column(Modifier.weight(1f, fill = false).heightIn(max = 300.dp)
                .onSizeChanged { editorViewportHeight = it.height }.verticalScroll(editorScroll),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EditorRow("热门横幅", if (draft.banner) "显示" else "隐藏", focusedKey == "banner", false,
                    modifier = Modifier.focusRequester(bannerRequester).focusProperties {
                        down = requesters.getValue(draft.order.first())
                    }.onFocusChanged { requestParentFrame(); requestDialogFrame(); if (it.isFocused) focusedKey = "banner" else if (focusedKey == "banner") focusedKey = null },
                    onClick = { commit(draft.copy(banner = !draft.banner)) })
                draft.order.forEachIndexed { index, rail -> key(rail) {
                    val requester = requesters.getValue(rail)
                    EditorRow(rail.title, if (moving == rail) "↑  ${index + 1}  ↓" else if (rail in draft.hidden) "隐藏" else "显示",
                        focusedKey == rail.name, moving == rail,
                        modifier = Modifier.focusRequester(requester)
                            .focusProperties {
                                up = if (index == 0) bannerRequester else requesters.getValue(draft.order[index - 1])
                                if (index < draft.order.lastIndex) down = requesters.getValue(draft.order[index + 1])
                            }
                            .onFocusChanged { requestParentFrame(); requestDialogFrame(); if (it.isFocused) focusedKey = rail.name else if (focusedKey == rail.name) focusedKey = null }
                            .onPreviewKeyEvent { event ->
                                if (moving == rail && event.key in setOf(Key.DirectionUp, Key.DirectionDown)) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        val target = (index + if (event.key == Key.DirectionUp) -1 else 1).coerceIn(0, draft.order.lastIndex)
                                        if (target != index) {
                                            draft = draft.copy(order = draft.order.toMutableList().apply { removeAt(index); add(target, rail) })
                                            scope.launch {
                                                withFrameNanos { }
                                                val rowTop = (target + 1) * editorRowStep
                                                val rowBottom = rowTop + editorRowHeight
                                                val scrollTo = when {
                                                    rowTop < editorScroll.value -> rowTop
                                                    rowBottom > editorScroll.value + editorViewportHeight -> rowBottom - editorViewportHeight
                                                    else -> editorScroll.value
                                                }
                                                editorScroll.animateScrollTo(scrollTo.coerceIn(0, editorScroll.maxValue))
                                                requestFocusConfirmed(requester, { focusedKey == rail.name })
                                            }
                                        }
                                    }
                                    true
                                } else if (event.key in setOf(Key.DirectionCenter, Key.Enter, Key.Spacebar)) {
                                    when (event.type) {
                                        KeyEventType.KeyDown -> {
                                            if (event.nativeKeyEvent.isLongPress || event.nativeKeyEvent.repeatCount > 0) {
                                                longPressHandled = true
                                                startMove(rail)
                                            }
                                        }
                                        KeyEventType.KeyUp -> {
                                            if (longPressHandled) {
                                                longPressHandled = false
                                            } else if (moving == rail) {
                                                commit(draft); moving = null
                                            } else {
                                                commit(draft.copy(hidden = if (rail in draft.hidden) draft.hidden - rail else draft.hidden + rail))
                                            }
                                        }
                                    }
                                    true
                                } else false
                            },
                        onClick = { if (moving == rail) { commit(draft); moving = null } else commit(draft.copy(hidden =
                            if (rail in draft.hidden) draft.hidden - rail else draft.hidden + rail)) },
                        onLongClick = { startMove(rail) })
                } }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                FocusButton("恢复默认", { moving = null; commit(DashboardLayout()) }, primary = false)
                FocusButton("完成", { if (moving != null) { commit(draft); moving = null }; onDismiss() })
            }
        }
        LaunchedEffect(Unit) { withFrameNanos { }; requestFocusConfirmed(bannerRequester, { focusedKey == "banner" }) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EditorRow(title: String, status: String, focused: Boolean, moving: Boolean,
    modifier: Modifier, onClick: () -> Unit, onLongClick: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(10.dp))
        .background(when { moving -> Color(0xFF433047); focused -> Color(0xFF2B3448); else -> Color(0xFF1B2333) })
        .border(if (focused) 2.dp else 1.dp, if (moving) BiliPink else if (focused) Color.White else Color.White.copy(alpha = .06f), RoundedCornerShape(10.dp))
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = if (moving) FontWeight.Bold else FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(status, color = if (moving) Color(0xFFFFB9D0) else BiliTextSecondary, fontSize = 14.sp)
    }
}
