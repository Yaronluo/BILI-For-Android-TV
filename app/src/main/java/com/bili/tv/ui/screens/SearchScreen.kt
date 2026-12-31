@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.bili.tv.ui.screens

import com.bili.tv.ui.components.tvCardFocusMotion
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.compactCardColumns

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.activity.compose.BackHandler
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.ComponentActivity
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliSearchHistoryStore
import com.bili.tv.data.SearchHistoryProfile
import com.bili.tv.data.TV_SEARCH_HOT_REFRESH_TTL_MS
import com.bili.tv.data.TV_SEARCH_RESULT_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.SearchMediaItem
import com.bili.tv.model.SearchUserItem
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.CoverBadge
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.SectionTitle
import com.bili.tv.ui.components.StableFocusRow
import com.bili.tv.ui.components.StableFocusRowState
import com.bili.tv.ui.components.rememberStableFocusRowState
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val SEARCH_IME_HIDE_RETRY_MS = 60L
private const val SEARCH_IME_HIDE_TIMEOUT_MS = 2_500L
private const val SEARCH_IME_HIDDEN_STABLE_MS = 300L
private const val SEARCH_EDITOR_DISPOSE_TIMEOUT_MS = 1_000L

// Horizontal inset of the search result list. Section labels and result rows sit inside it; the page
// header and the result heading belong to the page itself and are measured across the full page
// width instead, so the page title and the centered search box do not move when a search is
// submitted.
private val SearchResultListHorizontalInset = 8.dp

/**
 * Measures a result list item across the page's full width instead of the list's inset content area.
 * The list lays its items out inside [SearchResultListHorizontalInset] on both sides; page-level
 * content is widened back by that inset and placed at the page's left edge, so left aligned text
 * lines up with the page padding and centered content stays centered on the page.
 */
private fun Modifier.searchPageWidth(): Modifier = layout { measurable, constraints ->
    val inset = SearchResultListHorizontalInset.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(maxWidth = constraints.maxWidth + inset * 2, minWidth = 0),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-inset, 0) }
}

// Search result list vertical safe-zone policy, consistent with the Phase-1 Home grid: the
// camera stays still while the complete target result row sits inside the 22%..76% band of the
// usable LazyColumn viewport; once the row crosses a boundary, the viewport animates only the
// overflow plus a small breathing margin in one short ~200ms retargetable motion.
internal const val SEARCH_SAFE_ZONE_START_FRACTION = 0.22f
internal const val SEARCH_SAFE_ZONE_END_FRACTION = 0.76f
internal const val SEARCH_SAFE_ZONE_BREATHING_MARGIN_PX = 36
internal const val SEARCH_SAFE_ZONE_SCROLL_DURATION_MS = 200
private val SearchFocusScrollEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Pure vertical scroll-delta decision for the Search result LazyColumn safe-zone camera.
 *
 * Mirrors the Phase-1 Home grid policy: the usable viewport is split into a safe band from
 * [safeZoneStartFraction] to [safeZoneEndFraction] (22%..76%). While the complete target result
 * row falls inside the band the viewport must not move (delta 0); once the row peeks outside,
 * the camera scrolls by only the overflow plus a small [breathingMarginPx] in the direction
 * that brings the row back inside. Deltas follow
 * [androidx.compose.foundation.gestures.animateScrollBy] semantics: positive scrolls content
 * upward (the row moves down), negative scrolls content down (the row moves up). A degenerate
 * zero-height viewport never scrolls.
 */
internal fun searchResultRowSafeZoneScrollDelta(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
    safeZoneStartFraction: Float = SEARCH_SAFE_ZONE_START_FRACTION,
    safeZoneEndFraction: Float = SEARCH_SAFE_ZONE_END_FRACTION,
    breathingMarginPx: Int = SEARCH_SAFE_ZONE_BREATHING_MARGIN_PX,
): Int {
    val usable = (viewportEnd - viewportStart).coerceAtLeast(0)
    if (usable <= 0) return 0
    val zoneStart = viewportStart + (usable * safeZoneStartFraction).roundToInt()
    val zoneEnd = viewportStart + (usable * safeZoneEndFraction).roundToInt()
    val itemStart = itemOffset
    val itemEnd = itemOffset + itemSize
    if (itemStart >= zoneStart && itemEnd <= zoneEnd) return 0
    val overflowAbove = zoneStart - itemStart
    val overflowBelow = itemEnd - zoneEnd
    return when {
        // Row taller than the band: keep its top edge at the zone start.
        overflowAbove > 0 -> -(overflowAbove + breathingMarginPx)
        overflowBelow > 0 -> overflowBelow + breathingMarginPx
        else -> 0
    }
}

/**
 * Moves a Search result row with the safe-zone camera: focus transfers first (handled by
 * [StableFocusRowState] before this is invoked) and the viewport only moves when the complete
 * target row leaves the 22%..76% band. One short ~200ms [androidx.compose.foundation.gestures
 * .animateScrollBy] covers exactly the overflow plus breathing margin. Fully visible rows never
 * move the viewport, so horizontal movement inside a result row can never scroll it.
 */
internal suspend fun LazyListState.animateSearchResultRowIntoView(
    index: Int,
    durationMs: Int = SEARCH_SAFE_ZONE_SCROLL_DURATION_MS,
) {
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        // Target row is not composed yet: land it deterministically at the zone start instead of
        // the viewport top so the safe-zone policy still governs the resting camera.
        val usable = (end - start).coerceAtLeast(0)
        animateScrollToItem(
            index = index,
            scrollOffset = -(usable * SEARCH_SAFE_ZONE_START_FRACTION).roundToInt(),
        )
        return
    }
    val delta = searchResultRowSafeZoneScrollDelta(
        itemOffset = item.offset,
        itemSize = item.size,
        viewportStart = start,
        viewportEnd = end,
    )
    if (delta != 0) {
        animateScrollBy(
            value = delta.toFloat(),
            animationSpec = tween(durationMs, easing = SearchFocusScrollEasing),
        )
    }
}

@Composable
private fun rememberManualSearchBringIntoViewSpec(): BringIntoViewSpec =
    com.bili.tv.ui.components.rememberNoOpTvBringIntoViewSpec()

@Stable
internal class SearchScreenState internal constructor() {
    var query by mutableStateOf("")
    var submittedQuery by mutableStateOf("")
    var searchUsers by mutableStateOf<List<SearchUserItem>>(emptyList())
    var searchBangumi by mutableStateOf<List<SearchMediaItem>>(emptyList())
    var searchFilms by mutableStateOf<List<SearchMediaItem>>(emptyList())
    var searchUsersError by mutableStateOf<String?>(null)
    var searchBangumiError by mutableStateOf<String?>(null)
    var searchFilmsError by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<VideoItem>>(emptyList())
    var bangumiPage by mutableIntStateOf(1)
    var bangumiTotal by mutableIntStateOf(0)
    var bangumiHasMore by mutableStateOf(false)
    var bangumiLoadingMore by mutableStateOf(false)
    var bangumiLoadMoreError by mutableStateOf<String?>(null)
    var filmsPage by mutableIntStateOf(1)
    var filmsTotal by mutableIntStateOf(0)
    var filmsHasMore by mutableStateOf(false)
    var filmsLoadingMore by mutableStateOf(false)
    var filmsLoadMoreError by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var errorMessage by mutableStateOf<String?>(null)
    var page by mutableIntStateOf(1)
    var hasMore by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)
    var loadMoreError by mutableStateOf<String?>(null)
    var loadedQuery by mutableStateOf("")
    var loadedContentKey by mutableStateOf("")
    var retryingSections by mutableStateOf<Set<String>>(emptySet())
    internal val reloadKeyState = mutableIntStateOf(0)
    var loadedSessionRevision by mutableIntStateOf(-1)
    var lastSuccessfulAtMs by mutableLongStateOf(0L)
    internal val hotSearchesState = mutableStateOf<List<String>>(emptyList())
    internal val hotLoadingState = mutableStateOf(false)
    internal val hotErrorState = mutableStateOf<String?>(null)
    internal var lastHotSearchesAtMs: Long = 0L
    var restoreResultFocus by mutableStateOf(false)
    var focusInitialResults by mutableStateOf(false)
    internal var inputFocused by mutableStateOf(false)
    internal var requestErrorContentFocus: (suspend () -> Boolean)? = null
    var resultFirstVisibleItemIndex by mutableIntStateOf(0)
    var resultFirstVisibleItemScrollOffset by mutableIntStateOf(0)
    // Submitting the same keyword is still a new result session. A separate identity is needed
    // because Compose keys based only on the query would otherwise retain the old LazyListState.
    internal var resultViewportRevision by mutableIntStateOf(0)
    val inputFocusRequester = FocusRequester()
    val resultFocusState = StableFocusRowState()
    val loadMoreGate = LoadMoreRequestGate()
    val bangumiLoadMoreGate = LoadMoreRequestGate()
    val filmsLoadMoreGate = LoadMoreRequestGate()

    /**
     * Restores the result-side target used by the TV shell when the user returns right from the
     * sidebar. The input is only the fallback for a cold/empty result page or a row that vanished
     * during refresh; it must not be the normal target after a result has already been focused.
     */
    internal suspend fun requestReturnContentFocus(): Boolean {
        if (submittedQuery.isBlank()) {
            return requestFocusConfirmed(
                requester = inputFocusRequester,
                isFocused = { inputFocused },
            )
        }
        if (requestErrorContentFocus?.invoke() == true) return true
        var restored = resultFocusState.requestSelectedItem(alignBeforeFocus = true)
        if (!restored) {
            // A refresh may have removed the saved row key. Rebuild the selection against the
            // current result rows before falling back to the input.
            resultFocusState.clearSelection()
            restored = resultFocusState.requestFirstItem(alignBeforeFocus = true)
        }
        return restored || requestFocusConfirmed(
            requester = inputFocusRequester,
            isFocused = { inputFocused },
        )
    }
}

@Composable
internal fun rememberSearchScreenState(): SearchScreenState = remember { SearchScreenState() }

@Composable
internal fun SearchScreen(
    state: SearchScreenState,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenCreator: (SearchUserItem) -> Unit,
    sessionRevision: Int = 0,
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    val inputMethodManager = remember(context) {
        context.getSystemService(InputMethodManager::class.java)
    }
    val historyStore = remember(context) { BiliSearchHistoryStore(context) }
    val authStore = remember(context) { BiliAuthStore(context) }
    val currentMid = authStore.currentMid
    val isGuest = authStore.isGuest
    val isLoggedIn = authStore.isLoggedIn
    val searchHistoryProfile = remember(sessionRevision, currentMid, isGuest, isLoggedIn) {
        SearchHistoryProfile.forSession(currentMid = currentMid, isGuest = isGuest, isLoggedIn = isLoggedIn)
    }
    var searchHistory by remember(searchHistoryProfile) {
        mutableStateOf(historyStore.load(searchHistoryProfile))
    }
    var hotSearches by state.hotSearchesState
    var hotLoading by state.hotLoadingState
    var hotError by state.hotErrorState
    var hotReloadKey by remember { mutableIntStateOf(0) }
    var reloadKey by state.reloadKeyState
    var loadMoreKey by remember { mutableIntStateOf(0) }
    var bangumiLoadMoreKey by remember { mutableIntStateOf(0) }
    var filmsLoadMoreKey by remember { mutableIntStateOf(0) }
    var searchEditing by remember { mutableStateOf(false) }
    var searchEditorMounted by remember { mutableStateOf(false) }
    var navigationPending by remember { mutableStateOf(false) }
    val searchContentFocusRequester = remember(state.submittedQuery.isBlank()) { FocusRequester() }
    val scope = rememberCoroutineScope()
    val searchContentKey = remember(state.submittedQuery, reloadKey, sessionRevision) {
        "${state.submittedQuery}:$reloadKey:$sessionRevision"
    }
    val latestSearchContentKey by androidx.compose.runtime.rememberUpdatedState(searchContentKey)
    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current

    fun imeVisible(): Boolean? = ViewCompat.getRootWindowInsets(hostView)
        ?.isVisible(WindowInsetsCompat.Type.ime())

    fun requestSystemImeHide(): Boolean {
        keyboardController?.hide()
        val hideAccepted = listOfNotNull(
            activity?.currentFocus?.windowToken,
            hostView.windowToken,
            activity?.window?.decorView?.windowToken,
        ).distinct().fold(false) { accepted, windowToken ->
            inputMethodManager.hideSoftInputFromWindow(windowToken, 0) || accepted
        }
        activity?.let { hostActivity ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                hostActivity.window.insetsController?.hide(WindowInsets.Type.ime())
            }
            WindowCompat.getInsetsController(hostActivity.window, hostView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        return hideAccepted
    }

    fun dismissSearchInput(reason: String) {
        val editorWasMounted = searchEditorMounted
        val editingWasActive = searchEditing
        val imeBefore = imeVisible()
        searchEditing = false
        val focusCleared = editorWasMounted || editingWasActive || imeBefore == true
        if (focusCleared) {
            focusManager.clearFocus(force = true)
        }
        val hideAccepted = requestSystemImeHide()
        DiagnosticLogger.event(
            category = "search",
            name = "dismiss_input",
            fields = mapOf(
                "reason" to reason,
                "imeBefore" to imeBefore,
                "editorWasMounted" to editorWasMounted,
                "editingWasActive" to editingWasActive,
                "focusCleared" to focusCleared,
                "hideAccepted" to hideAccepted,
            ),
        )
    }

    suspend fun awaitSearchImeHidden(reason: String): Boolean {
        val startedAt = SystemClock.elapsedRealtime()
        var attempts = 0
        var hiddenSince: Long? = null
        var hidden = false
        while (!hidden && SystemClock.elapsedRealtime() - startedAt < SEARCH_IME_HIDE_TIMEOUT_MS) {
            val now = SystemClock.elapsedRealtime()
            if (imeVisible() == true) {
                hiddenSince = null
                attempts++
                requestSystemImeHide()
            } else {
                val stableSince = hiddenSince ?: now.also { hiddenSince = it }
                hidden = now - stableSince >= SEARCH_IME_HIDDEN_STABLE_MS
            }
            withFrameNanos { }
            if (!hidden) delay(SEARCH_IME_HIDE_RETRY_MS)
        }
        DiagnosticLogger.event(
            category = "search",
            name = "ime_close_result",
            fields = mapOf(
                "reason" to reason,
                "hidden" to hidden,
                "attempts" to attempts,
                "elapsedMs" to (SystemClock.elapsedRealtime() - startedAt),
                "editorMounted" to searchEditorMounted,
            ),
        )
        return hidden
    }

    fun closeSearchInput(reason: String) {
        dismissSearchInput(reason)
        scope.launch {
            withTimeoutOrNull(SEARCH_EDITOR_DISPOSE_TIMEOUT_MS) {
                snapshotFlow { searchEditorMounted }.first { mounted -> !mounted }
            }
            awaitSearchImeHidden(reason)
        }
    }

    BackHandler(enabled = searchEditing || searchEditorMounted) {
        closeSearchInput("back")
    }

    fun navigateAfterEditorDisposal(reason: String, navigate: () -> Unit) {
        if (navigationPending) return
        navigationPending = true
        dismissSearchInput(reason)
        scope.launch {
            try {
                val editorDisposed = withTimeoutOrNull(SEARCH_EDITOR_DISPOSE_TIMEOUT_MS) {
                    snapshotFlow { searchEditorMounted }.first { mounted -> !mounted }
                    true
                } ?: false
                val imeHidden = awaitSearchImeHidden(reason)
                DiagnosticLogger.event(
                    category = "search",
                    name = "navigation_after_editor_dispose",
                    fields = mapOf(
                        "reason" to reason,
                        "editorDisposed" to editorDisposed,
                        "editorMounted" to searchEditorMounted,
                        "imeHidden" to imeHidden,
                    ),
                )
                // Navigation must not depend on an IME callback or an editor disposal callback.
                // Those are best-effort visual cleanup signals, not a prerequisite for routing.
                navigate()
            } finally {
                navigationPending = false
            }
        }
    }

    fun submitSearch(keyword: String) {
        val normalized = keyword.trim()
        if (normalized.isBlank()) return
        DiagnosticLogger.event(
            category = "search",
            name = "submit",
            fields = mapOf("queryLength" to normalized.length),
        )
        state.query = normalized
        state.submittedQuery = normalized
        state.loadedQuery = ""
        reloadKey++
        state.restoreResultFocus = false
        state.focusInitialResults = true
        state.resultFirstVisibleItemIndex = 0
        state.resultFirstVisibleItemScrollOffset = 0
        state.resultViewportRevision++
        searchHistory = historyStore.add(searchHistoryProfile, normalized)
    }

    fun requestSearchContentFocus() {
        if (state.submittedQuery.isBlank()) {
            runCatching { searchContentFocusRequester.requestFocus() }
            return
        }
        scope.launch {
            val focused = state.requestReturnContentFocus()
            DiagnosticLogger.event(
                category = "focus",
                name = "search_content_direction_down_result",
                fields = mapOf("focused" to focused),
            )
        }
    }

    DisposableEffect(Unit) {
        DiagnosticLogger.event(
            category = "screen",
            name = "search_enter",
            fields = mapOf(
                "queryLength" to state.submittedQuery.length,
                "resultCount" to state.results.size,
                "restoreResultFocus" to state.restoreResultFocus,
            ),
        )
        onDispose {
            dismissSearchInput("screen_dispose")
            state.loading = false
            state.loadingMore = false
            DiagnosticLogger.event("screen", "search_exit")
        }
    }

    suspend fun refreshHotSearches(force: Boolean) {
        if (hotLoading) return
        if (
            !force && !shouldRefreshTvContent(
                lastSuccessfulAtMs = state.lastHotSearchesAtMs,
                nowMs = System.currentTimeMillis(),
                ttlMs = TV_SEARCH_HOT_REFRESH_TTL_MS,
            )
        ) {
            return
        }
        hotLoading = true
        try {
            hotSearches = BiliApiClient.hotSearches()
            state.lastHotSearchesAtMs = System.currentTimeMillis()
            hotError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            hotError = error.message ?: "热搜暂时无法加载"
            DiagnosticLogger.error("search", "hot_search_failed", error)
        } finally {
            hotLoading = false
        }
    }

    LaunchedEffect(routeActive, routeActivation.sequence) {
        if (routeActive && routeActivation.shouldRefreshStaleContent) refreshHotSearches(force = false)
    }

    LaunchedEffect(hotReloadKey) {
        if (hotReloadKey > 0) refreshHotSearches(force = true)
    }

    LaunchedEffect(routeActive, state.submittedQuery, sessionRevision, routeActivation.sequence) {
        if (
            !routeActive ||
            !routeActivation.shouldRefreshStaleContent ||
            state.submittedQuery.isBlank() ||
            state.loadedQuery != state.submittedQuery ||
            state.loadedSessionRevision != sessionRevision ||
            state.loading ||
            state.loadingMore
        ) {
            return@LaunchedEffect
        }
        if (shouldRefreshTvContent(state.lastSuccessfulAtMs, System.currentTimeMillis(), TV_SEARCH_RESULT_REFRESH_TTL_MS)) {
            reloadKey++
        }
    }

    LaunchedEffect(searchContentKey) {
        val submittedQuery = state.submittedQuery
        if (state.loadedContentKey == searchContentKey && !state.loading) return@LaunchedEffect
        state.loadMoreGate.reset()
        state.bangumiLoadMoreGate.reset()
        state.filmsLoadMoreGate.reset()
        state.loadingMore = false
        state.bangumiLoadingMore = false
        state.filmsLoadingMore = false
        state.retryingSections = emptySet()
        loadMoreKey = 0
        bangumiLoadMoreKey = 0
        filmsLoadMoreKey = 0
        val sameResults = state.loadedQuery == submittedQuery && state.loadedSessionRevision == sessionRevision
        if (!sameResults) {
            state.searchUsers = emptyList()
            state.searchBangumi = emptyList()
            state.searchFilms = emptyList()
            state.results = emptyList()
            state.searchUsersError = null
            state.searchBangumiError = null
            state.searchFilmsError = null
            state.errorMessage = null
            state.hasMore = false
            state.bangumiHasMore = false
            state.filmsHasMore = false
        }
        if (submittedQuery.isBlank()) {
            state.loadedQuery = ""
            state.loadedContentKey = searchContentKey
            state.loading = false
            return@LaunchedEffect
        }
        state.loading = true
        val requestCookie = authStore.cookie
        try {
            coroutineScope {
                val overview = async {
                    runCatching { BiliApiClient.searchOverview(submittedQuery, requestCookie) }
                        .onFailure { if (it is CancellationException) throw it }
                }
                val videos = async {
                    runCatching { BiliApiClient.searchVideoPage(submittedQuery, cookie = requestCookie) }
                        .onFailure { if (it is CancellationException) throw it }
                }
                overview.await().onSuccess { result ->
                    if (result.usersError == null) state.searchUsers = result.users
                    if (result.bangumiError == null) {
                        state.searchBangumi = result.bangumi
                        state.bangumiPage = result.bangumiPage
                        state.bangumiTotal = result.bangumiTotal
                        state.bangumiHasMore = result.bangumiHasMore
                    }
                    if (result.filmsError == null) {
                        state.searchFilms = result.films
                        state.filmsPage = result.filmsPage
                        state.filmsTotal = result.filmsTotal
                        state.filmsHasMore = result.filmsHasMore
                    }
                    state.searchUsersError = result.usersError
                    state.searchBangumiError = result.bangumiError
                    state.searchFilmsError = result.filmsError
                }.onFailure {
                    state.searchUsersError = it.message ?: "用户搜索失败"
                    state.searchBangumiError = it.message ?: "番剧搜索失败"
                    state.searchFilmsError = it.message ?: "影视搜索失败"
                }
                videos.await().onSuccess { page ->
                    state.results = page.items
                    state.page = page.page
                    state.hasMore = page.hasMore
                    state.errorMessage = null
                    state.loadMoreError = null
                }.onFailure { state.errorMessage = it.message ?: "视频搜索失败" }
            }
            state.loadedQuery = submittedQuery
            state.loadedSessionRevision = sessionRevision
            state.loadedContentKey = searchContentKey
            if (state.errorMessage == null && state.searchUsersError == null &&
                state.searchBangumiError == null && state.searchFilmsError == null) {
                state.lastSuccessfulAtMs = System.currentTimeMillis()
            }
        } finally {
            if (latestSearchContentKey == searchContentKey) state.loading = false
        }
    }

    fun retrySearchSection(section: String) {
        if (state.loading || section in state.retryingSections ||
            (section == "video" && state.loadingMore) ||
            (section == "bangumi" && state.bangumiLoadingMore) ||
            (section == "films" && state.filmsLoadingMore)) return
        val requestKey = searchContentKey
        val query = state.submittedQuery
        val cookie = authStore.cookie
        state.retryingSections = state.retryingSections + section
        scope.launch {
            try {
                when (section) {
                    "users" -> {
                        val users = BiliApiClient.searchOverviewUsers(query, cookie)
                        if (latestSearchContentKey != requestKey) return@launch
                        state.searchUsers = users
                        state.searchUsersError = null
                    }
                    "bangumi", "films" -> {
                        val page = BiliApiClient.searchMediaPage(query,
                            if (section == "bangumi") "media_bangumi" else "media_ft", cookie = cookie)
                        if (latestSearchContentKey != requestKey) return@launch
                        if (section == "bangumi") {
                            state.searchBangumi = page.items
                            state.bangumiPage = page.page
                            state.bangumiTotal = page.total
                            state.bangumiHasMore = page.hasMore
                            state.searchBangumiError = null
                            state.bangumiLoadMoreError = null
                        } else {
                            state.searchFilms = page.items
                            state.filmsPage = page.page
                            state.filmsTotal = page.total
                            state.filmsHasMore = page.hasMore
                            state.searchFilmsError = null
                            state.filmsLoadMoreError = null
                        }
                    }
                    else -> {
                        val page = BiliApiClient.searchVideoPage(query, cookie = cookie)
                        if (latestSearchContentKey != requestKey) return@launch
                        state.results = page.items
                        state.page = page.page
                        state.hasMore = page.hasMore
                        state.errorMessage = null
                        state.loadMoreError = null
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (latestSearchContentKey == requestKey) {
                    val message = error.message ?: "搜索失败，请重试"
                    when (section) {
                        "users" -> state.searchUsersError = message
                        "bangumi" -> state.searchBangumiError = message
                        "films" -> state.searchFilmsError = message
                        else -> state.errorMessage = message
                    }
                }
            } finally {
                if (latestSearchContentKey == requestKey) state.retryingSections = state.retryingSections - section
            }
        }
    }

    fun requestLoadMore() {
        val canLoad =
            state.loadedQuery == state.submittedQuery &&
                state.loadedSessionRevision == sessionRevision &&
                !state.loading &&
                !state.loadingMore &&
                state.retryingSections.isEmpty() &&
                state.errorMessage == null &&
                state.hasMore
        if (state.loadMoreGate.tryRequest(canLoad)) {
            loadMoreKey++
        }
    }

    LaunchedEffect(loadMoreKey, searchContentKey) {
        if (
            loadMoreKey == 0 ||
            state.submittedQuery.isBlank() ||
            state.loadedQuery != state.submittedQuery ||
            state.loadedSessionRevision != sessionRevision ||
            state.loadingMore ||
            state.errorMessage != null ||
            !state.hasMore
        ) {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }
        state.loadingMore = true
        val nextPage = state.page + 1
        try {
            val nextPageResult = BiliApiClient.searchVideoPage(
                keyword = state.submittedQuery,
                page = nextPage,
                cookie = authStore.cookie,
            )
            val previousPage = state.page
            state.results = appendDistinctBy(state.results, nextPageResult.items, VideoItem::id)
            state.page = nextPageResult.page
            state.hasMore = nextPageResult.hasMore && nextPageResult.page > previousPage
            state.loadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            state.loadMoreError = error.message ?: "加载下一页失败"
            DiagnosticLogger.error(
                category = "search",
                name = "load_more_failed",
                throwable = error,
                fields = mapOf("pageNum" to nextPage),
            )
        } finally {
            state.loadingMore = false
            state.loadMoreGate.complete()
        }
    }

    fun canLoadSearchMedia(hasMore: Boolean, loadingMore: Boolean): Boolean =
        state.loadedQuery == state.submittedQuery &&
            state.loadedSessionRevision == sessionRevision &&
            !state.loading &&
            !loadingMore &&
            state.retryingSections.isEmpty() &&
            hasMore

    fun requestBangumiLoadMore() {
        if (state.bangumiLoadMoreGate.tryRequest(
                canLoadSearchMedia(
                    hasMore = state.bangumiHasMore,
                    loadingMore = state.bangumiLoadingMore,
                ),
            )
        ) {
            bangumiLoadMoreKey++
        }
    }

    fun requestFilmsLoadMore() {
        if (state.filmsLoadMoreGate.tryRequest(
                canLoadSearchMedia(
                    hasMore = state.filmsHasMore,
                    loadingMore = state.filmsLoadingMore,
                ),
            )
        ) {
            filmsLoadMoreKey++
        }
    }

    LaunchedEffect(bangumiLoadMoreKey, searchContentKey) {
        if (
            bangumiLoadMoreKey == 0 ||
            state.submittedQuery.isBlank() ||
            !canLoadSearchMedia(
                hasMore = state.bangumiHasMore,
                loadingMore = state.bangumiLoadingMore,
            )
        ) {
            state.bangumiLoadMoreGate.complete()
            return@LaunchedEffect
        }
        state.bangumiLoadingMore = true
        val nextPage = state.bangumiPage + 1
        try {
            val page = BiliApiClient.searchMediaPage(
                keyword = state.submittedQuery,
                resultType = "media_bangumi",
                page = nextPage,
                cookie = authStore.cookie,
            )
            val previousPage = state.bangumiPage
            state.searchBangumi = appendDistinctBy(
                state.searchBangumi,
                page.items,
            ) { it.video.seasonId }
            state.bangumiPage = page.page
            state.bangumiTotal = maxOf(state.bangumiTotal, page.total)
            state.bangumiHasMore = page.hasMore && page.page > previousPage
            state.bangumiLoadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            state.bangumiLoadMoreError = error.message ?: "番剧加载下一页失败"
            DiagnosticLogger.error(
                category = "search",
                name = "bangumi_load_more_failed",
                throwable = error,
                fields = mapOf("pageNum" to nextPage),
            )
        } finally {
            state.bangumiLoadingMore = false
            state.bangumiLoadMoreGate.complete()
        }
    }

    LaunchedEffect(filmsLoadMoreKey, searchContentKey) {
        if (
            filmsLoadMoreKey == 0 ||
            state.submittedQuery.isBlank() ||
            !canLoadSearchMedia(
                hasMore = state.filmsHasMore,
                loadingMore = state.filmsLoadingMore,
            )
        ) {
            state.filmsLoadMoreGate.complete()
            return@LaunchedEffect
        }
        state.filmsLoadingMore = true
        val nextPage = state.filmsPage + 1
        try {
            val page = BiliApiClient.searchMediaPage(
                keyword = state.submittedQuery,
                resultType = "media_ft",
                page = nextPage,
                cookie = authStore.cookie,
            )
            val previousPage = state.filmsPage
            state.searchFilms = appendDistinctBy(
                state.searchFilms,
                page.items,
            ) { it.video.seasonId }
            state.filmsPage = page.page
            state.filmsTotal = maxOf(state.filmsTotal, page.total)
            state.filmsHasMore = page.hasMore && page.page > previousPage
            state.filmsLoadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            state.filmsLoadMoreError = error.message ?: "影视加载下一页失败"
            DiagnosticLogger.error(
                category = "search",
                name = "films_load_more_failed",
                throwable = error,
                fields = mapOf("pageNum" to nextPage),
            )
        } finally {
            state.filmsLoadingMore = false
            state.filmsLoadMoreGate.complete()
        }
    }

    // The search box is one composable: the discovery page renders it fixed above the short
    // discovery content, while the results page passes it into the result list as the page header so
    // it scrolls away with the rows.
    val searchInputBlock: @Composable () -> Unit = {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            SearchInput(
                query = state.query,
                focusRequester = state.inputFocusRequester,
                focusEnabled = !state.restoreResultFocus && !state.focusInitialResults,
                onMoveDown = ::requestSearchContentFocus,
                editing = searchEditing,
                onEditingChange = { searchEditing = it },
                onEditorMountedChange = { searchEditorMounted = it },
                onFocusedChange = { state.inputFocused = it },
                onEditingStarted = {
                    state.restoreResultFocus = false
                    state.focusInitialResults = false
                },
                onQueryChange = { value ->
                    state.query = value
                    if (value.isBlank()) state.submittedQuery = ""
                },
                onSubmit = {
                    closeSearchInput("submit")
                    submitSearch(state.query)
                },
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 34.dp, top = 24.dp, end = 40.dp, bottom = 30.dp),
    ) {
        if (state.submittedQuery.isBlank()) {
            SectionTitle(title = "搜索")
            Spacer(Modifier.height(18.dp))
            searchInputBlock()
            Spacer(Modifier.height(26.dp))
            SearchDiscoveryContent(
                modifier = Modifier.weight(1f),
                searchHistory = searchHistory,
                hotSearches = hotSearches,
                hotLoading = hotLoading,
                hotError = hotError,
                initialFocusRequester = searchContentFocusRequester,
                onSearch = { keyword ->
                    closeSearchInput("discovery_search")
                    submitSearch(keyword)
                },
                onClearHistory = {
                    historyStore.clear(searchHistoryProfile)
                    searchHistory = emptyList()
                },
                onRetryHot = { hotReloadKey++ },
            )
        } else {
            key(state.submittedQuery, sessionRevision, state.resultViewportRevision) {
                SearchResultsContent(
                modifier = Modifier.weight(1f),
                keyword = state.submittedQuery,
                pageHeader = {
                    SectionTitle(title = "搜索")
                    Spacer(Modifier.height(18.dp))
                    searchInputBlock()
                    // The list arranges its items with 20dp spacing; this keeps the original 26dp
                    // between the search box and the "…的搜索结果" heading.
                    Spacer(Modifier.height(6.dp))
                },
                users = state.searchUsers,
                usersError = state.searchUsersError,
                retryingSections = state.retryingSections,
                onRetrySection = ::retrySearchSection,
                bangumi = state.searchBangumi,
                bangumiError = state.searchBangumiError,
                bangumiTotal = state.bangumiTotal,
                bangumiHasMore = state.bangumiHasMore,
                bangumiLoadingMore = state.bangumiLoadingMore,
                bangumiLoadMoreError = state.bangumiLoadMoreError,
                films = state.searchFilms,
                filmsError = state.searchFilmsError,
                filmsTotal = state.filmsTotal,
                filmsHasMore = state.filmsHasMore,
                filmsLoadingMore = state.filmsLoadingMore,
                filmsLoadMoreError = state.filmsLoadMoreError,
                results = state.results,
                loading = state.loading,
                loadingMore = state.loadingMore,
                hasMore = state.hasMore,
                loadMoreError = state.loadMoreError,
                errorMessage = state.errorMessage,
                persistedFocusState = state.resultFocusState,
                initialFirstVisibleItemIndex = state.resultFirstVisibleItemIndex,
                initialFirstVisibleItemScrollOffset = state.resultFirstVisibleItemScrollOffset,
                restoreFocus = state.restoreResultFocus,
                requestInitialFocus = state.focusInitialResults,
                initialFocusRequester = searchContentFocusRequester,
                searchInputFocusRequester = state.inputFocusRequester,
                onErrorFocusRequestChanged = { state.requestErrorContentFocus = it },
                onFallbackInputFocus = {
                    // Empty/error results still need a deterministic focus target. Clear both
                    // content gates before requesting the input so focusProperties.canFocus is
                    // already open when the retry reaches its next frame.
                    state.restoreResultFocus = false
                    state.focusInitialResults = false
                    requestFocusConfirmed(
                        requester = state.inputFocusRequester,
                        isFocused = { state.inputFocused },
                    )
                },
                onFocusRestoreHandled = { state.restoreResultFocus = false },
                onInitialFocusHandled = { state.focusInitialResults = false },
                onListPositionChanged = { index, offset ->
                    state.resultFirstVisibleItemIndex = index
                    state.resultFirstVisibleItemScrollOffset = offset
                },
                onOpenVideo = { video ->
                    DiagnosticLogger.event(
                        category = "search",
                        name = "open_video",
                        fields = mapOf(
                            "videoId" to video.id,
                            "bvid" to video.bvid,
                            "cid" to video.cid,
                        ),
                    )
                    navigateAfterEditorDisposal("open_video") {
                        state.restoreResultFocus = true
                        onOpenVideo(video)
                    }
                },
                onOpenCreator = { user ->
                    DiagnosticLogger.event(
                        category = "search",
                        name = "open_creator",
                        fields = mapOf("mid" to user.mid),
                    )
                    navigateAfterEditorDisposal("open_creator") {
                        state.restoreResultFocus = true
                        onOpenCreator(user)
                    }
                },
                onRetry = { retrySearchSection("video") },
                onRetryAll = { reloadKey++ },
                onLoadMore = ::requestLoadMore,
                onLoadMoreBangumi = ::requestBangumiLoadMore,
                onLoadMoreFilms = ::requestFilmsLoadMore,
                )
            }
        }
    }
}

@Composable
internal fun SearchInput(
    query: String,
    focusRequester: FocusRequester,
    focusEnabled: Boolean,
    onMoveDown: () -> Unit,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    onEditorMountedChange: (Boolean) -> Unit,
    onFocusedChange: (Boolean) -> Unit,
    onEditingStarted: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var editorView by remember { mutableStateOf<EditText?>(null) }
    var imeShowRequest by remember { mutableIntStateOf(0) }
    var imeShowCancelled by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val inputMethodManager = remember(context) {
        context.getSystemService(InputMethodManager::class.java)
    }
    val borderColor by animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = 0.14f),
        label = "searchInputBorder",
    )

    fun requestKeyboard() {
        imeShowCancelled = false
        imeShowRequest++
    }

    LaunchedEffect(editing, editorView, imeShowRequest, imeShowCancelled) {
        if (!editing || imeShowCancelled) return@LaunchedEffect
        val editor = editorView ?: return@LaunchedEffect
        DiagnosticLogger.event("focus", "search_text_activate")
        var attempts = 0
        val visible = showSearchImeWhenReady(
            prepareEditor = {
                editor.isAttachedToWindow && editor.hasWindowFocus() &&
                    editor.requestFocus() && inputMethodManager.isActive(editor)
            },
            stillFocused = { editor.isAttachedToWindow && editor.hasWindowFocus() && editor.hasFocus() },
            isVisible = { ViewCompat.getRootWindowInsets(editor)?.isVisible(WindowInsetsCompat.Type.ime()) == true },
            requestShow = {
                attempts++
                // This follows a user click/confirm. SHOW_IMPLICIT is ignored by some TV IMEs
                // even with a valid input connection; flags=0 is explicit without SHOW_FORCED.
                val accepted = inputMethodManager.showSoftInput(editor, 0)
                DiagnosticLogger.event("ime", "search_show_explicit", mapOf("attempt" to attempts, "accepted" to accepted))
            },
        )
        DiagnosticLogger.event("ime", "search_show_result", mapOf("attempts" to attempts, "visible" to visible))
    }

    fun submitEditor(): Boolean {
        DiagnosticLogger.event("ime", "search_action")
        editorView?.let { editor ->
            inputMethodManager.hideSoftInputFromWindow(editor.windowToken, 0)
            editor.clearFocus()
        }
        onEditingChange(false)
        onSubmit()
        return true
    }

    Row(
        modifier = Modifier
            .fillMaxWidth(0.64f)
            .height(58.dp)
            .focusProperties { canFocus = focusEnabled }
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                    DiagnosticLogger.event("input", "search_content_direction_down")
                    onMoveDown()
                    true
                } else {
                    false
                }
            }
            .diagnosticFocus("SearchScreen:2").onFocusChanged {
                if (focused != it.hasFocus) {
                    DiagnosticLogger.event(
                        category = "focus",
                        name = "search_container_changed",
                        fields = mapOf(
                            "hasFocus" to it.hasFocus,
                            "isFocused" to it.isFocused,
                        ),
                    )
                }
                focused = it.hasFocus
                onFocusedChange(it.hasFocus)
            }
            .background(BiliSurface, RoundedCornerShape(18.dp))
            .border(2.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable {
                DiagnosticLogger.event("focus", "search_text_request")
                onEditingStarted()
                requestKeyboard()
                onEditingChange(true)
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = if (focused) Color.White else BiliTextSecondary,
            modifier = Modifier.width(24.dp),
        )
        if (editing) {
            DisposableEffect(Unit) {
                onEditorMountedChange(true)
                DiagnosticLogger.event("search", "search_editor_mounted")
                onDispose {
                    editorView?.clearFocus()
                    editorView = null
                    onEditorMountedChange(false)
                    DiagnosticLogger.event("search", "search_editor_disposed")
                }
            }
            AndroidView(
                factory = { androidContext ->
                    object : EditText(androidContext) {
                        override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
                            // Back can be consumed by the IME before Compose sees it. Cancel any
                            // pending show retry so dismissing the keyboard never reopens it.
                            if (keyCode == KeyEvent.KEYCODE_BACK) imeShowCancelled = true
                            return super.onKeyPreIme(keyCode, event)
                        }
                    }.apply {
                        background = null
                        setTextColor(android.graphics.Color.WHITE)
                        setHintTextColor(BiliTextSecondary.toArgb())
                        hint = "搜索视频、UP主或关键词"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                        setSingleLine(true)
                        inputType = InputType.TYPE_CLASS_TEXT
                        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                        gravity = Gravity.CENTER_VERTICAL
                        includeFontPadding = false
                        setPadding(0, 0, 0, 0)
                        isFocusable = true
                        isFocusableInTouchMode = true
                        showSoftInputOnFocus = false
                        setOnClickListener { requestKeyboard() }
                        setText(query)
                        setSelection(text.length)
                        doAfterTextChanged { editable ->
                            onQueryChange(editable?.toString().orEmpty())
                        }
                        onFocusChangeListener = android.view.View.OnFocusChangeListener { _, hasFocus ->
                            DiagnosticLogger.event(
                                category = "focus",
                                name = "search_text_changed",
                                fields = mapOf(
                                    "hasFocus" to hasFocus,
                                    "isFocused" to hasFocus,
                                ),
                            )
                            focused = hasFocus
                            if (!hasFocus) onEditingChange(false)
                        }
                        setOnEditorActionListener { _, actionId, event ->
                            if (
                                actionId == EditorInfo.IME_ACTION_SEARCH ||
                                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP)
                            ) {
                                submitEditor()
                            } else {
                                false
                            }
                        }
                        setOnKeyListener { _, keyCode, event ->
                            when {
                                keyCode == KeyEvent.KEYCODE_DPAD_CENTER -> {
                                    if (event.action == KeyEvent.ACTION_UP) requestKeyboard()
                                    true
                                }
                                keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN -> {
                                    DiagnosticLogger.event("input", "search_direction_down")
                                    inputMethodManager.hideSoftInputFromWindow(windowToken, 0)
                                    clearFocus()
                                    onMoveDown()
                                    onEditingChange(false)
                                    true
                                }
                                keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP -> {
                                    DiagnosticLogger.event("input", "search_enter_key")
                                    submitEditor()
                                }
                                else -> false
                            }
                        }
                        editorView = this
                    }
                },
                update = { editor ->
                    if (editor.text.toString() != query) {
                        editor.setText(query)
                        editor.setSelection(editor.text.length)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp),
            )
        } else {
            Text(
                text = query.ifBlank { "搜索视频、UP主或关键词" },
                color = if (query.isBlank()) BiliTextSecondary else Color.White,
                fontSize = if (query.isBlank()) 18.sp else 19.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SearchDiscoveryContent(
    modifier: Modifier,
    searchHistory: List<String>,
    hotSearches: List<String>,
    hotLoading: Boolean,
    hotError: String?,
    initialFocusRequester: FocusRequester,
    onSearch: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRetryHot: () -> Unit,
) {
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    Column(
        modifier = modifier
            .fillMaxWidth(0.84f)
            .padding(horizontal = 4.dp),
    ) {
        SearchSectionHeader(
            title = "搜索历史",
            action = if (searchHistory.isEmpty()) null else "清空",
            onAction = onClearHistory,
        )
        Spacer(Modifier.height(12.dp))
        if (searchHistory.isEmpty()) {
            Text("暂无搜索历史", color = BiliTextSecondary, fontSize = 14.sp)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                searchHistory.chunked(4).forEachIndexed { rowIndex, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEachIndexed { columnIndex, keyword ->
                            SearchHistoryChip(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (columnIndex == 0 && navigationFocusRequester != null) {
                                            Modifier.focusProperties { left = navigationFocusRequester }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .then(
                                        if (rowIndex == 0 && columnIndex == 0) {
                                            Modifier.focusRequester(initialFocusRequester)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                keyword = keyword,
                                onClick = { onSearch(keyword) },
                            )
                        }
                        repeat(4 - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        SearchSectionHeader(
            title = "热搜",
            action = null,
            onAction = onRetryHot,
        )
        Spacer(Modifier.height(8.dp))
        if (hotError != null) {
            TvErrorState(message = hotError, onRetry = onRetryHot, loading = hotLoading, compact = true)
        }
        when {
            hotLoading && hotSearches.isEmpty() -> Text("正在获取 B 站热搜…", color = BiliTextSecondary, fontSize = 14.sp)
            hotError != null && hotSearches.isEmpty() -> Unit
            hotSearches.isEmpty() -> Text("暂无热搜内容", color = BiliTextSecondary, fontSize = 14.sp)
            else -> Box(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                hotSearches.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        row.forEachIndexed { columnIndex, keyword ->
                            val rank = rowIndex * 2 + columnIndex + 1
                            HotSearchItem(
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (columnIndex == 0 && navigationFocusRequester != null) {
                                            Modifier.focusProperties { left = navigationFocusRequester }
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .then(
                                        if (
                                            searchHistory.isEmpty() &&
                                            rowIndex == 0 &&
                                            columnIndex == 0
                                        ) {
                                            Modifier.focusRequester(initialFocusRequester)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                rank = rank,
                                keyword = keyword,
                                onClick = { onSearch(keyword) },
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                }

            }
        }
    }
}

@Composable
private fun SearchSectionHeader(
    title: String,
    action: String?,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        if (action != null) SearchTextAction(text = action, onClick = onAction)
    }
}

@Composable
private fun SearchTextAction(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        text = text,
        color = if (focused) Color.White else BiliTextSecondary,
        fontSize = 13.sp,
        modifier = Modifier
            .background(
                if (focused) Color.White.copy(alpha = 0.12f) else Color.Transparent,
                RoundedCornerShape(8.dp),
            )
            .diagnosticFocus("SearchScreen:3").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun SearchHistoryChip(
    keyword: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "historyChipScale")
    val background by animateColorAsState(
        if (focused) BiliPink else Color.White.copy(alpha = 0.07f),
        label = "historyChipBackground",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(28.dp)
            .background(background, RoundedCornerShape(9.dp))
            .diagnosticFocus("SearchScreen:4").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = keyword,
            color = Color.White,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HotSearchItem(
    rank: Int,
    keyword: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        if (focused) Color.White.copy(alpha = 0.11f) else Color.Transparent,
        label = "hotSearchBackground",
    )

    Row(
        modifier = modifier
            .height(44.dp)
            .background(background, RoundedCornerShape(10.dp))
            .diagnosticFocus("SearchScreen:5").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = rank.toString().padStart(2, '0'),
            color = if (rank <= 3) BiliPink else BiliTextSecondary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = keyword,
            color = if (focused) Color.White else Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SearchResultsContent(
    modifier: Modifier,
    keyword: String,
    // Page-level header (page title + search box). On the results page it is emitted as the first
    // item of the result list so the whole page scrolls as one flow; the short error/empty states
    // render it above the list instead, where there is nothing to scroll and the box must stay
    // reachable. Null in tests that only drive the list itself.
    pageHeader: (@Composable () -> Unit)? = null,
    users: List<SearchUserItem>,
    usersError: String?,
    retryingSections: Set<String>,
    onRetrySection: (String) -> Unit,
    bangumi: List<SearchMediaItem>,
    bangumiError: String?,
    bangumiTotal: Int,
    bangumiHasMore: Boolean,
    bangumiLoadingMore: Boolean,
    bangumiLoadMoreError: String?,
    films: List<SearchMediaItem>,
    filmsError: String?,
    filmsTotal: Int,
    filmsHasMore: Boolean,
    filmsLoadingMore: Boolean,
    filmsLoadMoreError: String?,
    results: List<VideoItem>,
    loading: Boolean,
    loadingMore: Boolean,
    hasMore: Boolean,
    loadMoreError: String?,
    errorMessage: String?,
    persistedFocusState: StableFocusRowState,
    initialFirstVisibleItemIndex: Int,
    initialFirstVisibleItemScrollOffset: Int,
    restoreFocus: Boolean,
    requestInitialFocus: Boolean,
    initialFocusRequester: FocusRequester,
    searchInputFocusRequester: FocusRequester,
    onErrorFocusRequestChanged: ((suspend () -> Boolean)?) -> Unit,
    onFallbackInputFocus: suspend () -> Boolean,
    onFocusRestoreHandled: () -> Unit,
    onInitialFocusHandled: () -> Unit,
    onListPositionChanged: (index: Int, offset: Int) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenCreator: (SearchUserItem) -> Unit,
    onRetry: () -> Unit,
    onRetryAll: () -> Unit,
    onLoadMore: () -> Unit,
    onLoadMoreBangumi: () -> Unit,
    onLoadMoreFilms: () -> Unit,
) {
    val userRowKey = "search-users"
    val bangumiRetryRowKey = "search-bangumi-pagination-retry"
    val filmsRetryRowKey = "search-films-pagination-retry"
    val videoRetryRowKey = "search-video-pagination-retry"
    val videoErrorRowKey = "search-video-error"
    val usersErrorRowKey = "search-users-error"
    val bangumiErrorRowKey = "search-bangumi-error"
    val filmsErrorRowKey = "search-films-error"
    val bangumiRows = bangumi.chunked(2)
    val filmRows = films.chunked(2)
    val videoRows = results.chunked(4)
    val showBangumiLoadMore = bangumiHasMore || bangumiLoadingMore || bangumiLoadMoreError != null
    val showFilmsLoadMore = filmsHasMore || filmsLoadingMore || filmsLoadMoreError != null
    val hasSectionError = usersError != null || bangumiError != null || filmsError != null
    val allSearchFailed = users.isEmpty() && bangumi.isEmpty() && films.isEmpty() && results.isEmpty() &&
        errorMessage != null && usersError != null && bangumiError != null && filmsError != null
    val hasResultCards = users.isNotEmpty() || bangumi.isNotEmpty() || films.isNotEmpty() || results.isNotEmpty()
    val hasVisibleResults = hasResultCards || hasSectionError || showBangumiLoadMore || showFilmsLoadMore
    val showResultState = allSearchFailed || (errorMessage != null && !hasVisibleResults) ||
        (!loading && !hasVisibleResults)
    val retainedError = when {
        errorMessage != null && results.isNotEmpty() -> "video" to errorMessage
        usersError != null && users.isNotEmpty() -> "users" to usersError
        bangumiError != null && bangumi.isNotEmpty() -> "bangumi" to bangumiError
        filmsError != null && films.isNotEmpty() -> "films" to filmsError
        else -> null
    }
    val retainedErrorRowKey = retainedError?.let { "search-retained-${it.first}-error" }
    val rowKeys = buildList<Any> {
        if (showResultState) return@buildList
        if (errorMessage != null && results.isEmpty()) add(videoErrorRowKey)
        if (users.isEmpty() && usersError != null) add(usersErrorRowKey)
        if (users.isNotEmpty()) add(userRowKey)
        if (bangumi.isEmpty() && bangumiError != null) add(bangumiErrorRowKey)
        bangumiRows.forEach { add("search-bangumi-${it.first().video.id}") }
        if (bangumiRows.isNotEmpty() && bangumiLoadMoreError != null) add(bangumiRetryRowKey)
        if (films.isEmpty() && filmsError != null) add(filmsErrorRowKey)
        filmRows.forEach { add("search-film-${it.first().video.id}") }
        if (filmRows.isNotEmpty() && filmsLoadMoreError != null) add(filmsRetryRowKey)
        videoRows.forEach { add("search-video-${it.first().id}") }
        if (videoRows.isNotEmpty() && loadMoreError != null) add(videoRetryRowKey)
        retainedErrorRowKey?.let { add(it) }
    }
    var errorTargetFocused by remember { mutableStateOf(false) }
    val errorFocusAvailable by androidx.compose.runtime.rememberUpdatedState(
        rowKeys.isEmpty() && (errorMessage != null || hasSectionError))
    DisposableEffect(initialFocusRequester) {
        onErrorFocusRequestChanged {
            errorFocusAvailable && requestFocusConfirmed(initialFocusRequester, isFocused = { errorTargetFocused })
        }
        onDispose { onErrorFocusRequestChanged(null) }
    }
    val errorTargetModifier = Modifier.diagnosticFocus("SearchScreen:6").onFocusChanged { errorTargetFocused = it.isFocused }
        .focusProperties { up = searchInputFocusRequester }
    // The list leads with the page header (page title + search box) on the results page and always
    // with the "…的搜索结果" heading; every row key below is offset by those leading items.
    val leadingListItems = if (pageHeader != null) 2 else 1
    val rowItemIndices = buildMap<Any, Int> {
        var itemIndex = leadingListItems
        if (errorMessage != null && results.isEmpty()) put(videoErrorRowKey, itemIndex++)
        if (users.isNotEmpty() || usersError != null) {
            itemIndex++
            if (users.isNotEmpty()) {
                put(userRowKey, itemIndex++)
            } else {
                put(usersErrorRowKey, itemIndex++)
            }
        }
        if (bangumiRows.isNotEmpty()) {
            itemIndex++
        } else if (bangumiError != null) {
            itemIndex++
            put(bangumiErrorRowKey, itemIndex++)
        }
        bangumiRows.forEach { row ->
            put("search-bangumi-${row.first().video.id}", itemIndex++)
        }
        if (bangumiRows.isNotEmpty() && showBangumiLoadMore) {
            if (bangumiLoadMoreError != null) put(bangumiRetryRowKey, itemIndex)
            itemIndex++
        }
        if (filmRows.isNotEmpty()) {
            itemIndex++
        } else if (filmsError != null) {
            itemIndex++
            put(filmsErrorRowKey, itemIndex++)
        }
        filmRows.forEach { row ->
            put("search-film-${row.first().video.id}", itemIndex++)
        }
        if (filmRows.isNotEmpty() && showFilmsLoadMore) {
            if (filmsLoadMoreError != null) put(filmsRetryRowKey, itemIndex)
            itemIndex++
        }
        if (videoRows.isNotEmpty()) itemIndex++
        videoRows.forEach { row ->
            put("search-video-${row.first().id}", itemIndex++)
        }
        if (videoRows.isNotEmpty() && loadMoreError != null) put(videoRetryRowKey, itemIndex)
        itemIndex++ // The video pagination/status item is always emitted by the list.
        retainedErrorRowKey?.let { put(it, itemIndex) }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
    )
    // Horizontal movement inside a two-column media row does not enter StableFocusRow's
    // cross-row camera path. Keep one page-scoped camera callback for the nested action button so
    // a right/left transfer can re-enter the row's safe zone after a cancelled vertical move.
    val focusScrollScope = rememberCoroutineScope()
    var headerFocusJob by remember { mutableStateOf<Job?>(null) }
    var retriedRow by remember { mutableStateOf<Pair<Any, Int>?>(null) }
    var initialResultFocusInProgress by remember { mutableStateOf(false) }
    val ensureFocusedMediaRowVisible: (Any) -> Unit = { rowKey ->
        // Media buttons report focus separately from their row. The first result focus must keep
        // the fresh page at the top, just like ordinary video cards; later focus still uses the camera.
        if (!initialResultFocusInProgress) {
            rowItemIndices[rowKey]?.let { targetIndex ->
                focusScrollScope.launch {
                    listState.animateSearchResultRowIntoView(targetIndex)
                }
            }
        }
    }
    // The page header is the first list item, so once the rows scrolled it is out of the viewport
    // and disposed. Leaving the first row upwards therefore scrolls the header back into view before
    // focusing the search box it contains; without a page header in the list the row keeps using the
    // plain focus requester of the box.
    val focusPageHeader: (suspend () -> Unit)? = if (pageHeader != null) {
        {
            // The originating row can be disposed while scrolling past failed sections. Launch
            // independently in the page scope so disposal cannot cancel the final input focus.
            retriedRow = null
            if (headerFocusJob?.isActive != true) {
                headerFocusJob = focusScrollScope.launch {
                    // A partially scrolled header is still composed but must also return to the top.
                    if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                        listState.animateScrollToItem(0)
                    }
                    onFallbackInputFocus()
                }
            }
        }
    } else {
        null
    }
    val firstRowUpRequester = searchInputFocusRequester.takeIf { focusPageHeader == null }
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()
    val manualBringIntoViewSpec = rememberManualSearchBringIntoViewSpec()
    val rowFocusState = rememberStableFocusRowState(
        state = persistedFocusState,
        rowKeys = rowKeys,
        animateRowIntoView = { _, targetKey ->
            val targetIndex = rowItemIndices[targetKey]
            if (targetIndex != null) {
                listState.animateSearchResultRowIntoView(targetIndex)
            }
        },
    ) { rowKey ->
        rowItemIndices[rowKey]?.let {
            listState.animateSearchResultRowIntoView(it)
        }
    }
    val firstRowKey = rowKeys.firstOrNull()
    @Composable
    fun RetryRow(rowKey: Any, message: String, retryLoading: Boolean, onRetry: () -> Unit) {
        SearchRetryRow(
            message = message,
            loading = retryLoading,
            rowKey = rowKey,
            focusState = rowFocusState,
            upFocusRequester = firstRowUpRequester.takeIf { rowKey == firstRowKey },
            onUpRequested = focusPageHeader?.takeIf { rowKey == firstRowKey },
            onRetry = {
                retriedRow = rowKey to rowKeys.indexOf(rowKey)
                onRetry()
            },
        )
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect { (index, offset) ->
            onListPositionChanged(index, offset)
        }
    }
    val routeActive = LocalRouteActive.current
    LaunchedEffect(routeActive, rowKeys, retriedRow, loading) {
        val pending = retriedRow ?: return@LaunchedEffect
        if (!routeActive || loading || pending.first in rowKeys) return@LaunchedEffect
        // A successful retry removes its button. Recover only when that removed row is still the
        // selection; moving to another result or returning to the header takes precedence.
        if (!rowFocusState.hasSelectedItem()) {
            val target = rowKeys.getOrNull(pending.second.coerceIn(0, (rowKeys.size - 1).coerceAtLeast(0)))
            if (target != null) {
                rowFocusState.selectItem(target, 0, 1)
                rowFocusState.requestSelectedItem(alignBeforeFocus = true)
            } else {
                onFallbackInputFocus()
            }
        }
        retriedRow = null
    }
    LaunchedEffect(routeActive, restoreFocus, rowKeys, loading, errorMessage, hasSectionError) {
        if (!routeActive || !restoreFocus || loading) return@LaunchedEffect
        delay(80)
        var restored = rowKeys.isNotEmpty() && rowFocusState.requestSelectedItem()
        var fallbackInputFocused = false
        if (!restored) {
            // A result refresh can remove the old row key. Rebuild the selection against the
            // current rows and land on the first available row before giving up to the input.
            if (rowKeys.isNotEmpty()) {
                persistedFocusState.clearSelection()
                restored = rowFocusState.requestFirstItem(alignBeforeFocus = true)
            }
            if (!restored) {
                fallbackInputFocused = onFallbackInputFocus()
            }
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "search_result_restore",
            fields = mapOf(
                "restored" to restored,
                "rowCount" to rowKeys.size,
                "fallback" to (!restored),
                "fallbackInputFocused" to fallbackInputFocused,
            ),
        )
        // A missing result, empty result, or an error is a terminal restore outcome. Leaving the
        // marker set would make TvShell keep the sidebar disabled forever.
        onFocusRestoreHandled()
    }
    LaunchedEffect(requestInitialFocus, rowKeys, loading, errorMessage, hasSectionError) {
        if (!requestInitialFocus || loading) return@LaunchedEffect
        delay(80)
        initialResultFocusInProgress = pageHeader != null
        var focused = try {
            when {
                // A fresh result page rests at its very top with the first row already on screen,
                // so focusing it must not run the camera and clip the page header. An uncomposed
                // row is still brought into view by requestSelectedItem itself.
                rowKeys.isNotEmpty() -> rowFocusState.requestFirstItem(alignBeforeFocus = pageHeader == null)
                errorMessage != null || hasSectionError -> {
                    runCatching { initialFocusRequester.requestFocus() }.isSuccess
                }
                else -> false
            }
        } finally {
            initialResultFocusInProgress = false
        }
        if (!focused && rowKeys.isEmpty() && errorMessage == null && !hasSectionError) {
            focused = onFallbackInputFocus()
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "search_initial_result_focus",
            fields = mapOf(
                "focused" to focused,
                "rowCount" to rowKeys.size,
            ),
        )
        onInitialFocusHandled()
    }
    // The results page is a single scrolling flow: the page header and the "…的搜索结果" heading are
    // the first items of the result list, so scrolling the rows scrolls them away as well. Only the
    // short error/empty states keep the header above the list.
    Column(modifier = modifier.fillMaxWidth()) {
        if (showResultState) {
            pageHeader?.invoke()
            SearchResultsHeading(
                keyword = keyword,
                loading = loading,
                hasVisibleResults = hasVisibleResults,
                allSearchFailed = allSearchFailed,
                errorMessage = errorMessage,
                noRows = !hasResultCards,
            )
            Spacer(Modifier.height(8.dp))
            if (allSearchFailed || (errorMessage != null && !hasVisibleResults)) {
                TvErrorState(message = errorMessage.orEmpty(), onRetry = onRetryAll,
                    title = "搜索失败", loading = loading || retryingSections.isNotEmpty(),
                    retryModifier = errorTargetModifier,
                    focusRequester = initialFocusRequester, modifier = Modifier.weight(1f))
            } else {
                Text("没有找到相关 B 站视频，换个关键词试试。", color = BiliTextSecondary, fontSize = 15.sp)
            }
        } else {
            Box(modifier = Modifier.weight(1f)) {
                CompositionLocalProvider(
                    LocalBringIntoViewSpec provides manualBringIntoViewSpec,
                ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .throttleTvVerticalKeys(verticalKeyThrottle),
                    // No top padding: the page header is the first item and owns the page's top
                    // spacing, so it must rest exactly at the list's top edge.
                    contentPadding = PaddingValues(
                        start = SearchResultListHorizontalInset,
                        end = SearchResultListHorizontalInset,
                        bottom = 12.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                pageHeader?.let { header ->
                    // The result list insets its items horizontally by 8dp, but the page header belongs
                    // to the page: it is the same header the discovery page shows, so it is shifted
                    // back by that inset to keep the page title and the centered search box in place.
                    item(key = "search-page-header") {
                        // Column, not Box: the header emits the page title, the spacer and the search
                        // box, and they must stack vertically inside the item.
                        Column(Modifier.searchPageWidth()) { header() }
                    }
                }
                item(key = "search-heading") {
                    Column(Modifier.searchPageWidth()) {
                        SearchResultsHeading(
                            keyword = keyword,
                            loading = loading,
                            hasVisibleResults = hasVisibleResults,
                            allSearchFailed = allSearchFailed,
                            errorMessage = errorMessage,
                            noRows = !hasResultCards,
                        )
                    }
                }
                if (errorMessage != null && results.isEmpty()) {
                    item(key = "video-refresh-error") {
                        RetryRow(videoErrorRowKey, errorMessage,
                            loading || "video" in retryingSections, onRetry)
                    }
                }
                if (usersError != null && users.isEmpty()) {
                    item {
                        SearchResultSectionTitle("用户")
                    }
                    item {
                        RetryRow(usersErrorRowKey, usersError,
                            loading || "users" in retryingSections) { onRetrySection("users") }
                    }
                }
                if (users.isNotEmpty()) {
                    item {
                        SearchResultSectionTitle("用户")
                    }
                    item {
                        SearchUserRow(
                            users = users,
                            focusState = rowFocusState,
                            rowKey = userRowKey,
                            initialFocusRequester = initialFocusRequester.takeIf {
                                userRowKey == firstRowKey
                            },
                            upFocusRequester = firstRowUpRequester.takeIf {
                                userRowKey == firstRowKey
                            },
                            onUpRequested = focusPageHeader?.takeIf { userRowKey == firstRowKey },
                            onOpenCreator = onOpenCreator,
                        )
                    }
                }
                if (bangumiError != null && bangumi.isEmpty()) {
                    item {
                        SearchResultSectionTitle("番剧")
                    }
                    item {
                        RetryRow(bangumiErrorRowKey, bangumiError,
                            loading || "bangumi" in retryingSections) { onRetrySection("bangumi") }
                    }
                }
                if (bangumi.isNotEmpty()) {
                    item {
                        SearchResultSectionTitle("番剧")
                    }
                    bangumiRows.forEach { row ->
                        val rowKey = "search-bangumi-${row.first().video.id}"
                        item(key = rowKey) {
                            SearchMediaRow(
                            media = row,
                            focusState = rowFocusState,
                            rowKey = rowKey,
                            initialFocusRequester = initialFocusRequester.takeIf {
                                rowKey == firstRowKey
                            },
                            upFocusRequester = firstRowUpRequester.takeIf {
                                rowKey == firstRowKey
                            },
                            onUpRequested = focusPageHeader?.takeIf { rowKey == firstRowKey },
                            onFocusGained = { ensureFocusedMediaRowVisible(rowKey) },
                            onOpenVideo = onOpenVideo,
                        )
                        }
                    }
                    if (showBangumiLoadMore) {
                        item(key = "search-bangumi-load-more") {
                            if (bangumiLoadMoreError != null) {
                                RetryRow(bangumiRetryRowKey, "下一页加载失败：$bangumiLoadMoreError",
                                    loading || bangumiLoadingMore, onLoadMoreBangumi)
                            } else {
                                InfiniteLoadTrigger(
                                    itemCount = bangumi.size,
                                    loading = loading || bangumiLoadingMore,
                                    hasMore = bangumiHasMore && !loading && bangumiError == null,
                                    showStatus = showBangumiLoadMore,
                                    onLoadMore = onLoadMoreBangumi,
                                )
                            }
                        }
                    }
                }
                if (filmsError != null && films.isEmpty()) {
                    item {
                        SearchResultSectionTitle("影视")
                    }
                    item {
                        RetryRow(filmsErrorRowKey, filmsError,
                            loading || "films" in retryingSections) { onRetrySection("films") }
                    }
                }
                if (films.isNotEmpty()) {
                    item {
                        SearchResultSectionTitle("影视")
                    }
                    filmRows.forEach { row ->
                        val rowKey = "search-film-${row.first().video.id}"
                        item(key = rowKey) {
                            SearchMediaRow(
                            media = row,
                            focusState = rowFocusState,
                            rowKey = rowKey,
                            initialFocusRequester = initialFocusRequester.takeIf {
                                rowKey == firstRowKey
                            },
                            upFocusRequester = firstRowUpRequester.takeIf {
                                rowKey == firstRowKey
                            },
                            onUpRequested = focusPageHeader?.takeIf { rowKey == firstRowKey },
                            onFocusGained = { ensureFocusedMediaRowVisible(rowKey) },
                            onOpenVideo = onOpenVideo,
                        )
                        }
                    }
                    if (showFilmsLoadMore) {
                        item(key = "search-films-load-more") {
                            if (filmsLoadMoreError != null) {
                                RetryRow(filmsRetryRowKey, "下一页加载失败：$filmsLoadMoreError",
                                    loading || filmsLoadingMore, onLoadMoreFilms)
                            } else {
                                InfiniteLoadTrigger(
                                    itemCount = films.size,
                                    loading = loading || filmsLoadingMore,
                                    hasMore = filmsHasMore && !loading && filmsError == null,
                                    showStatus = showFilmsLoadMore,
                                    onLoadMore = onLoadMoreFilms,
                                )
                            }
                        }
                    }
                }
                if (results.isNotEmpty()) {
                    item {
                        SearchResultSectionTitle("视频")
                    }
                }
                videoRows.forEach { row ->
                    val rowKey = "search-video-${row.first().id}"
                    item(
                        key = rowKey,
                    ) {
                        SearchVideoRow(
                            videos = row,
                            focusState = rowFocusState,
                            rowKey = rowKey,
                            initialFocusRequester = initialFocusRequester.takeIf {
                                rowKey == firstRowKey
                            },
                            upFocusRequester = firstRowUpRequester.takeIf {
                                rowKey == firstRowKey
                            },
                            onUpRequested = focusPageHeader?.takeIf { rowKey == firstRowKey },
                            onOpenVideo = onOpenVideo,
                        )
                    }
                }
                item {
                    if (results.isNotEmpty() && loadMoreError != null) {
                        RetryRow(videoRetryRowKey, "下一页加载失败：$loadMoreError",
                            loadingMore || loading, onLoadMore)
                    } else {
                        InfiniteLoadTrigger(
                            itemCount = results.size,
                            loading = loadingMore || loading,
                            hasMore = hasMore && !loading && errorMessage == null,
                            errorMessage = loadMoreError,
                            onLoadMore = onLoadMore,
                        )
                    }
                }
                if (retainedError != null && retainedErrorRowKey != null) {
                    item(key = retainedErrorRowKey) {
                        RetryRow(retainedErrorRowKey, retainedError.second,
                            loading || retainedError.first in retryingSections) {
                            if (retainedError.first == "video") onRetry()
                            else onRetrySection(retainedError.first)
                        }
                    }
                }
                }
            }
            }
        }
    }
}

/**
 * "…的搜索结果" line of the results page. It is the second item of the result list (right after the
 * page header), so it scrolls away with the rows, and it is also rendered above the short
 * error/empty states where the list itself is not shown.
 */
@Composable
private fun SearchResultsHeading(
    keyword: String,
    loading: Boolean,
    hasVisibleResults: Boolean,
    allSearchFailed: Boolean,
    errorMessage: String?,
    noRows: Boolean,
) {
    Text(
        text = when {
            loading && !hasVisibleResults -> "正在搜索“$keyword”…"
            allSearchFailed -> "“$keyword”的搜索暂时不可用"
            errorMessage != null && noRows -> "“$keyword”的部分搜索失败"
            errorMessage != null -> "“$keyword”的部分结果暂时未更新"
            else -> "“$keyword”的搜索结果"
        },
        color = if (errorMessage != null) BiliPink else Color.White,
        fontSize = 21.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun SearchResultSectionTitle(title: String) {
    Text(
        text = title,
        color = Color.White,
        fontSize = 19.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun SearchRetryRow(
    message: String,
    loading: Boolean,
    rowKey: Any,
    focusState: StableFocusRowState,
    upFocusRequester: FocusRequester? = null,
    onUpRequested: (suspend () -> Unit)? = null,
    onRetry: () -> Unit,
) {
    StableFocusRow(
        itemCount = 1,
        state = focusState,
        rowKey = rowKey,
        upFocusRequester = upFocusRequester,
        onUpFocusRequested = onUpRequested,
        modifier = Modifier.fillMaxWidth(),
        leftFocusRequester = LocalNavigationFocusRequester.current,
    ) { _, focusModifier ->
        TvErrorState(
            message = message,
            onRetry = onRetry,
            loading = loading,
            compact = true,
            retryModifier = focusModifier,
        )
    }
}

@Composable
private fun SearchVideoRow(
    videos: List<VideoItem>,
    focusState: StableFocusRowState,
    rowKey: Any,
    initialFocusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    onUpRequested: (suspend () -> Unit)? = null,
    onOpenVideo: (VideoItem) -> Unit,
) {
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val columns = compactCardColumns(maxWidth.value, 4, LocalCompactUi.current)
        val cardWidth = (maxWidth - 18.dp * (columns - 1)) / columns
        StableFocusRow(
            itemCount = videos.size,
            state = focusState,
            rowKey = rowKey,
            modifier = Modifier.fillMaxWidth(),
            upFocusRequester = upFocusRequester,
            onUpFocusRequested = onUpRequested,
            leftFocusRequester = navigationFocusRequester,
        ) { index, focusModifier ->
            val video = videos[index]
            FeedVideoCard(
                video = video,
                onClick = {
                    focusState.selectItem(rowKey, index, videos.size)
                    onOpenVideo(video)
                },
                modifier = focusModifier
                    .then(
                        if (index == 0 && initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                    .width(cardWidth),
            )
        }
    }
}

@Composable
private fun SearchUserRow(
    users: List<SearchUserItem>,
    focusState: StableFocusRowState,
    rowKey: Any,
    initialFocusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    onUpRequested: (suspend () -> Unit)? = null,
    onOpenCreator: (SearchUserItem) -> Unit,
) {
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val columns = compactCardColumns(maxWidth.value, 4, LocalCompactUi.current)
        val cardWidth = (maxWidth - 18.dp * (columns - 1)) / columns
        StableFocusRow(
            itemCount = users.size,
            state = focusState,
            rowKey = rowKey,
            modifier = Modifier.fillMaxWidth(),
            upFocusRequester = upFocusRequester,
            onUpFocusRequested = onUpRequested,
            leftFocusRequester = navigationFocusRequester,
        ) { index, focusModifier ->
            val user = users[index]
            SearchUserCard(
                modifier = focusModifier
                    .then(
                        if (index == 0 && initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                    .width(cardWidth),
                user = user,
                onClick = {
                    focusState.selectItem(rowKey, index, users.size)
                    onOpenCreator(user)
                },
            )
        }
    }
}

@Composable
private fun SearchUserCard(
    user: SearchUserItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "searchUserScale")
    val borderColor by animateColorAsState(
        if (focused) Color.White else Color.White.copy(alpha = 0.08f),
        label = "searchUserBorder",
    )

    Row(
        modifier = modifier
            .height(92.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .diagnosticFocus("SearchScreen:7").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = user.avatarUrl,
            contentDescription = user.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(BiliSurface),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.name,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "${formatSearchCount(user.fans)}粉丝 · ${user.videos}个视频",
                color = BiliTextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
            )
            if (user.signature.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = user.signature,
                    color = BiliTextSecondary.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SearchMediaRow(
    media: List<SearchMediaItem>,
    focusState: StableFocusRowState,
    rowKey: Any,
    initialFocusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    onUpRequested: (suspend () -> Unit)? = null,
    onFocusGained: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
) {
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - 18.dp) / 2f
        StableFocusRow(
            itemCount = media.size,
            state = focusState,
            rowKey = rowKey,
            modifier = Modifier.fillMaxWidth(),
            upFocusRequester = upFocusRequester,
            onUpFocusRequested = onUpRequested,
            leftFocusRequester = navigationFocusRequester,
        ) { index, focusModifier ->
            val item = media[index]
            SearchMediaCard(
                modifier = focusModifier
                    .then(
                        if (index == 0 && initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        },
                )
                    .width(cardWidth),
                item = item,
                onFocusGained = onFocusGained,
                onOpenVideo = { video ->
                    focusState.selectItem(rowKey, index, media.size)
                    onOpenVideo(video)
                },
            )
        }
    }
}

@Composable
private fun SearchMediaCard(
    item: SearchMediaItem,
    onFocusGained: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val video = item.video
    var focused by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .height(214.dp)
            .tvCardFocusMotion(focused)
            .onFocusChanged { focused = it.hasFocus }
            .focusGroup()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .width(138.dp)
                .height(194.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(BiliSurface),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (video.badge.isNotBlank()) {
                CoverBadge(
                    text = video.badge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    compact = true,
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .height(194.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = item.typeLabel,
                    color = BiliTextSecondary,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .border(1.dp, BiliTextSecondary.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
                Text(
                    text = video.title,
                    modifier = Modifier.weight(1f),
                    color = Color.White,
                    fontSize = 16.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = listOf(
                    item.styles,
                    item.areas,
                    item.releaseText,
                    item.episodeCount.takeIf { it > 0 }?.let { "共${it}话" }.orEmpty(),
                ).filter(String::isNotBlank).joinToString(" · "),
                color = BiliTextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.cast.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "声优：${item.cast}",
                    color = BiliTextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (video.description.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "简介：${video.description}",
                    color = BiliTextSecondary.copy(alpha = 0.85f),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.weight(1f))
            if (item.score > 0) {
                Row(verticalAlignment = Alignment.Bottom) {
                    if (item.scoreUserCount > 0) {
                        Text(
                            text = "${formatSearchCount(item.scoreUserCount)}人评分 ",
                            color = BiliTextSecondary,
                            fontSize = 10.sp,
                        )
                    }
                    Text(
                        text = "%.1f分".format(item.score),
                        color = BiliPink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(7.dp))
            }
            SearchMediaActions(
                item = item,
                onFocusGained = onFocusGained,
                onOpenVideo = onOpenVideo,
            )
        }
    }
}

internal data class SearchMediaActionTarget(
    val text: String,
    val video: VideoItem?,
    val primary: Boolean = false,
)

/**
 * 番剧/影视搜索卡片只保留一个主操作「立即观看」。分集快捷按钮与省略号入口已移除，
 * 因此方向键/焦点逻辑简化为单个可聚焦按钮：左右键交由卡片行处理，确认键直接播放。
 */
internal fun searchMediaActionTargets(item: SearchMediaItem): List<SearchMediaActionTarget> =
    listOf(SearchMediaActionTarget(text = "立即观看", video = item.video, primary = true))

@Composable
private fun SearchMediaActions(
    item: SearchMediaItem,
    onFocusGained: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
) {
    val target = searchMediaActionTargets(item).first()
    SearchMediaActionButton(
        text = target.text,
        primary = target.primary,
        onFocusGained = onFocusGained,
        onClick = { target.video?.let(onOpenVideo) },
    )
}

@Composable
private fun SearchMediaActionButton(
    text: String,
    onFocusGained: () -> Unit,
    onClick: () -> Unit,
    primary: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        when {
            focused -> Color.White
            primary -> BiliPink
            else -> Color.White.copy(alpha = 0.08f)
        },
        label = "searchMediaActionBackground",
    )
    val foreground = when {
        focused -> Color(0xFF151925)
        else -> Color.White
    }

    Box(
        modifier = Modifier
            .diagnosticFocus("SearchScreen:8").onFocusChanged {
                val nextFocused = it.isFocused
                if (nextFocused && !focused) {
                    onFocusGained()
                }
                focused = nextFocused
            }
            .focusable()
            .height(30.dp)
            .background(background, RoundedCornerShape(7.dp))
            .border(
                1.dp,
                if (primary) BiliPink else Color.White.copy(alpha = 0.12f),
                RoundedCornerShape(7.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = if (primary) 13.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = foreground,
            fontSize = 10.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

private fun formatSearchCount(value: Long): String =
    com.bili.tv.ui.components.formatChineseCount(value)
