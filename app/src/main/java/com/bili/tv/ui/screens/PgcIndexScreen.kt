package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import android.view.KeyEvent as AndroidKeyEvent

import androidx.activity.compose.BackHandler
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.TV_PGC_INDEX_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.TvLoadMoreState
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.TV_FOCUS_BUTTON_SCALE
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.animateItemIntoView
import com.bili.tv.ui.components.rememberStableFocusRequesters
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val PGC_INDEX_PAGE_SIZE = 40
private const val PGC_INDEX_PREFETCH_DISTANCE = 15
internal const val PGC_INDEX_COLUMN_COUNT = 5
private const val PGC_INDEX_FOCUS_SCROLL_DURATION_MS = 220

internal fun pgcIndexVerticalTarget(
    videoIndex: Int,
    videoCount: Int,
    direction: Int,
): Int? {
    if (videoIndex !in 0 until videoCount || direction != -1 && direction != 1) return null
    return (videoIndex + direction * PGC_INDEX_COLUMN_COUNT)
        .takeIf { it in 0 until videoCount }
}

internal fun pgcIndexHorizontalTarget(
    videoIndex: Int,
    videoCount: Int,
    direction: Int,
): Int? {
    if (videoIndex !in 0 until videoCount || direction != -1 && direction != 1) return null
    val rowStart = (videoIndex / PGC_INDEX_COLUMN_COUNT) * PGC_INDEX_COLUMN_COUNT
    val rowEnd = minOf(rowStart + PGC_INDEX_COLUMN_COUNT, videoCount)
    return (videoIndex + direction)
        .takeIf { it in rowStart until rowEnd }
}

internal fun pgcIndexAdjacentFilterOptionIndex(
    sourceOptionIndex: Int,
    targetOptionCount: Int,
): Int? = sourceOptionIndex
    .takeIf { it >= 0 && targetOptionCount > 0 }
    ?.coerceAtMost(targetOptionCount - 1)

enum class PgcIndexCategory(
    val title: String,
    val seasonType: Int,
) {
    BANGUMI("番剧索引", 1),
    GUOCHUANG("番剧索引", 1),
    MOVIE("电影热播", 2),
    TV("电视剧热播", 5),
    DOCUMENTARY("纪录片热播", 3),
    VARIETY("综艺热播", 7);

    val filterLabel: String
        get() = when (this) {
            BANGUMI -> "番剧"
            GUOCHUANG -> "国创"
            MOVIE -> "电影"
            TV -> "电视剧"
            DOCUMENTARY -> "纪录片"
            VARIETY -> "综艺"
    }
}

@Stable
internal class PgcIndexScreenState(initialCategory: PgcIndexCategory) {
    internal val activeCategoryState = mutableStateOf(initialCategory)
    internal val conditionsState = mutableStateOf<BiliApiClient.PgcIndexConditions?>(null)
    internal val selectedFiltersState = mutableStateOf<Map<String, String>>(emptyMap())
    internal val selectedOrderState = mutableStateOf<BiliApiClient.PgcIndexOrder?>(null)
    internal val videosState = mutableStateOf<List<VideoItem>>(emptyList())
    internal val totalState = mutableIntStateOf(0)
    internal val currentPageState = mutableIntStateOf(1)
    internal val hasMoreState = mutableStateOf(false)
    internal val loadingState = mutableStateOf(true)
    internal val loadingMoreState = mutableStateOf(false)
    internal val loadMoreErrorState = mutableStateOf<String?>(null)
    internal val errorState = mutableStateOf<String?>(null)
    internal val showMoreFiltersState = mutableStateOf(false)
    internal val reloadKeyState = mutableIntStateOf(0)
    internal val conditionsReloadKeyState = mutableIntStateOf(0)
    internal val loadMoreKeyState = mutableIntStateOf(0)

    internal var loadedConditionsKey: String? = null
    internal var loadedContentKey: String? = null
    internal var loadedContentBaseKey: String? = null
    internal var lastSuccessfulAtMs: Long = 0L
    internal var selectedVideoId: String? = null
    internal var focusedVideoId: String? = null
    internal var firstVisibleItemIndex: Int = 0
    internal var firstVisibleItemScrollOffset: Int = 0
    internal var selectedVideoViewportItemIndex: Int = 0
    internal var selectedVideoViewportItemOffset: Int = 0
    internal var restoreVideoFocus by mutableStateOf(false)
    // Any filter/category/layout switch gets a fresh grid identity. A Detail/Player return does
    // not change this revision and therefore keeps the exact viewport instance for restoration.
    internal var viewportRevision by mutableIntStateOf(0)
    internal var requestSelectedVideoFocus: suspend () -> Boolean = { false }
    internal val loadMoreGate = LoadMoreRequestGate()

    internal fun changeCategory(category: PgcIndexCategory) {
        if (activeCategoryState.value == category) return
        activeCategoryState.value = category
        conditionsState.value = null
        selectedFiltersState.value = emptyMap()
        selectedOrderState.value = null
        videosState.value = emptyList()
        totalState.intValue = 0
        currentPageState.intValue = 1
        hasMoreState.value = false
        loadingState.value = true
        loadingMoreState.value = false
        loadMoreErrorState.value = null
        errorState.value = null
        showMoreFiltersState.value = false
        reloadKeyState.intValue = 0
        conditionsReloadKeyState.intValue = 0
        loadMoreKeyState.intValue = 0
        loadedConditionsKey = null
        loadedContentKey = null
        selectedVideoId = null
        focusedVideoId = null
        firstVisibleItemIndex = 0
        firstVisibleItemScrollOffset = 0
        selectedVideoViewportItemIndex = 0
        selectedVideoViewportItemOffset = 0
        restoreVideoFocus = false
        viewportRevision++
        loadMoreGate.reset()
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun PgcIndexScreen(
    state: PgcIndexScreenState,
    onBack: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
) {
    var activeCategory by state.activeCategoryState
    var conditions by state.conditionsState
    var selectedFilters by state.selectedFiltersState
    var selectedOrder by state.selectedOrderState
    var videos by state.videosState
    var total by state.totalState
    var currentPage by state.currentPageState
    var hasMore by state.hasMoreState
    var loading by state.loadingState
    var loadingMore by state.loadingMoreState
    var loadMoreError by state.loadMoreErrorState
    var error by state.errorState
    var showMoreFilters by state.showMoreFiltersState
    var reloadKey by state.reloadKeyState
    var conditionsReloadKey by state.conditionsReloadKeyState
    var loadMoreKey by state.loadMoreKeyState
    val showCinemaTypes = activeCategory.isCinemaCategory()
    // Conditions describe the category, not a content retry. Keeping this key independent from
    // reloadKey prevents a TTL/manual content refresh from resetting the user's filters and sort.
    val conditionsKey = "${activeCategory.name}:$conditionsReloadKey"
    val scope = rememberCoroutineScope()
    var filterDrawerVisible by remember { mutableStateOf(false) }
    var filterDrawerChanged by remember { mutableStateOf(false) }
    var filterDrawerViewportItemIndex by remember { mutableIntStateOf(0) }
    var filterDrawerViewportItemOffset by remember { mutableIntStateOf(0) }
    var filterDrawerOpenedFromVideo by remember { mutableStateOf(false) }
    var exactVideoFocusRestoreActive by remember { mutableStateOf(false) }
    var videoVerticalMoveInProgress by remember { mutableStateOf(false) }
    var videoHorizontalMoveInProgress by remember { mutableStateOf(false) }
    var focusedVideoForNavigation by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(conditionsKey) {
        if (state.loadedConditionsKey == conditionsKey && conditions != null) {
            return@LaunchedEffect
        }
        loading = true
        runCatching { BiliApiClient.pgcIndexConditions(activeCategory.seasonType) }
            .onSuccess { result ->
                val normalizedConditions = conditionsForCategory(activeCategory, result)
                error = null
                conditions = normalizedConditions
                val defaultFilters = normalizedConditions.filters.associate { filter ->
                    filter.field to (filter.options.firstOrNull()?.keyword ?: "-1")
                }
                val preset = indexPreset(activeCategory)
                selectedFilters = defaultFilters + preset.filters.filterKeys(defaultFilters::containsKey)
                val orders = officialIndexOrders(normalizedConditions)
                selectedOrder = orders.firstOrNull { it.field == preset.orderField } ?: orders.firstOrNull()
                state.loadedConditionsKey = conditionsKey
            }
            .onFailure { throwable ->
                if (throwable is CancellationException) throw throwable
                error = throwable.message ?: "无法加载 B 站官方筛选条件"
                loading = false
                state.loadedConditionsKey = conditionsKey
            }
    }

    val contentBaseKey = remember(activeCategory, selectedFilters, selectedOrder) {
        buildString {
            append(activeCategory.name)
            append(':').append(selectedOrder?.field.orEmpty())
            append(':').append(selectedOrder?.sort.orEmpty())
            selectedFilters.toSortedMap().forEach { (field, keyword) ->
                append(':').append(field).append('=').append(keyword)
            }
        }
    }
    val contentKey = "$contentBaseKey:$reloadKey"
    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current

    LaunchedEffect(routeActive, contentKey, routeActivation.sequence) {
        if (!routeActive || !routeActivation.shouldRefreshStaleContent) return@LaunchedEffect
        if (
            state.loadedContentKey != contentKey ||
            loading ||
            loadingMore
        ) {
            return@LaunchedEffect
        }
        if (shouldRefreshTvContent(state.lastSuccessfulAtMs, System.currentTimeMillis(), TV_PGC_INDEX_REFRESH_TTL_MS)) {
            reloadKey++
        }
    }

    LaunchedEffect(contentKey, conditions) {
        val order = selectedOrder ?: return@LaunchedEffect
        if (conditions == null) return@LaunchedEffect
        if (state.loadedContentKey == contentKey) return@LaunchedEffect
        loading = true
        loadingMore = false
        loadMoreError = null
        loadMoreKey = 0
        state.loadMoreGate.reset()
        currentPage = 1
        val preserveVisibleContent =
            state.loadedContentBaseKey == contentBaseKey && videos.isNotEmpty()
        if (!preserveVisibleContent) {
            error = null
            videos = emptyList()
            total = 0
        }
        val requestSeasonType = indexRequestSeasonType(activeCategory, selectedFilters)
        val requestFilters = indexRequestFilters(activeCategory, selectedFilters)
        try {
        runCatching {
            BiliApiClient.pgcIndexPage(
                seasonType = requestSeasonType,
                page = 1,
                pageSize = PGC_INDEX_PAGE_SIZE,
                filters = requestFilters,
                order = order.field,
                sort = order.sort,
            )
        }.onSuccess { page ->
            error = null
            videos = page.videos.distinctBy(VideoItem::id)
            total = page.total
            currentPage = page.page
            hasMore = page.hasMore
            state.loadedContentKey = contentKey
            state.loadedContentBaseKey = contentBaseKey
            state.lastSuccessfulAtMs = System.currentTimeMillis()
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            error = throwable.message ?: "无法加载 B 站官方索引内容"
            if (!preserveVisibleContent) {
                videos = emptyList()
                hasMore = false
            }
            state.loadedContentKey = contentKey
            state.loadedContentBaseKey = contentBaseKey
        }
        } finally {
            loading = false
        }
    }

    fun requestLoadMore() {
        val canLoad =
            state.loadedContentKey == contentKey &&
                !loading &&
                !loadingMore &&
                error == null &&
                hasMore
        if (state.loadMoreGate.tryRequest(canLoad)) {
            loadMoreKey++
        }
    }

    LaunchedEffect(loadMoreKey, contentKey) {
        val order = selectedOrder ?: run {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }
        if (
            loadMoreKey == 0 ||
            state.loadedContentKey != contentKey ||
            loading ||
            loadingMore ||
            error != null ||
            !hasMore
        ) {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }
        loadingMore = true
        val nextPage = currentPage + 1
        val requestSeasonType = indexRequestSeasonType(activeCategory, selectedFilters)
        val requestFilters = indexRequestFilters(activeCategory, selectedFilters)
        try {
            val page = BiliApiClient.pgcIndexPage(
                seasonType = requestSeasonType,
                page = nextPage,
                pageSize = PGC_INDEX_PAGE_SIZE,
                filters = requestFilters,
                order = order.field,
                sort = order.sort,
            )
            val previousPage = currentPage
            videos = appendDistinctBy(videos, page.videos, VideoItem::id)
            currentPage = page.page
            hasMore = page.hasMore && page.page > previousPage
            total = page.total
            loadMoreError = null
        } catch (throwable: CancellationException) {
            throw throwable
        } catch (throwable: Throwable) {
            loadMoreError = throwable.message ?: "加载下一页失败"
            DiagnosticLogger.error(
                category = "pgc_index",
                name = "load_more_failed",
                throwable = throwable,
                fields = mapOf(
                    "category" to activeCategory.name,
                    "pageNum" to nextPage,
                    "itemCount" to videos.size,
                ),
            )
        } finally {
            loadingMore = false
            state.loadMoreGate.complete()
        }
    }

    val orderedFilters = conditions?.filters.orEmpty().sortedBy { filter ->
        filterPriority(activeCategory, filter.field)
    }
    val visibleFilters = if (showMoreFilters) orderedFilters else orderedFilters.take(4)
    val displayOrders = conditions?.let(::officialIndexOrders).orEmpty()
    val videoStartItemIndex = 1 +
        (if (showCinemaTypes) 1 else 0) +
        (if (displayOrders.isNotEmpty()) 1 else 0) +
        visibleFilters.size
    val gridState = remember(contentKey, state.viewportRevision) {
        LazyGridState(
            firstVisibleItemIndex = state.firstVisibleItemIndex,
            firstVisibleItemScrollOffset = state.firstVisibleItemScrollOffset,
        )
    }

    LaunchedEffect(contentKey, showMoreFilters) {
        videoVerticalMoveInProgress = false
        videoHorizontalMoveInProgress = false
        focusedVideoForNavigation = null
    }
    val videoIds = remember(videos) { videos.map(VideoItem::id) }
    val videoFocusRequesters = rememberStableFocusRequesters(videoIds)
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val indexBringIntoViewSpec = remember(defaultBringIntoViewSpec) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = tween<Float>(100)

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float,
            ): Float {
                if (
                    exactVideoFocusRestoreActive ||
                    state.restoreVideoFocus ||
                    videoVerticalMoveInProgress ||
                    videoHorizontalMoveInProgress ||
                    focusedVideoForNavigation != null
                ) return 0f
                // Filter controls still use the platform rule. Video cards own their viewport
                // below through one explicit animated transition, so focus cannot add a second
                // edge correction during the same D-pad move.
                return defaultBringIntoViewSpec.calculateScrollDistance(offset, size, containerSize)
            }
        }
    }
    // Reconcile once after focus settles. Observing every layout change here creates a
    // second scroll owner: an old focused card can scroll back while a D-pad move is
    // revealing the next row, detach that row, and leave focus outside the viewport.
    LaunchedEffect(
        focusedVideoForNavigation,
        videoVerticalMoveInProgress,
        videoHorizontalMoveInProgress,
        exactVideoFocusRestoreActive,
        state.restoreVideoFocus,
        contentKey,
    ) {
        val id = focusedVideoForNavigation ?: return@LaunchedEffect
        if (videoVerticalMoveInProgress || videoHorizontalMoveInProgress ||
            exactVideoFocusRestoreActive || state.restoreVideoFocus
        ) return@LaunchedEffect
        withFrameNanos { }
        if (focusedVideoForNavigation == id && state.focusedVideoId == id) {
            val index = videos.indexOfFirst { it.id == id }
            if (index >= 0) gridState.animateItemIntoView(videoStartItemIndex + index)
        }
    }
    val filterNavigationRows = buildList {
        if (showCinemaTypes) {
            add("index-content-types" to CINEMA_INDEX_CATEGORIES.size)
        }
        if (displayOrders.isNotEmpty()) {
            add("index-orders" to displayOrders.size)
        }
        visibleFilters.forEach { filter ->
            add("filter-${filter.field}" to filter.options.size)
        }
    }
    val filterFocusRequesterStore = remember {
        mutableMapOf<String, MutableList<FocusRequester>>()
    }
    val filterRowFocusRequesters = filterNavigationRows.associate { (rowKey, optionCount) ->
        val requesters = filterFocusRequesterStore.getOrPut(rowKey) { mutableListOf() }
        while (requesters.size < optionCount) requesters += FocusRequester()
        rowKey to requesters.take(optionCount)
    }
    var focusedFilterOption by remember { mutableStateOf<Pair<String, Int>?>(null) }

    fun adjacentFilterFocusRequesters(
        rowKey: String,
        direction: Int,
    ): List<FocusRequester>? {
        val rowIndex = filterNavigationRows.indexOfFirst { it.first == rowKey }
        if (rowIndex < 0) return null
        val targetRowIndex = rowIndex + direction
        val targetRowKey = filterNavigationRows.getOrNull(targetRowIndex)?.first ?: return null
        return filterRowFocusRequesters[targetRowKey]
    }

    fun updateFocusedFilterOption(rowKey: String, optionIndex: Int, focused: Boolean) {
        val target = rowKey to optionIndex
        if (focused) {
            focusedFilterOption = target
        } else if (focusedFilterOption == target) {
            focusedFilterOption = null
        }
    }

    suspend fun animateVideoViewport(
        targetItemIndex: Int,
        sourceItemIndex: Int,
        direction: Int,
    ) {
        val layoutInfo = gridState.layoutInfo
        val viewportStart = layoutInfo.viewportStartOffset.coerceAtLeast(0)
        val viewportEnd = (layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding)
            .coerceAtLeast(viewportStart)
        val targetItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetItemIndex }
        if (targetItem != null) {
            val itemStart = targetItem.offset.y
            val itemEnd = itemStart + targetItem.size.height
            val delta = when {
                direction > 0 && itemEnd > viewportEnd -> itemEnd - viewportEnd
                direction < 0 && itemStart < viewportStart -> itemStart - viewportStart
                else -> 0
            }
            if (delta != 0) {
                gridState.animateScrollBy(
                    value = delta.toFloat(),
                    animationSpec = tween(PGC_INDEX_FOCUS_SCROLL_DURATION_MS),
                )
            }
            return
        }

        // The adjacent row is not composed yet. Estimate its height from the current row and
        // animate directly to the final edge anchor; never pre-scroll and then correct again.
        val sourceItemHeight = layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == sourceItemIndex }
            ?.size
            ?.height
            ?: 0
        val targetOffset = if (direction > 0 && sourceItemHeight > 0) {
            (viewportEnd - sourceItemHeight).coerceAtLeast(viewportStart)
        } else {
            viewportStart
        }
        runCatching {
            if (sourceItemHeight > 0) {
                gridState.animateScrollToItem(targetItemIndex, -targetOffset)
            } else {
                gridState.animateScrollToItem(targetItemIndex)
            }
        }
    }

    fun handleVideoVerticalKey(videoIndex: Int, direction: Int): Boolean {
        val targetIndex = pgcIndexVerticalTarget(videoIndex, videos.size, direction)
        if (targetIndex == null) {
            if (direction > 0) {
                requestLoadMore()
                return true
            }
            return false
        }
        val targetVideo = videos.getOrNull(targetIndex) ?: return true
        if (
            videoVerticalMoveInProgress ||
            exactVideoFocusRestoreActive ||
            state.restoreVideoFocus
        ) return true

        val targetItemIndex = videoStartItemIndex + targetIndex
        val sourceItemIndex = videoStartItemIndex + videoIndex
        val targetRequester = videoFocusRequesters[targetVideo.id] ?: return true
        videoVerticalMoveInProgress = true
        scope.launch {
            try {
                val targetIsVisible = gridState.layoutInfo.visibleItemsInfo
                    .any { it.index == targetItemIndex }
                if (targetIsVisible) {
                    // Let the focus ring respond immediately when the adjacent card is already
                    // attached. The manual viewport transition below remains the only scroll.
                    runCatching { targetRequester.requestFocus() }
                    withFrameNanos { }
                }
                animateVideoViewport(targetItemIndex, sourceItemIndex, direction)
                requestFocusConfirmed(
                    requester = targetRequester,
                    isFocused = { state.focusedVideoId == targetVideo.id },
                    attempts = 12,
                )
            } finally {
                videoVerticalMoveInProgress = false
            }
        }
        return true
    }

    fun handleVideoHorizontalKey(videoIndex: Int, direction: Int): Boolean {
        val targetIndex = pgcIndexHorizontalTarget(videoIndex, videos.size, direction)
            ?: return true
        val targetVideo = videos.getOrNull(targetIndex) ?: return true
        if (
            videoVerticalMoveInProgress ||
            videoHorizontalMoveInProgress ||
            exactVideoFocusRestoreActive ||
            state.restoreVideoFocus
        ) return true

        val requester = videoFocusRequesters[targetVideo.id] ?: return true
        videoHorizontalMoveInProgress = true
        scope.launch {
            try {
                requestFocusConfirmed(
                    requester = requester,
                    isFocused = { state.focusedVideoId == targetVideo.id },
                    attempts = 8,
                )
            } finally {
                videoHorizontalMoveInProgress = false
            }
        }
        return true
    }

    suspend fun requestSelectedVideoFocus(
        restoreItemIndex: Int = state.firstVisibleItemIndex,
        restoreItemOffset: Int = state.firstVisibleItemScrollOffset,
    ): Boolean {
        val selectedId = state.selectedVideoId ?: return false
        val currentVideos = state.videosState.value
        val videoIndex = currentVideos.indexOfFirst { it.id == selectedId }
        if (videoIndex < 0) {
            return false
        }
        val requester = videoFocusRequesters[selectedId] ?: run {
            return false
        }
        val targetItemIndex = videoStartItemIndex + videoIndex
        exactVideoFocusRestoreActive = true
        try {
            runCatching {
                gridState.scrollToItem(
                    index = restoreItemIndex,
                    scrollOffset = restoreItemOffset,
                )
            }
            repeat(20) { attempt ->
                withFrameNanos { }
                runCatching { requester.requestFocus() }
                withFrameNanos { }
                if (state.focusedVideoId == selectedId) {
                    // Keep BringIntoView suppressed until its focus animation window has passed,
                    // then reaffirm the exact snapshot before normal D-pad scrolling resumes.
                    delay(PGC_INDEX_FOCUS_SCROLL_DURATION_MS.toLong() + 16L)
                    runCatching { gridState.scrollToItem(restoreItemIndex, restoreItemOffset) }
                    withFrameNanos { }
                    return true
                }
                if (attempt == 2) {
                    runCatching { gridState.scrollToItem(targetItemIndex) }
                }
                delay(16)
            }
            return false
        } finally {
            exactVideoFocusRestoreActive = false
        }
    }

    suspend fun requestPrimaryFilterFocus(
        restoreItemIndex: Int = 0,
        restoreItemOffset: Int = 0,
    ): Boolean {
        val rowKey: String
        val optionIndex: Int
        if (showCinemaTypes) {
            rowKey = "index-content-types"
            optionIndex = CINEMA_INDEX_CATEGORIES.indexOf(activeCategory).coerceAtLeast(0)
        } else {
            rowKey = "index-orders"
            optionIndex = displayOrders.indexOfFirst { order ->
                order.field == selectedOrder?.field && order.sort == selectedOrder?.sort
            }.coerceAtLeast(0)
        }
        val requester = filterRowFocusRequesters[rowKey]?.getOrNull(optionIndex) ?: run {
            exactVideoFocusRestoreActive = false
            return false
        }
        exactVideoFocusRestoreActive = true
        return try {
            focusedFilterOption = null
            runCatching { gridState.scrollToItem(restoreItemIndex, restoreItemOffset) }
            if (requestFocusConfirmed(
                    requester = requester,
                    isFocused = { focusedFilterOption == (rowKey to optionIndex) },
                    attempts = 12,
                )
            ) {
                delay(PGC_INDEX_FOCUS_SCROLL_DURATION_MS.toLong() + 16L)
                runCatching { gridState.scrollToItem(restoreItemIndex, restoreItemOffset) }
                withFrameNanos { }
                return true
            }
            false
        } finally {
            exactVideoFocusRestoreActive = false
        }
    }

    fun resetResultViewport() {
        state.firstVisibleItemIndex = 0
        state.firstVisibleItemScrollOffset = 0
        state.selectedVideoId = null
        state.focusedVideoId = null
        state.selectedVideoViewportItemIndex = 0
        state.selectedVideoViewportItemOffset = 0
        state.restoreVideoFocus = false
        focusedVideoForNavigation = null
        videoHorizontalMoveInProgress = false
        // The keyed LazyGridState will be recreated from this zeroed snapshot. Do not also launch
        // a scroll against the outgoing grid: its delayed callback could race the new content.
        state.viewportRevision++
    }

    fun openFilterDrawer() {
        filterDrawerViewportItemIndex = gridState.firstVisibleItemIndex
        filterDrawerViewportItemOffset = gridState.firstVisibleItemScrollOffset
        state.firstVisibleItemIndex = filterDrawerViewportItemIndex
        state.firstVisibleItemScrollOffset = filterDrawerViewportItemOffset
        filterDrawerOpenedFromVideo = focusedVideoForNavigation != null
        filterDrawerChanged = false
        filterDrawerVisible = true
    }

    fun closeFilterDrawer() {
        val savedItemIndex = filterDrawerViewportItemIndex
        val savedItemOffset = filterDrawerViewportItemOffset
        if (!filterDrawerChanged) {
            exactVideoFocusRestoreActive = true
            scope.launch {
                // Hand focus back while the drawer still exists. Removing the focused drawer
                // first lets Compose choose and recenter a grid child before we can intervene.
                state.firstVisibleItemIndex = savedItemIndex
                state.firstVisibleItemScrollOffset = savedItemOffset
                if (filterDrawerOpenedFromVideo) {
                    requestSelectedVideoFocus(savedItemIndex, savedItemOffset)
                } else {
                    requestPrimaryFilterFocus(savedItemIndex, savedItemOffset)
                }
                exactVideoFocusRestoreActive = true
                runCatching { gridState.scrollToItem(savedItemIndex, savedItemOffset) }
                filterDrawerVisible = false
                withFrameNanos { }
                delay(PGC_INDEX_FOCUS_SCROLL_DURATION_MS.toLong() + 16L)
                runCatching { gridState.scrollToItem(savedItemIndex, savedItemOffset) }
                exactVideoFocusRestoreActive = false
            }
            return
        }
        exactVideoFocusRestoreActive = true
        filterDrawerVisible = false
        scope.launch {
            withFrameNanos { }
            // Filtering intentionally returns to the top controls. Keep that viewport and focus
            // the selected primary filter instead of pulling the first poster row to the top.
            state.firstVisibleItemIndex = 0
            state.firstVisibleItemScrollOffset = 0
            state.selectedVideoId = null
            state.focusedVideoId = null
            runCatching { gridState.scrollToItem(0) }
            requestPrimaryFilterFocus()
        }
    }

    BackHandler {
        if (filterDrawerVisible) {
            closeFilterDrawer()
        } else {
            // Back is history navigation, not spatial navigation. D-pad movement owns viewport
            // changes; leaving the index must never jump to the first result before exiting.
            onBack()
        }
    }

    val ownedViewportRevision = state.viewportRevision
    DisposableEffect(
        state,
        gridState,
        videoFocusRequesters,
        videoStartItemIndex,
        contentKey,
        ownedViewportRevision,
    ) {
        state.requestSelectedVideoFocus = { requestSelectedVideoFocus() }
        onDispose {
            if (
                state.viewportRevision == ownedViewportRevision &&
                !state.restoreVideoFocus &&
                !exactVideoFocusRestoreActive
            ) {
                state.firstVisibleItemIndex = gridState.firstVisibleItemIndex
                state.firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset
            }
            state.requestSelectedVideoFocus = { false }
        }
    }
    LaunchedEffect(gridState, contentKey, ownedViewportRevision) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            if (
                state.viewportRevision == ownedViewportRevision &&
                !state.restoreVideoFocus &&
                !exactVideoFocusRestoreActive
            ) {
                state.firstVisibleItemIndex = index
                state.firstVisibleItemScrollOffset = offset
            }
        }
    }
    var initialEntryFocusRequested by remember(state) { mutableStateOf(false) }

    LaunchedEffect(routeActive,
        state.restoreVideoFocus,
        loading,
        contentKey,
        filterNavigationRows,
    ) {
        if (!routeActive) {
            initialEntryFocusRequested = false
            return@LaunchedEffect
        }
        if (state.restoreVideoFocus) {
            // Returning from a detail page has its own exact viewport restoration below.
            // Mark this route entry as handled so the generic entry path cannot race it.
            initialEntryFocusRequested = true
            return@LaunchedEffect
        }
        if (loading || initialEntryFocusRequested) {
            return@LaunchedEffect
        }

        initialEntryFocusRequested = true
        val restoredVideo = state.selectedVideoId != null && requestSelectedVideoFocus(
            restoreItemIndex = state.firstVisibleItemIndex,
            restoreItemOffset = state.firstVisibleItemScrollOffset,
        )
        if (!restoredVideo) {
            requestPrimaryFilterFocus(
                restoreItemIndex = state.firstVisibleItemIndex,
                restoreItemOffset = state.firstVisibleItemScrollOffset,
            )
        }
    }

    LaunchedEffect(routeActive, state.restoreVideoFocus, loading, videos.map(VideoItem::id)) {
        if (!routeActive || !state.restoreVideoFocus || loading) {
            return@LaunchedEffect
        }
        val restored = videos.isNotEmpty() && requestSelectedVideoFocus(
            restoreItemIndex = state.selectedVideoViewportItemIndex,
            restoreItemOffset = state.selectedVideoViewportItemOffset,
        )
        if (!restored && filterNavigationRows.isNotEmpty()) {
            requestPrimaryFilterFocus()
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "pgc_index_video_restore",
            fields = mapOf(
                "restored" to restored,
                "videoId" to state.selectedVideoId.orEmpty(),
                "firstVisibleItem" to state.firstVisibleItemIndex,
            ),
        )
        // Missing/empty results are terminal restore outcomes. Never leave the root shell
        // waiting for a card that cannot be composed.
        state.restoreVideoFocus = false
    }

    LaunchedEffect(gridState,
        contentKey,
        videos.size,
        loading,
        loadingMore,
        hasMore,
        loadMoreError,
    ) {
        if (videos.isEmpty() || loading || !hasMore || loadMoreError != null) return@LaunchedEffect
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisibleIndex ->
                val lastVideoItemIndex = videoStartItemIndex + videos.lastIndex
                if (lastVisibleIndex >= lastVideoItemIndex - PGC_INDEX_PREFETCH_DISTANCE) {
                    requestLoadMore()
                }
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.keyCode != AndroidKeyEvent.KEYCODE_MENU) {
                    return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) {
                    if (filterDrawerVisible) closeFilterDrawer() else openFilterDrawer()
                }
                true
            }
            .background(BiliBackground),
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides indexBringIntoViewSpec) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(PGC_INDEX_COLUMN_COUNT),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize().testTag("index-scroll-content")
                    .throttleTvVerticalKeys(verticalKeyThrottle),
                contentPadding = PaddingValues(start = 54.dp, top = 28.dp, end = 54.dp, bottom = 54.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "index-header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showCinemaTypes) "影视索引" else activeCategory.title,
                        color = Color.White,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (total > 0) "B 站官方索引 · 共 $total 部" else "B 站官方索引",
                        color = BiliTextSecondary,
                        fontSize = 13.sp,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IndexMenuFilterHint()
                    if (orderedFilters.size > 4) {
                        IndexMoreFilterButton(
                            expanded = showMoreFilters,
                            onClick = {
                                resetResultViewport()
                                showMoreFilters = !showMoreFilters
                            },
                        )
                    }
                }
            }
        }

        if (showCinemaTypes) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "index-content-types") {
                PgcFilterRow(
                    label = "类型",
                    options = CINEMA_INDEX_CATEGORIES.map(PgcIndexCategory::filterLabel),
                    selected = activeCategory.filterLabel,
                    focusRequesters = filterRowFocusRequesters["index-content-types"].orEmpty(),
                    upFocusRequesters = adjacentFilterFocusRequesters("index-content-types", -1),
                    downFocusRequesters = adjacentFilterFocusRequesters("index-content-types", 1),
                    onOptionFocused = { index, focused ->
                        updateFocusedFilterOption("index-content-types", index, focused)
                    },
                    onSelected = { label ->
                        CINEMA_INDEX_CATEGORIES.firstOrNull { it.filterLabel == label }?.let { selected ->
                            if (selected != activeCategory) state.changeCategory(selected)
                        }
                    },
                )
            }
        }

        displayOrders.takeIf(List<BiliApiClient.PgcIndexOrder>::isNotEmpty)?.let { orders ->
            item(span = { GridItemSpan(maxLineSpan) }, key = "index-orders") {
                PgcFilterRow(
                    label = "排序",
                    options = orders.map { it.name },
                    selected = selectedOrder?.name.orEmpty(),
                    focusRequesters = filterRowFocusRequesters["index-orders"].orEmpty(),
                    upFocusRequesters = adjacentFilterFocusRequesters("index-orders", -1),
                    downFocusRequesters = adjacentFilterFocusRequesters("index-orders", 1),
                    onOptionFocused = { index, focused ->
                        updateFocusedFilterOption("index-orders", index, focused)
                    },
                    onSelected = { name ->
                        val nextOrder = orders.firstOrNull { it.name == name }
                        if (nextOrder != selectedOrder) {
                            resetResultViewport()
                            selectedOrder = nextOrder
                        }
                    },
                )
            }
        }

        visibleFilters.forEach { filter ->
            val rowKey = "filter-${filter.field}"
            item(span = { GridItemSpan(maxLineSpan) }, key = rowKey) {
                val currentKeyword = selectedFilters[filter.field]
                PgcFilterRow(
                    label = filter.name,
                    options = filter.options.map { it.name },
                    selected = filter.options.firstOrNull { it.keyword == currentKeyword }?.name.orEmpty(),
                    focusRequesters = filterRowFocusRequesters[rowKey].orEmpty(),
                    upFocusRequesters = adjacentFilterFocusRequesters(rowKey, -1),
                    downFocusRequesters = adjacentFilterFocusRequesters(rowKey, 1),
                    onOptionFocused = { index, focused ->
                        updateFocusedFilterOption(rowKey, index, focused)
                    },
                    onSelected = { name ->
                        filter.options.firstOrNull { it.name == name }?.keyword?.let { keyword ->
                            if (selectedFilters[filter.field] != keyword) {
                                resetResultViewport()
                                selectedFilters = selectedFilters + (filter.field to keyword)
                            }
                        }
                    },
                )
            }
        }

        when {
            loading && videos.isEmpty() && error == null -> item(span = { GridItemSpan(maxLineSpan) }, key = "index-loading") {
                BiliLoadingIndicator(
                    message = "正在加载 B 站官方内容…",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                )
            }

            error != null && videos.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, key = "index-error") {
                TvErrorState(message = error.orEmpty(), loading = loading,
                    modifier = Modifier.height(220.dp), onRetry = {
                        if (!loading) {
                            reloadKey++
                            if (conditions == null) conditionsReloadKey++
                        }
                    })
            }

            videos.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, key = "index-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前筛选条件下暂无内容", color = BiliTextSecondary, fontSize = 15.sp)
                }
            }

            else -> {
                gridItemsIndexed(videos, key = { _, video -> video.id }) { videoIndex, video ->
                    val focusRequester = videoFocusRequesters.getOrPut(video.id) { FocusRequester() }
                    PosterVideoCard(
                        video = video,
                        titleMaxLines = 1,
                        posterAspectRatio = 4f / 5f,
                        onClick = {
                            val viewportItemIndex = gridState.firstVisibleItemIndex
                            val viewportItemOffset = gridState.firstVisibleItemScrollOffset
                            state.firstVisibleItemIndex = viewportItemIndex
                            state.firstVisibleItemScrollOffset = viewportItemOffset
                            state.selectedVideoViewportItemIndex = viewportItemIndex
                            state.selectedVideoViewportItemOffset = viewportItemOffset
                            state.selectedVideoId = video.id
                            state.restoreVideoFocus = true
                            onOpenVideo(video)
                        },
                        modifier = Modifier
                            .focusRequester(focusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionLeft -> handleVideoHorizontalKey(videoIndex, -1)
                                    Key.DirectionRight -> handleVideoHorizontalKey(videoIndex, 1)
                                    Key.DirectionUp -> handleVideoVerticalKey(videoIndex, -1)
                                    Key.DirectionDown -> handleVideoVerticalKey(videoIndex, 1)
                                    else -> false
                                }
                            }
                            .diagnosticFocus("PgcIndexScreen:2").onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    focusedVideoForNavigation = video.id
                                    state.focusedVideoId = video.id
                                    state.selectedVideoId = video.id
                                } else if (focusedVideoForNavigation == video.id) {
                                    focusedVideoForNavigation = null
                                    if (state.focusedVideoId == video.id) {
                                        state.focusedVideoId = null
                                    }
                                }
                            },
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "index-load-more-${videos.size}") {
                    PgcIndexLoadTrigger(
                        itemCount = videos.size,
                        loading = loadingMore,
                        hasMore = hasMore && error == null,
                        errorMessage = loadMoreError,
                        onLoadMore = ::requestLoadMore,
                    )
                }
            }
            }
        }


        if (videos.isNotEmpty() && error != null) {
            TvErrorState(message = error.orEmpty(), compact = true, loading = loading,
                onRetry = { if (!loading) reloadKey++ }, modifier = Modifier.align(Alignment.BottomCenter))
        }
        if (filterDrawerVisible) {
            PgcFilterDrawer(
                activeCategory = activeCategory,
                showCinemaTypes = showCinemaTypes,
                orders = displayOrders,
                selectedOrder = selectedOrder,
                filters = orderedFilters,
                selectedFilters = selectedFilters,
                onCategorySelected = { category ->
                    filterDrawerChanged = true
                    if (category != activeCategory) state.changeCategory(category)
                },
                onOrderSelected = { order ->
                    if (selectedOrder != order) {
                        filterDrawerChanged = true
                        resetResultViewport()
                        selectedOrder = order
                    }
                },
                onFilterSelected = { field, keyword ->
                    if (selectedFilters[field] != keyword) {
                        filterDrawerChanged = true
                        resetResultViewport()
                        selectedFilters = selectedFilters + (field to keyword)
                    }
                },
                onReset = {
                    filterDrawerChanged = true
                    resetResultViewport()
                    selectedOrder = displayOrders.firstOrNull()
                    selectedFilters = orderedFilters.associate { filter ->
                        filter.field to (filter.options.firstOrNull()?.keyword ?: "-1")
                    }
                },
                onClose = ::closeFilterDrawer,
            )
        }
    }
}
}

@Composable
private fun PgcFilterDrawer(
    activeCategory: PgcIndexCategory,
    showCinemaTypes: Boolean,
    orders: List<BiliApiClient.PgcIndexOrder>,
    selectedOrder: BiliApiClient.PgcIndexOrder?,
    filters: List<BiliApiClient.PgcIndexFilter>,
    selectedFilters: Map<String, String>,
    onCategorySelected: (PgcIndexCategory) -> Unit,
    onOrderSelected: (BiliApiClient.PgcIndexOrder) -> Unit,
    onFilterSelected: (field: String, keyword: String) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
) {
    val firstOptionFocusRequester = remember(activeCategory, filters) { FocusRequester() }
    val activeCount = filters.count { filter ->
        selectedFilters[filter.field] != filter.options.firstOrNull()?.keyword
    } + if (selectedOrder != null && selectedOrder != orders.firstOrNull()) 1 else 0
    val firstGroup = when {
        showCinemaTypes -> "category"
        orders.isNotEmpty() -> "order"
        else -> filters.firstOrNull()?.field
    }
    var firstOptionFocused by remember { mutableStateOf(false) }

    LaunchedEffect(firstOptionFocusRequester, firstGroup) {
        if (firstGroup == null) return@LaunchedEffect
        firstOptionFocused = false
        requestFocusConfirmed(
            requester = firstOptionFocusRequester,
            isFocused = { firstOptionFocused },
            attempts = 12,
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f)),
        )
        Column(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(610.dp)
            .background(Color(0xFF151B27))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
            .padding(start = 28.dp, top = 26.dp, end = 24.dp, bottom = 22.dp),
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "筛选",
                    color = Color.White,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (activeCount > 0) "$activeCount 项条件已启用 · 选择后即时生效" else "选择后即时生效",
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                )
            }
            DrawerActionButton(text = "重置", onClick = onReset)
            Spacer(Modifier.width(10.dp))
            DrawerActionButton(text = "关闭", onClick = onClose)
        }

        Spacer(Modifier.height(20.dp))
        if (orders.isEmpty() && filters.isEmpty()) {
            BiliLoadingIndicator(
                message = "正在准备筛选条件…",
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(19.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                if (showCinemaTypes) {
                    item(key = "drawer-category") {
                        DrawerFilterSection(
                            label = "内容类型",
                            options = CINEMA_INDEX_CATEGORIES.map(PgcIndexCategory::filterLabel),
                            selected = activeCategory.filterLabel,
                            initialFocusRequester = firstOptionFocusRequester.takeIf { firstGroup == "category" },
                            onInitialOptionFocused = { firstOptionFocused = it },
                            onSelected = { label ->
                                CINEMA_INDEX_CATEGORIES.firstOrNull { it.filterLabel == label }
                                    ?.let(onCategorySelected)
                            },
                        )
                    }
                }
                if (orders.isNotEmpty()) {
                    item(key = "drawer-order") {
                        DrawerFilterSection(
                            label = "排序",
                            options = orders.map(BiliApiClient.PgcIndexOrder::name),
                            selected = selectedOrder?.name.orEmpty(),
                            initialFocusRequester = firstOptionFocusRequester.takeIf { firstGroup == "order" },
                            onInitialOptionFocused = { firstOptionFocused = it },
                            onSelected = { name -> orders.firstOrNull { it.name == name }?.let(onOrderSelected) },
                        )
                    }
                }
                filters.forEach { filter ->
                    item(key = "drawer-filter-${filter.field}") {
                        val selectedKeyword = selectedFilters[filter.field]
                        DrawerFilterSection(
                            label = filter.name,
                            options = filter.options.map(BiliApiClient.PgcIndexOption::name),
                            selected = filter.options.firstOrNull { it.keyword == selectedKeyword }?.name.orEmpty(),
                            initialFocusRequester = firstOptionFocusRequester.takeIf { firstGroup == filter.field },
                            onInitialOptionFocused = { firstOptionFocused = it },
                            onSelected = { name ->
                                filter.options.firstOrNull { it.name == name }?.let { option ->
                                    onFilterSelected(filter.field, option.keyword)
                                }
                            },
                        )
                    }
                }
            }
        }
        Text(
            text = "按菜单键或返回键关闭筛选",
            color = BiliTextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        }
    }
}

@Composable
private fun DrawerFilterSection(
    label: String,
    options: List<String>,
    selected: String,
    initialFocusRequester: FocusRequester?,
    onInitialOptionFocused: (Boolean) -> Unit = {},
    onSelected: (String) -> Unit,
) {
    val initialFocusIndex = options.indexOf(selected).coerceAtLeast(0)
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(9.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            itemsIndexed(options, key = { _, option -> option }) { index, option ->
                DrawerFilterChip(
                    text = option,
                    selected = option == selected,
                    onClick = { onSelected(option) },
                    onFocusStateChanged = if (initialFocusRequester != null && index == initialFocusIndex) {
                        onInitialOptionFocused
                    } else {
                        null
                    },
                    modifier = if (initialFocusRequester != null && index == initialFocusIndex) {
                        Modifier.focusRequester(initialFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

@Composable
private fun DrawerFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        when {
            focused -> Color.White
            selected -> BiliPink.copy(alpha = 0.24f)
            else -> Color.White.copy(alpha = 0.07f)
        },
        label = "drawerFilterBackground",
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .border(
                1.dp,
                if (selected) BiliPink.copy(alpha = 0.76f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(10.dp),
            )
            .diagnosticFocus("PgcIndexScreen:3").onFocusChanged {
                focused = it.isFocused
                onFocusStateChanged?.invoke(it.isFocused)
            }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 15.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (focused) Color(0xFF141925) else if (selected) BiliPink else Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DrawerActionButton(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(9.dp))
            .diagnosticFocus("PgcIndexScreen:4").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (focused) Color(0xFF141925) else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun IndexMoreFilterButton(
    expanded: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = "moreFilterScale")
    val background by animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = 0.08f),
        label = "moreFilterBackground",
    )
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(9.dp))
            .background(background)
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(9.dp))
            .diagnosticFocus("PgcIndexScreen:5").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (expanded) "收起筛选  ⌃" else "更多筛选  ⌄",
            color = if (focused) Color(0xFF151A26) else Color.White.copy(alpha = 0.88f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun IndexMenuFilterHint() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(9.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = "菜单键",
            color = BiliPink,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "打开侧边筛选栏",
            color = BiliTextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PgcFilterRow(
    label: String,
    options: List<String>,
    selected: String,
    focusRequesters: List<FocusRequester>,
    upFocusRequesters: List<FocusRequester>?,
    downFocusRequesters: List<FocusRequester>?,
    onOptionFocused: (Int, Boolean) -> Unit = { _, _ -> },
    onSelected: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(92.dp),
            color = BiliPink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(options, key = { _, option -> option }) { optionIndex, option ->
                val focusRequester = focusRequesters.getOrNull(optionIndex)
                PgcFilterChip(
                    text = option,
                    selected = option == selected,
                    onClick = { onSelected(option) },
                    modifier = Modifier
                        .then(
                            if (focusRequester != null) {
                                Modifier.focusRequester(focusRequester)
                            } else {
                                Modifier
                            },
                        )
                        .diagnosticFocus("PgcIndexScreen:6").onFocusChanged { focusState ->
                            onOptionFocused(optionIndex, focusState.isFocused)
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val targets = when (event.key) {
                                Key.DirectionUp -> upFocusRequesters
                                Key.DirectionDown -> downFocusRequesters
                                else -> null
                            } ?: return@onPreviewKeyEvent false
                            val targetIndex = pgcIndexAdjacentFilterOptionIndex(
                                sourceOptionIndex = optionIndex,
                                targetOptionCount = targets.size,
                            ) ?: return@onPreviewKeyEvent false
                            // A FocusRequester has a Unit-returning requestFocus API on this
                            // Compose version. Treat an attached, non-throwing request as handled;
                            // an unattached target throws and leaves the event for spatial focus.
                            try {
                                targets[targetIndex].requestFocus()
                                true
                            } catch (_: IllegalStateException) {
                                false
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun PgcFilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = "pgcFilterScale")
    val background by animateColorAsState(
        when {
            focused -> Color.White
            selected -> BiliPink.copy(alpha = 0.2f)
            else -> Color.White.copy(alpha = 0.07f)
        },
        label = "pgcFilterBackground",
    )
    val foreground = if (focused) Color(0xFF141925) else if (selected) BiliPink else Color.White
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .border(
                1.dp,
                if (selected) BiliPink.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(11.dp),
            )
            .diagnosticFocus("PgcIndexScreen:7").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PgcIndexLoadTrigger(
    itemCount: Int,
    loading: Boolean,
    hasMore: Boolean,
    errorMessage: String?,
    onLoadMore: () -> Unit,
) {
    TvLoadMoreState(itemCount, loading, hasMore, errorMessage, onLoadMore)
}

private fun filterPriority(category: PgcIndexCategory, field: String): Int {
    val fields = when (category.seasonType) {
        1, 4 -> listOf(
            "area",
            "style_id",
            "season_version",
            "season_status",
            "spoken_language_type",
            "copyright",
            "is_finish",
            "year",
            "season_month",
        )
        2, 5 -> listOf("area", "style_id", "release_date", "season_status")
        3 -> listOf("style_id", "producer_id", "release_date", "season_status")
        else -> listOf("style_id", "season_status", "release_date")
    }
    return fields.indexOf(field).takeIf { it >= 0 } ?: Int.MAX_VALUE
}

private data class IndexPreset(
    val orderField: String,
    val filters: Map<String, String> = emptyMap(),
)

private val CINEMA_INDEX_CATEGORIES = listOf(
    PgcIndexCategory.MOVIE,
    PgcIndexCategory.TV,
    PgcIndexCategory.DOCUMENTARY,
    PgcIndexCategory.VARIETY,
)

private fun PgcIndexCategory.isCinemaCategory(): Boolean = this in CINEMA_INDEX_CATEGORIES

private fun indexRequestSeasonType(
    category: PgcIndexCategory,
    filters: Map<String, String>,
): Int = if (
    category.seasonType == PgcIndexCategory.BANGUMI.seasonType && filters["area"] == "1"
) {
    4
} else {
    category.seasonType
}

private fun indexRequestFilters(
    category: PgcIndexCategory,
    filters: Map<String, String>,
): Map<String, String> = if (
    category.seasonType == PgcIndexCategory.BANGUMI.seasonType && filters["area"] == "1"
) {
    filters - "area"
} else {
    filters
}

private fun indexPreset(category: PgcIndexCategory): IndexPreset = when (category) {
    PgcIndexCategory.BANGUMI -> IndexPreset(
        orderField = "3",
        filters = mapOf("area" to "2"),
    )
    PgcIndexCategory.GUOCHUANG -> IndexPreset(
        orderField = "3",
        filters = mapOf("area" to "1"),
    )
    PgcIndexCategory.MOVIE,
    PgcIndexCategory.TV,
    PgcIndexCategory.DOCUMENTARY,
    PgcIndexCategory.VARIETY -> IndexPreset(orderField = "-1")
}

private fun officialIndexOrders(
    conditions: BiliApiClient.PgcIndexConditions,
): List<BiliApiClient.PgcIndexOrder> = buildList {
    add(BiliApiClient.PgcIndexOrder(field = "-1", name = "综合排序", sort = "0"))
    conditions.orders.forEach { order ->
        add(
            order.copy(
                name = when (order.name) {
                    "追番人数" -> "最多追番"
                    "追剧人数" -> "最多追剧"
                    "播放数量", "最多播放" -> "最多播放"
                    "更新时间", "最近更新" -> "最近更新"
                    "上映时间", "最新上映" -> "最新上映"
                    "开播时间" -> "最近开播"
                    "弹幕数量" -> "最多弹幕"
                    else -> order.name
                },
            ),
        )
    }
}.distinctBy { it.field to it.name }

private fun conditionsForCategory(
    category: PgcIndexCategory,
    conditions: BiliApiClient.PgcIndexConditions,
): BiliApiClient.PgcIndexConditions {
    if (category.seasonType != PgcIndexCategory.BANGUMI.seasonType) {
        return conditions
    }

    val areaFilter = conditions.filters.firstOrNull { it.field == "area" }
    val normalizedArea = areaFilter?.copy(
        options = buildList {
            add(
                areaFilter.options.firstOrNull { it.keyword == "-1" }
                    ?: BiliApiClient.PgcIndexOption(keyword = "-1", name = "全部"),
            )
            add(BiliApiClient.PgcIndexOption(keyword = "1", name = "国产"))
            addAll(areaFilter.options.filterNot { it.keyword == "-1" || it.keyword == "1" })
        },
    ) ?: BiliApiClient.PgcIndexFilter(
        field = "area",
        name = "地区",
        options = listOf(
            BiliApiClient.PgcIndexOption(keyword = "-1", name = "全部"),
            BiliApiClient.PgcIndexOption(keyword = "1", name = "国产"),
            BiliApiClient.PgcIndexOption(keyword = "2", name = "日本"),
            BiliApiClient.PgcIndexOption(keyword = "3", name = "美国"),
            BiliApiClient.PgcIndexOption(keyword = "4", name = "其他"),
        ),
    )
    val otherFilters = conditions.filters.filterNot { it.field == "area" }
    return conditions.copy(filters = listOf(normalizedArea) + otherFilters)
}
