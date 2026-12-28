package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.TV_LIVE_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.canRequestNextPage
import com.bili.tv.ui.components.TvRefreshStatus
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class LiveCategory(
    internal val title: String,
    internal val parentAreaId: Int? = null,
) {
    Following("关注"),
    Recommended("推荐"),
    OnlineGames("网游", 2),
    MobileGames("手游", 3),
    SinglePlayer("单机游戏", 6),
    Entertainment("娱乐", 1),
    Radio("电台", 5),
    VirtualStreamer("虚拟主播", 9),
    Life("生活", 10),
    Knowledge("知识", 11),
    Events("赛事", 13),
    Interactive("互动玩法", 15),
    Shopping("购物", 16),
}

@Stable
internal class LiveScreenState {
    internal var selectedCategory by mutableStateOf(LiveCategory.Recommended)
    private val focusStates = mutableMapOf<LiveCategory, HomeTabFocusState>()
    internal val focusState: HomeTabFocusState
        get() = focusState(selectedCategory)

    internal var rooms by mutableStateOf<List<VideoItem>>(emptyList())
    internal var loading by mutableStateOf(true)
    internal var loadingMore by mutableStateOf(false)
    internal var error by mutableStateOf<String?>(null)
    internal var loadMoreError by mutableStateOf<String?>(null)
    internal var page by mutableIntStateOf(0)
    internal var hasMore by mutableStateOf(true)
    internal var reloadKey by mutableIntStateOf(0)
    internal var loadedContentKey: String? = null
    internal var loadedCategory: LiveCategory? = null
    internal var loadedSessionRevision: Int? = null
    internal var lastSuccessfulAtMs: Long = 0L

    internal fun focusState(category: LiveCategory): HomeTabFocusState =
        focusStates.getOrPut(category) { HomeTabFocusState() }

    internal fun resetFocusForRootEntry() {
        selectedCategory = LiveCategory.Recommended
        focusState(LiveCategory.Recommended).resetForLiveRootEntry()
    }

    internal fun selectCategory(category: LiveCategory) {
        if (selectedCategory == category) {
            focusState(category).apply {
                resetFeedPosition()
                restoreVideoFocus = false
                focusFirstVideoAfterRefresh = false
                returnToSelectedTab = false
            }
            // Refreshing the same category replaces the grid content. Bump the identity so the
            // actual LazyGridState is recreated together with the saved position reset.
            focusState(category).rootViewportRevision++
            reloadKey++
            return
        }
        selectedCategory = category
        rooms = emptyList()
        page = 0
        loading = true
        loadingMore = false
        error = null
        loadMoreError = null
    }
}

private fun HomeTabFocusState.resetForLiveRootEntry() {
    resetFeedPosition()
    restoreVideoFocus = false
    restoreSectionActionTitle = null
    focusFirstVideoAfterRefresh = false
    returnToSelectedTab = false
    selectedTabIsFocused = false
    rootViewportRevision++
}

private fun HomeTabFocusState.resetFeedPosition() {
    rowFocusState.clearSelection()
    selectedVideoId = null
    focusedVideoId = null
    firstVisibleItemIndex = 0
    firstVisibleItemScrollOffset = 0
}

@Composable
internal fun LiveScreen(
    state: LiveScreenState,
    cookie: String,
    sessionRevision: Int,
    onPlayRoom: (VideoItem) -> Unit,
) {
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    val categories = remember { LiveCategory.entries.toList() }
    val categoryFocusRequesters = remember { categories.associateWith { FocusRequester() } }
    val categoryListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val category = state.selectedCategory
    val focusState = state.focusState
    val topFocusRequester = categoryFocusRequesters.getValue(category)
    val contentKey = "${category.name}:$sessionRevision:${state.reloadKey}"
    val latestContentKey by androidx.compose.runtime.rememberUpdatedState(contentKey)

    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current
    LaunchedEffect(routeActive, category, sessionRevision, routeActivation.sequence) {
        if (!routeActive || !routeActivation.shouldRefreshStaleContent) return@LaunchedEffect
        if (
            state.loadedContentKey != contentKey ||
            state.loading ||
            state.loadingMore
        ) {
            return@LaunchedEffect
        }
        if (shouldRefreshTvContent(state.lastSuccessfulAtMs, System.currentTimeMillis(), TV_LIVE_REFRESH_TTL_MS)) {
            state.reloadKey++
        }
    }

    suspend fun loadPage(target: LiveCategory, page: Int): BiliApiClient.LiveRoomPage = when (target) {
        LiveCategory.Following -> BiliApiClient.followedLiveRooms(cookie, page)
        LiveCategory.Recommended -> BiliApiClient.liveRooms(page)
        else -> BiliApiClient.liveAreaRooms(
            parentAreaId = target.parentAreaId ?: error("直播分区无效"),
            page = page,
        )
    }

    LaunchedEffect(contentKey) {
        if (state.loadedContentKey == contentKey) return@LaunchedEffect
        val preserveVisibleRooms =
            state.loadedCategory == category &&
                state.loadedSessionRevision == sessionRevision &&
                state.rooms.isNotEmpty()
        state.loading = true
        state.loadingMore = false
        state.loadMoreError = null
        try {
        runCatching { loadPage(category, page = 1) }
            .onSuccess { page ->
                if (state.selectedCategory != category) return@onSuccess
                state.error = null
                state.rooms = page.items
                state.page = page.page
                state.hasMore = page.hasMore
                state.loadedContentKey = contentKey
                state.loadedCategory = category
                state.loadedSessionRevision = sessionRevision
                state.lastSuccessfulAtMs = System.currentTimeMillis()
                // Loading is not a navigation action. Keep the sidebar/category focus;
                // only an explicit Right-from-sidebar request may target the grid.
            }
            .onFailure { error ->
                if (error is CancellationException) throw error
                if (state.selectedCategory != category) return@onFailure
                if (!preserveVisibleRooms) {
                    state.rooms = emptyList()
                    state.page = 0
                    state.hasMore = false
                }
                state.error = error.message ?: "直播内容加载失败"
                state.loadedContentKey = contentKey
                state.loadedCategory = category
                state.loadedSessionRevision = sessionRevision
            }
        } finally {
            if (latestContentKey == contentKey) state.loading = false
        }
    }

    fun requestLoadMore() {
        if (!canRequestNextPage(state.loading || state.loadingMore, state.hasMore, state.error)) return
        state.loadingMore = true
        scope.launch {
            val nextPage = state.page + 1
            try {
            runCatching { loadPage(category, nextPage) }
                .onSuccess { page ->
                    if (latestContentKey != contentKey) return@onSuccess
                    val previousPage = state.page
                    val existing = state.rooms.asSequence().map(VideoItem::liveRoomId).toHashSet()
                    val appended = page.items.filter { it.liveRoomId !in existing }
                    state.loadMoreError = null
                    state.rooms = state.rooms + appended
                    state.page = page.page
                    state.hasMore = page.hasMore && page.page > previousPage
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (latestContentKey == contentKey) {
                        state.loadMoreError = error.message ?: "更多直播加载失败"
                    }
                }
            } finally {
                if (latestContentKey == contentKey) state.loadingMore = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 38.dp, top = 20.dp, end = 48.dp),
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            state = categoryListState,
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(categories, key = { _, item -> item.name }) { index, item ->
                FeedTopFocusItem(
                    title = item.title,
                    selected = item == category,
                    focusRequester = categoryFocusRequesters.getValue(item),
                    horizontalPadding = 16.dp,
                    verticalPadding = 8.dp,
                    onFocusedChange = { focused ->
                        val itemFocusState = state.focusState(item)
                        itemFocusState.selectedTabIsFocused = focused
                        if (focused) {
                            itemFocusState.returnToSelectedTab = true
                            scope.launch {
                                categoryListState.animateScrollToItem((index - 1).coerceAtLeast(0))
                            }
                        }
                    },
                    onClick = { state.selectCategory(item) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        val hasRooms = state.rooms.isNotEmpty()
        LaunchedEffect(routeActive,
            state.loading,
            state.error,
            hasRooms,
            focusState.restoreVideoFocus,
            focusState.focusFirstVideoAfterRefresh,
        ) {
            if (routeActive && !state.loading && !hasRooms) {
                // Loading/error/empty states have no card target. Consume stale player-return and
                // sidebar fallback markers so the root shell cannot remain suspended forever.
                focusState.selectedVideoId = null
                focusState.focusedVideoId = null
                focusState.restoreVideoFocus = false
                focusState.focusFirstVideoAfterRefresh = false
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            when {
                state.loading && !hasRooms && state.error == null -> BiliLoadingIndicator(
                    message = "正在加载${category.title}直播…",
                    modifier = Modifier.fillMaxSize(),
                )

                state.error != null && !hasRooms -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    TvErrorState(message = state.error.orEmpty(), onRetry = {
                        if (!state.loading) state.reloadKey++
                    }, loading = state.loading)
                }

                !hasRooms -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (category == LiveCategory.Following && cookie.isBlank()) {
                            "登录后可查看关注主播的直播"
                        } else if (category == LiveCategory.Following) {
                            "关注的主播暂时没有开播"
                        } else {
                            "这个分区暂时没有直播"
                        },
                        color = BiliTextSecondary,
                        fontSize = 15.sp,
                    )
                }

                else -> key(
                    "${category.name}:$sessionRevision:${focusState.rootViewportRevision}",
                ) {
                    VideoFeed(
                        videos = state.rooms,
                        focusState = focusState,
                        onOpenVideo = onPlayRoom,
                        initialLoading = state.loading,
                        loadingMore = state.loadingMore,
                        hasMore = state.hasMore && state.error == null,
                        loadMoreError = state.loadMoreError,
                        onLoadMore = ::requestLoadMore,
                        navigationFocusRequester = navigationFocusRequester,
                        topFocusRequester = topFocusRequester,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (hasRooms) {
                TvRefreshStatus(
                    errorMessage = state.error,
                    onRetry = { if (!state.loading) state.reloadKey++ },
                    loading = state.loading,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp),
                )
            }
        }
    }
}
