@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.bili.tv.ui.screens

import com.bili.tv.ui.components.tvCardFocusMotion
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.compactCardColumns

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.activity.compose.BackHandler
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.paddingFromBaseline
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.TV_CREATOR_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.CreatorCollection
import com.bili.tv.model.CreatorProfile
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.TvLoadMoreState
import com.bili.tv.ui.components.canRequestNextPage
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.TV_FOCUS_BUTTON_SCALE
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.rememberSafeZoneBringIntoViewSpec
import com.bili.tv.ui.components.rememberStableFocusRequesters
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal enum class CreatorSection(val label: String) {
    SUBMISSIONS("投稿"),
    COLLECTIONS("合集和系列"),
}

internal enum class CreatorVideoOrder(val label: String, val apiValue: String) {
    LATEST("最新发布", "pubdate"),
    POPULAR("最多播放", "click"),
}

@Stable
internal class CreatorProfileScreenState(
    internal val mid: Long,
    initialName: String,
    initialAvatarUrl: String,
) {
    internal val profileState = mutableStateOf(
        CreatorProfile(
            mid = mid,
            name = initialName.ifBlank { "UP" },
            avatarUrl = initialAvatarUrl,
            bannerUrl = "",
            signature = "",
            officialTitle = "",
            level = 0,
            vipLabel = "",
            followingCount = 0,
            followerCount = 0,
            likeCount = 0,
            videoCount = 0,
            isFollowing = false,
        ),
    )
    internal val collectionsState = mutableStateOf<List<CreatorCollection>>(emptyList())
    internal val videosState = mutableStateOf<List<VideoItem>>(emptyList())
    internal val selectedSectionState = mutableStateOf(CreatorSection.SUBMISSIONS)
    internal val selectedOrderState = mutableStateOf(CreatorVideoOrder.LATEST)
    internal val selectedCollectionState = mutableStateOf<CreatorCollection?>(null)
    internal val collectionVideosState = mutableStateOf<List<VideoItem>>(emptyList())
    internal val queryState = mutableStateOf("")
    internal val submittedQueryState = mutableStateOf("")
    internal val profileLoadingState = mutableStateOf(true)
    internal val collectionsLoadingState = mutableStateOf(true)
    internal val videosLoadingState = mutableStateOf(true)
    internal val loadingMoreState = mutableStateOf(false)
    internal val loadMoreErrorState = mutableStateOf<String?>(null)
    internal val followBusyState = mutableStateOf(false)
    internal var followActionJob: kotlinx.coroutines.Job? = null
    internal val profileErrorState = mutableStateOf<String?>(null)
    internal val collectionsErrorState = mutableStateOf<String?>(null)
    internal val collectionVideosLoadingState = mutableStateOf(false)
    internal val collectionVideosErrorState = mutableStateOf<String?>(null)
    internal val collectionPageState = mutableIntStateOf(1)
    internal val collectionTotalState = mutableIntStateOf(0)
    internal val collectionHasMoreState = mutableStateOf(false)
    internal val collectionLoadingMoreState = mutableStateOf(false)
    internal val collectionLoadMoreErrorState = mutableStateOf<String?>(null)
    internal val videosErrorState = mutableStateOf<String?>(null)
    internal val actionMessageState = mutableStateOf<String?>(null)
    internal val currentPageState = mutableIntStateOf(1)
    internal val hasMoreState = mutableStateOf(false)
    internal val reloadKeyState = mutableIntStateOf(0)
    internal val collectionsReloadKeyState = mutableIntStateOf(0)
    internal val refreshKeyState = mutableIntStateOf(0)
    internal val loadMoreKeyState = mutableIntStateOf(0)
    internal val collectionLoadMoreKeyState = mutableIntStateOf(0)

    internal var loadedProfileKey: String? = null
    internal var loadedCollectionsKey: String? = null
    internal var loadedVideosKey: String? = null
    internal var loadedCollectionVideosKey: String? = null
    internal var profileLastSuccessfulAtMs: Long = 0L
    internal var collectionsLastSuccessfulAtMs: Long = 0L
    internal var videosBaseKey: String? = null
    internal var videosLastSuccessfulAtMs: Long = 0L
    internal var selectedVideoId: String? = null
    internal var focusedVideoId: String? = null
    internal var firstVisibleItemIndex: Int = 0
    internal var firstVisibleItemScrollOffset: Int = 0
    internal var restoreVideoFocus by mutableStateOf(false)
    // Content switches get a fresh viewport, while a detail/player return keeps the same
    // revision and can restore the saved position.
    internal var viewportRevision by mutableIntStateOf(0)
    internal val loadMoreGate = LoadMoreRequestGate()
    internal val collectionLoadMoreGate = LoadMoreRequestGate()

    internal fun resetViewportForContentChange() {
        selectedVideoId = null
        focusedVideoId = null
        firstVisibleItemIndex = 0
        firstVisibleItemScrollOffset = 0
        restoreVideoFocus = false
        viewportRevision++
    }
}

@Composable
internal fun CreatorProfileScreen(
    state: CreatorProfileScreenState,
    mid: Long,
    initialName: String,
    initialAvatarUrl: String,
    onBack: () -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    sessionRevision: Int = 0,
    onFollowChanged: (Long, Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val authStore = remember(context) { BiliAuthStore(context) }
    val scope = rememberCoroutineScope()
    val latestSessionRevision by rememberUpdatedState(sessionRevision)
    LaunchedEffect(sessionRevision) { state.followActionJob?.cancel(); state.followBusyState.value = false }
    val followFocus = remember { FocusRequester() }
    var profile by state.profileState
    var collections by state.collectionsState
    var videos by state.videosState
    var selectedSection by state.selectedSectionState
    var selectedOrder by state.selectedOrderState
    var selectedCollection by state.selectedCollectionState
    var collectionVideos by state.collectionVideosState
    var query by state.queryState
    var submittedQuery by state.submittedQueryState
    var profileLoading by state.profileLoadingState
    var collectionsLoading by state.collectionsLoadingState
    var videosLoading by state.videosLoadingState
    var loadingMore by state.loadingMoreState
    var loadMoreError by state.loadMoreErrorState
    var followBusy by state.followBusyState
    var profileError by state.profileErrorState
    var collectionsError by state.collectionsErrorState
    var collectionVideosLoading by state.collectionVideosLoadingState
    var collectionVideosError by state.collectionVideosErrorState
    var collectionPage by state.collectionPageState
    var collectionTotal by state.collectionTotalState
    var collectionHasMore by state.collectionHasMoreState
    var collectionLoadingMore by state.collectionLoadingMoreState
    var collectionLoadMoreError by state.collectionLoadMoreErrorState
    var videosError by state.videosErrorState
    var actionMessage by state.actionMessageState
    var currentPage by state.currentPageState
    var hasMore by state.hasMoreState
    var reloadKey by state.reloadKeyState
    var collectionsReloadKey by state.collectionsReloadKeyState
    var refreshKey by state.refreshKeyState
    var loadMoreKey by state.loadMoreKeyState
    var collectionLoadMoreKey by state.collectionLoadMoreKeyState
    var collectionReloadKey by remember { mutableIntStateOf(0) }

    fun clearSelectedCollection() {
        state.resetViewportForContentChange()
        selectedCollection = null
        collectionVideos = emptyList()
        collectionVideosError = null
        collectionPage = 1
        collectionTotal = 0
        collectionHasMore = false
        collectionLoadingMore = false
        collectionLoadMoreError = null
        state.loadedCollectionVideosKey = null
        state.collectionLoadMoreGate.reset()
        collectionLoadMoreKey = 0
    }

    fun selectCollection(collection: CreatorCollection) {
        state.resetViewportForContentChange()
        selectedCollection = collection
        collectionVideos = emptyList()
        collectionVideosError = null
        collectionPage = 1
        collectionTotal = collection.videoCount
        collectionHasMore = false
        collectionLoadingMore = false
        collectionLoadMoreError = null
        state.loadedCollectionVideosKey = null
        state.collectionLoadMoreGate.reset()
        collectionLoadMoreKey = 0
    }

    BackHandler {
        if (selectedCollection != null) {
            clearSelectedCollection()
        } else {
            onBack()
        }
    }

    val entryRouteActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current
    val inputModeManager = LocalInputModeManager.current
    val profileBaseKey = "$mid:$sessionRevision"
    var profileRetryKey by remember(mid, sessionRevision) { mutableIntStateOf(0) }
    val profileKey = "$profileBaseKey:$refreshKey:$profileRetryKey"
    val collectionsBaseKey = "$mid:$sessionRevision"
    val collectionsKey = "$collectionsBaseKey:$collectionsReloadKey:$refreshKey"
    val videosBaseKey = "$mid:$sessionRevision:${selectedOrder.apiValue}:$submittedQuery"
    val videosKey = "$videosBaseKey:$reloadKey:$refreshKey"
    val collectionContentKey = selectedCollection?.let {
        "$collectionsKey:${it.kind}:${it.id}:$collectionReloadKey"
    }.orEmpty()

    // Re-entering a creator page may reuse the retained state. Refresh only after the TV TTL has
    // elapsed, and only after the corresponding snapshot has been attempted once; the initial
    // composition is owned by the normal load effects below. This avoids timers and avoids
    // replacing the focused card merely because the page stayed open.
    LaunchedEffect(entryRouteActive,
        mid,
        sessionRevision,
        selectedSection,
        selectedCollection?.id,
        selectedOrder,
        submittedQuery,
        routeActivation.sequence,
    ) {
        if (!entryRouteActive || !routeActivation.shouldRefreshStaleContent) return@LaunchedEffect
        val profileLoaded = state.loadedProfileKey?.startsWith("$profileBaseKey:") == true
        val collectionsLoaded = state.loadedCollectionsKey?.startsWith("$collectionsBaseKey:") == true
        val videosLoaded = state.loadedVideosKey?.startsWith("$videosBaseKey:") == true
        val stale =
            (profileLoaded && shouldRefreshTvContent(
                state.profileLastSuccessfulAtMs,
                System.currentTimeMillis(),
                TV_CREATOR_REFRESH_TTL_MS,
            )) ||
                (collectionsLoaded && shouldRefreshTvContent(
                    state.collectionsLastSuccessfulAtMs,
                    System.currentTimeMillis(),
                    TV_CREATOR_REFRESH_TTL_MS,
                )) ||
                (videosLoaded && state.videosBaseKey == videosBaseKey && shouldRefreshTvContent(
                    state.videosLastSuccessfulAtMs,
                    System.currentTimeMillis(),
                    TV_CREATOR_REFRESH_TTL_MS,
                ))
        if (stale) refreshKey++
    }

    LaunchedEffect(profileKey) {
        if (state.loadedProfileKey == profileKey) return@LaunchedEffect
        val preserveVisibleProfile = state.loadedProfileKey?.startsWith("$profileBaseKey:") == true
        profileLoading = true
        // Following is account-scoped. Do not expose the previous account's follow state while a
        // new session is being resolved, even though the public profile itself may stay visible.
        if (!preserveVisibleProfile) profile = profile.copy(isFollowing = false)
        try {
            profile = BiliApiClient.creatorProfile(mid, authStore.cookie)
            profileError = null
            state.profileLastSuccessfulAtMs = System.currentTimeMillis()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            profileError = error.message ?: "UP主资料加载失败"
        } finally {
            profileLoading = false
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            state.loadedProfileKey = profileKey
        }
    }

    // New-entry focus: the follow button must receive focus on every fresh entry, including when
    // the profile is already cached (the profile load effect above returns early then and can no
    // longer request it). A video return (restoreVideoFocus) owns the focus instead and must keep
    // restoring the original card; the entry marker is still consumed so it never steals focus
    // after that restore completes. Bounded retries confirm the request actually landed.
    var followFocusRequestedThisEntry by remember { mutableStateOf(false) }
    var followButtonFocused by remember { mutableStateOf(false) }
    LaunchedEffect(entryRouteActive, mid, state.restoreVideoFocus) {
        if (!entryRouteActive) {
            followFocusRequestedThisEntry = false
            return@LaunchedEffect
        }
        if (followFocusRequestedThisEntry) return@LaunchedEffect
        followFocusRequestedThisEntry = true
        if (state.restoreVideoFocus) return@LaunchedEffect
        var confirmed = false
        inputModeManager.requestInputMode(InputMode.Keyboard)
        for (attempt in 0 until 6) {
            withFrameNanos { }
            delay(80)
            if (requestFocusConfirmed(followFocus, { followButtonFocused }, attempts = 1)) {
                confirmed = true
                break
            }
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "creator_follow_focus_restore",
            fields = mapOf("restored" to confirmed, "mid" to mid),
        )
    }

    LaunchedEffect(collectionsKey) {
        if (state.loadedCollectionsKey == collectionsKey) return@LaunchedEffect
        val preserveVisibleCollections =
            state.loadedCollectionsKey?.startsWith("$collectionsBaseKey:") == true && collections.isNotEmpty()
        collectionsLoading = true
        if (!preserveVisibleCollections) {
            collections = emptyList()
            selectedCollection = null
        }
        try {
            val freshCollections = BiliApiClient.creatorCollections(mid, authStore.cookie)
            collectionsError = null
            collections = freshCollections
            val selectedId = selectedCollection?.id
            val selectedKind = selectedCollection?.kind
            selectedCollection = freshCollections.firstOrNull {
                it.id == selectedId && it.kind == selectedKind
            }
            state.collectionsLastSuccessfulAtMs = System.currentTimeMillis()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (!preserveVisibleCollections) collections = emptyList()
            collectionsError = error.message ?: "合集与系列加载失败"
        } finally {
            collectionsLoading = false
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            state.loadedCollectionsKey = collectionsKey
        }
    }

    LaunchedEffect(collectionContentKey) {
        val collection = selectedCollection
        if (collection == null || selectedSection != CreatorSection.COLLECTIONS) return@LaunchedEffect
        if (state.loadedCollectionVideosKey == collectionContentKey) return@LaunchedEffect
        collectionVideosLoading = true
        collectionLoadingMore = false
        collectionLoadMoreError = null
        // Selection changes clear their own data; a retry keeps the existing rows and focused button.
        collectionPage = 1
        collectionTotal = maxOf(collectionTotal, collection.videoCount)
        collectionLoadMoreKey = 0
        state.collectionLoadMoreGate.reset()
        try {
            val page = BiliApiClient.creatorCollectionVideosPage(
                mid = mid,
                collectionId = collection.id,
                kind = collection.kind,
                page = 1,
                cookie = authStore.cookie,
            )
            collectionVideos = page.items
            collectionVideosError = null
            collectionPage = page.page
            collectionTotal = maxOf(collection.videoCount, page.total)
            collectionHasMore = page.hasMore
            state.loadedCollectionVideosKey = collectionContentKey
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            collectionVideosError = error.message ?: "合集内容加载失败"
            DiagnosticLogger.error(
                category = "creator",
                name = "collection_videos_load_failed",
                throwable = error,
                fields = mapOf("mid" to mid, "collectionId" to collection.id, "kind" to collection.kind),
            )
        } finally {
            collectionVideosLoading = false
        }
    }

    LaunchedEffect(videosKey) {
        if (state.loadedVideosKey == videosKey) return@LaunchedEffect
        val preserveVisibleVideos = state.videosBaseKey == videosBaseKey && videos.isNotEmpty()
        videosLoading = true
        loadingMore = false
        loadMoreError = null
        loadMoreKey = 0
        state.loadMoreGate.reset()
        currentPage = 1
        if (!preserveVisibleVideos) {
            videosError = null
            videos = emptyList()
            hasMore = false
        }
        try {
            val firstPage = BiliApiClient.creatorVideosPage(
                mid = mid,
                page = 1,
                pageSize = 24,
                cookie = authStore.cookie,
                order = selectedOrder.apiValue,
                keyword = submittedQuery,
            )
            videos = firstPage.items.distinctBy(VideoItem::id)
            videosError = null
            currentPage = firstPage.page
            hasMore = firstPage.hasMore
            state.videosBaseKey = videosBaseKey
            state.videosLastSuccessfulAtMs = System.currentTimeMillis()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (!preserveVisibleVideos) {
                videos = emptyList()
                hasMore = false
            }
            videosError = error.message ?: "投稿加载失败"
        } finally {
            videosLoading = false
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            state.loadedVideosKey = videosKey
        }
    }

    fun requestLoadMore() {
        val canLoad =
            state.loadedVideosKey == videosKey &&
                !videosLoading &&
                !loadingMore &&
                videosError == null &&
                hasMore
        if (state.loadMoreGate.tryRequest(canLoad)) {
            loadMoreKey++
        }
    }

    LaunchedEffect(loadMoreKey, videosKey) {
        if (
            loadMoreKey == 0 ||
            state.loadedVideosKey != videosKey ||
            videosLoading ||
            loadingMore ||
            videosError != null ||
            !hasMore
        ) {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }
        loadingMore = true
        val nextPage = currentPage + 1
        try {
            val previousPage = currentPage
            val pageResult = BiliApiClient.creatorVideosPage(
                mid = mid,
                page = nextPage,
                pageSize = 24,
                cookie = authStore.cookie,
                order = selectedOrder.apiValue,
                keyword = submittedQuery,
            )
            videos = appendDistinctBy(videos, pageResult.items, VideoItem::id)
            currentPage = pageResult.page
            hasMore = pageResult.hasMore && pageResult.page > previousPage
            loadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            loadMoreError = error.message ?: "加载下一页失败"
            DiagnosticLogger.error(
                category = "creator",
                name = "load_more_failed",
                throwable = error,
                fields = mapOf("mid" to mid, "pageNum" to nextPage),
            )
        } finally {
            loadingMore = false
            state.loadMoreGate.complete()
        }
    }

    fun requestCollectionLoadMore() {
        val canLoad =
            selectedSection == CreatorSection.COLLECTIONS &&
                selectedCollection != null &&
                state.loadedCollectionVideosKey == collectionContentKey &&
                canRequestNextPage(collectionVideosLoading || collectionLoadingMore, collectionHasMore, collectionVideosError)
        if (state.collectionLoadMoreGate.tryRequest(canLoad)) {
            collectionLoadMoreKey++
        }
    }

    LaunchedEffect(collectionLoadMoreKey, collectionContentKey) {
        if (
            collectionLoadMoreKey == 0 ||
            selectedSection != CreatorSection.COLLECTIONS ||
            selectedCollection == null ||
            state.loadedCollectionVideosKey != collectionContentKey ||
            collectionVideosLoading ||
            collectionLoadingMore ||
            collectionVideosError != null ||
            !collectionHasMore
        ) {
            state.collectionLoadMoreGate.complete()
            return@LaunchedEffect
        }
        collectionLoadingMore = true
        val collection = selectedCollection ?: return@LaunchedEffect
        val nextPage = collectionPage + 1
        try {
            val page = BiliApiClient.creatorCollectionVideosPage(
                mid = mid,
                collectionId = collection.id,
                kind = collection.kind,
                page = nextPage,
                cookie = authStore.cookie,
            )
            val previousIds = collectionVideos.asSequence().map(VideoItem::id).toHashSet()
            val hasNewItems = page.items.any { it.id !in previousIds }
            collectionVideos = appendDistinctBy(collectionVideos, page.items, VideoItem::id)
            collectionPage = page.page
            collectionTotal = maxOf(collectionTotal, page.total)
            collectionHasMore = page.hasMore && hasNewItems
            collectionLoadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            collectionLoadMoreError = error.message ?: "合集加载下一页失败"
            DiagnosticLogger.error(
                category = "creator",
                name = "collection_load_more_failed",
                throwable = error,
                fields = mapOf("mid" to mid, "collectionId" to collection.id, "pageNum" to nextPage),
            )
        } finally {
            collectionLoadingMore = false
            state.collectionLoadMoreGate.complete()
        }
    }

    LaunchedEffect(actionMessage) {
        if (actionMessage != null) {
            delay(3_000)
            actionMessage = null
        }
    }

    val focusVideos = when (selectedSection) {
        CreatorSection.SUBMISSIONS -> videos
        CreatorSection.COLLECTIONS -> collectionVideos
    }
    // The profile error is shown in the non-layout-changing refresh pill, so the first video row
    // remains at the stable index directly after the hero and tabs.
    val videoStartItemIndex = 2
    val viewportKey = remember(
        mid,
        sessionRevision,
        selectedSection,
        selectedOrder,
        submittedQuery,
        selectedCollection?.kind,
        selectedCollection?.id,
        state.viewportRevision,
    ) {
        buildString {
            append(mid).append(':').append(sessionRevision).append(':')
            append(selectedSection.name).append(':').append(selectedOrder.apiValue).append(':')
            append(submittedQuery).append(':')
            append(selectedCollection?.kind.orEmpty()).append(':')
            append(selectedCollection?.id ?: 0L).append(':')
            append(state.viewportRevision)
        }
    }
    val gridState = remember(viewportKey) {
        LazyGridState(
            firstVisibleItemIndex = state.firstVisibleItemIndex,
            firstVisibleItemScrollOffset = state.firstVisibleItemScrollOffset,
        )
    }
    val focusVideoIds = remember(focusVideos) { focusVideos.map(VideoItem::id) }
    val videoFocusRequesters = rememberStableFocusRequesters(focusVideoIds)
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()

    suspend fun requestSelectedVideoFocus(): Boolean {
        val selectedId = state.selectedVideoId ?: return false
        val videoIndex = focusVideos.indexOfFirst { it.id == selectedId }
        if (videoIndex < 0) return false
        val requester = videoFocusRequesters[selectedId] ?: return false
        inputModeManager.requestInputMode(InputMode.Keyboard)
        state.focusedVideoId = null
        runCatching {
            gridState.scrollToItem(
                state.firstVisibleItemIndex,
                state.firstVisibleItemScrollOffset,
            )
        }
        repeat(20) { attempt ->
            withFrameNanos { }
            delay(50)
            runCatching { requester.requestFocus() }
            withFrameNanos { }
            if (state.focusedVideoId == selectedId) return true
            if (attempt == 2) {
                runCatching { gridState.scrollToItem(videoStartItemIndex + videoIndex) }
            }
        }
        return false
    }

    val ownedViewportRevision = state.viewportRevision
    DisposableEffect(state, gridState, videoFocusRequesters, videoStartItemIndex, viewportKey) {
        onDispose {
            // A content switch disposes the old grid after the reset has already written zeroes.
            // Never let that stale grid write its old position back into the new viewport.
            if (state.viewportRevision == ownedViewportRevision) {
                state.firstVisibleItemIndex = gridState.firstVisibleItemIndex
                state.firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset
            }
        }
    }
    LaunchedEffect(gridState, viewportKey) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            if (state.viewportRevision == ownedViewportRevision) {
                state.firstVisibleItemIndex = index
                state.firstVisibleItemScrollOffset = offset
            }
        }
    }
    val routeActive = LocalRouteActive.current
    LaunchedEffect(routeActive,
        state.restoreVideoFocus,
        videosLoading,
        collectionsLoading,
        collectionVideosLoading,
        focusVideos.map(VideoItem::id),
        profileError,
        videosError,
        collectionsError,
        collectionVideosError,
    ) {
        val targetVideosLoading = when (selectedSection) {
            CreatorSection.SUBMISSIONS -> videosLoading
            CreatorSection.COLLECTIONS -> collectionsLoading || collectionVideosLoading
        }
        if (
            !routeActive ||
            !state.restoreVideoFocus ||
            targetVideosLoading
        ) return@LaunchedEffect
        if (focusVideos.isEmpty()) {
            inputModeManager.requestInputMode(InputMode.Keyboard)
            requestFocusConfirmed(
                requester = followFocus,
                isFocused = { followButtonFocused },
                attempts = 12,
            )
            state.restoreVideoFocus = false
            return@LaunchedEffect
        }
        val restored = requestSelectedVideoFocus()
        if (!restored) {
            // The original card may have been removed or failed to attach after a refresh. Keep
            // the return path live by landing on the stable hero control instead of leaving focus
            // nowhere while the root shell waits for a restore marker that will never succeed.
            inputModeManager.requestInputMode(InputMode.Keyboard)
            requestFocusConfirmed(
                requester = followFocus,
                isFocused = { followButtonFocused },
                attempts = 12,
            )
            state.selectedVideoId = null
            state.focusedVideoId = null
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "creator_video_restore",
            fields = mapOf("restored" to restored, "videoId" to state.selectedVideoId.orEmpty()),
        )
        state.restoreVideoFocus = false
    }
    // Every acquisition of the hero control reveals the full header. Cancel this work on focus
    // loss and let the video-return path keep ownership of its saved viewport and focus.
    LaunchedEffect(routeActive, followButtonFocused, gridState, state.restoreVideoFocus) {
        if (routeActive && followButtonFocused && !state.restoreVideoFocus) {
            gridState.scrollToItem(0)
        }
    }
    // Shared safe-zone camera for the four-column submissions grid (same rule and short 200ms
    // TV-eased token as Home's verified grid): the viewport stays still while the complete
    // focused card is inside the 22%..76% band, crossing a boundary scrolls only the overflow
    // plus a modest breathing margin, and horizontal column moves never move vertically (the
    // card's vertical bounds stay inside the band). While the exact video restore is in flight
    // (scrollToItem + confirmed focus request) the native bring-into-view must not fight the
    // restore with its own scroll, so the shared spec's suppress flag returns 0.
    val creatorBringIntoViewSpec = rememberSafeZoneBringIntoViewSpec(
        // The follow button sits below the avatar/name. Its native safe-zone scroll would
        // crop the header again after the explicit scroll to item zero.
        suppressScroll = { state.restoreVideoFocus || followButtonFocused },
    )
    val refreshStatusError = when (selectedSection) {
        CreatorSection.SUBMISSIONS -> profileError ?: videosError
        CreatorSection.COLLECTIONS -> profileError ?: collectionsError ?: collectionVideosError
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(BiliBackground),
    ) {
        val columns = compactCardColumns((maxWidth - 108.dp).value, 4, LocalCompactUi.current)
        CompositionLocalProvider(LocalBringIntoViewSpec provides creatorBringIntoViewSpec) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .throttleTvVerticalKeys(verticalKeyThrottle),
            contentPadding = PaddingValues(start = 54.dp, end = 54.dp, bottom = 54.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "creator-hero") {
                CreatorHero(
                    profile = profile,
                    loading = profileLoading,
                    followBusy = followBusy,
                    followFocus = followFocus,
                    onFollowFocusChanged = { followButtonFocused = it },
                    onToggleFollow = {
                        if (followBusy || profileLoading) return@CreatorHero
                        val targetFollowing = !profile.isFollowing
                        val operationSession = sessionRevision
                        val operationCookie = authStore.cookie
                        followBusy = true
                        state.followActionJob = scope.launch {
                            runCatching {
                                BiliApiClient.setCreatorFollowing(
                                    mid = mid,
                                    cookie = operationCookie,
                                    following = targetFollowing,
                                )
                            }.onSuccess { message ->
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                if (operationSession != latestSessionRevision) return@launch
                                profile = profile.copy(
                                    isFollowing = targetFollowing,
                                    followerCount = (profile.followerCount + if (targetFollowing) 1 else -1)
                                        .coerceAtLeast(0),
                                )
                                actionMessage = message
                                onFollowChanged(mid, targetFollowing)
                            }.onFailure { error ->
                                if (error is CancellationException) throw error
                                if (operationSession != latestSessionRevision) return@launch
                                actionMessage = error.message ?: "关注操作失败"
                            }
                            followBusy = false
                        }
                    },
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }, key = "creator-tabs") {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CreatorSection.entries.forEach { section ->
                            CreatorPillButton(
                                text = section.label,
                                selected = selectedSection == section,
                                onClick = {
                                    if (selectedSection != section || selectedCollection != null) {
                                        selectedSection = section
                                        clearSelectedCollection()
                                    }
                                },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (selectedSection == CreatorSection.SUBMISSIONS) {
                            CreatorSearchField(
                                query = query,
                                onQueryChanged = { query = it },
                                onSubmit = {
                                    val nextQuery = query.trim()
                                    if (nextQuery != submittedQuery) {
                                        state.resetViewportForContentChange()
                                    }
                                    submittedQuery = nextQuery
                                    reloadKey++
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (selectedSection == CreatorSection.SUBMISSIONS) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CreatorVideoOrder.entries.forEach { order ->
                                CreatorPillButton(
                                    text = order.label,
                                    selected = selectedOrder == order,
                                    compact = true,
                                    onClick = {
                                        if (selectedOrder != order) {
                                            state.resetViewportForContentChange()
                                            selectedOrder = order
                                        }
                                    },
                                )
                            }
                            if (submittedQuery.isNotBlank()) {
                                Text(
                                    text = "“$submittedQuery”的搜索结果",
                                    color = BiliTextSecondary,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(start = 10.dp),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            CreatorPlayAllButton(
                                onClick = { videos.firstOrNull()?.let(onOpenVideo) },
                            )
                        }
                    } else if (selectedCollection != null) {
                        CreatorCollectionHeader(
                            collection = selectedCollection!!,
                            loadedCount = collectionVideos.size,
                            totalCount = maxOf(collectionTotal, selectedCollection!!.videoCount),
                            onBack = ::clearSelectedCollection,
                        )
                    }
                }
            }

            when (selectedSection) {
                CreatorSection.SUBMISSIONS -> when {
                    videosLoading && videos.isEmpty() && videosError == null -> item(span = { GridItemSpan(maxLineSpan) }, key = "creator-loading") {
                        BiliLoadingIndicator(
                            message = "正在加载 UP 主投稿…",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                        )
                    }

                    videosError != null && videos.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, key = "creator-error") {
                        TvErrorState(message = videosError.orEmpty(), loading = videosLoading,
                            onRetry = { if (!videosLoading) reloadKey++ }, modifier = Modifier.height(220.dp))
                    }

                    videos.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }, key = "creator-empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("没有找到相关投稿", color = BiliTextSecondary, fontSize = 16.sp)
                        }
                    }

                    else -> {
                        gridItems(videos, key = VideoItem::id) { video ->
                            val requester = videoFocusRequesters.getOrPut(video.id) { FocusRequester() }
                            CreatorVideoCard(
                                video = video,
                                onClick = {
                                    state.selectedVideoId = video.id
                                    state.restoreVideoFocus = true
                                    onOpenVideo(video)
                                },
                                modifier = Modifier
                                    .focusRequester(requester)
                                    .diagnosticFocus("CreatorProfileScreen:2").onFocusChanged { focus ->
                                        if (focus.isFocused) {
                                            state.focusedVideoId = video.id
                                            state.selectedVideoId = video.id
                                        }
                                    },
                            )
                        }
                        item(span = { GridItemSpan(maxLineSpan) }, key = "creator-load-more-${videos.size}") {
                            CreatorLoadMoreTrigger(
                                itemCount = videos.size,
                                loading = loadingMore,
                                hasMore = hasMore && videosError == null,
                                errorMessage = loadMoreError,
                                onLoadMore = ::requestLoadMore,
                            )
                        }
                    }
                }

                CreatorSection.COLLECTIONS -> {
                    val activeCollection = selectedCollection
                    if (activeCollection == null) {
                        if (collectionsLoading && collections.isEmpty() && collectionsError == null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-loading") {
                                BiliLoadingIndicator(
                                    message = "正在加载合集与系列…",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp),
                                )
                            }
                        } else if (collectionsError != null && collections.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-error") {
                                TvErrorState(message = collectionsError.orEmpty(), loading = collectionsLoading,
                                    onRetry = { if (!collectionsLoading) collectionsReloadKey++ }, modifier = Modifier.height(220.dp))
                            }
                        } else if (collections.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("这个 UP 主暂未公开合集或系列", color = BiliTextSecondary)
                                }
                            }
                        } else {
                            gridItems(collections, key = { "${it.kind}-${it.id}" }) { collection ->
                                CreatorCollectionCard(
                                    collection = collection,
                                    onClick = { selectCollection(collection) },
                                )
                            }
                        }
                    } else {
                        if (collectionVideosLoading && collectionVideos.isEmpty() && collectionVideosError == null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-videos-loading") {
                                BiliLoadingIndicator(
                                    message = "正在加载${activeCollection.kind}内容…",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp),
                                )
                            }
                        } else if (collectionVideosError != null && collectionVideos.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-videos-error") {
                                TvErrorState(message = collectionVideosError.orEmpty(), loading = collectionVideosLoading,
                                    onRetry = { if (!collectionVideosLoading) collectionReloadKey++ }, modifier = Modifier.height(220.dp))
                            }
                        } else if (collectionVideos.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-videos-empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("这个${activeCollection.kind}暂无内容", color = BiliTextSecondary)
                                }
                            }
                        } else {
                            gridItems(collectionVideos, key = VideoItem::id) { video ->
                                val requester = videoFocusRequesters.getOrPut(video.id) { FocusRequester() }
                                CreatorVideoCard(
                                    // Collection responses use the kind as subtitle, not the owner.
                                    video = video.copy(subtitle = profile.name),
                                    onClick = {
                                        state.selectedVideoId = video.id
                                        state.restoreVideoFocus = true
                                        onOpenVideo(video)
                                    },
                                    modifier = Modifier
                                        .focusRequester(requester)
                                        .diagnosticFocus("CreatorProfileScreen:3").onFocusChanged { focus ->
                                            if (focus.isFocused) {
                                                state.focusedVideoId = video.id
                                                state.selectedVideoId = video.id
                                            }
                                        },
                                )
                            }
                        }
                        if (collectionHasMore || collectionLoadingMore || collectionLoadMoreError != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "collection-videos-load-more") {
                                CreatorLoadMoreTrigger(
                                    itemCount = collectionVideos.size,
                                    loading = collectionLoadingMore,
                                    hasMore = collectionHasMore,
                                    errorMessage = collectionLoadMoreError,
                                    onLoadMore = ::requestCollectionLoadMore,
                                )
                            }
                        }
                    }
                }
            }
        }
        }


        if (refreshStatusError != null && (profileError != null || videos.isNotEmpty() || collections.isNotEmpty())) {
            TvErrorState(message = refreshStatusError, compact = true,
                loading = profileLoading || videosLoading || collectionsLoading || collectionVideosLoading,
                modifier = Modifier.align(Alignment.BottomCenter), onRetry = {
                    when {
                        profileError != null -> if (!profileLoading) profileRetryKey++
                        selectedSection == CreatorSection.SUBMISSIONS -> if (!videosLoading) reloadKey++
                        collectionVideosError != null -> if (!collectionVideosLoading) collectionReloadKey++
                        else -> if (!collectionsLoading) collectionsReloadKey++
                    }
                })
        }
        actionMessage?.let { message ->
            Text(
                text = message,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 22.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE8242B3A))
                    .border(1.dp, BiliPink.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 11.dp),
            )
        }
    }
}

@Composable
private fun CreatorHero(
    profile: CreatorProfile,
    loading: Boolean,
    followBusy: Boolean,
    followFocus: FocusRequester,
    onFollowFocusChanged: (Boolean) -> Unit,
    onToggleFollow: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(BiliPink),
            )
            Spacer(Modifier.width(13.dp))
            Text(
                text = "UP 主主页",
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(15.dp))
            Text(
                text = "UID ${profile.mid}",
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(BiliSurface)
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .border(2.dp, BiliPink.copy(alpha = 0.7f), CircleShape)
                    .background(BiliPink),
                contentAlignment = Alignment.Center,
            ) {
                if (profile.avatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = profile.avatarUrl,
                        contentDescription = profile.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("UP", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(25.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    color = Color.White,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.padding(top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (profile.level > 0) CreatorBadge(text = "LV${profile.level}")
                    if (profile.vipLabel.isNotBlank()) CreatorBadge(text = profile.vipLabel)
                    Text(
                        text = "${profile.videoCount} 个投稿",
                        color = BiliTextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (profile.officialTitle.isNotBlank()) {
                    Text(
                        text = profile.officialTitle,
                        color = BiliPink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    text = profile.signature.ifBlank {
                        if (loading) "正在加载 UP 主资料…" else "这个 UP 主还没有填写个人简介"
                    },
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(28.dp))
            Column(
                modifier = Modifier.width(284.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CreatorStat(
                        value = formatCreatorCount(profile.followingCount),
                        label = "关注",
                        modifier = Modifier.alignBy(FirstBaseline),
                    )
                    CreatorStat(
                        value = formatCreatorCount(profile.followerCount),
                        label = "粉丝",
                        modifier = Modifier.alignBy(FirstBaseline),
                    )
                    CreatorStat(
                        value = formatCreatorCount(profile.likeCount),
                        label = "获赞",
                        modifier = Modifier.alignBy(FirstBaseline),
                    )
                }
                FocusButton(
                    text = when {
                        followBusy -> "处理中…"
                        profile.isFollowing -> "已关注"
                        else -> "+ 关注"
                    },
                    onClick = onToggleFollow,
                    primary = !profile.isFollowing,
                    focusRequester = followFocus,
                    onFocusStateChanged = onFollowFocusChanged,
                )
            }
        }
    }
}

@Composable
private fun CreatorBadge(text: String) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(BiliPink.copy(alpha = 0.18f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

@Composable
private fun CreatorStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(88.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            lineHeight = 28.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            // Explicit baseline spacing accommodates the fallback font used for 万/亿.
            modifier = Modifier.paddingFromBaseline(top = 24.dp, bottom = 12.dp),
        )
        Text(
            label, color = BiliTextSecondary, fontSize = 12.sp, lineHeight = 18.sp,
            maxLines = 1,
            modifier = Modifier.paddingFromBaseline(top = 14.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun CreatorPlayAllButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = "creatorPlayAllScale")
    val background = if (focused) {
        Brush.horizontalGradient(
            listOf(Color(0xFFFF5F8F), Color(0xFFEE6D9D), Color(0xFFD978B7)),
        )
    } else {
        Brush.horizontalGradient(
            listOf(Color(0xFF3B2937), Color(0xFF292638)),
        )
    }
    Box(
        modifier = Modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(
                if (focused) 1.5.dp else 1.dp,
                if (focused) Color.White.copy(alpha = 0.9f) else BiliPink.copy(alpha = 0.5f),
                RoundedCornerShape(14.dp),
            )
            .diagnosticFocus("CreatorProfileScreen:4").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "▶ 播放全部",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CreatorPillButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    compact: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = "creatorPillScale")
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    focused -> Color.White
                    selected -> BiliPink.copy(alpha = 0.22f)
                    else -> Color.White.copy(alpha = 0.07f)
                },
            )
            .border(
                1.dp,
                if (selected) BiliPink else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(10.dp),
            )
            .diagnosticFocus("CreatorProfileScreen:5").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(
                horizontal = if (compact) 14.dp else 20.dp,
                vertical = if (compact) 8.dp else 10.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (focused) Color(0xFF151A26) else if (selected) BiliPink else Color.White,
            fontSize = if (compact) 13.sp else 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CreatorSearchField(
    query: String,
    onQueryChanged: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val textFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .width(330.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.07f))
            .border(
                1.5.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.12f),
                RoundedCornerShape(12.dp),
            )
            .diagnosticFocus("CreatorProfileScreen:6").onFocusChanged { focused = it.hasFocus }
            .clickable { runCatching { textFocus.requestFocus() } }
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⌕", color = BiliTextSecondary, fontSize = 23.sp)
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChanged,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboardController?.hide()
                    onSubmit()
                },
            ),
            modifier = Modifier
                .weight(1f)
                .focusRequester(textFocus)
                .diagnosticFocus("CreatorProfileScreen:7").onFocusChanged { focused = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp && event.key == Key.Enter) {
                        keyboardController?.hide()
                        onSubmit()
                        true
                    } else {
                        false
                    }
                },
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isBlank()) {
                        Text("搜索投稿视频", color = BiliTextSecondary, fontSize = 15.sp)
                    }
                    innerTextField()
                }
            },
        )
    }
}

@Composable
private fun CreatorVideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    VideoCard(video = video, onClick = onClick, modifier = modifier, width = null)
}

@Composable
private fun CreatorCollectionCard(collection: CreatorCollection, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tvCardFocusMotion(focused)
            .diagnosticFocus("CreatorProfileScreen:9").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(11.dp))
                .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(11.dp))
                .background(Color.White.copy(alpha = 0.08f)),
        ) {
            AsyncImage(
                model = collection.coverUrl,
                contentDescription = collection.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))),
            )
            Text(
                text = collection.kind,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(9.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(BiliPink)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Text(
                text = "${collection.videoCount} 个视频",
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = collection.title,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CreatorCollectionHeader(
    collection: CreatorCollection,
    loadedCount: Int,
    totalCount: Int,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(collection.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                text = if (totalCount > 0) {
                    "${collection.kind} · $loadedCount/$totalCount 个视频"
                } else {
                    "${collection.kind} · $loadedCount 个视频"
                },
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
        }
        FocusButton(text = "返回合集列表", onClick = onBack, primary = false)
    }
}

@Composable
private fun CreatorLoadMoreTrigger(
    itemCount: Int,
    loading: Boolean,
    hasMore: Boolean,
    errorMessage: String?,
    onLoadMore: () -> Unit,
) {
    TvLoadMoreState(itemCount, loading, hasMore, errorMessage, onLoadMore)
}

private fun formatCreatorCount(value: Long): String =
    com.bili.tv.ui.components.formatChineseCount(value, trimZeroDecimal = true)
