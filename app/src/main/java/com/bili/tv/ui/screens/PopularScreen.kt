package com.bili.tv.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.data.*
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.*
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class PopularFeedState(val nowMs: () -> Long = { System.currentTimeMillis() }) {
    var requestFromHomeTabs: suspend () -> Boolean = { false }
    var section by mutableStateOf(PopularSection.All)
    var series by mutableIntStateOf(0)
    var category by mutableStateOf(popularRankingCategories.first())
    var seriesList by mutableStateOf<List<PopularSeries>>(emptyList())
    var followLatestSeries = true
    var weeklyError by mutableStateOf<String?>(null)
    var entryRevision by mutableIntStateOf(0)
    var weeklyRefreshRevision by mutableIntStateOf(0)
    var seriesCheckedEntry: String? = null
    private val feeds = mutableMapOf<String, PopularSnapshot>()
    val key: String get() = "${section.name}:${if (section == PopularSection.Weekly) series else 0}:${if (section == PopularSection.Ranking) category.title else ""}"
    fun snapshot(): PopularSnapshot = feeds.getOrPut(key) { PopularSnapshot() }
    fun enter() { entryRevision++ }
    fun selectSection(target: PopularSection) { section = target; enter() }
    fun selectCategory(target: PopularRankingCategory) { category = target; enter() }
    fun selectSeries(number: Int) {
        followLatestSeries = number == seriesList.firstOrNull()?.number
        series = number
        enter()
    }
    fun acceptSeriesList(list: List<PopularSeries>) {
        seriesList = list
        if (series == 0 || followLatestSeries) series = list.first().number
    }
}

internal class PopularSnapshot {
    var page by mutableStateOf<PopularPage?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var loadingMore by mutableStateOf(false)
    var moreError by mutableStateOf<String?>(null)
    var pageNumber = 1
    var refresh by mutableIntStateOf(0)
    var loadedRequestKey: String? = null
    var lastSuccessfulAtMs = 0L
    var observedEntryRevision = -1
    var pagingJob: Job? = null
    var requestGeneration = 0
    val focus = HomeTabFocusState()
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PopularContent(
    state: PopularFeedState,
    reloadKey: Int,
    sessionRevision: Int,
    cookie: String,
    onOpenVideo: (VideoItem) -> Unit,
    navigationFocusRequester: FocusRequester?,
    homeTabFocusRequester: FocusRequester,
) {
    val snapshot = state.snapshot()
    val scope = rememberCoroutineScope()
    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current
    var chooseSeries by remember { mutableStateOf(false) }
    val sectionRequesters = remember { PopularSection.entries.associateWith { FocusRequester() } }
    var focusedSection by remember { mutableStateOf<PopularSection?>(null) }
    var controlsFocused by remember { mutableStateOf(false) }
    var focusedCategory by remember { mutableStateOf<PopularRankingCategory?>(null) }
    var weeklyFilterFocused by remember { mutableStateOf(false) }
    // Capture the normal policy before VideoFeed installs its manual vertical scroll policy.
    val controlsBringIntoViewSpec = LocalBringIntoViewSpec.current
    val filterRequester = remember { FocusRequester() }
    val categoryRequesters = remember { popularRankingCategories.associateWith { FocusRequester() } }
    // Returning from detail must compose the selected filter even when it was far offscreen.
    val categoryScroll = rememberLazyListState(initialFirstVisibleItemIndex =
        popularRankingCategories.indexOf(state.category).coerceAtLeast(0))
    val categoryBringIntoViewSpec = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                safeZoneBringIntoViewScrollDistance(offset, size, containerSize,
                    safeZoneStartFraction = 0f, safeZoneEndFraction = 1f, breathingMarginPx = 0f)
        }
    }
    val topRequester = when (state.section) {
        PopularSection.Weekly -> filterRequester
        PopularSection.Ranking -> categoryRequesters.getValue(state.category)
        else -> sectionRequesters.getValue(state.section)
    }

    val requestKey = "$reloadKey:${snapshot.refresh}:$sessionRevision"
    val latestFeedKey by rememberUpdatedState(state.key)
    val latestRequestKey by rememberUpdatedState(requestKey)
    LaunchedEffect(state.key, requestKey, state.entryRevision, routeActive, routeActivation.sequence) {
        if (!routeActive) return@LaunchedEffect
        val genuineEntry = state.entryRevision != snapshot.observedEntryRevision || routeActivation.shouldRefreshStaleContent
        snapshot.observedEntryRevision = state.entryRevision
        val forcedReload = snapshot.loadedRequestKey != requestKey
        val reloadPage = snapshot.page == null || forcedReload ||
            (genuineEntry && shouldRefreshTvContent(snapshot.lastSuccessfulAtMs, state.nowMs(), popularRefreshTtlMs(state.section)))
        val seriesEntry = "${state.entryRevision}:${routeActivation.sequence}:$reloadKey:${state.weeklyRefreshRevision}:$sessionRevision"
        val checkSeries = state.section == PopularSection.Weekly &&
            (state.seriesList.isEmpty() || ((genuineEntry || forcedReload) && state.seriesCheckedEntry != seriesEntry))
        if (!reloadPage && !checkSeries) return@LaunchedEffect
        val generation = ++snapshot.requestGeneration
        snapshot.pagingJob?.cancelAndJoin()
        if (snapshot.loadedRequestKey?.substringAfterLast(':') != sessionRevision.toString()) {
            snapshot.page = null
            snapshot.focus.selectedVideoId = null
            snapshot.focus.firstVisibleItemIndex = 0
            snapshot.focus.firstVisibleItemScrollOffset = 0
            snapshot.focus.rootViewportRevision++
        }
        snapshot.loading = true
        snapshot.error = null
        try {
            if (checkSeries) {
                try {
                    val list = BiliApiClient.popularSeries()
                    currentCoroutineContext().ensureActive()
                    if (list.isEmpty()) error("暂无每周必看期数")
                    val previousSeries = state.series
                    state.seriesCheckedEntry = seriesEntry
                    state.acceptSeriesList(list)
                    state.weeklyError = null
                    if (state.series != previousSeries) return@LaunchedEffect
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    state.weeklyError = error.message ?: "检查新期数失败"
                    if (state.series == 0) throw error
                }
            }
            if (!reloadPage) return@LaunchedEffect
            snapshot.pagingJob?.cancelAndJoin()
            val loaded = BiliApiClient.popularCatalog(state.section, series = state.series, category = state.category, cookie = cookie)
            currentCoroutineContext().ensureActive()
            if (snapshot.page != null) snapshot.focus.apply {
                selectedVideoId = null
                focusedVideoId = null
                firstVisibleItemIndex = 0
                firstVisibleItemScrollOffset = 0
                rootViewportRevision++
            }
            snapshot.page = loaded
            snapshot.pageNumber = 1
            snapshot.moreError = null
            snapshot.loadedRequestKey = requestKey
            snapshot.lastSuccessfulAtMs = state.nowMs()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            snapshot.error = error.message ?: "热门内容加载失败"
        } finally {
            if (generation == snapshot.requestGeneration) snapshot.loading = false
        }
    }
    // Leaving for detail does not reload/reorder a retained list on return.
    LaunchedEffect(routeActive, snapshot.loading, snapshot.page, snapshot.error) {
        if (routeActive && !snapshot.loading && snapshot.page?.videos.isNullOrEmpty()) {
            snapshot.focus.restoreVideoFocus = false
            snapshot.focus.focusFirstVideoAfterRefresh = false
        }
    }
    fun refreshCurrent() {
        if (snapshot.loading || snapshot.loadingMore) return
        snapshot.refresh++
        if (state.section == PopularSection.Weekly) state.weeklyRefreshRevision++
    }
    fun loadMore() {
        if (state.section != PopularSection.All || snapshot.page?.hasMore != true || snapshot.loading || snapshot.loadingMore) return
        snapshot.loadingMore = true
        snapshot.moreError = null
        val generation = snapshot.requestGeneration
        val feedKey = state.key
        snapshot.pagingJob = scope.launch {
            try {
                val next = BiliApiClient.popularCatalog(PopularSection.All, page = snapshot.pageNumber + 1, cookie = cookie)
                currentCoroutineContext().ensureActive()
                if (generation != snapshot.requestGeneration || latestFeedKey != feedKey || latestRequestKey != requestKey) return@launch
                snapshot.page = next.copy(videos = appendDistinctBy(snapshot.page?.videos.orEmpty(), next.videos, VideoItem::id))
                snapshot.pageNumber++
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (generation == snapshot.requestGeneration && latestRequestKey == requestKey) snapshot.moreError = error.message ?: "加载下一页失败"
            } finally {
                snapshot.loadingMore = false
            }
        }
    }
    suspend fun focusRankingCategory(category: PopularRankingCategory): Boolean {
        val index = popularRankingCategories.indexOf(category).coerceAtLeast(0)
        // Only compose an offscreen target manually. Attached buttons keep their current
        // position; the row's visibility policy reveals only a clipped edge on focus.
        if (categoryScroll.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            categoryScroll.scrollToItem(index)
            withFrameNanos { }
        }
        return requestFocusConfirmed(categoryRequesters.getValue(category),
            { focusedCategory == category }, attempts = 12)
    }
    suspend fun focusCurrentControl(): Boolean {
        return when (state.section) {
            PopularSection.Ranking -> focusRankingCategory(state.category)
            PopularSection.Weekly -> requestFocusConfirmed(filterRequester, { weeklyFilterFocused }, attempts = 12)
            else -> requestFocusConfirmed(sectionRequesters.getValue(state.section),
                { focusedSection == state.section }, attempts = 12)
        }
    }
    fun controlFocused(focused: Boolean) {
        snapshot.focus.selectedTabIsFocused = focused
        if (focused) snapshot.focus.returnToSelectedTab = true
    }
    SideEffect {
        state.requestFromHomeTabs = {
            // The home capsule and the section controls share selectedTabIsFocused. A
            // restore callback can therefore report success while focus is still on the
            // capsule. Enter the selected section explicitly and confirm that exact node.
            requestFocusConfirmed(sectionRequesters.getValue(state.section),
                { focusedSection == state.section }, attempts = 12)
        }
    }
    DisposableEffect(snapshot) {
        onDispose { state.requestFromHomeTabs = { false } }
    }
    SideEffect {
        // A section switch retains the focused tab; its new snapshot gets no focus-change
        // event. Transfer the whole controls group's focus state to that snapshot explicitly.
        if (controlsFocused) {
            snapshot.focus.selectedTabIsFocused = true
            snapshot.focus.returnToSelectedTab = true
        }
    }
    val controls: @Composable () -> Unit = {
        CompositionLocalProvider(LocalBringIntoViewSpec provides controlsBringIntoViewSpec) {
            Column(Modifier.padding(top = 44.dp)
                .onFocusChanged { controlsFocused = it.hasFocus; controlFocused(it.hasFocus) }
                .focusGroup()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(8.dp)) {
                    items(PopularSection.entries) { section ->
                        PopularTabButton(section.title, {
                            if (state.section == section) refreshCurrent() else state.selectSection(section)
                        }, isSelected = state.section == section, mainTab = true,
                            focusRequester = sectionRequesters.getValue(section),
                            onFocusStateChanged = { focused ->
                                if (focused) focusedSection = section
                                else if (focusedSection == section) focusedSection = null
                            },
                            modifier = Modifier.focusProperties { up = homeTabFocusRequester }
                                .onPreviewKeyEvent { event ->
                                    if (section == PopularSection.Ranking && state.section == section &&
                                        event.key == Key.DirectionDown) {
                                        if (event.type == KeyEventType.KeyDown) {
                                            scope.launch { focusRankingCategory(state.category) }
                                        }
                                        true
                                    } else false
                                })
                    }
                }
                when (state.section) {
                    PopularSection.Weekly -> Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        PopularTabButton((snapshot.page?.label?.ifBlank { null } ?: state.seriesList.firstOrNull { it.number == state.series }?.name ?: "选择期数") + "  ▾",
                            { if (state.seriesList.isEmpty()) refreshCurrent() else chooseSeries = true },
                            focusRequester = filterRequester,
                            onFocusStateChanged = { weeklyFilterFocused = it })
                    }
                    PopularSection.Ranking -> CompositionLocalProvider(LocalBringIntoViewSpec provides categoryBringIntoViewSpec) {
                        LazyRow(state = categoryScroll, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(8.dp)) {
                            items(popularRankingCategories) { category ->
                                PopularTabButton(category.title, {
                                    if (state.category == category) refreshCurrent() else state.selectCategory(category)
                                }, isSelected = state.category == category,
                                    focusRequester = categoryRequesters.getValue(category),
                                    onFocusStateChanged = {
                                        if (it) focusedCategory = category
                                        else if (focusedCategory == category) focusedCategory = null
                                    },
                                    modifier = Modifier.focusProperties { up = sectionRequesters.getValue(PopularSection.Ranking) })
                            }
                        }
                    }
                    else -> Unit
                }
                val note = snapshot.page?.note.orEmpty().ifBlank {
                    if (state.section == PopularSection.Weekly) "每周五晚18:00更新" else ""
                }
                if (note.isNotBlank()) Text(note, color = BiliTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // Keep the controls' composition alive across section switches and loading states.
        VideoFeed(snapshot.page?.videos.orEmpty(), snapshot.focus, onOpenVideo, snapshot.loading,
            snapshot.loadingMore, snapshot.page?.hasMore == true, snapshot.moreError, ::loadMore,
            navigationFocusRequester, topRequester, resetScrollOnTopFocus = true,
            scrollingHeader = controls, onScrollingHeaderFocusRequested = ::focusCurrentControl)
        when {
            snapshot.error != null && snapshot.page == null -> TvErrorState(message = snapshot.error.orEmpty(), loading = snapshot.loading, onRetry = ::refreshCurrent)
            snapshot.loading && snapshot.page == null -> BiliLoadingIndicator(message = "正在加载${state.section.title}…")
            snapshot.page?.videos?.isEmpty() == true -> Text("暂无内容", color = BiliTextSecondary, modifier = Modifier.align(Alignment.Center))
        }
        val refreshError = snapshot.error ?: state.weeklyError?.takeIf { state.section == PopularSection.Weekly }?.let { "期数检查失败：$it" }
        if (refreshError != null && snapshot.page != null) {
            TvErrorState(message = refreshError, compact = true, loading = snapshot.loading,
                onRetry = ::refreshCurrent, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
    fun closeSeriesPicker() {
        chooseSeries = false
        scope.launch {
            withFrameNanos { }
            requestFocusConfirmed(filterRequester, { weeklyFilterFocused }, attempts = 12)
        }
    }
    if (chooseSeries) Dialog(onDismissRequest = ::closeSeriesPicker,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val currentSeriesRequester = remember { FocusRequester() }
        val currentIndex = state.seriesList.indexOfFirst { it.number == state.series }.coerceAtLeast(0)
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex)
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { currentSeriesRequester.requestFocus() }
        }
        val panelShape = RoundedCornerShape(18.dp)
        Column(Modifier.padding(24.dp).widthIn(max = 400.dp).fillMaxWidth()
            .clip(panelShape).background(Color(0xFF121927))
            .border(1.dp, Color.White.copy(alpha = 0.10f), panelShape).padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("选择期数", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text("每周必看", color = BiliTextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 330.dp), state = listState,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(state.seriesList, key = { it.number }) { series ->
                    WeeklySeriesOption(series, selected = state.series == series.number,
                        latest = state.seriesList.firstOrNull()?.number == series.number,
                        focusRequester = if (state.seriesList[currentIndex].number == series.number) currentSeriesRequester else null,
                        onClick = { state.selectSeries(series.number); closeSeriesPicker() })
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("↑↓ 选择     确认切换     返回关闭", color = BiliTextSecondary.copy(alpha = 0.7f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun WeeklySeriesOption(
    series: PopularSeries,
    selected: Boolean,
    latest: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val period = "第${series.number}期"
    val details = series.name.replace(period, "").trim().replace(Regex("^(\\d{4})\\s*"), "$1 · ").trim(' ', '·')
    Row(Modifier.fillMaxWidth().height(52.dp)
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .clip(shape)
        .background(if (focused) Color.White.copy(alpha = 0.08f) else Color.Transparent)
        .border(1.dp, if (focused) BiliPink.copy(alpha = 0.85f) else Color.Transparent, shape)
        .onFocusChanged { focused = it.isFocused }
        .clickable(role = Role.RadioButton, onClick = onClick)
        .semantics { this.selected = selected; contentDescription = series.name }
        .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(period, color = if (selected) BiliPink else Color.White.copy(alpha = 0.92f),
                fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (details.isNotBlank()) Text(details, color = BiliTextSecondary, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected || latest) Text(if (selected) "✓ 当前" else "最新",
            color = if (selected) BiliPink else BiliTextSecondary, fontSize = 12.sp)
    }
}

/** Main columns use an underline; subordinate filters stay small and quiet until focused. */
@Composable
private fun PopularTabButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    mainTab: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusStateChanged: (Boolean) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (mainTab) 8.dp else 6.dp)
    val background = when {
        focused -> Color(0xFFF3F5FA)
        isSelected && !mainTab -> BiliPink.copy(alpha = 0.16f)
        else -> Color.Transparent
    }
    val foreground = when {
        focused -> Color(0xFF151B28)
        isSelected -> BiliPink
        mainTab -> Color.White.copy(alpha = 0.86f)
        else -> BiliTextSecondary
    }
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .height(if (mainTab) 42.dp else 32.dp)
            .clip(shape).background(background)
            .drawBehind {
                if (mainTab && isSelected) drawLine(BiliPink,
                    Offset(18.dp.toPx(), size.height - 1.dp.toPx()),
                    Offset(size.width - 18.dp.toPx(), size.height - 1.dp.toPx()), 2.dp.toPx())
            }
            .border(if (focused) 1.5.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused; onFocusStateChanged(it.isFocused) }
            .clickable(onClick = onClick, role = Role.Tab)
            .semantics { selected = isSelected; contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = foreground, fontSize = if (mainTab) 16.sp else 13.sp,
            fontWeight = if (mainTab || isSelected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = if (mainTab) 18.dp else 12.dp))
    }
}
