package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import com.bili.tv.diagnostics.diagnosticFocus
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.TV_DYNAMIC_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.DynamicFeedItem
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.TvLoadMoreState
import com.bili.tv.ui.components.canRequestNextPage
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.StableFocusRow
import com.bili.tv.ui.components.StableFocusRowState
import com.bili.tv.ui.components.TvEmptyState
import com.bili.tv.ui.components.animateItemIntoView
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.rememberSafeZoneBringIntoViewSpec
import com.bili.tv.ui.components.rememberStableFocusRowState
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.theme.BiliBlue
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

@Stable
internal class DynamicScreenState {
    internal val feedItemsState = mutableStateOf<List<DynamicFeedItem>>(emptyList())
    internal val loadingState = mutableStateOf(false)
    internal val errorMessageState = mutableStateOf<String?>(null)
    internal val reloadKeyState = mutableIntStateOf(0)
    internal val selectedCreatorKeyState = mutableStateOf<String?>(null)
    internal val creatorsState = mutableStateOf<List<DynamicCreator>>(emptyList())
    internal val dynamicOffsetState = mutableStateOf("")
    internal val dynamicHasMoreState = mutableStateOf(true)
    internal val creatorFeedItemsState = mutableStateOf<List<DynamicFeedItem>>(emptyList())
    internal val creatorOffsetState = mutableStateOf("")
    internal val creatorHasMoreState = mutableStateOf(true)
    internal val loadingMoreState = mutableStateOf(false)
    internal val loadMoreErrorState = mutableStateOf<String?>(null)
    internal val loadMoreKeyState = mutableIntStateOf(0)
    internal val creatorReloadKeyState = mutableIntStateOf(0)

    internal var loadedContentKey: String? = null
    internal var loadedContentSessionRevision: Int? = null
    internal var loadedContentLoggedIn: Boolean? = null
    internal var lastDynamicSyncAtMs: Long = 0L
    internal var followRelationsDirty by mutableStateOf(false)
    internal val creatorLastSuccessfulAtState = mutableStateOf<Map<String, Long>>(emptyMap())
    internal var loadedCreatorKey: String? = null
    internal var selectedVideoId: String? = null
    internal var focusedVideoId: String? = null
    internal var firstVisibleItemIndex: Int = 0
    internal var firstVisibleItemScrollOffset: Int = 0
    internal var restoreVideoFocus by mutableStateOf(false)
    // Deliberately not snapshot state: selectCreator bumps it together with the selected creator
    // key, so the recomposition triggered by the key change reads the already-bumped value. Making
    // it a plain var also keeps the outgoing grid's DisposableEffect from being re-run by the bump
    // itself and writing the stale viewport back into the shared state.
    internal var viewportRevision: Int = 0
    internal var requestSelectedVideoFocus: suspend () -> Boolean = { false }
    internal var requestSelectedVideoFocusOwnerKey: String? = null
    // Requests focus on the rail item for one specific creator key. The rail scrolls the item
    // into view first when it is not composed, waits for a frame and confirms the item actually
    // received focus. Only a null key (全部动态) is allowed to fall back to the rail's first
    // item; a selected UP must never degrade to it.
    internal var requestSelectedCreatorFocus: suspend (String?) -> Boolean = { false }
    internal val focusedCreatorKeyState = mutableStateOf<String?>(null)

    /**
     * Records which creator rail item currently holds focus. `focused = true` adopts [key] as
     * the focused item. `focused = false` clears it only while it still names this same [key]:
     * when focus moves from an old UP to a target UP the new `true` callback can arrive before
     * the old `false` one, and that stale lost-callback must never overwrite the new key.
     */
    internal fun updateFocusedCreatorKey(key: String, focused: Boolean) {
        if (focused) {
            focusedCreatorKeyState.value = key
        } else if (focusedCreatorKeyState.value == key) {
            focusedCreatorKeyState.value = null
        }
    }
    // Pending restore of the "查看全部已关注 UP" button focus when returning from
    // FollowedCreators. Set by BiliApp right before the route is popped; consumed by
    // [restoreViewAllButtonFocus] once Dynamic is active again. Never set while leaving Dynamic
    // (an active Dynamic would consume it immediately).
    internal var pendingViewAllReturnFocus by mutableStateOf(false)
    // Confirms the view-all button actually received focus (the rail's onFocusChanged writes it).
    internal var requestViewAllButtonFocus: suspend () -> Boolean = { false }
    internal val rowFocusState = StableFocusRowState()
    internal var lastFrequentCreatorsRefreshAt: Long = 0L
    internal val loadMoreGate = LoadMoreRequestGate()

    internal fun selectCreator(key: String?) {
        if (selectedCreatorKeyState.value == key) return
        selectedCreatorKeyState.value = key
        creatorFeedItemsState.value = emptyList()
        creatorOffsetState.value = ""
        creatorHasMoreState.value = true
        loadedCreatorKey = null
        selectedVideoId = null
        focusedVideoId = null
        firstVisibleItemIndex = 0
        firstVisibleItemScrollOffset = 0
        rowFocusState.clearSelection()
        restoreVideoFocus = false
        loadingMoreState.value = false
        loadMoreErrorState.value = null
        loadMoreKeyState.intValue = 0
        loadMoreGate.reset()
        // Every real switch (another UP, back to 全部动态, revisiting an old UP) gets a fresh
        // saveable viewport identity: the grid is composed under key(selectedCreatorKey,
        // viewportRevision), so rememberLazyListState cannot restore the target's previous
        // index/offset and its first frame is fixed at index 0. Only the Detail/Player return
        // path, which never calls selectCreator, keeps the identity and restores the viewport.
        viewportRevision++
    }

    /**
     * Single suspend entry point for right-from-sidebar focus routing: pressing right while the
     * global SideNavigation holds focus must always land on the spatially adjacent creator rail,
     * targeting the currently selected UP's rail item ([requestSelectedCreatorFocus]) or the
     * rail's first item ("全部动态") when no UP is selected. Never consults
     * [requestSelectedVideoFocus] or the persisted selectedVideoId/focusedVideoId: those survive
     * grid browsing, so branching on them makes the right-from-nav target depend on history.
     * They are deliberately left untouched here — the grid's own restore path still owns
     * Detail/Player return restoration and content continuity. A null [selectedCreatorKeyState]
     * is passed through the same callback unchanged and the rail resolves it to its first item
     * ("全部动态"). Returns the rail callback's result.
     */
    internal suspend fun restoreCreatorRailFocusFromNav(): Boolean =
        requestSelectedCreatorFocus(selectedCreatorKeyState.value)

    /**
     * Single consumer of [pendingViewAllReturnFocus]. Runs right after Dynamic becomes the
     * active route again. Requests the "查看全部已关注 UP" button focus through
     * [requestViewAllButtonFocus] — which confirms the button actually received focus — retrying
     * briefly until it is confirmed. The pending flag is cleared only after confirmation, so an
     * unconfirmed restore keeps it set and the next Dynamic activation retries instead of
     * silently reopening the sidebar gate. Returns whether the button focus was confirmed.
     */
    internal suspend fun restoreViewAllButtonFocus(): Boolean {
        var confirmed = false
        // Note: return@repeat only exits the lambda body; repeat's own for-loop would keep going.
        // A labeled run block is the real break so a confirmed restore stops retrying immediately.
        run restore@{
            repeat(VIEW_ALL_RESTORE_MAX_ATTEMPTS) {
                if (requestViewAllButtonFocus()) {
                    confirmed = true
                    return@restore
                }
                delay(VIEW_ALL_RESTORE_RETRY_DELAY_MS)
            }
        }
        if (confirmed) {
            pendingViewAllReturnFocus = false
        }
        return confirmed
    }
}

/**
 * Plain bounds of one composed creator-rail item, decoupled from Compose types so the focus
 * restore's visibility/scroll decision is unit-testable without a device.
 */
internal data class CreatorRailItemBounds(
    val key: Any,
    val offset: Int,
    val size: Int,
)

/**
 * Decides whether the creator rail must scroll before restoring focus to [key]. Returns false —
 * no scroll at all — when the item is already composed and completely inside the viewport
 * (`0 <= offset && offset + size <= viewportSize`): the old unconditional `scrollToItem(index)`
 * plus the platform bring-into-view triggered by `requestFocus` made two vertical corrections
 * compete even for a fully visible selected UP, jittering the rail on restore. Returns true when
 * the item is absent (not composed yet) or only partially visible; the caller then performs
 * exactly one non-animated positioning and suppresses focus-driven bring-into-view while
 * confirming focus, so the platform cannot add a second automatic vertical correction.
 */
internal fun creatorRailRestoreNeedsScroll(
    key: Any,
    visibleItems: List<CreatorRailItemBounds>,
    viewportSize: Int,
): Boolean {
    val bounds = visibleItems.firstOrNull { it.key == key } ?: return true
    return bounds.offset < 0 || bounds.offset + bounds.size > viewportSize
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun DynamicScreen(
    state: DynamicScreenState,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenAllCreators: () -> Unit,
    onOpenMine: () -> Unit,
    sessionRevision: Int = 0,
    onSuccessfulRefresh: () -> Unit = {},
) {
    val context = LocalContext.current
    val navigationFocusRequester = LocalNavigationFocusRequester.current
    val authStore = remember(context) { BiliAuthStore(context) }
    var feedItems by state.feedItemsState
    var loading by state.loadingState
    var errorMessage by state.errorMessageState
    var reloadKey by state.reloadKeyState
    var selectedCreatorKey by state.selectedCreatorKeyState
    var creators by state.creatorsState
    var dynamicOffset by state.dynamicOffsetState
    var dynamicHasMore by state.dynamicHasMoreState
    var creatorFeedItems by state.creatorFeedItemsState
    var creatorOffset by state.creatorOffsetState
    var creatorHasMore by state.creatorHasMoreState
    var loadingMore by state.loadingMoreState
    var loadMoreError by state.loadMoreErrorState
    var loadMoreKey by state.loadMoreKeyState
    var creatorReloadKey by state.creatorReloadKeyState

    val contentKey = "$sessionRevision:$reloadKey:${authStore.isLoggedIn}"
    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current

    LaunchedEffect(routeActive, sessionRevision, selectedCreatorKey, routeActivation.sequence) {
        if (!routeActive || !routeActivation.shouldRefreshStaleContent) return@LaunchedEffect
        if (selectedCreatorKey == null) {
            if (
                state.loadedContentSessionRevision != sessionRevision ||
                state.loadedContentLoggedIn != authStore.isLoggedIn ||
                loading ||
                loadingMore
            ) {
                return@LaunchedEffect
            }
            if (shouldRefreshTvContent(state.lastDynamicSyncAtMs, System.currentTimeMillis(), TV_DYNAMIC_REFRESH_TTL_MS)) {
                reloadKey++
            }
        } else {
            val creatorKey = selectedCreatorKey ?: return@LaunchedEffect
            val loadedKey = "$creatorKey:$creatorReloadKey"
            if (state.loadedCreatorKey != loadedKey || loadingMore) return@LaunchedEffect
            val lastSuccessfulAt = state.creatorLastSuccessfulAtState.value[creatorKey] ?: 0L
            if (shouldRefreshTvContent(lastSuccessfulAt, System.currentTimeMillis(), TV_DYNAMIC_REFRESH_TTL_MS)) {
                creatorReloadKey++
            }
        }
    }

    LaunchedEffect(contentKey) {
        if (state.loadedContentKey == contentKey && !loading) return@LaunchedEffect
        if (!authStore.isLoggedIn) {
            feedItems = emptyList()
            creators = emptyList()
            errorMessage = null
            loading = false
            state.loadedContentKey = contentKey
            state.loadedContentSessionRevision = sessionRevision
            state.loadedContentLoggedIn = false
            state.lastDynamicSyncAtMs = 0L
            return@LaunchedEffect
        }
        val preserveVisibleContent =
            state.loadedContentSessionRevision == sessionRevision &&
                state.loadedContentLoggedIn == authStore.isLoggedIn &&
                feedItems.isNotEmpty()
        val sameSession =
            state.loadedContentSessionRevision == sessionRevision &&
                state.loadedContentLoggedIn == authStore.isLoggedIn
        state.loadMoreGate.reset()
        loadingMore = false
        loadMoreError = null
        loadMoreKey = 0
        loading = true
        errorMessage = null
        // A base-feed refresh must not silently leave a currently selected creator feed. Only a
        // real account/session change invalidates that semantic selection.
        if (!sameSession && selectedCreatorKey != null) {
            state.selectCreator(null)
            selectedCreatorKey = null
        }
        if (!preserveVisibleContent) {
            feedItems = emptyList()
            creators = emptyList()
            creatorFeedItems = emptyList()
            creatorOffset = ""
        }
        val dynamicResult = runCatching { BiliApiClient.dynamicPage(authStore.cookie) }
        dynamicResult
            .onSuccess { page ->
                feedItems = page.items.distinctBy(DynamicFeedItem::id)
                dynamicOffset = page.nextOffset
                dynamicHasMore = page.hasMore
            }
            .onFailure {
                if (it is CancellationException) throw it
                errorMessage = it.message ?: "动态加载失败"
            }

        loading = false
        state.loadedContentKey = contentKey
        state.loadedContentSessionRevision = sessionRevision
        state.loadedContentLoggedIn = true
        if (errorMessage == null) {
            state.lastDynamicSyncAtMs = System.currentTimeMillis()
            onSuccessfulRefresh()
        }
    }

    LaunchedEffect(routeActive, sessionRevision, routeActivation.sequence, state.followRelationsDirty) {
        if (!routeActive || !authStore.isLoggedIn) return@LaunchedEffect
        if (
            !state.followRelationsDirty && !routeActivation.shouldRefreshStaleContent &&
                state.loadedContentSessionRevision == sessionRevision
        ) {
            return@LaunchedEffect
        }
        val now = System.currentTimeMillis()
        if (!state.followRelationsDirty && now - state.lastFrequentCreatorsRefreshAt < 30_000L && creators.isNotEmpty()) {
            return@LaunchedEffect
        }
        runCatching { BiliApiClient.dynamicFrequentCreators(authStore.cookie) }
            .onSuccess { officialCreators ->
                creators = officialCreators.map { creator ->
                    DynamicCreator(
                        key = creator.mid.toString(),
                        mid = creator.mid,
                        name = creator.name,
                        avatarUrl = creator.avatarUrl,
                        hasUpdate = creator.hasUpdate,
                    )
                }
                if (selectedCreatorKey != null && creators.none { it.key == selectedCreatorKey }) {
                    state.selectCreator(null)
                }
                state.lastFrequentCreatorsRefreshAt = now
                state.followRelationsDirty = false
            }
            .onFailure { if (it is CancellationException) throw it }
    }

    var creatorInitialRequestFailed by remember(selectedCreatorKey, sessionRevision) { mutableStateOf(false) }

    LaunchedEffect(selectedCreatorKey?.let { "$it:$creatorReloadKey" }, creators) {
        val key = selectedCreatorKey ?: return@LaunchedEffect
        val creatorContentKey = "$key:$creatorReloadKey"
        if (state.loadedCreatorKey == creatorContentKey) return@LaunchedEffect
        val creator = creators.firstOrNull { it.key == key } ?: return@LaunchedEffect
        val preserveVisibleContent =
            state.loadedCreatorKey?.substringBefore(':') == key && creatorFeedItems.isNotEmpty()
        state.loadMoreGate.reset()
        loadingMore = true
        creatorOffset = ""
        try {
            val page = BiliApiClient.dynamicPage(
                cookie = authStore.cookie,
                hostMid = creator.mid,
            )
            creatorInitialRequestFailed = false
            loadMoreError = null
            creatorFeedItems = page.items.distinctBy(DynamicFeedItem::id)
            creatorOffset = page.nextOffset
            creatorHasMore = page.hasMore
            onSuccessfulRefresh()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (!preserveVisibleContent) {
                creatorFeedItems = emptyList()
                creatorHasMore = false
            }
            creatorInitialRequestFailed = true
            loadMoreError = error.message ?: "UP 主动态加载失败"
        } finally {
            loadingMore = false
            state.loadMoreGate.complete()
        }
        state.loadedCreatorKey = creatorContentKey
        if (loadMoreError == null) {
            state.creatorLastSuccessfulAtState.value = state.creatorLastSuccessfulAtState.value +
                (key to System.currentTimeMillis())
        }
    }

    fun retryDynamicContent() {
        if (loading || loadingMore) return
        if (selectedCreatorKey == null) reloadKey++ else creatorReloadKey++
    }

    fun requestLoadMore() {
        if (selectedCreatorKey != null && creatorInitialRequestFailed) {
            retryDynamicContent()
            return
        }
        val hasMore = if (selectedCreatorKey == null) dynamicHasMore else creatorHasMore
        if (
            state.loadMoreGate.tryRequest(
                canRequestNextPage(loading || loadingMore, hasMore, errorMessage),
            )
        ) {
            loadMoreKey++
        }
    }

    LaunchedEffect(loadMoreKey, contentKey, selectedCreatorKey) {
        if (loadMoreKey == 0 || loadingMore || state.loadedContentKey != contentKey) {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }
        loadingMore = true
        try {
            if (selectedCreatorKey == null) {
                val page = BiliApiClient.dynamicPage(authStore.cookie, dynamicOffset)
                feedItems = appendDistinctBy(feedItems, page.items, DynamicFeedItem::id)
                dynamicOffset = page.nextOffset
                dynamicHasMore = page.hasMore
            } else {
                val creator = creators.firstOrNull { it.key == selectedCreatorKey }
                if (creator == null || creator.mid <= 0) {
                    creatorHasMore = false
                } else {
                    val page = BiliApiClient.dynamicPage(
                        cookie = authStore.cookie,
                        offset = creatorOffset,
                        hostMid = creator.mid,
                    )
                    creatorFeedItems = appendDistinctBy(
                        creatorFeedItems,
                        page.items,
                        DynamicFeedItem::id,
                    )
                    creatorOffset = page.nextOffset
                    creatorHasMore = page.hasMore
                }
            }
            loadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            loadMoreError = error.message ?: "加载下一页失败"
            DiagnosticLogger.error(
                category = "dynamic",
                name = "load_more_failed",
                throwable = error,
                fields = mapOf("creatorSelected" to (selectedCreatorKey != null)),
            )
        } finally {
            loadingMore = false
            state.loadMoreGate.complete()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, top = 12.dp, end = 20.dp, bottom = 12.dp),
    ) {
        val visibleItems = if (selectedCreatorKey == null) feedItems else creatorFeedItems
        val hasVisibleContent = visibleItems.isNotEmpty() || creators.isNotEmpty()
        val visibleHasMore =
            (if (selectedCreatorKey == null) dynamicHasMore else creatorHasMore) &&
                errorMessage == null
        LaunchedEffect(routeActive,
            authStore.isLoggedIn,
            loading,
            loadingMore,
            errorMessage,
            hasVisibleContent,
            dynamicHasMore,
            state.restoreVideoFocus,
            state.pendingViewAllReturnFocus,
        ) {
            val terminalWithoutContent = !loading && !loadingMore && !hasVisibleContent &&
                (errorMessage != null || !dynamicHasMore)
            if (
                routeActive &&
                (!authStore.isLoggedIn || terminalWithoutContent)
            ) {
                // These restore markers are consumed by the populated-content branch below. If
                // Dynamic is logged out or ends in an empty/error state, that branch is not
                // composed; consume the markers here so TvShell cannot stay suspended forever.
                state.restoreVideoFocus = false
                state.pendingViewAllReturnFocus = false
                state.selectedVideoId = null
                state.focusedVideoId = null
            }
        }
        when {
            !authStore.isLoggedIn -> AccountRequiredPanel(
                message = "扫码登录后即可同步关注动态",
                action = onOpenMine,
            )

            loading && !hasVisibleContent && errorMessage == null -> BiliLoadingIndicator(
                message = "正在同步 B 站视频动态…",
                modifier = Modifier.weight(1f),
            )
            errorMessage != null && !hasVisibleContent -> {
                TvErrorState(message = errorMessage.orEmpty(), onRetry = ::retryDynamicContent,
                    loading = loading, modifier = Modifier.weight(1f))
            }

            feedItems.isEmpty() && creators.isEmpty() && !dynamicHasMore ->
                TvEmptyState(
                    title = "暂无关注动态",
                    description = "关注 UP 主后，这里会显示最新投稿",
                    modifier = Modifier.weight(1f),
                )
            else -> {
                LaunchedEffect(routeActive, state.pendingViewAllReturnFocus) {
                    if (!routeActive || !state.pendingViewAllReturnFocus) return@LaunchedEffect
                    val restored = state.restoreViewAllButtonFocus()
                    DiagnosticLogger.event(
                        category = "focus",
                        name = "dynamic_view_all_restore",
                        fields = mapOf("restored" to restored),
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                    val railFirstFocusRequester = remember { FocusRequester() }
                    val viewAllButtonFocusRequester = remember { FocusRequester() }
                    val creatorFocusRequesters = remember { mutableStateMapOf<String, FocusRequester>() }
                    val creatorRailListState = rememberLazyListState()
                    // While a creator-rail focus restore is in flight the restore performs its own
                    // single non-animated positioning; the platform's focus-driven bring-into-view
                    // (triggered by requestFocus) must not add a second, competing vertical
                    // correction, so the shared spec's suppress flag returns 0 during the restore.
                    val suppressRailBringIntoView = remember { mutableStateOf(false) }
                    // Shared safe-zone camera as Home's verified grid: the rail stays still while
                    // the complete focused item is inside the 22%..76% band and crossing a boundary
                    // scrolls only the overflow with the short 200ms TV easing. The restore flag
                    // still suppresses the focus-driven correction while the selected-UP restore
                    // performs its own single non-animated positioning.
                    val railBringIntoViewSpec = rememberSafeZoneBringIntoViewSpec(
                        suppressScroll = { suppressRailBringIntoView.value },
                    )
                    val creatorIndexByKey = remember(creators) {
                        creators.withIndex().associate { it.value.key to it.index }
                    }
                    val viewAllButtonFocused = remember { mutableStateOf(false) }
                    val allFeedFocused = remember { mutableStateOf(false) }
                    suspend fun requestCreatorRailItemFocus(key: String): Boolean {
                        val index = creatorIndexByKey[key] ?: return false
                        // Root-cause fix for the rail jitter: decide visibility first. A selected UP
                        // that is already composed and completely visible must restore with no scroll
                        // at all; the old unconditional scrollToItem(index) plus the platform
                        // bring-into-view triggered by requestFocus made two vertical corrections
                        // compete even for a visible item. When the item is not visible, perform
                        // exactly one non-animated positioning and keep focus-driven bring-into-view
                        // suppressed until focus is confirmed, so the platform cannot add a second
                        // automatic vertical correction during this restore. Never falls back to
                        // "全部动态".
                        val layoutInfo = creatorRailListState.layoutInfo
                        val needsScroll = creatorRailRestoreNeedsScroll(
                            key = key,
                            visibleItems = layoutInfo.visibleItemsInfo.map { info ->
                                CreatorRailItemBounds(info.key, info.offset, info.size)
                            },
                            viewportSize = layoutInfo.viewportSize.height,
                        )
                        if (needsScroll) {
                            suppressRailBringIntoView.value = true
                        }
                        try {
                            if (needsScroll) {
                                // Exactly one necessary non-animated composition/visibility
                                // positioning; the suppressed bring-into-view keeps requestFocus
                                // from adding a second, competing vertical correction.
                                runCatching { creatorRailListState.scrollToItem(index) }
                            }
                            var confirmed = false
                            // Labeled run block: return@repeat would only exit the lambda body and
                            // repeat's for-loop would keep polling, defeating the early exit.
                            run creatorRestore@{
                                repeat(12) {
                                    withFrameNanos { }
                                    val requester = creatorFocusRequesters[key]
                                    if (requester != null) {
                                        runCatching { requester.requestFocus() }
                                        withFrameNanos { }
                                        if (state.focusedCreatorKeyState.value == key) {
                                            confirmed = true
                                            return@creatorRestore
                                        }
                                    }
                                    delay(16)
                                }
                            }
                            return confirmed
                        } finally {
                            suppressRailBringIntoView.value = false
                        }
                    }
                    state.requestSelectedCreatorFocus = { key ->
                        if (key == null) {
                            // runCatching().isSuccess only proves requestFocus() did not throw,
                            // not that the item received focus. Clear the confirmation first so a
                            // stale true from an earlier session cannot pass, then wait a frame and
                            // poll the 全部动态 item's own onFocusChanged state (same magnitude of
                            // short retries as the creator branch).
                            allFeedFocused.value = false
                            requestFocusConfirmed(
                                requester = railFirstFocusRequester,
                                isFocused = { allFeedFocused.value },
                                attempts = 12,
                            )
                        } else {
                            requestCreatorRailItemFocus(key)
                        }
                    }
                    state.requestViewAllButtonFocus = {
                        viewAllButtonFocused.value = false
                        runCatching { viewAllButtonFocusRequester.requestFocus() }
                        withFrameNanos { }
                        viewAllButtonFocused.value
                    }
                    CompositionLocalProvider(
                        LocalBringIntoViewSpec provides railBringIntoViewSpec,
                    ) {
                    DynamicCreatorRail(
                        creators = creators,
                        selectedKey = selectedCreatorKey,
                        onSelect = state::selectCreator,
                        onOpenAllCreators = onOpenAllCreators,
                        firstItemFocusRequester = railFirstFocusRequester,
                        viewAllFocusRequester = viewAllButtonFocusRequester,
                        onCreatorFocusedChange = { key, focused ->
                            state.updateFocusedCreatorKey(key, focused)
                        },
                        onAllFeedFocusedChange = { focused ->
                            allFeedFocused.value = focused
                        },
                        onViewAllFocusedChange = { focused ->
                            viewAllButtonFocused.value = focused
                        },
                        creatorListState = creatorRailListState,
                        creatorFocusRequesters = creatorFocusRequesters,
                        modifier = Modifier
                            .width(176.dp)
                            .fillMaxSize(),
                    )
                    }
                        Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedCreatorKey?.let { key ->
                                creators.firstOrNull { it.key == key }?.name
                            } ?: "全部动态",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (errorMessage != null) {
                            TvErrorState(message = errorMessage.orEmpty(), compact = true, loading = loading,
                                onRetry = ::retryDynamicContent)
                        }
                        Spacer(Modifier.height(6.dp))
                        // The viewport revision is part of the grid's composition identity: a fresh
                        // identity on every real UP switch makes rememberLazyListState initialize at
                        // index 0 instead of replaying the target's stale scroll position.
                        key(selectedCreatorKey, state.viewportRevision) {
                            DynamicFeedGrid(
                                items = visibleItems,
                                state = state,
                                viewportKey = selectedCreatorKey ?: DYNAMIC_ALL_VIEWPORT_KEY,
                                loadingMore = loadingMore,
                                 hasMore = visibleHasMore,
                                loadMoreError = loadMoreError,
                                onLoadMore = ::requestLoadMore,
                                onRetryInitial = ::retryDynamicContent,
                                onFirstRowUpFocusRequested = {
                                    if (!state.requestSelectedCreatorFocus(selectedCreatorKey)) {
                                        // The rail may still be empty during a refresh. StableFocusRow
                                        // consumes the boundary key, so explicitly preserve a usable
                                        // fallback instead of leaving focus on a detached card.
                                        navigationFocusRequester?.let {
                                            runCatching { it.requestFocus() }
                                        }
                                    }
                                },
                                onOpenItem = { item ->
                                    item.playableVideo?.let(onOpenVideo)
                                },
                            )
                        }
                        }
                    }

                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun DynamicFeedGrid(
    items: List<DynamicFeedItem>,
    state: DynamicScreenState,
    viewportKey: String,
    loadingMore: Boolean,
    hasMore: Boolean,
    loadMoreError: String?,
    onLoadMore: () -> Unit,
    onRetryInitial: () -> Unit,
    onFirstRowUpFocusRequested: (suspend () -> Unit)? = null,
    onOpenItem: (DynamicFeedItem) -> Unit,
) {
    val playableItems = remember(items) { items.filter { it.playableVideo != null } }
    val rows = remember(playableItems) { playableItems.chunked(4) }
    val rowKeys = remember(rows) { rows.map { row -> "dynamic-row-${row.first().id}" } }
    val rowIndices = remember(rowKeys) { rowKeys.withIndex().associate { it.value to it.index } }
    // Creator viewports always open at the top; only the shared "全部动态" feed restores its
    // previous scroll position.
    val isAllFeed = viewportKey == DYNAMIC_ALL_VIEWPORT_KEY
    val restoreTrackedViewport = isAllFeed || state.restoreVideoFocus
    val initialFirstVisibleItemIndex = if (restoreTrackedViewport) state.firstVisibleItemIndex else 0
    val initialFirstVisibleItemScrollOffset = if (restoreTrackedViewport) state.firstVisibleItemScrollOffset else 0
    // This viewport must not participate in the SaveableStateRegistry: even explicit
    // rememberSaveable inputs can accept a restored value before those inputs invalidate it, so a
    // creator can compose its very first frame with another visit's stale offset. A plain remembered
    // LazyListState gives every viewport revision a guaranteed fresh instance. Detail/Player return
    // keeps the same instance while composed and can initialize from the tracked viewport after a
    // recreation because restoreVideoFocus remains true.
    val listState = remember(viewportKey, state.viewportRevision) {
        LazyListState(
            firstVisibleItemIndex = initialFirstVisibleItemIndex,
            firstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        )
    }
    val itemIds = remember(playableItems) { playableItems.map(DynamicFeedItem::id) }
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()
    val rowFocusState = rememberStableFocusRowState(
        state = state.rowFocusState,
        rowKeys = rowKeys,
        animateRowIntoView = { _, rowKey ->
            rowIndices[rowKey]?.let { listState.animateItemIntoView(it) }
        },
    ) { rowKey ->
        rowIndices[rowKey]?.let { listState.scrollToItem(it) }
    }

    suspend fun requestSelectedVideoFocus(): Boolean {
        val selectedId = state.selectedVideoId ?: return false
        val itemIndex = playableItems.indexOfFirst { it.id == selectedId }
        if (itemIndex < 0) return false
        val rowIndex = itemIndex / 4
        val row = rows.getOrNull(rowIndex) ?: return false
        val rowKey = rowKeys.getOrNull(rowIndex) ?: return false
        state.focusedVideoId = null
        runCatching {
            listState.scrollToItem(
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset,
            )
        }
        rowFocusState.selectItem(rowKey, itemIndex % 4, row.size)
        return rowFocusState.requestSelectedItem()
    }

    DisposableEffect(state, listState, rowFocusState, viewportKey) {
        state.requestSelectedVideoFocus = ::requestSelectedVideoFocus
        state.requestSelectedVideoFocusOwnerKey = viewportKey
        onDispose {
            val currentViewportKey = state.selectedCreatorKeyState.value
                ?: DYNAMIC_ALL_VIEWPORT_KEY
            if (currentViewportKey == viewportKey) {
                state.firstVisibleItemIndex = listState.firstVisibleItemIndex
                state.firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
            }
            if (state.requestSelectedVideoFocusOwnerKey == viewportKey) {
                state.requestSelectedVideoFocus = { false }
                state.requestSelectedVideoFocusOwnerKey = null
            }
        }
    }
    LaunchedEffect(listState, viewportKey) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            val currentViewportKey = state.selectedCreatorKeyState.value
                ?: DYNAMIC_ALL_VIEWPORT_KEY
            if (currentViewportKey == viewportKey) {
                state.firstVisibleItemIndex = index
                state.firstVisibleItemScrollOffset = offset
            }
        }
    }
    LaunchedEffect(listState, playableItems.size, loadingMore, hasMore, loadMoreError) {
        if (loadingMore || !hasMore || loadMoreError != null) return@LaunchedEffect
        if (playableItems.isEmpty()) {
            onLoadMore()
            return@LaunchedEffect
        }
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex >= rows.lastIndex - 2) onLoadMore()
            }
    }
    val routeActive = LocalRouteActive.current
    LaunchedEffect(routeActive,
        state.restoreVideoFocus,
        itemIds,
        loadingMore,
        hasMore,
        loadMoreError,
    ) {
        if (!routeActive || !state.restoreVideoFocus) return@LaunchedEffect
        if (items.isEmpty() && loadingMore) return@LaunchedEffect
        val restored = items.isNotEmpty() && requestSelectedVideoFocus()
        if (!restored) {
            // The original item may have disappeared. Keep focus inside the dynamic screen by
            // returning to the selected creator rail instead of leaving the shell suspended.
            state.requestSelectedCreatorFocus(state.selectedCreatorKeyState.value)
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "dynamic_video_restore",
            fields = mapOf(
                "restored" to restored,
                "videoId" to state.selectedVideoId.orEmpty(),
                "itemCount" to items.size,
            ),
        )
        state.restoreVideoFocus = false
    }

    if (rows.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loadMoreError != null) {
                TvErrorState(message = loadMoreError, onRetry = onRetryInitial, loading = loadingMore)
            } else {
                Text(if (loadingMore || hasMore) "正在加载视频…" else "该 UP 暂无可播放视频",
                    color = BiliTextSecondary, fontSize = 14.sp)
            }
        }
        return
    }

    CompositionLocalProvider(
        LocalBringIntoViewSpec provides com.bili.tv.ui.components.rememberNoOpTvBringIntoViewSpec(),
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .throttleTvVerticalKeys(verticalKeyThrottle),
        contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 46.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        rows.forEachIndexed { rowIndex, row ->
            val rowKey = rowKeys[rowIndex]
            item(key = rowKey) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val cardWidth = (maxWidth - 48.dp) / 4f
                    StableFocusRow(
                        itemCount = row.size,
                        state = rowFocusState,
                        rowKey = rowKey,
                        modifier = Modifier.fillMaxWidth(),
                        spacing = 16.dp,
                        onUpFocusRequested = onFirstRowUpFocusRequested.takeIf { rowIndex == 0 },
                    ) { index, focusModifier ->
                        val item = row[index]
                        val video = item.playableVideo ?: return@StableFocusRow
                        FeedVideoCard(
                            video = video,
                            onClick = {
                                state.selectedVideoId = item.id
                                state.restoreVideoFocus = true
                                onOpenItem(item)
                            },
                            modifier = focusModifier
                                .width(cardWidth)
                                .diagnosticFocus("AccountPlaceholderScreens:2").onFocusChanged { focus ->
                                    if (focus.isFocused) {
                                        state.focusedVideoId = item.id
                                        state.selectedVideoId = item.id
                                    }
                                },
                        )
                    }
                }
            }
        }
        item(key = "dynamic-load-more") {
            InfiniteLoadTrigger(
                itemCount = playableItems.size,
                loading = loadingMore,
                hasMore = hasMore,
                errorMessage = loadMoreError,
                onLoadMore = onLoadMore,
            )
        }
    }
    }
}

internal data class DynamicCreator(
    val key: String,
    val mid: Long,
    val name: String,
    val avatarUrl: String,
    val hasUpdate: Boolean,
)

@Composable
private fun DynamicCreatorRail(
    creators: List<DynamicCreator>,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    onOpenAllCreators: () -> Unit,
    creatorListState: LazyListState,
    creatorFocusRequesters: MutableMap<String, FocusRequester>,
    modifier: Modifier = Modifier,
    firstItemFocusRequester: FocusRequester? = null,
    viewAllFocusRequester: FocusRequester? = null,
    onCreatorFocusedChange: (String, Boolean) -> Unit = { _, _ -> },
    onAllFeedFocusedChange: (Boolean) -> Unit = {},
    onViewAllFocusedChange: (Boolean) -> Unit = {},
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF121722))
            .padding(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("最常访问 UP", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                text = creators.size.toString(),
                color = BiliTextSecondary,
                fontSize = 10.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        DynamicCreatorItem(
            name = "全部动态",
            avatarUrl = "",
            selected = selectedKey == null,
            allCreators = true,
            focusRequester = firstItemFocusRequester,
            onFocusedChange = onAllFeedFocusedChange,
            onClick = { onSelect(null) },
        )
        Spacer(Modifier.height(4.dp))
        LazyColumn(
            state = creatorListState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            rowItems(creators, key = { it.key }) { creator ->
                val requester = remember(creator.key) { FocusRequester() }
                DisposableEffect(creator.key, requester) {
                    creatorFocusRequesters[creator.key] = requester
                    onDispose {
                        if (creatorFocusRequesters[creator.key] === requester) {
                            creatorFocusRequesters.remove(creator.key)
                        }
                    }
                }
                DynamicCreatorItem(
                    name = creator.name,
                    avatarUrl = creator.avatarUrl,
                    selected = creator.key == selectedKey,
                    focusRequester = requester,
                    onFocusedChange = { focused ->
                        onCreatorFocusedChange(creator.key, focused)
                    },
                    onClick = { onSelect(creator.key) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        DynamicViewAllCreatorsButton(
            onClick = onOpenAllCreators,
            focusRequester = viewAllFocusRequester,
            onFocusedChange = onViewAllFocusedChange,
        )
    }
}

@Composable
private fun DynamicCreatorItem(
    name: String,
    avatarUrl: String,
    selected: Boolean,
    allCreators: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusedChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)
    val background by animateColorAsState(
        when {
            focused -> Color.White.copy(alpha = 0.14f)
            selected -> BiliPink.copy(alpha = 0.18f)
            else -> Color.Transparent
        },
        label = "creatorBackground",
    )

    Row(
        modifier = Modifier
            .then(focusModifier)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .diagnosticFocus("AccountPlaceholderScreens:3").onFocusChanged {
                focused = it.isFocused
                onFocusedChange?.invoke(it.isFocused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    if (allCreators) {
                        Brush.linearGradient(listOf(BiliPink, BiliBlue))
                    } else {
                        Brush.linearGradient(listOf(Color(0xFF29334D), Color(0xFF1D2436)))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = if (allCreators) "全" else name.take(1),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = name,
            color = if (selected) BiliPink else Color.White.copy(alpha = 0.86f),
            fontSize = dynamicCreatorNameFontSize(name),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DynamicViewAllCreatorsButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    onFocusedChange: ((Boolean) -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)
    val background by animateColorAsState(
        if (focused) Color.White else BiliPink.copy(alpha = 0.18f),
        label = "viewAllCreatorsBackground",
    )
    Box(
        modifier = Modifier
            .then(focusModifier)
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .border(1.dp, if (focused) Color.White else BiliPink.copy(alpha = 0.62f), RoundedCornerShape(11.dp))
            .diagnosticFocus("AccountPlaceholderScreens:4").onFocusChanged {
                focused = it.isFocused
                onFocusedChange?.invoke(it.isFocused)
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "查看全部已关注 UP  ›",
            color = if (focused) Color(0xFF151A26) else Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

private fun dynamicCreatorNameFontSize(name: String) = run {
    val visualUnits = name.sumOf { character ->
        when {
            character.isWhitespace() -> 0.35
            character.code < 128 -> 0.58
            else -> 1.0
        }
    }.coerceAtLeast(1.0)
    (82f / visualUnits.toFloat()).coerceIn(8f, 12f).sp
}

@Composable
internal fun InfiniteLoadTrigger(
    itemCount: Int,
    loading: Boolean,
    hasMore: Boolean,
    errorMessage: String? = null,
    autoLoad: Boolean = true,
    showStatus: Boolean = true,
    onLoadMore: () -> Unit,
) {
    TvLoadMoreState(itemCount, loading, hasMore, errorMessage, onLoadMore, autoLoad, showStatus)
}


private const val DYNAMIC_ALL_VIEWPORT_KEY = "dynamic-all"
private const val VIEW_ALL_RESTORE_MAX_ATTEMPTS = 8
private const val VIEW_ALL_RESTORE_RETRY_DELAY_MS = 30L
