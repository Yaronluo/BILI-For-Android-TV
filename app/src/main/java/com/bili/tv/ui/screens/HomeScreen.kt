package com.bili.tv.ui.screens

import com.bili.tv.ui.components.rememberRequestCoverFrame
import com.bili.tv.ui.components.rememberVideoCoverImageRequest
import com.bili.tv.ui.components.tvCardFocusMotion
import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import com.bili.tv.diagnostics.rememberDiagnosticLazyGridState as rememberLazyGridState
import com.bili.tv.diagnostics.diagnosticFocus
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.animation.core.animateFloatAsState as animateOverlayFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.PgcBannerCategory
import com.bili.tv.data.PgcWebBanner
import com.bili.tv.data.selectPgcWebBanners
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.TV_HOME_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.BiliLogo
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.FocusRingOverlay
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.CoverBadge
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.SectionTitle
import com.bili.tv.ui.components.StableFocusRow
import com.bili.tv.ui.components.StableFocusRowState
import com.bili.tv.ui.components.TvSectionPrefetchStrategy
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.components.animateItemIntoViewSafeZone
import com.bili.tv.ui.components.animateSectionFocusIntoView
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.rememberStableFocusRowState
import com.bili.tv.ui.components.rememberStableFocusRequesters
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestAsyncContentFrames
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.compactCardColumns
import com.bili.tv.ui.theme.BiliStarPurple
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class HomeTab(val title: String) {
    Main("主页"),
    Recommended("推荐"),
    Popular("热门"),
    Bangumi("番剧"),
    Cinema("影视"),
}

internal fun homeTabs(showHomeTab: Boolean): List<HomeTab> =
    HomeTab.entries.filter { showHomeTab || it != HomeTab.Main }

internal fun initialHomeTab(showHomeTab: Boolean): HomeTab =
    if (showHomeTab) HomeTab.Main else HomeTab.Recommended

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun rememberManualTvBringIntoViewSpec(): BringIntoViewSpec =
    com.bili.tv.ui.components.rememberNoOpTvBringIntoViewSpec()

@Stable
private class GridVerticalFocusMover {
    private var activeMove: Job? = null
    private var pendingStep: Int? = null

    fun enqueue(
        scope: CoroutineScope,
        index: Int,
        step: Int,
        move: suspend (index: Int, step: Int) -> Int?,
    ) {
        if (activeMove?.isActive == true) {
            pendingStep = step
            return
        }
        activeMove = scope.launch { drain(index, step, move) }
    }

    fun cancel() {
        pendingStep = null
        activeMove?.cancel()
        activeMove = null
    }

    private suspend fun drain(
        initialIndex: Int,
        initialStep: Int,
        move: suspend (index: Int, step: Int) -> Int?,
    ) {
        var index = initialIndex
        var step = initialStep
        try {
            while (true) {
                pendingStep = null
                index = move(index, step) ?: break
                step = pendingStep ?: break
            }
        } finally {
            if (activeMove === currentCoroutineContext()[Job]) {
                pendingStep = null
                activeMove = null
            }
        }
    }
}

internal data class HomeSection(
    val title: String,
    val subtitle: String,
    val videos: List<VideoItem>,
    val viewAllCategory: PgcIndexCategory? = null,
    val error: String? = null,
    val loading: Boolean = false,
)

/**
 * A logged-in account can successfully have no followed shows. Keep that state visible on the
 * Bangumi home page, while leaving a real section error visible so a failed request is never
 * presented as an empty result.
 */
internal fun shouldShowHomeBangumiEmptyState(
    section: HomeSection,
    loggedIn: Boolean,
): Boolean = section.title == "我的追番" &&
    loggedIn &&
    section.videos.isEmpty() &&
    section.error == null && !section.loading

internal fun shouldRequestHomeBangumiRefresh(refreshOnEntry: Boolean, sameContent: Boolean): Boolean =
    refreshOnEntry || !sameContent

internal fun homeSectionRows(section: HomeSection, columns: Int): List<List<VideoItem>> {
    require(columns > 0)
    val displayedVideos = if (section.title == "猜你喜欢") section.videos
        else section.videos.take(columns)
    return displayedVideos.chunked(columns)
}

internal data class HomeRemoteState(
    val loading: Boolean = true,
    val videos: List<VideoItem> = emptyList(),
    val sections: List<HomeSection> = emptyList(),
    val error: String? = null,
    val page: Int = 1,
    val hasMore: Boolean = true,
    val loadingMore: Boolean = false,
    val loadMoreError: String? = null,
)

private fun HomeRemoteState.hasVisibleContent(): Boolean =
    videos.isNotEmpty() || sections.any { section -> section.videos.isNotEmpty() }

private data class SectionBundle(
    val sections: List<HomeSection>,
    val nextCursor: Int,
    val hasMore: Boolean,
)

private data class MorePage(
    val videos: List<VideoItem>,
    val nextPage: Int,
    val hasMore: Boolean,
)

@Stable
internal class HomeTabFocusState {
    internal val rowFocusState = StableFocusRowState()
    internal var selectedVideoId: String? = null
    internal var focusedVideoId: String? = null
    internal var firstVisibleItemIndex: Int = 0
    internal var firstVisibleItemScrollOffset: Int = 0
    internal var resetToTopRequest by mutableIntStateOf(0)
    internal var appliedResetToTopRequest: Int = 0
    internal var restoreVideoFocus by mutableStateOf(false)
    internal var restoreBannerFocus by mutableStateOf(false)
    internal var bannerSelected = false
    internal var restoreSectionActionTitle by mutableStateOf<String?>(null)
    internal var focusFirstVideoAfterRefresh by mutableStateOf(false)
    internal var returnToSelectedTab by mutableStateOf(false)
    internal var selectedTabIsFocused by mutableStateOf(false)
    internal var viewportAtTop by mutableStateOf(true)
    // Deliberately not snapshot state: changing it while Home is leaving must not recompose the
    // outgoing feed and let that old feed claim the new saveable-state identity.
    internal var rootViewportRevision: Int = 0
    internal var requestSelectedVideoFocus: suspend () -> Boolean = { false }
    internal var requestContentFromTabs: suspend () -> Boolean = { false }
}

@Stable
internal class HomeScreenState {
    internal val bangumiBanner = PgcBannerState()
    internal val cinemaBanner = PgcBannerState()
    internal val dashboard = DashboardState()
    internal val popular = PopularFeedState()
    internal val reloadKeyState = mutableIntStateOf(0)
    internal var bangumiForceRefreshRequested = false
    internal val loadMoreKeyState = mutableIntStateOf(0)
    internal val recommendedRefreshPageState = mutableIntStateOf(1)
    internal val remoteStateState = mutableStateOf(HomeRemoteState())
    internal val loadMoreGate = LoadMoreRequestGate()
    internal var loadedContentKey: String? = null
    internal var loadedTab: HomeTab? = null
    internal var loadedSessionRevision: Int? = null
    internal val lastSuccessfulAtState = mutableStateOf<Map<HomeTab, Long>>(emptyMap())
    private val focusStates = mutableMapOf<HomeTab, HomeTabFocusState>()
    internal var bangumiOrderFrozen = false
    private var bangumiRetainedOrder = emptyList<String>()
    private var bangumiPlaybackSession = 0
    private var pendingBangumiSeasons = emptyList<Long>()
    private var entryBangumiSeasons = emptyList<Long>()

    internal fun startBangumiSession(revision: Int) {
        if (bangumiPlaybackSession == revision) return
        bangumiPlaybackSession = revision
        pendingBangumiSeasons = emptyList()
        entryBangumiSeasons = emptyList()
        bangumiOrderFrozen = false
        bangumiRetainedOrder = emptyList()
    }

    internal fun recordBangumiPlayback(video: VideoItem, positionMs: Long, revision: Int) {
        if (revision != bangumiPlaybackSession || video.seasonId <= 0 || positionMs <= 0) return
        pendingBangumiSeasons = (listOf(video.seasonId) + pendingBangumiSeasons.filterNot { it == video.seasonId }).take(20)
    }

    internal fun freezeBangumiOrder() {
        bangumiOrderFrozen = true
        bangumiRetainedOrder = remoteStateState.value.sections
            .firstOrNull { it.title == "我的追番" }?.videos.orEmpty().map(VideoItem::id)
    }

    internal fun enterBangumi() {
        bangumiOrderFrozen = false
        bangumiRetainedOrder = emptyList()
        entryBangumiSeasons = pendingBangumiSeasons
        pendingBangumiSeasons = emptyList()
        remoteStateState.value = remoteStateState.value.copy(sections = remoteStateState.value.sections.map {
            if (it.title == "我的追番") it.copy(videos = orderedBangumiSnapshot(it.videos)) else it
        })
    }

    internal fun orderedBangumiSnapshot(videos: List<VideoItem>): List<VideoItem> {
        if (!bangumiOrderFrozen) {
            val bySeason = videos.associateBy(VideoItem::seasonId)
            return entryBangumiSeasons.mapNotNull(bySeason::get) + videos.filter { it.seasonId !in entryBangumiSeasons }
        }
        val byId = videos.associateBy(VideoItem::id)
        val knownIds = bangumiRetainedOrder.toSet()
        return bangumiRetainedOrder.mapNotNull(byId::get) + videos.filter { it.id !in knownIds }
    }

    internal fun focusState(tab: HomeTab): HomeTabFocusState =
        if (tab == HomeTab.Popular) popular.snapshot().focus
        else focusStates.getOrPut(tab) { HomeTabFocusState() }

    internal fun resetFocusForRootEntry(tab: HomeTab) {
        if (tab == HomeTab.Main) {
            dashboard.columnIndex = 0
            dashboard.columnOffset = 0
            dashboard.selectedKey = null
            dashboard.rowPositions.clear()
        }
        if (tab == HomeTab.Bangumi) enterBangumi()
        focusState(tab).apply {
            rowFocusState.clearSelection()
            selectedVideoId = null
            focusedVideoId = null
            firstVisibleItemIndex = 0
            firstVisibleItemScrollOffset = 0
            restoreVideoFocus = false
            restoreBannerFocus = false
            bannerSelected = false
            restoreSectionActionTitle = null
            focusFirstVideoAfterRefresh = false
            returnToSelectedTab = false
            selectedTabIsFocused = false
            // Lazy list/grid scroll state is saveable independently from the snapshot above.
            // The next Home composition receives a fresh identity and therefore starts at index 0.
            rootViewportRevision++
        }
    }

    /**
     * Reflects a successful local follow/unfollow in the Home Bangumi rail immediately. The next
     * Home reload still replaces this optimistic state with the cloud snapshot; this method only
     * keeps the already-visible rail consistent with the Detail page until then.
     */
    internal fun applyLocalBangumiFollowChange(video: VideoItem, following: Boolean) {
        val seasonId = video.seasonId.takeIf { it > 0L } ?: return
        val currentSections = remoteStateState.value.sections
        if (currentSections.isEmpty()) return

        val card = asFollowedBangumiCard(video)
        val nextSections = currentSections.map { section ->
            if (section.title != "我的追番") {
                section
            } else {
                val nextVideos = if (following) {
                    if (section.videos.any { it.seasonId == seasonId }) {
                        section.videos
                    } else {
                        listOf(card) + section.videos
                    }
                } else {
                    section.videos.filterNot { it.seasonId == seasonId }
                }
                section.copy(videos = nextVideos)
            }
        }
        if (nextSections != currentSections) {
            remoteStateState.value = remoteStateState.value.copy(sections = nextSections)
        }
    }
}

@Composable
internal fun HomeScreen(
    state: HomeScreenState,
    pgcPlaybackState: PgcPlaybackState,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenMyBangumi: () -> Unit,
    onOpenPgcIndex: (PgcIndexCategory) -> Unit,
    selectedTab: HomeTab,
    onSelectedTab: (HomeTab) -> Unit,
    sessionRevision: Int = 0,
    showPgcBanners: Boolean = true,
    showHomeTab: Boolean = true,
    onPlayVideo: (VideoItem) -> Unit = onOpenVideo,
    onViewDetail: (VideoItem) -> Unit = onOpenVideo,
    localHistory: List<VideoItem> = emptyList(),
    onOpenCreator: (com.bili.tv.model.FollowedCreator) -> Unit = {},
    onOpenFavorites: (com.bili.tv.model.FavoriteFolder) -> Unit = {},
    onLoginClick: () -> Unit = {},
) {
    var reloadKey by state.reloadKeyState
    var loadMoreKey by state.loadMoreKeyState
    var recommendedRefreshPage by state.recommendedRefreshPageState
    var remoteState by state.remoteStateState
    val focusState = state.focusState(selectedTab)
    val bannerState = if (!showPgcBanners) null else when (selectedTab) {
        HomeTab.Bangumi -> state.bangumiBanner
        HomeTab.Cinema -> state.cinemaBanner
        else -> null
    }
    LaunchedEffect(bannerState, bannerState?.refresh) {
        val banner = bannerState ?: return@LaunchedEffect
        if (banner.attempted && banner.appliedRefresh == banner.refresh) return@LaunchedEffect
        banner.loading = true
        try {
            val categories = if (selectedTab == HomeTab.Bangumi)
                listOf(PgcBannerCategory.ANIME, PgcBannerCategory.GUOCHUANG)
            else listOf(PgcBannerCategory.MOVIE, PgcBannerCategory.TV, PgcBannerCategory.VARIETY, PgcBannerCategory.DOCUMENTARY)
            val items = coroutineScope {
                selectPgcWebBanners(categories.map { category -> async { BiliApiClient.pgcWebBanners(category) } }.awaitAll())
            }
            banner.items = items
            banner.index = 0
            banner.error = null
            banner.attempted = true
            DiagnosticLogger.event("banner", "pgc_selected", mapOf("tab" to selectedTab.name,
                "count" to items.size, "categories" to items.joinToString { it.category.label },
                "works" to items.joinToString { it.video.id }))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            banner.error = error.message ?: "横幅加载失败"
            banner.attempted = true
            DiagnosticLogger.warning("banner", "pgc_failed", mapOf("tab" to selectedTab.name))
        } finally {
            banner.loading = false
        }
        banner.appliedRefresh = banner.refresh
    }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val authStore = remember(context) { BiliAuthStore(context) }
    val followedScope = rememberCoroutineScope()
    var followedAccountError by remember(sessionRevision, reloadKey) { mutableStateOf<String?>(null) }
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    val tabFocusRequesters = remember {
        HomeTab.entries.associateWith { FocusRequester() }
    }
    val selectedTabFocusRequester = tabFocusRequesters.getValue(selectedTab)
    val contentKey = remember(
        selectedTab,
        reloadKey,
        sessionRevision,
        recommendedRefreshPage,
    ) {
        "${selectedTab.name}:$reloadKey:$sessionRevision:$recommendedRefreshPage"
    }

    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current
    fun reloadContent() {
        if (selectedTab == HomeTab.Bangumi) state.bangumiForceRefreshRequested = true
        reloadKey++
    }
    LaunchedEffect(selectedTab, sessionRevision, reloadKey, routeActive) {
        if (selectedTab != HomeTab.Bangumi || !routeActive || authStore.cookie.isBlank()) return@LaunchedEffect
        if (!shouldRequestHomeBangumiRefresh(
                routeActivation.shouldRefreshStaleContent, state.loadedContentKey == contentKey,
            )) return@LaunchedEffect
        try {
            val account = BiliApiClient.account(authStore.cookie) ?: error("账号登录状态已失效")
            val force = state.bangumiForceRefreshRequested
            state.bangumiForceRefreshRequested = false
            pgcPlaybackState.followedBangumiRepository.refresh(
                pgcPlaybackState.followedBangumiScope ?: followedScope,
                authStore.cookie, account.mid, sessionRevision,
                force = force,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            followedAccountError = error.message ?: "我的追番加载失败，请重试"
        }
    }
    LaunchedEffect(selectedTab, sessionRevision, remoteState.sections.isNotEmpty(), followedAccountError) {
        if (selectedTab != HomeTab.Bangumi || remoteState.sections.isEmpty() || authStore.cookie.isBlank()) return@LaunchedEffect
        pgcPlaybackState.followedBangumiRepository.snapshot.collect { snapshot ->
            if (snapshot.sessionRevision != sessionRevision) return@collect
            pgcPlaybackState.reconcileRemote(snapshot.resolvedProgress, sessionRevision, snapshot.progressFetchedAtMs)
            remoteState = remoteState.copy(sections = remoteState.sections.map { section ->
                if (section.title != "我的追番") section else section.copy(
                    videos = state.orderedBangumiSnapshot(snapshot.videos),
                    loading = followedAccountError == null && (snapshot.loading || snapshot.mid == 0L),
                    error = followedAccountError ?: snapshot.error,
                )
            })
        }
    }
    LaunchedEffect(routeActive, selectedTab, sessionRevision, routeActivation.sequence) {
        if (!routeActive || !routeActivation.shouldRefreshStaleContent) return@LaunchedEffect
        if (
            state.loadedTab != selectedTab ||
            state.loadedSessionRevision != sessionRevision ||
            remoteState.loading ||
            remoteState.loadingMore
        ) {
            return@LaunchedEffect
        }
        val lastSuccessfulAt = state.lastSuccessfulAtState.value[selectedTab] ?: 0L
        if (shouldRefreshTvContent(lastSuccessfulAt, System.currentTimeMillis(), TV_HOME_REFRESH_TTL_MS)) {
            reloadKey++
        }
    }

    fun requestLoadMore() {
        val canLoad =
            state.loadedContentKey == contentKey &&
                !remoteState.loading &&
                !remoteState.loadingMore &&
                remoteState.error == null &&
                remoteState.hasMore
        if (state.loadMoreGate.tryRequest(canLoad)) {
            loadMoreKey++
        }
    }

    LaunchedEffect(contentKey) {
        if (selectedTab == HomeTab.Popular || selectedTab == HomeTab.Main) return@LaunchedEffect
        if (state.loadedContentKey == contentKey && !remoteState.loading) {
            return@LaunchedEffect
        }
        state.loadMoreGate.reset()
        loadMoreKey = 0
        val preserveVisibleContent =
            state.loadedTab == selectedTab &&
                state.loadedSessionRevision == sessionRevision &&
                remoteState.hasVisibleContent()
        remoteState = if (preserveVisibleContent) {
            remoteState.copy(
                loading = true,
                loadingMore = false,
                loadMoreError = null,
            )
        } else {
            HomeRemoteState(loading = true)
        }
        remoteState = runCatching {
            when (selectedTab) {
                HomeTab.Main, HomeTab.Popular -> HomeRemoteState()
                HomeTab.Recommended -> HomeRemoteState(
                    videos = BiliApiClient.recommended(page = recommendedRefreshPage),
                    loading = false,
                    page = recommendedRefreshPage,
                    hasMore = true,
                )
                HomeTab.Bangumi -> HomeRemoteState(
                    loading = false,
                ).let { loaded ->
                    val bundle = loadBangumiSections(
                        cookie = authStore.cookie,
                    )
                    loaded.copy(
                        sections = bundle.sections.map { section ->
                            val snapshot = pgcPlaybackState.followedBangumiRepository.snapshot.value
                            if (section.title != "我的追番" || snapshot.sessionRevision != sessionRevision) section
                            else section.copy(
                                videos = state.orderedBangumiSnapshot(snapshot.videos),
                                loading = followedAccountError == null && (snapshot.loading || snapshot.mid == 0L),
                                error = followedAccountError ?: snapshot.error,
                            )
                        },
                        page = bundle.nextCursor,
                        hasMore = bundle.hasMore,
                    )
                }
                HomeTab.Cinema -> HomeRemoteState(
                    loading = false,
                ).let { state ->
                    val bundle = loadCinemaSections(authStore.cookie)
                    state.copy(
                        sections = bundle.sections,
                        page = bundle.nextCursor,
                        hasMore = bundle.hasMore,
                    )
                }
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            remoteState.copy(
                loading = false,
                error = error.message ?: "暂时无法连接 B 站",
            )
        }
        state.loadedContentKey = contentKey
        state.loadedTab = selectedTab
        state.loadedSessionRevision = sessionRevision
        if (remoteState.error == null) {
            state.lastSuccessfulAtState.value = state.lastSuccessfulAtState.value +
                (selectedTab to System.currentTimeMillis())
        }
    }

    LaunchedEffect(loadMoreKey, contentKey) {
        if (
            loadMoreKey == 0 ||
            state.loadedContentKey != contentKey ||
            remoteState.loading ||
            remoteState.loadingMore ||
            !remoteState.hasMore
        ) {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }

        val pageSnapshot = remoteState.page
        remoteState = remoteState.copy(loadingMore = true)
        val nextPage = pageSnapshot + 1
        try {
            val more = when (selectedTab) {
                HomeTab.Main, HomeTab.Popular -> MorePage(emptyList(), 0, false)
                HomeTab.Recommended -> MorePage(
                    videos = BiliApiClient.recommended(page = nextPage),
                    nextPage = nextPage,
                    hasMore = true,
                )
                HomeTab.Bangumi -> BiliApiClient.pgcPcTab(
                    isBangumi = true,
                    cursor = remoteState.page,
                    refresh = true,
                    cookie = authStore.cookie,
                ).let { page ->
                    val feed = page.modules.firstOrNull { module -> module.style == "double_feed" }
                    MorePage(feed?.videos.orEmpty(), page.nextCursor, page.hasMore)
                }
                HomeTab.Cinema -> BiliApiClient.pgcPcTab(
                    isBangumi = false,
                    cursor = remoteState.page,
                    refresh = true,
                    cookie = authStore.cookie,
                ).let { page ->
                    val feed = page.modules.firstOrNull { module -> module.style == "double_feed" }
                    MorePage(feed?.videos.orEmpty(), page.nextCursor, page.hasMore)
                }
            }
            remoteState = if (selectedTab == HomeTab.Recommended) {
                remoteState.copy(
                    videos = appendDistinctBy(remoteState.videos, more.videos, VideoItem::id),
                    page = more.nextPage,
                    hasMore = more.hasMore && more.videos.isNotEmpty(),
                )
            } else {
                remoteState.copy(
                    sections = remoteState.sections.map { section ->
                        if (section.title == "猜你喜欢") {
                            section.copy(
                                videos = appendDistinctBy(section.videos, more.videos, VideoItem::id),
                            )
                        } else {
                            section
                        }
                    },
                    page = more.nextPage,
                    hasMore = more.hasMore && more.nextPage != pageSnapshot,
                )
            }
            remoteState = remoteState.copy(loadMoreError = null)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            remoteState = remoteState.copy(loadMoreError = error.message ?: "加载下一页失败")
            DiagnosticLogger.error(
                category = "home",
                name = "load_more_failed",
                throwable = error,
                fields = mapOf("tab" to selectedTab.name, "pageNum" to nextPage),
            )
        } finally {
            remoteState = remoteState.copy(loadingMore = false)
            state.loadMoreGate.complete()
        }
    }

    var capsuleFocused by remember { mutableStateOf(false) }
    val emptyViewport = when (selectedTab) {
        HomeTab.Main -> false
        HomeTab.Popular -> state.popular.snapshot().page?.videos.isNullOrEmpty()
        else -> !remoteState.hasVisibleContent()
    }
    val capsuleProgress by animateOverlayFloatAsState(
        if (emptyViewport || focusState.viewportAtTop || capsuleFocused) 1f else 0f,
        animationSpec = tween(240), label = "homeCapsuleReveal",
    )
    Box(Modifier.fillMaxSize()) {
        val hasVisibleContent = remoteState.hasVisibleContent()
        LaunchedEffect(routeActive,
            remoteState.loading,
            hasVisibleContent,
            remoteState.videos.isEmpty(),
            focusState.restoreVideoFocus,
            focusState.restoreSectionActionTitle,
        ) {
            if (selectedTab == HomeTab.Popular || selectedTab == HomeTab.Main) return@LaunchedEffect
            val selectedGridIsEmpty =
                selectedTab == HomeTab.Recommended && remoteState.videos.isEmpty()
            if (routeActive && !remoteState.loading && (!hasVisibleContent || selectedGridIsEmpty)) {
                // Loading/error/empty states do not compose a content target. Consume stale
                // return markers here so the root shell cannot leave the sidebar suspended.
                focusState.restoreVideoFocus = false
                focusState.restoreSectionActionTitle = null
                focusState.focusFirstVideoAfterRefresh = false
            }
        }
        Box(modifier = Modifier.fillMaxSize().then(
            if (selectedTab in setOf(HomeTab.Main, HomeTab.Bangumi, HomeTab.Cinema)) Modifier
            else Modifier.padding(start = 38.dp, end = 48.dp))) {
            when {
                selectedTab == HomeTab.Main -> PersonalDashboard(state.dashboard, focusState, authStore, sessionRevision,
                    pgcPlaybackState, selectedTabFocusRequester, navigationFocusRequester,
                    onOpenVideo, onPlayVideo, onViewDetail, localHistory, onOpenCreator, onOpenFavorites,
                    onLoginClick = onLoginClick,
                    railPadding = PaddingValues(start = 38.dp, end = 48.dp))
                selectedTab == HomeTab.Popular -> PopularContent(
                    state = state.popular, reloadKey = reloadKey, sessionRevision = sessionRevision,
                    cookie = authStore.cookie, onOpenVideo = onOpenVideo,
                    navigationFocusRequester = navigationFocusRequester,
                    homeTabFocusRequester = selectedTabFocusRequester,
                )
                remoteState.loading && !hasVisibleContent && remoteState.error == null -> BiliLoadingIndicator(
                    message = "正在加载内容…",
                    modifier = Modifier.fillMaxSize(),
                )

                remoteState.error != null && !hasVisibleContent -> TvErrorState(
                    message = remoteState.error.orEmpty(),
                    title = "内容加载失败",
                    onRetry = { if (!remoteState.loading) reloadContent() },
                    modifier = Modifier.fillMaxSize(),
                    loading = remoteState.loading,
                )

                else -> key("${selectedTab.name}:${focusState.rootViewportRevision}") {
                    if (selectedTab == HomeTab.Recommended) {
                        VideoFeed(
                            videos = remoteState.videos,
                            focusState = focusState,
                            onOpenVideo = onOpenVideo,
                            initialLoading = remoteState.loading,
                            loadingMore = remoteState.loadingMore,
                            hasMore = remoteState.hasMore && remoteState.error == null,
                            loadMoreError = remoteState.loadMoreError,
                            onLoadMore = ::requestLoadMore,
                            navigationFocusRequester = navigationFocusRequester,
                            topFocusRequester = selectedTabFocusRequester,
                            modifier = Modifier.fillMaxSize(),
                            floatingTopInset = 68.dp,
                        )
                    } else {
                        SectionFeed(
                            sections = if (selectedTab == HomeTab.Bangumi) {
                                remoteState.sections.map { section ->
                                    if (section.title == "我的追番") {
                                        section.copy(
                                            videos = pgcPlaybackState.applyTo(
                                                videos = section.videos,
                                                sessionRevision = sessionRevision,
                                            ),
                                        )
                                    } else {
                                        section
                                    }
                                }
                            } else {
                                remoteState.sections
                            },
                            focusState = focusState,
                            loggedIn = authStore.isLoggedIn,
                            onOpenVideo = { video ->
                                if (selectedTab == HomeTab.Bangumi && video.seasonId > 0L) state.freezeBangumiOrder()
                                onOpenVideo(video)
                            },
                            onOpenMyBangumi = onOpenMyBangumi,
                            onOpenPgcIndex = onOpenPgcIndex,
                            loadingMore = remoteState.loadingMore,
                            hasMore = remoteState.hasMore && remoteState.error == null,
                            loadMoreError = remoteState.loadMoreError,
                            onLoadMore = ::requestLoadMore,
                            onRetry = { reloadContent() },
                            navigationFocusRequester = navigationFocusRequester,
                            topFocusRequester = selectedTabFocusRequester,
                            restoreDataReady = !remoteState.loading,
                            modifier = Modifier.fillMaxSize(),
                            floatingTopInset = 68.dp,
                            bannerState = bannerState,
                            animeBanner = selectedTab == HomeTab.Bangumi,
                            onOpenBanner = { onViewDetail(it.video) },
                        )
                    }
                }
            }
            if (selectedTab != HomeTab.Popular && hasVisibleContent && remoteState.error != null) {
                TvErrorState(message = remoteState.error.orEmpty(), compact = true, loading = remoteState.loading,
                    onRetry = { if (!remoteState.loading) reloadContent() }, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
        HomeTabBar(
            selected = selectedTab,
            tabs = homeTabs(showHomeTab),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                .graphicsLayer {
                    alpha = capsuleProgress
                    translationY = -(size.height + 24.dp.toPx()) * (1f - capsuleProgress)
                }.testTag("home-floating-tabs")
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.DirectionDown) false else {
                        if (event.type == KeyEventType.KeyDown) followedScope.launch {
                            val entered = if (selectedTab == HomeTab.Popular) state.popular.requestFromHomeTabs()
                                else focusState.requestContentFromTabs()
                            if (!entered) focusManager.moveFocus(FocusDirection.Down)
                        }
                        true
                    }
                },
            focusRequesters = tabFocusRequesters,
            onTabFocusChanged = { tab, focused ->
                capsuleFocused = focused
                state.focusState(tab).selectedTabIsFocused = focused
                if (focused) state.focusState(tab).returnToSelectedTab = true
            },
            onSelected = { tab ->
                if (tab == HomeTab.Main) {
                    state.dashboard.markTabEntry(routeActivation.sequence)
                    state.focusState(HomeTab.Main).restoreVideoFocus = false
                    if (selectedTab == HomeTab.Main) state.dashboard.refreshToken++
                    onSelectedTab(tab)
                } else if (tab == HomeTab.Bangumi || tab == HomeTab.Cinema) {
                    if (tab == HomeTab.Bangumi) state.enterBangumi()
                    state.focusState(tab).apply {
                        val tabWasFocused = selectedTabIsFocused
                        // These tabs are intentionally re-entered from their top controls. Clear
                        // the old row/card target as well as the coordinates; otherwise a later
                        // sidebar return could resurrect a row from the previous tab visit.
                        rowFocusState.clearSelection()
                        selectedVideoId = null
                        focusedVideoId = null
                        restoreVideoFocus = false
                        restoreBannerFocus = false
                        bannerSelected = false
                        focusFirstVideoAfterRefresh = false
                        returnToSelectedTab = tabWasFocused
                        selectedTabIsFocused = tabWasFocused
                        firstVisibleItemIndex = 0
                        firstVisibleItemScrollOffset = 0
                        resetToTopRequest++
                        rootViewportRevision++
                    }
                    if (tab == selectedTab) {
                        bannerState?.refresh = (bannerState?.refresh ?: 0) + 1
                        reloadContent()
                    }
                    onSelectedTab(tab)
                } else if (tab == selectedTab) {
                    focusState.selectedVideoId = null
                    focusState.focusedVideoId = null
                    focusState.firstVisibleItemIndex = 0
                    focusState.firstVisibleItemScrollOffset = 0
                    if (tab == HomeTab.Recommended) {
                        recommendedRefreshPage = recommendedRefreshPage % 1_000_000 + 1
                    }
                    // The same-tab refresh replaces the feed identity. Recreate the actual
                    // lazy viewport instead of resetting only the saved coordinates.
                    focusState.rootViewportRevision++
                    reloadKey++
                } else {
                    if (tab == HomeTab.Popular) state.popular.enter()
                    onSelectedTab(tab)
                }
            },
        )

    }
}

@Composable
private fun HomeBangumiEmptyState() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFF111A2D).copy(alpha = 0.94f),
                        Color(0xFF1A1932).copy(alpha = 0.94f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(BiliPink, BiliStarPurple))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "番",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "还没有追番",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "去番剧推荐选择喜欢的作品，更新和观看进度会显示在这里",
                color = BiliTextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "空列表",
            color = BiliStarPurple.copy(alpha = 0.9f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun SectionFeed(
    sections: List<HomeSection>,
    focusState: HomeTabFocusState,
    loggedIn: Boolean,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenMyBangumi: () -> Unit,
    onOpenPgcIndex: (PgcIndexCategory) -> Unit,
    loadingMore: Boolean,
    hasMore: Boolean,
    loadMoreError: String?,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    navigationFocusRequester: FocusRequester?,
    topFocusRequester: FocusRequester,
    restoreDataReady: Boolean,
    modifier: Modifier = Modifier,
    floatingTopInset: Dp = 0.dp,
    bannerState: PgcBannerState? = null,
    animeBanner: Boolean = true,
    onOpenBanner: (PgcWebBanner) -> Unit = {},
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    // Grouping, preview limits and card measurements must use the same count. A fifth
    // item in a four-card Row is measured with no remaining width and can inflate its height.
    val sectionInsets = if (bannerState != null) PaddingValues(start = 46.dp, end = 56.dp) else PaddingValues(0.dp)
    val columns = compactCardColumns((maxWidth - if (bannerState != null) 102.dp else 16.dp).value, 5, LocalCompactUi.current)
    val sectionRows = remember(sections, columns) {
        sections.map { section -> section to homeSectionRows(section, columns) }
    }
    val density = LocalDensity.current
    val viewportWidthPx = with(density) { maxWidth.roundToPx() }
    val viewportHeightPx = with(density) { maxHeight.roundToPx() }
    val firstSection = sectionRows.firstOrNull()
    var firstHeaderHeightPx by remember(firstSection?.first?.title, columns) { mutableIntStateOf(0) }
    val firstRowHeights = remember(firstSection?.first?.title, columns) { mutableStateMapOf<String, Int>() }
    val firstRowIds = firstSection?.second.orEmpty().map { it.first().id }
    val measuredFirstSectionHeight = if (firstHeaderHeightPx > 0 && firstRowIds.isNotEmpty() &&
        firstRowIds.all(firstRowHeights::containsKey)) {
        firstHeaderHeightPx + firstRowIds.sumOf { firstRowHeights.getValue(it) } +
            with(density) { 6.dp.roundToPx() } * (firstRowIds.size + 1)
    } else 0
    // Resolve the initial layout before painting it. Late banner/account responses
    // must not move visible sections; a changed viewport gets a fresh measurement.
    var bannerHeight by remember(viewportWidthPx, viewportHeightPx, animeBanner) {
        mutableStateOf<androidx.compose.ui.unit.Dp?>(null)
    }
    LaunchedEffect(viewportWidthPx, viewportHeightPx, measuredFirstSectionHeight) {
        if (bannerState == null || bannerHeight != null) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        bannerHeight = if (measuredFirstSectionHeight > 0) {
            with(density) { (viewportHeightPx - 16.dp.roundToPx() - measuredFirstSectionHeight)
                .coerceAtLeast(160.dp.roundToPx()).toDp() }
        } else (maxWidth / if (animeBanner) 3f else 4f).coerceAtLeast(160.dp)
    }
    val bannerLayoutReady = bannerState == null || bannerHeight != null
    val rowKeys = remember(sectionRows) {
        sectionRows.flatMap { (section, rows) ->
            rows.map { row -> "${section.title}-row-${row.first().id}" }
        }
    }
    val firstRowKey = rowKeys.firstOrNull()
    val rowItemIndices = remember(sectionRows) {
        buildMap<Any, Int> {
            var itemIndex = if (bannerState != null) 1 else 0
            sectionRows.forEach { (section, rows) ->
                itemIndex++
                rows.forEach { row ->
                    put("${section.title}-row-${row.first().id}", itemIndex++)
                }
                itemIndex++
            }
        }
    }
    val sectionHeaderIndices = remember(sectionRows) {
        buildMap<String, Int> {
            var itemIndex = if (bannerState != null) 1 else 0
            sectionRows.forEach { (section, rows) ->
                put(section.title, itemIndex++)
                itemIndex += rows.size + 1
            }
        }
    }
    val sectionPrefetchStrategy = remember { TvSectionPrefetchStrategy() }
    LaunchedEffect(sectionPrefetchStrategy, firstRowKey) {
        if (firstRowKey == null) return@LaunchedEffect
        withFrameNanos { }
        delay(1_200L)
        sectionPrefetchStrategy.enable()
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = focusState.firstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = focusState.firstVisibleItemScrollOffset,
        prefetchStrategy = sectionPrefetchStrategy,
    )
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()
    val actionableSectionTitles = remember(sections, loggedIn) {
        sections.mapNotNull { section ->
            section.title.takeIf {
                (section.title == "我的追番" && loggedIn) || section.viewAllCategory != null
            }
        }
    }
    val actionRequesters = remember(actionableSectionTitles) {
        actionableSectionTitles.associateWith { FocusRequester() }
    }
    var focusedSectionActionTitle by remember { mutableStateOf<String?>(null) }
    val loggedOutBangumiFocusRequester = remember { FocusRequester() }
    val bannerRequester = remember { FocusRequester() }
    var bannerFocused by remember { mutableStateOf(false) }
    var loggedOutBangumiFocused by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val manualBringIntoViewSpec = rememberManualTvBringIntoViewSpec()
    val revealEdgePaddingPx = with(LocalDensity.current) { 8.dp.roundToPx() }
    suspend fun revealSectionItem(index: Int, direction: Int) {
        listState.animateSectionFocusIntoView(index, direction, revealEdgePaddingPx)
    }
    val resetToTopRequest = focusState.resetToTopRequest
    val routeActive = LocalRouteActive.current

    LaunchedEffect(routeActive, focusState, resetToTopRequest, listState) {
        if (!routeActive) return@LaunchedEffect
        if (resetToTopRequest == focusState.appliedResetToTopRequest) return@LaunchedEffect
        listState.scrollToItem(0)
        focusState.appliedResetToTopRequest = resetToTopRequest
    }

    suspend fun animateViewportAndRequestFocus(
        requester: FocusRequester,
        isFocused: () -> Boolean,
        animateViewport: suspend () -> Unit,
    ) {
        coroutineScope {
            val viewportJob = launch { animateViewport() }
            val focusJob = async {
                requestFocusConfirmed(
                    requester = requester,
                    isFocused = isFocused,
                    attempts = 40,
                )
            }
            viewportJob.join()
            focusJob.await()
        }
    }

    val rowFocusState = rememberStableFocusRowState(
        state = focusState.rowFocusState,
        rowKeys = rowKeys,
        animateRowIntoView = { fromKey, rowKey ->
            val fromIndex = rowItemIndices[fromKey]
            val targetIndex = rowItemIndices[rowKey]
            if (fromIndex != null && targetIndex != null) {
                revealSectionItem(targetIndex, targetIndex.compareTo(fromIndex))
            }
        },
    ) { rowKey ->
        rowItemIndices[rowKey]?.let { listState.scrollToItem(it) }
    }

    suspend fun animateViewportAndRequestRow(
        rowKey: Any,
        animateViewport: suspend () -> Unit,
    ) {
        coroutineScope {
            val viewportJob = launch { animateViewport() }
            val focusJob = async { rowFocusState.requestRow(rowKey) }
            viewportJob.join()
            if (!focusJob.await()) rowFocusState.requestRow(rowKey)
        }
    }

    suspend fun requestNearestContentFocus(): Boolean {
        if (bannerState != null && (focusState.bannerSelected ||
                (!rowFocusState.hasSelectedItem() && focusState.restoreSectionActionTitle == null))) {
            listState.scrollToItem(0)
            return requestFocusConfirmed(bannerRequester, { bannerFocused })
        }
        if (rowFocusState.hasSelectedItem()) {
            // Moving left into the root navigation is a temporary spatial detour. Restore the
            // exact row, column and viewport that were active before focus entered the sidebar.
            val restoreItemIndex = focusState.firstVisibleItemIndex
            val restoreItemOffset = focusState.firstVisibleItemScrollOffset
            runCatching { listState.scrollToItem(restoreItemIndex, restoreItemOffset) }
            withFrameNanos { }
            val restored = rowFocusState.requestSelectedItem()
            runCatching { listState.scrollToItem(restoreItemIndex, restoreItemOffset) }
            withFrameNanos { }
            if (restored) return true
        }

        // With no prior content selection (for example on first app entry), use the normal
        // nearest top-level target.
        listState.scrollToItem(0)
        withFrameNanos { }
        if (!loggedIn && sectionRows.any { (section, _) -> section.title == "我的追番" }) {
            repeat(4) {
                runCatching { loggedOutBangumiFocusRequester.requestFocus() }
                withFrameNanos { }
                if (loggedOutBangumiFocused) return true
            }
            return false
        }
        if (rowKeys.isEmpty()) {
            // A section can legitimately be empty or fail to load. Its grid-only fallback
            // marker is not consumed here, so return to the selected tab itself instead of
            // leaving focus suspended or leaking the marker into another Home tab.
            return requestFocusConfirmed(
                requester = topFocusRequester,
                isFocused = { focusState.selectedTabIsFocused },
                attempts = 12,
            )
        }
        return rowFocusState.requestFirstItem()
    }

    SideEffect {
        if (floatingTopInset > 0.dp) focusState.requestContentFromTabs = {
            listState.scrollToItem(0)
            withFrameNanos { }
            val firstAction = sections.firstOrNull()?.title?.let(actionRequesters::get)
            when {
                bannerState != null -> requestFocusConfirmed(bannerRequester, { bannerFocused })
                firstAction != null -> requestFocusConfirmed(firstAction,
                    { focusedSectionActionTitle == sections.firstOrNull()?.title })
                !loggedIn && sections.firstOrNull()?.title == "我的追番" ->
                    requestFocusConfirmed(loggedOutBangumiFocusRequester, { loggedOutBangumiFocused })
                rowKeys.isNotEmpty() -> rowFocusState.requestFirstItem()
                else -> false
            }
        }
    }
    DisposableEffect(focusState, rowFocusState, listState, loggedIn) {
        // Sidebar return restores the selected content row when available; cold entry falls back
        // to the nearest top-level control.
        focusState.requestSelectedVideoFocus = ::requestNearestContentFocus
        onDispose {
            // A root-page departure clears the row selection before this composition is disposed.
            // Do not let the outgoing list write its stale viewport over that explicit reset.
            if (rowFocusState.hasSelectedItem()) {
                focusState.firstVisibleItemIndex = listState.firstVisibleItemIndex
                focusState.firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
            }
            focusState.requestSelectedVideoFocus = { false }
            focusState.requestContentFromTabs = { false }
        }
    }
    LaunchedEffect(focusState.selectedTabIsFocused) {
        if (floatingTopInset > 0.dp && focusState.selectedTabIsFocused) listState.scrollToItem(0)
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            focusState.viewportAtTop = index == 0 && offset == 0
            focusState.firstVisibleItemIndex = index
            focusState.firstVisibleItemScrollOffset = offset
        }
    }
    LaunchedEffect(listState, sections, loadingMore, hasMore, loadMoreError) {
        if (loadingMore || !hasMore || loadMoreError != null) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex >= listState.layoutInfo.totalItemsCount - 3) onLoadMore()
            }
    }
    LaunchedEffect(routeActive,
        focusState.restoreSectionActionTitle,
        actionRequesters.keys,
        restoreDataReady,
    ) {
        if (!routeActive || !restoreDataReady) return@LaunchedEffect
        val title = focusState.restoreSectionActionTitle ?: return@LaunchedEffect
        val requester = actionRequesters[title]
        if (requester == null) {
            // The old section may no longer exist after a refresh or account change. This is a
            // terminal restore outcome; keeping the marker would permanently suspend the sidebar.
            focusState.restoreSectionActionTitle = null
            return@LaunchedEffect
        }
        listState.scrollToItem(
            focusState.firstVisibleItemIndex,
            focusState.firstVisibleItemScrollOffset,
        )
        val restored = requestFocusConfirmed(
            requester = requester,
            isFocused = { focusedSectionActionTitle == title },
            attempts = 12,
        )
        DiagnosticLogger.event(
            category = "focus",
            name = "home_section_action_restore",
            fields = mapOf("restored" to restored, "title" to title),
        )
        focusState.restoreSectionActionTitle = null
    }
    LaunchedEffect(routeActive, focusState.restoreVideoFocus, rowKeys, restoreDataReady) {
        if (!routeActive || !focusState.restoreVideoFocus || !restoreDataReady) {
            return@LaunchedEffect
        }
        if (bannerState != null && focusState.restoreBannerFocus) {
            listState.scrollToItem(0)
            requestFocusConfirmed(bannerRequester, { bannerFocused }, attempts = 40)
            focusState.restoreBannerFocus = false
            focusState.restoreVideoFocus = false
            return@LaunchedEffect
        }
        withFrameNanos { }
        val restored = rowKeys.isNotEmpty() && rowFocusState.requestSelectedItem()
        if (!restored) {
            if (rowKeys.isNotEmpty()) {
                rowFocusState.requestFirstItem()
            } else {
                requestFocusConfirmed(
                    requester = topFocusRequester,
                    isFocused = { focusState.selectedTabIsFocused },
                    attempts = 12,
                )
            }
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "home_section_video_restore",
            fields = mapOf(
                "restored" to restored,
                "rowCount" to rowKeys.size,
                "fallback" to !restored,
            ),
        )
        // Empty/error content and a missing original row are terminal outcomes too.
        focusState.restoreVideoFocus = false
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides manualBringIntoViewSpec) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home-section-list")
            .graphicsLayer { alpha = if (bannerLayoutReady) 1f else 0f }
            .focusProperties { canFocus = bannerLayoutReady }
            .throttleTvVerticalKeys(verticalKeyThrottle),
        contentPadding = if (bannerState != null) PaddingValues(bottom = 54.dp)
            else PaddingValues(start = 8.dp, top = 8.dp + floatingTopInset, end = 8.dp, bottom = 54.dp),
        verticalArrangement = Arrangement.spacedBy(if (bannerState != null) 6.dp else 12.dp),
    ) {
        if (bannerState != null) item(key = "pgc-banner") {
            PgcBanner(bannerState, animeBanner, bannerRequester,
                autoRotate = routeActive && focusState.viewportAtTop,
                onFocused = { focused ->
                    bannerFocused = focused
                    if (focused) {
                        focusState.bannerSelected = true
                        rowFocusState.clearSelection()
                    }
                },
                onUp = { coroutineScope.launch {
                    requestFocusConfirmed(topFocusRequester, { focusState.selectedTabIsFocused })
                } },
                onDown = { coroutineScope.launch {
                    val first = sectionRows.firstOrNull()
                    val action = first?.first?.title?.let(actionRequesters::get)
                    focusState.bannerSelected = false
                    when {
                        action != null -> animateViewportAndRequestFocus(action,
                            { focusedSectionActionTitle == first.first.title }) {
                            revealSectionItem(sectionHeaderIndices.getValue(first.first.title), 1)
                        }
                        !loggedIn && first?.first?.title == "我的追番" ->
                            animateViewportAndRequestFocus(loggedOutBangumiFocusRequester, { loggedOutBangumiFocused }) {
                                revealSectionItem(sectionHeaderIndices.getValue("我的追番"), 1)
                            }
                        firstRowKey != null -> animateViewportAndRequestRow(firstRowKey) {
                            revealSectionItem(rowItemIndices.getValue(firstRowKey), 1)
                        }
                        else -> requestFocusConfirmed(topFocusRequester, { focusState.selectedTabIsFocused })
                    }
                } },
                height = bannerHeight,
                onOpen = {
                    focusState.restoreBannerFocus = true
                    focusState.restoreVideoFocus = true
                    onOpenBanner(it)
                })
        }
        sectionRows.forEachIndexed { sectionIndex, (section, rows) ->
            item(key = "${section.title}-header") {
                Column(Modifier.padding(sectionInsets).onSizeChanged {
                    if (sectionIndex == 0) firstHeaderHeightPx = it.height
                }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val actionRequester = actionRequesters[section.title]
                        val viewAllCategory = section.viewAllCategory
                        if (viewAllCategory != null && actionRequester != null) {
                            SectionNavigationTitle(
                                title = section.title,
                                focusRequester = actionRequester,
                                onFocusedChange = { focused ->
                                    if (focused) {
                                        focusState.bannerSelected = false
                                        focusedSectionActionTitle = section.title
                                    } else if (focusedSectionActionTitle == section.title) {
                                        focusedSectionActionTitle = null
                                    }
                                },
                                onClick = {
                                    focusState.firstVisibleItemIndex = listState.firstVisibleItemIndex
                                    focusState.firstVisibleItemScrollOffset =
                                        listState.firstVisibleItemScrollOffset
                                    focusState.restoreSectionActionTitle = section.title
                                    onOpenPgcIndex(viewAllCategory)
                                },
                                onMoveUp = if (sectionIndex == 0 && bannerState != null) {
                                    { coroutineScope.launch {
                                        animateViewportAndRequestFocus(bannerRequester, { bannerFocused }) {
                                            listState.animateScrollToItem(0)
                                        }
                                    }; Unit }
                                } else sectionRows.getOrNull(sectionIndex - 1)
                                    ?.let { (previousSection, previousRows) ->
                                        val previousRow = previousRows.lastOrNull()
                                        when {
                                            previousRow != null -> {
                                            val previousRowKey =
                                                "${previousSection.title}-row-${previousRow.first().id}"
                                            {
                                                coroutineScope.launch {
                                                    animateViewportAndRequestRow(previousRowKey) {
                                                        rowItemIndices[previousRowKey]?.let {
                                                            revealSectionItem(it, -1)
                                                        }
                                                    }
                                                }
                                            }
                                            }
                                            previousSection.title == "我的追番" && !loggedIn -> {
                                                {
                                                    coroutineScope.launch {
                                                        animateViewportAndRequestFocus(
                                                            loggedOutBangumiFocusRequester,
                                                            isFocused = { loggedOutBangumiFocused },
                                                        ) {
                                                            sectionHeaderIndices[previousSection.title]?.let {
                                                                revealSectionItem(it, -1)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            else -> null
                                        }
                                    },
                                onMoveDown = rows.firstOrNull()?.let { firstRow ->
                                    val firstRowKey = "${section.title}-row-${firstRow.first().id}"
                                    {
                                        coroutineScope.launch {
                                            animateViewportAndRequestRow(firstRowKey) {
                                                rowItemIndices[firstRowKey]?.let {
                                                    revealSectionItem(it, 1)
                                                }
                                            }
                                        }
                                    }
                                },
                            )
                        } else {
                            SectionTitle(title = section.title)
                        }
                        Spacer(Modifier.weight(1f))
                        when {
                            section.title == "我的追番" && actionRequester != null -> {
                                SectionActionButton(
                                    text = if (loggedIn) "我的追番" else "前往登录",
                                    focusRequester = actionRequester,
                                    onFocusedChange = { focused ->
                                        if (focused) {
                                            focusState.bannerSelected = false
                                            focusedSectionActionTitle = section.title
                                        } else if (focusedSectionActionTitle == section.title) {
                                            focusedSectionActionTitle = null
                                        }
                                    },
                                    onMoveUp = {
                                        coroutineScope.launch {
                                            // The wide action sits far to the right. Return to its
                                            // explicit vertical parent instead of a neighbouring tab.
                                            focusState.rowFocusState.cancelVerticalMoves()
                                            if (bannerState != null) {
                                                animateViewportAndRequestFocus(bannerRequester, { bannerFocused }) {
                                                    listState.animateScrollToItem(0)
                                                }
                                            } else requestFocusConfirmed(
                                                requester = topFocusRequester,
                                                isFocused = { focusState.selectedTabIsFocused },
                                                attempts = 12,
                                            )
                                        }
                                    },
                                    onMoveDown = rows.firstOrNull()?.let { firstRow ->
                                        val firstRowKey = "${section.title}-row-${firstRow.first().id}"
                                        {
                                            coroutineScope.launch {
                                                // Return to the saved column in this section with
                                                // the same controlled viewport animation used by
                                                // the card-to-header transition.
                                                animateViewportAndRequestRow(firstRowKey) {
                                                    rowItemIndices[firstRowKey]?.let {
                                                        revealSectionItem(it, 1)
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onClick = onOpenMyBangumi,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (shouldShowHomeBangumiEmptyState(section, loggedIn)) {
                        HomeBangumiEmptyState()
                    }
                    if (section.loading && section.videos.isEmpty() && loggedIn) {
                        BiliLoadingIndicator(message = "正在加载追番列表…", modifier = Modifier.fillMaxWidth().height(100.dp))
                    }
                    if (section.title == "我的追番" && rows.isEmpty() && !loggedIn) {
                        val nextTitle = sectionRows.getOrNull(sectionIndex + 1)?.first?.title
                        LoggedOutBangumiPrompt(
                            focusRequester = loggedOutBangumiFocusRequester,
                            leftFocusRequester = navigationFocusRequester,
                            onFocusedChange = { loggedOutBangumiFocused = it },
                            onMoveUp = if (bannerState != null) {
                                { coroutineScope.launch {
                                    animateViewportAndRequestFocus(bannerRequester, { bannerFocused }) {
                                        listState.animateScrollToItem(0)
                                    }
                                }; Unit }
                            } else null,
                            onMoveDown = nextTitle?.let { title ->
                                actionRequesters[title]?.let { requester ->
                                    {
                                        coroutineScope.launch {
                                            animateViewportAndRequestFocus(
                                                requester = requester,
                                                isFocused = { focusedSectionActionTitle == title },
                                            ) {
                                                sectionHeaderIndices[title]?.let {
                                                    revealSectionItem(it, 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            onClick = onOpenMyBangumi,
                        )
                    }
                    section.error?.let { errorMessage ->
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = errorMessage,
                                color = Color(0xFFFFA4B6),
                                fontSize = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(16.dp))
                            FocusButton(
                                text = "重试",
                                onClick = onRetry,
                                primary = false,
                            )
                        }
                    }
                }
            }
            rows.forEachIndexed { rowIndex, row ->
                val rowKey = "${section.title}-row-${row.first().id}"
                item(key = rowKey) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(sectionInsets).onSizeChanged {
                        if (sectionIndex == 0) firstRowHeights[row.first().id] = it.height
                    }) {
                        val cardWidth = (maxWidth - 18.dp * (columns - 1)) / columns
                        StableFocusRow(
                            itemCount = row.size,
                            state = rowFocusState,
                            rowKey = rowKey,
                            modifier = Modifier.fillMaxWidth(),
                            upFocusRequester = if (rowIndex == 0) {
                                actionRequesters[section.title]
                                    ?: (if (bannerState != null) bannerRequester else topFocusRequester).takeIf { rowKey == firstRowKey }
                            } else {
                                null
                            },
                            onUpFocusRequested = if (rowIndex == 0) {
                                (actionRequesters[section.title]
                                    ?: (if (bannerState != null) bannerRequester else topFocusRequester).takeIf { rowKey == firstRowKey })
                                    ?.let { requester ->
                                        {
                                            animateViewportAndRequestFocus(
                                                requester = requester,
                                                isFocused = {
                                                    if (actionRequesters[section.title] === requester) {
                                                        focusedSectionActionTitle == section.title
                                                    } else {
                                                        if (bannerState != null && rowKey == firstRowKey) bannerFocused else focusState.selectedTabIsFocused
                                                    }
                                                },
                                            ) {
                                                if (requester === bannerRequester) listState.animateScrollToItem(0)
                                                else sectionHeaderIndices[section.title]?.let {
                                                    revealSectionItem(it, -1)
                                                }
                                            }
                                        }
                                    }
                            } else {
                                null
                            },
                            downFocusRequester = if (rowIndex == rows.lastIndex) {
                                sectionRows.getOrNull(sectionIndex + 1)
                                    ?.first
                                    ?.title
                                    ?.let(actionRequesters::get)
                            } else {
                                null
                            },
                            onDownFocusRequested = sectionRows.getOrNull(sectionIndex + 1)
                                ?.first
                                ?.title
                                ?.takeIf(actionRequesters::containsKey)
                                ?.let { nextTitle ->
                                    {
                                        animateViewportAndRequestFocus(
                                            requester = actionRequesters.getValue(nextTitle),
                                            isFocused = { focusedSectionActionTitle == nextTitle },
                                        ) {
                                            sectionHeaderIndices[nextTitle]?.let {
                                                revealSectionItem(it, 1)
                                            }
                                        }
                                    }
                                },
                            leftFocusRequester = navigationFocusRequester,
                        ) { index, focusModifier ->
                            val video = row[index]
                            if (section.title == "我的追番" || section.title == "猜你喜欢") {
                                LandscapePosterVideoCard(
                                    video = video,
                                    officialFollowStyle = section.title == "我的追番",
                                    onClick = {
                                        focusState.restoreVideoFocus = true
                                        onOpenVideo(video)
                                    },
                                    modifier = focusModifier.width(cardWidth),
                                )
                            } else {
                                PosterVideoCard(
                                    video = video,
                                    onClick = {
                                        focusState.restoreVideoFocus = true
                                        onOpenVideo(video)
                                    },
                                    modifier = focusModifier.width(cardWidth),
                                )
                            }
                        }
                    }
                }
            }
            item(key = "${section.title}-footer") {
                Spacer(Modifier.height(4.dp))
            }
        }
        item {
            InfiniteLoadTrigger(
                itemCount = sections.firstOrNull { it.title == "猜你喜欢" }?.videos?.size ?: 0,
                loading = loadingMore,
                hasMore = hasMore,
                errorMessage = loadMoreError,
                onLoadMore = onLoadMore,
            )
        }
    }
}
}
}

@Composable
private fun SectionNavigationTitle(
    title: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onFocusedChange: (Boolean) -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    // Focus states retarget through the shared TV focus helpers (spring-backed floats for
    // transforms, short tween for colors), so the cue stays snappy even when this title is
    // brought into the viewport while already focused. No blur or layout remeasure.
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "sectionNavigationScale")
    val translateY by animateFloatAsState(if (focused) -2f else 0f, label = "sectionNavigationTranslateY")
    val elevation by animateFloatAsState(if (focused) 6f else 0f, label = "sectionNavigationElevation")
    val accentAlpha by animateFloatAsState(if (focused) 1f else 0.35f, label = "sectionNavigationAccentAlpha")
    val accentScaleY by animateFloatAsState(if (focused) 1f else 0.33f, label = "sectionNavigationAccentScaleY")
    val arrowShift by animateFloatAsState(if (focused) 3f else 0f, label = "sectionNavigationArrowShift")
    val background by animateColorAsState(
        if (focused) Color(0xFF151A26).copy(alpha = 0.72f) else Color.Transparent,
        label = "sectionNavigationBackground",
    )
    val borderColor by animateColorAsState(
        if (focused) Color.White else Color.Transparent,
        label = "sectionNavigationBorder",
    )
    Row(
        modifier = Modifier
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                val action = when (event.key) {
                    Key.DirectionUp -> onMoveUp
                    Key.DirectionDown -> onMoveDown
                    else -> null
                }
                if (action == null) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) action()
                true
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationY = translateY.dp.toPx()
            }
            .shadow(
                elevation = elevation.dp,
                shape = RoundedCornerShape(10.dp),
                ambientColor = Color.Black,
                spotColor = Color.Black.copy(alpha = 0.55f),
            )
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .border(
                width = 1.5.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp),
            )
            .diagnosticFocus("HomeScreen:2").onFocusChanged {
                focused = it.isFocused
                onFocusedChange(it.isFocused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .graphicsLayer {
                    scaleY = accentScaleY
                }
                .clip(RoundedCornerShape(2.dp))
                .background(BiliPink.copy(alpha = accentAlpha)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "›",
            color = if (focused) BiliPink else Color.White.copy(alpha = 0.6f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.graphicsLayer {
                translationX = arrowShift.dp.toPx()
            },
        )
    }
}

@Composable
private fun LoggedOutBangumiPrompt(
    focusRequester: FocusRequester,
    leftFocusRequester: FocusRequester?,
    onFocusedChange: (Boolean) -> Unit,
    onMoveDown: (() -> Unit)?,
    onClick: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        if (focused) Color.White else Color(0xFF151A26).copy(alpha = 0.94f),
        label = "bangumiLoginBackground",
    )
    val foreground = if (focused) Color(0xFF111827) else Color.White
    val secondary = if (focused) Color(0xFF4B5563) else BiliTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .focusProperties {
                if (leftFocusRequester != null) left = leftFocusRequester
            }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionUp && onMoveUp != null) {
                    if (event.type == KeyEventType.KeyDown) onMoveUp()
                    true
                } else if (event.key == Key.DirectionDown && onMoveDown != null) {
                    if (event.type == KeyEventType.KeyDown) onMoveDown()
                    true
                } else {
                    false
                }
            }
            .shadow(8.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(
                width = 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.1f),
                shape = RoundedCornerShape(16.dp),
            )
            .diagnosticFocus("HomeScreen:3").onFocusChanged {
                focused = it.isFocused
                onFocusedChange(it.isFocused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BiliLogo(compact = true)
        Spacer(Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "登录后同步你的追番",
                color = foreground,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "查看追番进度、更新状态和最近观看记录",
                color = secondary,
                fontSize = 13.sp,
            )
        }
        Text(
            text = "前往登录  ›",
            color = if (focused) BiliPink else Color.White.copy(alpha = 0.9f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SectionActionButton(
    text: String,
    focusRequester: FocusRequester,
    onFocusedChange: (Boolean) -> Unit = {},
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.055f else 1f, label = "sectionActionScale")
    val background by animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = 0.1f),
        label = "sectionActionBackground",
    )
    Box(
        modifier = Modifier
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                val action = when (event.key) {
                    Key.DirectionUp -> onMoveUp
                    Key.DirectionDown -> onMoveDown
                    else -> null
                }
                if (action == null) {
                    false
                } else {
                    if (event.type == KeyEventType.KeyDown) {
                        // Consume the vertical key before Compose's spatial search can briefly
                        // focus a diagonal neighbour while the controlled transition is running.
                        action()
                    }
                    true
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(9.dp))
            .background(background)
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(9.dp))
            .diagnosticFocus("HomeScreen:4").onFocusChanged {
                focused = it.isFocused
                onFocusedChange(it.isFocused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$text  ›",
            color = if (focused) Color(0xFF151A26) else Color.White.copy(alpha = 0.88f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun VideoFeed(
    videos: List<VideoItem>,
    focusState: HomeTabFocusState,
    onOpenVideo: (VideoItem) -> Unit,
    initialLoading: Boolean,
    loadingMore: Boolean,
    hasMore: Boolean,
    loadMoreError: String?,
    onLoadMore: () -> Unit,
    navigationFocusRequester: FocusRequester?,
    topFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    floatingTopInset: Dp = 0.dp,
    resetScrollOnTopFocus: Boolean = floatingTopInset > 0.dp,
    scrollingHeader: (@Composable () -> Unit)? = null,
    onScrollingHeaderFocusRequested: (suspend () -> Boolean)? = null,
) {
    val headerItems = if (scrollingHeader != null) 1 else 0
    val hostView = LocalView.current
    val gridState = if (scrollingHeader != null) remember {
        androidx.compose.foundation.lazy.grid.LazyGridState(
            firstVisibleItemIndex = focusState.firstVisibleItemIndex,
            firstVisibleItemScrollOffset = focusState.firstVisibleItemScrollOffset,
        )
    } else rememberLazyGridState(initialFirstVisibleItemIndex = focusState.firstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = focusState.firstVisibleItemScrollOffset,
    )
    val videoIds = remember(videos) { videos.map(VideoItem::id) }
    // LazyVerticalGrid already composes only the visible window. Passing the stable full list
    // avoids replacing the backing prefix every frame during cold start.
    val composedVideos = videos
    val requesters = rememberStableFocusRequesters(videoIds)
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()
    val verticalFocusMover = remember { GridVerticalFocusMover() }
    val coroutineScope = rememberCoroutineScope()
    val manualBringIntoViewSpec = rememberManualTvBringIntoViewSpec()
    val sidebarRestoreMutex = remember { Mutex() }
    val routeActive = LocalRouteActive.current

    suspend fun requestSelectedVideoFocus(restoreSavedViewport: Boolean = true): Boolean {
        val selectedId = focusState.selectedVideoId ?: run {
            DiagnosticLogger.warning("focus", "home_sidebar_restore_rejected", mapOf("reason" to "no_selection"))
            return false
        }
        val videoIndex = videos.indexOfFirst { it.id == selectedId }
        if (videoIndex < 0) {
            DiagnosticLogger.warning(
                "focus",
                "home_sidebar_restore_rejected",
                mapOf("reason" to "selection_not_in_latest_page", "videoCount" to videos.size),
            )
            return false
        }
        val requester = requesters[selectedId] ?: run {
            DiagnosticLogger.warning(
                "focus",
                "home_sidebar_restore_rejected",
                mapOf("reason" to "requester_missing", "videoIndex" to videoIndex),
            )
            return false
        }
        val restoreItemIndex = focusState.firstVisibleItemIndex
        val restoreItemOffset = focusState.firstVisibleItemScrollOffset
        focusState.focusedVideoId = null
        verticalFocusMover.cancel()
        if (
            restoreSavedViewport ||
            gridState.layoutInfo.visibleItemsInfo.none { it.index == videoIndex + headerItems }
        ) {
            runCatching {
                gridState.scrollToItem(
                    restoreItemIndex,
                    restoreItemOffset,
                )
            }
        }

        // Sidebar entry never changes the grid viewport, so its fast path deliberately avoids a
        // scrollToItem call. Scrolling an already visible lazy item can dispose and recreate the
        // exact FocusRequester during the hand-off frame, which made Right intermittently appear
        // to do nothing. Wait for attachment, then keep requesting the same saved card.
        repeat(60) { attempt ->
            withFrameNanos { }
            runCatching { requester.requestFocus() }
            withFrameNanos { }
            if (focusState.focusedVideoId == selectedId) {
                hostView.requestAsyncContentFrames()
                return true
            }
            if (!restoreSavedViewport && attempt == 12) {
                // This is only a recovery path for an unexpectedly disposed lazy item. Restore the
                // saved viewport—not the first row—then resume requests for the original card.
                runCatching {
                    gridState.scrollToItem(
                        restoreItemIndex,
                        restoreItemOffset,
                    )
                }
            }
            if (!restoreSavedViewport && attempt == 30) {
                // A stale/corrupted viewport must never make Right a dead key. Compose the exact
                // selected item by index; once focus is attached, normal grid state tracking takes
                // over from this deterministic recovery position.
                runCatching { gridState.scrollToItem(videoIndex + headerItems) }
            }
            delay(12)
        }
        DiagnosticLogger.warning(
            "focus",
            "home_sidebar_restore_rejected",
            fields = mapOf(
                "reason" to "focus_confirmation_timeout",
                "videoIndex" to videoIndex,
                "visible" to gridState.layoutInfo.visibleItemsInfo.any { it.index == videoIndex + headerItems },
            ),
        )
        return false
    }

    suspend fun requestSidebarReturnFocus(): Boolean = sidebarRestoreMutex.withLock {
        requestSelectedVideoFocus(restoreSavedViewport = false)
    }

    suspend fun requestSelectedTabFocus(): Boolean {
        if (scrollingHeader != null) {
            gridState.scrollToItem(0)
            withFrameNanos { }
        }
        val focused = onScrollingHeaderFocusRequested?.invoke() ?: requestFocusConfirmed(
            requester = topFocusRequester,
            isFocused = { focusState.selectedTabIsFocused },
            attempts = 12,
        )
        if (focused) {
            hostView.requestAsyncContentFrames()
        }
        return focused
    }

    suspend fun requestLastHomeFocus(): Boolean = if (focusState.returnToSelectedTab) {
        requestSelectedTabFocus()
    } else {
        requestSidebarReturnFocus()
    }

    // Page loading replaces `videos` with a longer list while the requester map and grid state
    // stay stable. Publish the newest callback after every successful recomposition so sidebar
    // return can resolve cards appended on page 2 and beyond instead of retaining page 1's list.
    SideEffect {
        focusState.requestSelectedVideoFocus = ::requestLastHomeFocus
        if (floatingTopInset > 0.dp) focusState.requestContentFromTabs = {
            gridState.scrollToItem(0)
            withFrameNanos { }
            val first = videos.firstOrNull()
            val requester = first?.id?.let(requesters::get)
            requester != null && requestFocusConfirmed(requester, { focusState.focusedVideoId == first?.id })
        }
    }
    DisposableEffect(focusState, gridState) {
        onDispose {
            if (!focusState.restoreVideoFocus && focusState.focusedVideoId != null) {
                focusState.firstVisibleItemIndex = gridState.firstVisibleItemIndex
                focusState.firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset
            }
            focusState.requestSelectedVideoFocus = { false }
            if (floatingTopInset > 0.dp) focusState.requestContentFromTabs = { false }
        }
    }
    // Keep the header's focus nodes attached while Popular switches snapshots or refreshes.
    // Apply the new snapshot's viewport to the existing grid instead of replacing its state.
    LaunchedEffect(focusState, focusState.rootViewportRevision) {
        if (scrollingHeader != null) {
            if (focusState.selectedTabIsFocused) gridState.scrollToItem(0)
            else gridState.scrollToItem(focusState.firstVisibleItemIndex, focusState.firstVisibleItemScrollOffset)
        }
    }
    LaunchedEffect(focusState, focusState.selectedTabIsFocused) {
        if (resetScrollOnTopFocus && focusState.selectedTabIsFocused) gridState.scrollToItem(0)
    }
    LaunchedEffect(gridState, focusState) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            focusState.viewportAtTop = index == 0 && offset == 0
            // Freeze the last content viewport as soon as focus leaves the grid. Sidebar focus
            // movement and failed focus probes must not overwrite the return destination.
            if (!focusState.restoreVideoFocus && focusState.focusedVideoId != null) {
                focusState.firstVisibleItemIndex = index
                focusState.firstVisibleItemScrollOffset = offset
            }
        }
    }
    LaunchedEffect(routeActive, focusState.restoreVideoFocus, initialLoading, videos.map(VideoItem::id)) {
        if (!routeActive || !focusState.restoreVideoFocus || initialLoading) {
            return@LaunchedEffect
        }
        if (videos.isEmpty()) {
            // The selected card disappeared or the request ended with an empty result. This is a
            // terminal restore outcome; leaving the marker set would suspend the root sidebar.
            focusState.selectedVideoId = null
            focusState.focusedVideoId = null
            focusState.restoreVideoFocus = false
            return@LaunchedEffect
        }
        val restored = requestSelectedVideoFocus()
        if (!restored) requestSelectedTabFocus()
        DiagnosticLogger.event(
            category = "focus",
            name = "home_grid_video_restore",
            fields = mapOf("restored" to restored, "videoId" to focusState.selectedVideoId.orEmpty()),
        )
        focusState.restoreVideoFocus = false
    }
    LaunchedEffect(focusState.focusFirstVideoAfterRefresh, initialLoading, videoIds) {
        if (!focusState.focusFirstVideoAfterRefresh || initialLoading) return@LaunchedEffect
        if (videos.isEmpty()) {
            focusState.focusFirstVideoAfterRefresh = false
            return@LaunchedEffect
        }
        val firstVideo = videos.first()
        val requester = requesters[firstVideo.id] ?: run {
            // The fallback target is no longer attachable; consume the marker so the shell does
            // not stay suspended waiting for a card that cannot receive focus.
            focusState.focusFirstVideoAfterRefresh = false
            return@LaunchedEffect
        }
        focusState.firstVisibleItemIndex = 0
        focusState.firstVisibleItemScrollOffset = 0
        focusState.selectedVideoId = firstVideo.id
        focusState.focusedVideoId = null
        runCatching { gridState.scrollToItem(0) }
        val focused = requestFocusConfirmed(
            requester = requester,
            isFocused = { focusState.focusedVideoId == firstVideo.id },
            attempts = 12,
        )
        if (focused) {
            hostView.requestAsyncContentFrames()
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "home_refresh_first_video_focus",
            fields = mapOf("focused" to focused, "videoId" to firstVideo.id),
        )
        focusState.focusFirstVideoAfterRefresh = false
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val columns = compactCardColumns((maxWidth - 16.dp).value, 4, LocalCompactUi.current)
        CompositionLocalProvider(LocalBringIntoViewSpec provides manualBringIntoViewSpec) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .throttleTvVerticalKeys(verticalKeyThrottle),
            contentPadding = PaddingValues(start = 8.dp, top = 8.dp + floatingTopInset, end = 8.dp, bottom = 46.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            if (scrollingHeader != null) item(key = "feed-controls", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                scrollingHeader()
            }
            gridItemsIndexed(composedVideos, key = { _, video -> video.id }) { index, video ->
                val focusRequester = requesters.getOrPut(video.id) { FocusRequester() }
                FeedVideoCard(
                    video = video,
                    onClick = {
                        // Match the index page: save one exact viewport snapshot before navigation,
                        // then restore that snapshot before requesting the original card's focus.
                        focusState.firstVisibleItemIndex = gridState.firstVisibleItemIndex
                        focusState.firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset
                        focusState.selectedVideoId = video.id
                        focusState.restoreVideoFocus = true
                        onOpenVideo(video)
                    },
                    modifier = Modifier
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            val horizontalStep = when (event.key) {
                                Key.DirectionLeft -> -1
                                Key.DirectionRight -> 1
                                else -> 0
                            }
                            if (horizontalStep != 0) {
                                val column = index % columns
                                val targetColumn = column + horizontalStep
                                val targetIndex = index + horizontalStep
                                if (targetColumn in 0 until columns && targetIndex in videos.indices) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        verticalFocusMover.cancel()
                                        requesters[videos[targetIndex].id]?.let { requester ->
                                            runCatching { requester.requestFocus() }
                                        }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (event.type == KeyEventType.KeyDown) {
                                    verticalFocusMover.cancel()
                                }
                                return@onPreviewKeyEvent false
                            }
                            val step = when (event.key) {
                                Key.DirectionUp -> -1
                                Key.DirectionDown -> 1
                                else -> return@onPreviewKeyEvent false
                            }
                            val targetIndex = index + step * columns
                            if (targetIndex < 0) {
                                if (event.type == KeyEventType.KeyDown) {
                                    // A held Up key can leave an earlier async grid move in flight.
                                    // Cancel it and hand focus directly to the selected tab so the
                                    // first card cannot flash between two tab-focus attempts.
                                    verticalFocusMover.cancel()
                                    runCatching { topFocusRequester.requestFocus() }
                                    coroutineScope.launch {
                                        // Cancellation can otherwise freeze animateScrollBy on an
                                        // intermediate pixel. Normalize the grid after focus has
                                        // left it so row one is always fully visible under the tab
                                        // bar, including the last repeat of a held Up key.
                                        runCatching { gridState.scrollToItem(0, 0) }
                                        withFrameNanos { }
                                        if (onScrollingHeaderFocusRequested != null) onScrollingHeaderFocusRequested()
                                        else runCatching { topFocusRequester.requestFocus() }
                                    }
                                }
                                return@onPreviewKeyEvent true
                            }
                            if (targetIndex >= videos.size) {
                                if (event.type == KeyEventType.KeyDown && step > 0) onLoadMore()
                                return@onPreviewKeyEvent true
                            }
                            if (event.type == KeyEventType.KeyDown) {
                                // Load-more is tied to an intentional downward browse. Merely
                                // restoring focus from the sidebar must not make an already visible
                                // bottom row flash a loading state.
                                if (step > 0 && targetIndex >= videos.lastIndex - 8) onLoadMore()
                                verticalFocusMover.enqueue(
                                    scope = coroutineScope,
                                    index = index,
                                    step = step,
                                ) { current, direction ->
                                        val nextIndex = current + direction * columns
                                        val nextVideo = videos.getOrNull(nextIndex)
                                            ?: return@enqueue null
                                        val nextRequester = requesters[nextVideo.id]
                                            ?: return@enqueue null
                                        // The focus ring responds on the first frame; only the
                                        // clipped distance is animated underneath it.
                                        runCatching { nextRequester.requestFocus() }
                                        withFrameNanos { }
                                        gridState.animateItemIntoViewSafeZone(nextIndex + headerItems)
                                        var focused = false
                                        repeat(4) {
                                            runCatching { nextRequester.requestFocus() }
                                            withFrameNanos { }
                                            if (focusState.focusedVideoId == nextVideo.id) {
                                                focused = true
                                                return@repeat
                                            }
                                        }
                                        nextIndex.takeIf { focused }
                                }
                            }
                            true
                        }
                        .diagnosticFocus("HomeScreen:5").onFocusChanged { focus ->
                            if (focus.isFocused) {
                                focusState.focusedVideoId = video.id
                                focusState.selectedVideoId = video.id
                                focusState.returnToSelectedTab = false
                                focusState.firstVisibleItemIndex = gridState.firstVisibleItemIndex
                                focusState.firstVisibleItemScrollOffset =
                                    gridState.firstVisibleItemScrollOffset
                            } else if (focusState.focusedVideoId == video.id) {
                                focusState.focusedVideoId = null
                            }
                        }
                        .then(
                            Modifier.focusProperties {
                                if (index < columns) up = topFocusRequester
                                if (index % columns == 0 && navigationFocusRequester != null) {
                                    left = navigationFocusRequester
                                }
                            },
                        ),
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                InfiniteLoadTrigger(
                    itemCount = videos.size,
                    loading = loadingMore,
                    hasMore = hasMore,
                    errorMessage = loadMoreError,
                    autoLoad = true,
                    showStatus = false,
                    onLoadMore = onLoadMore,
                )
            }
        }
        }
    }
}
@Composable
internal fun FeedVideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VideoCard(video = video, onClick = onClick, modifier = modifier, width = null,
        imageUrl = if (video.isPgc) video.landscapeCoverUrl.ifBlank { video.coverUrl } else video.coverUrl)
}

private suspend fun loadBangumiSections(cookie: String): SectionBundle {
    val page = BiliApiClient.pgcPcTab(isBangumi = true, cookie = cookie)
    fun module(title: String) = page.modules.firstOrNull { it.title == title }?.videos.orEmpty()
    return SectionBundle(
        sections = listOf(
            HomeSection("我的追番", "", emptyList(), loading = cookie.isNotBlank()),
            HomeSection("番剧推荐", "", module("番剧推荐"), viewAllCategory = PgcIndexCategory.BANGUMI),
            HomeSection("国创推荐", "", module("国创推荐"), viewAllCategory = PgcIndexCategory.GUOCHUANG),
            HomeSection("猜你喜欢", "", module("猜你喜欢")),
        ),
        nextCursor = page.nextCursor,
        hasMore = page.hasMore,
    )
}

private suspend fun loadCinemaSections(cookie: String): SectionBundle = coroutineScope {
    val page = BiliApiClient.pgcPcTab(isBangumi = false, cookie = cookie)
    fun module(title: String) = page.modules.firstOrNull { it.title == title }?.videos.orEmpty()
    SectionBundle(
        sections = listOf(
            HomeSection("正在热播", "", module("正在热播")),
            HomeSection(
                "电影热播",
                "",
                module("电影热播"),
                viewAllCategory = PgcIndexCategory.MOVIE,
            ),
            HomeSection(
                "电视剧热播",
                "",
                module("电视剧热播"),
                viewAllCategory = PgcIndexCategory.TV,
            ),
            HomeSection(
                "纪录片热播",
                "",
                module("纪录片热播"),
                viewAllCategory = PgcIndexCategory.DOCUMENTARY,
            ),
            HomeSection(
                "综艺热播",
                "",
                module("综艺热播"),
                viewAllCategory = PgcIndexCategory.VARIETY,
            ),
            HomeSection("猜你喜欢", "", module("猜你喜欢")),
        ),
        nextCursor = page.nextCursor,
        hasMore = page.hasMore,
    )
}

@Composable
private fun HomeTabBar(
    selected: HomeTab,
    tabs: List<HomeTab>,
    focusRequesters: Map<HomeTab, FocusRequester>,
    onTabFocusChanged: (HomeTab, Boolean) -> Unit,
    onSelected: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            tabs.forEach { tab ->
                HomeTabItem(
                    tab = tab,
                    selected = tab == selected,
                    focusRequester = focusRequesters.getValue(tab),
                    onFocusedChange = { focused -> onTabFocusChanged(tab, focused) },
                    onClick = { onSelected(tab) },
                )
            }
        }
    }
}

@Composable
private fun HomeTabItem(
    tab: HomeTab,
    selected: Boolean,
    focusRequester: FocusRequester,
    onFocusedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val compact = LocalCompactUi.current
    val color = when {
        focused -> Color.White
        selected -> BiliPink
        else -> BiliTextSecondary
    }
    Column(
        Modifier.focusRequester(focusRequester)
            .onPreviewKeyEvent { it.key == Key.DirectionUp }
            .diagnosticFocus("HomeFloatingTab:${tab.name}").onFocusChanged {
                focused = it.isFocused
                onFocusedChange(focused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(tab.title, color = color, fontSize = if (compact) 15.sp else 17.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            style = androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .7f), blurRadius = 4f)),
        )
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(18.dp).height(2.dp).clip(RoundedCornerShape(1.dp))
            .background(if (selected || focused) color else Color.Transparent))
    }
}

@Composable
internal fun FeedTopFocusItem(
    title: String,
    selected: Boolean,
    focusRequester: FocusRequester,
    horizontalPadding: Dp = 22.dp,
    verticalPadding: Dp = 9.dp,
    onFocusedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        when {
            focused -> Color.White
            selected -> BiliPink.copy(alpha = 0.14f)
            else -> Color.Transparent
        },
        label = "homeTabBackground",
    )
    val foreground = when {
        focused -> Color(0xFF111827)
        selected -> BiliPink
        else -> BiliTextSecondary
    }
    val scale by animateFloatAsState(
        if (focused) 1.05f else 1f,
        label = "homeTabScale",
    )

    Column(
        modifier = Modifier
            .focusRequester(focusRequester)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .border(
                width = 1.dp,
                color = when {
                    focused -> Color.White
                    selected -> BiliPink.copy(alpha = 0.4f)
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(12.dp),
            )
            .diagnosticFocus("HomeScreen:7").onFocusChanged {
                focused = it.isFocused
                onFocusedChange(focused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            color = foreground,
            fontSize = 17.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
        )
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 28.dp else 0.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            if (focused) Color(0xFF111827) else BiliPink,
                            if (focused) Color(0xFF111827) else BiliStarPurple,
                        ),
                    ),
                ),
        )
    }
}

@Composable
internal fun PosterVideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleMaxLines: Int = 2,
    posterAspectRatio: Float = 3f / 4f,
) {
    var focused by remember { mutableStateOf(false) }
    val requestHostFrame = rememberRequestCoverFrame()
    val ringAlpha by animateFloatAsState(
        if (focused) 1f else 0f,
        label = "posterCardRingAlpha",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .tvCardFocusMotion(ringAlpha)
            .diagnosticFocus("HomeScreen:8").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(posterAspectRatio),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(video.accentStart), Color(video.accentEnd)),
                        ),
                    ),
            ) {
            rememberVideoCoverImageRequest(
                url = video.coverUrl,
                width = com.bili.tv.ui.components.HOME_POSTER_COVER_WIDTH,
                height = com.bili.tv.ui.components.HOME_POSTER_COVER_HEIGHT,
            )?.let { imageRequest ->
                AsyncImage(
                    model = imageRequest,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { requestHostFrame() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.58f)),
                        ),
                    ),
            )
            if (video.badge.isNotBlank()) {
                CoverBadge(
                    text = video.badge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp),
                )
            }
            val cornerLabel = if (video.isPgc) {
                video.rating.takeIf(String::isNotBlank)?.let { "${it}分" }.orEmpty()
            } else {
                video.duration
            }
            if (cornerLabel.isNotBlank()) {
                Text(
                    text = cornerLabel,
                    color = if (video.isPgc) Color(0xFFFFD76A) else Color.White,
                    fontSize = 11.sp,
                    fontWeight = if (video.isPgc) FontWeight.Bold else FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(9.dp),
                )
            }
            }
            FocusRingOverlay(
                visibleAlpha = ringAlpha,
                cornerRadius = 10.dp,
                modifier = Modifier.matchParentSize(),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = video.title,
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = titleMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = video.subtitle,
            color = BiliTextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun LandscapePosterVideoCard(
    video: VideoItem,
    modifier: Modifier = Modifier,
    officialFollowStyle: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val requestHostFrame = rememberRequestCoverFrame()
    val ringAlpha by animateFloatAsState(
        if (focused) 1f else 0f,
        label = "landscapeCardRingAlpha",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .tvCardFocusMotion(ringAlpha)
            .diagnosticFocus("HomeScreen:9").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(video.accentStart), Color(video.accentEnd)),
                        ),
                    ),
            ) {
                rememberVideoCoverImageRequest(
                    url = video.landscapeCoverUrl.ifBlank { video.coverUrl },
                    width = com.bili.tv.ui.components.VIDEO_COVER_WIDTH,
                    height = com.bili.tv.ui.components.VIDEO_COVER_HEIGHT,
                )?.let { imageRequest ->
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { requestHostFrame() },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.6f)),
                        ),
                    ),
            )
            if (video.badge.isNotBlank()) {
                CoverBadge(
                    text = video.badge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp),
                )
            }
            if (!officialFollowStyle) {
                Text(
                    text = video.category,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(9.dp),
                )
            }
            val cornerLabel = if (officialFollowStyle) {
                video.duration
            } else if (video.isPgc) {
                video.rating.takeIf(String::isNotBlank)?.let { "${it}分" }.orEmpty()
            } else {
                video.duration
            }
            if (cornerLabel.isNotBlank()) {
                Text(
                    text = cornerLabel,
                    color = if (video.isPgc && !officialFollowStyle) {
                        Color(0xFFFFD76A)
                    } else {
                        Color.White
                    },
                    fontSize = 11.sp,
                    fontWeight = if (video.isPgc || officialFollowStyle) {
                        FontWeight.Bold
                    } else {
                        FontWeight.SemiBold
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(9.dp),
                )
            }
            }
            FocusRingOverlay(
                visibleAlpha = ringAlpha,
                cornerRadius = 10.dp,
                modifier = Modifier.matchParentSize(),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = video.title,
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = if (officialFollowStyle) {
                followedBangumiProgressText(video)
            } else {
                video.subtitle
            },
            color = BiliTextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
