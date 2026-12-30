package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.activity.compose.BackHandler
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliPlaybackProgressStore
import com.bili.tv.data.PlaybackProfile
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.BiliLogo
import com.bili.tv.ui.components.CoverBadge
import com.bili.tv.ui.components.EngagementActionButton
import com.bili.tv.ui.components.EngagementIcon
import com.bili.tv.ui.components.FavoriteFolderPicker
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.TV_FOCUS_BUTTON_SCALE
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.bili.tv.ui.components.requestFocusConfirmed

/** Kept by the route owner until this back-stack entry is removed. */
class DetailScreenState {
    internal var page: BiliApiClient.PgcDetailPage? = null
    internal var related: List<VideoItem> = emptyList()
    internal var returnTarget: String? = null
    internal var verticalIndex = 0
    internal var verticalOffset = 0
    internal var seriesIndex = 0
    internal var seriesOffset = 0
    internal var relatedIndex = 0
    internal var relatedOffset = 0
    internal var episodeIndex = 0
    internal var episodeOffset = 0
    internal var resume: DetailResumeSelection? = null
    internal var resumeReady = false
    internal var resumeMayBeStale = false
    internal var localCheckpoint: DetailLocalCheckpoint? = null

    internal fun updateResume(selection: DetailResumeSelection) {
        resume = selection
        resumeReady = true
        resumeMayBeStale = false
    }

    /**
     * Records a local playback checkpoint directly from the player so returning to Detail
     * immediately reflects the exact episode and position (including multi-episode switches)
     * and cannot be overwritten by an older cloud heartbeat still in flight.
     */
    internal fun recordPlaybackCheckpoint(
        playedVideo: VideoItem,
        positionMs: Long,
        durationMs: Long,
        finished: Boolean,
        checkpointId: Long,
        authenticated: Boolean,
        recordedAtMs: Long = System.currentTimeMillis(),
    ) {
        val previous = localCheckpoint
        if (previous != null && previous.checkpointId > checkpointId) return
        val normalizedPosition = BiliPlaybackProgressStore.resumablePositionMs(
            positionMs = positionMs,
            durationMs = durationMs,
            finished = finished,
        )
        val matchedEpisode = matchEpisode(page?.episodes.orEmpty(), playedVideo) ?: playedVideo
        val checkpoint = DetailLocalCheckpoint(
            video = matchedEpisode,
            positionMs = normalizedPosition,
            checkpointId = checkpointId,
            pendingReport = authenticated,
            reconcileAfterMs = if (authenticated) 0L else recordedAtMs,
        )
        localCheckpoint = checkpoint
        resume = DetailResumeSelection(matchedEpisode, normalizedPosition)
        resumeReady = true
        resumeMayBeStale = false
    }

    internal fun acknowledgePlaybackReport(
        checkpointId: Long,
        acknowledgedAtMs: Long = System.currentTimeMillis(),
    ) {
        val current = localCheckpoint ?: return
        if (current.checkpointId == checkpointId) {
            localCheckpoint = current.copy(
                pendingReport = false,
                reconcileAfterMs = acknowledgedAtMs + DETAIL_REMOTE_PROPAGATION_GRACE_MS,
            )
        }
    }

    internal fun markReturningFromPlayback() {
        if (localCheckpoint == null) {
            resumeMayBeStale = true
            resumeReady = false
        }
    }

    internal fun hydrateResumeFromLocal(
        latestLocal: BiliPlaybackProgressStore.ResumeEntry?,
    ): DetailResumeSelection? {
        resumeMayBeStale = false
        if (latestLocal != null && latestLocal.positionMs > 0L) {
            val selection = DetailResumeSelection(latestLocal.video, latestLocal.positionMs)
            resume = selection
            resumeReady = true
            return selection
        }
        resume = null
        resumeReady = false
        return null
    }

    internal fun reconcileRemoteResume(
        episodes: List<VideoItem>,
        remoteSelection: DetailResumeSelection,
        fetchedAtMs: Long = System.currentTimeMillis(),
    ): DetailResumeSelection {
        val checkpoint = localCheckpoint
        val keepLocalCheckpoint = checkpoint != null &&
            (checkpoint.pendingReport || fetchedAtMs < checkpoint.reconcileAfterMs)
        val resolved = if (keepLocalCheckpoint) {
            val canonicalEpisode = matchEpisode(episodes, checkpoint!!.video) ?: checkpoint.video
            val normalized = BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = checkpoint.positionMs,
                durationMs = canonicalEpisode.durationSeconds * 1000L,
            )
            DetailResumeSelection(canonicalEpisode, normalized)
        } else {
            localCheckpoint = null
            remoteSelection
        }
        updateResume(resolved)
        return resolved
    }

    internal fun authoritativePlayPositionMs(): Long? =
        resume?.positionMs?.takeIf { resumeReady }

    internal fun invalidateResumeForPlayback() {
        resumeReady = false
        resumeMayBeStale = true
    }

    private fun matchEpisode(episodes: List<VideoItem>, target: VideoItem): VideoItem? {
        if (episodes.isEmpty()) return null
        return episodes.firstOrNull { candidate ->
            (target.epId > 0L && candidate.epId == target.epId) ||
                (target.cid > 0L && candidate.cid == target.cid) ||
                candidate.id == target.id
        }
    }

    private companion object {
        const val DETAIL_REMOTE_PROPAGATION_GRACE_MS = 1_500L
    }

    internal fun cachePageForSeriesRefresh(fresh: BiliApiClient.PgcDetailPage): BiliApiClient.PgcDetailPage {
        val previousSeries = page?.series
        // As with recommendations, keep the displayed shelf until its background work completes.
        page = fresh.copy(series = previousSeries ?: fresh.series)
        val previousById = previousSeries.orEmpty().associateBy { it.id }
        return fresh.copy(series = fresh.series.map { item ->
            val previous = previousById[item.id] ?: return@map item
            val subtitle = item.officialSubtitle.ifBlank { previous.officialSubtitle }
            item.copy(
                danmaku = item.danmaku.ifBlank { previous.danmaku },
                rating = item.rating.ifBlank { previous.rating },
                officialSubtitle = subtitle,
                subtitle = subtitle.ifBlank { item.subtitle },
                description = subtitle.ifBlank { item.description },
            )
        })
    }

    internal fun prepareReturn(
        target: String,
        detail: LazyListState,
        series: LazyListState,
        related: LazyListState,
        episodes: LazyListState = LazyListState(),
    ) {
        returnTarget = target
        verticalIndex = detail.firstVisibleItemIndex
        verticalOffset = detail.firstVisibleItemScrollOffset
        seriesIndex = series.firstVisibleItemIndex
        seriesOffset = series.firstVisibleItemScrollOffset
        relatedIndex = related.firstVisibleItemIndex
        relatedOffset = related.firstVisibleItemScrollOffset
        episodeIndex = episodes.firstVisibleItemIndex
        episodeOffset = episodes.firstVisibleItemScrollOffset
    }
}

@Composable
internal fun DetailScreen(
    video: VideoItem,
    onBack: () -> Unit,
    onPlay: (VideoItem, authoritativePositionMs: Long?) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onFollowChanged: (VideoItem, Boolean) -> Unit = { _, _ -> },
    profile: PlaybackProfile = PlaybackProfile.Guest,
    state: DetailScreenState = remember(video.id, profile.storageId) { DetailScreenState() },
    onFavoriteChanged: (VideoItem, Set<Long>, Set<Long>) -> Unit = { _, _, _ -> },
    watchLaterRepository: com.bili.tv.data.WatchLaterRepository? = null,
    sessionRevision: Int = 0,
) {
    val playFocus = remember { FocusRequester() }
    val firstShelfFocus = remember(video.id) { FocusRequester() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val authStore = remember(context) { BiliAuthStore(context) }
    val progressStore = remember(context, profile.storageId) {
        BiliPlaybackProgressStore(context, profile)
    }
    val scope = rememberCoroutineScope()
    val watchLater = watchLaterRepository ?: remember { com.bili.tv.data.WatchLaterRepository() }
    watchLater.startSession(sessionRevision, authStore.cookie)
    val watchLaterSnapshot by watchLater.snapshot.collectAsState()
    LaunchedEffect(video.id, profile.storageId, sessionRevision) {
        if (!video.isPgc && video.seasonId == 0L && authStore.isLoggedIn) {
            watchLater.refresh(sessionRevision, authStore.cookie)
        }
    }
    // Keep coordinates across routes, never live LazyListState/pinned-item handles. Those
    // belong to one composition and can double-release when a focused child is disposed.
    val detailListState = remember(state) { LazyListState(state.verticalIndex, state.verticalOffset) }
    val seriesListState = remember(state) { LazyListState(state.seriesIndex, state.seriesOffset) }
    val returning = remember(state) { state.returnTarget != null }
    val cachedPage = remember(state) { state.page }
    var loadedPage by remember(state, profile.storageId) { mutableStateOf<BiliApiClient.PgcDetailPage?>(null) }
    // Restore only coordinates owned by this route; never retain a live LazyListState across pages.
    val episodeListState = remember(state) { LazyListState(state.episodeIndex, state.episodeOffset) }
    // 推荐横向列表也必须按详情身份隔离；否则 Route.Detail -> Route.Detail 时会复用上一个
    // 详情页的横向偏移，导致从“更多推荐”进入新详情后不是从最左侧开始。
    val relatedListState = remember(state) { LazyListState(state.relatedIndex, state.relatedOffset) }
    var displayVideo by remember(state) { mutableStateOf(cachedPage?.video ?: video) }
    var episodes by remember(state) { mutableStateOf(cachedPage?.episodes.orEmpty()) }
    var series by remember(state) { mutableStateOf(cachedPage?.series.orEmpty()) }
    var relatedVideos by remember(state) { mutableStateOf(state.related) }
    var stats by remember(state) { mutableStateOf(cachedPage?.stats ?: BiliApiClient.PgcDetailStats(views = video.views)) }
    var resumeVideo by remember(state) { mutableStateOf(state.resume?.video) }
    var resumePositionMs by remember(state) { mutableLongStateOf(state.resume?.positionMs ?: 0L) }
    var actionBusy by remember(video.id) { mutableStateOf<DetailAction?>(null) }
    var engagementState by remember(video.id) { mutableStateOf(BiliApiClient.VideoEngagementState()) }
    var isFollowing by remember(state) { mutableStateOf(cachedPage?.isFollowing ?: false) }
    var actionMessage by remember(video.id) { mutableStateOf<String?>(null) }
    var favoriteFolders by remember(video.id) {
        mutableStateOf<List<BiliApiClient.FavoriteFolderOption>>(emptyList())
    }
    var selectedFavoriteFolderIds by remember(video.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var favoriteLoading by remember(video.id) { mutableStateOf(false) }
    var favoriteRetryKey by remember(video.id) { mutableIntStateOf(0) }
    var favoriteError by remember(video.id) { mutableStateOf<String?>(null) }
    var showFavoriteDialog by remember(video.id) { mutableStateOf(false) }
    var showFullDescription by remember(video.id) { mutableStateOf(false) }
    var officialCardSubtitle by remember(video.id) {
        mutableStateOf(
            if (video.isPgc || video.seasonId > 0L) {
                video.officialSubtitle.trim()
            } else {
                video.description.trim()
            },
        )
    }

    LaunchedEffect(video.id, profile.storageId) {
        if (!returning) {
            detailListState.scrollToItem(0)
            withFrameNanos { }
            runCatching { playFocus.requestFocus() }
        }
        if (state.resumeMayBeStale) {
            val localCandidates = buildList {
                addAll(episodes)
                state.resume?.video?.let(::add)
                add(displayVideo)
            }.distinctBy { item ->
                item.epId.takeIf { it > 0L } ?: item.cid.takeIf { it > 0L } ?: item.id
            }
            val latestLocal = withContext(Dispatchers.IO) {
                progressStore.latestResume(localCandidates)
            }
            val hydrated = state.hydrateResumeFromLocal(latestLocal)
            resumeVideo = hydrated?.video
            resumePositionMs = hydrated?.positionMs ?: 0L
        }
        try {
            val page = BiliApiClient.pgcDetailPage(video, authStore.cookie)
            val freshEpisodes = page.episodes.distinctBy { item -> item.epId.takeIf { it > 0 } ?: item.id }
            val localResume = withContext(Dispatchers.IO) { progressStore.latestResume(page.episodes) }
            val serverResumePosition = freshEpisodes.firstOrNull { item -> item.epId == page.resumeEpId }?.let { item ->
                BiliPlaybackProgressStore.resumablePositionMs(
                    positionMs = page.resumePositionMs,
                    durationMs = item.durationSeconds * 1000L,
                )
            } ?: 0L
            val resumeSelection = selectDetailResume(
                episodes = freshEpisodes,
                localResumeVideo = localResume?.video,
                localResumePositionMs = localResume?.positionMs ?: 0L,
                serverResumeEpId = page.resumeEpId,
                serverResumePositionMs = serverResumePosition,
                fallbackVideo = page.video,
            )
            val selectedResumeVideo = resumeSelection.video
            var selectedResumePosition = resumeSelection.positionMs
            if (freshEpisodes.size == 1 && authStore.cookie.isNotBlank()) {
                val remotePosition = try {
                    BiliApiClient.playbackProgress(selectedResumeVideo, authStore.cookie)?.times(1000L)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    null
                }
                // The server response is authoritative even when the user seeked backwards on
                // another device. A larger number is not automatically newer than a smaller one.
                if (remotePosition != null) selectedResumePosition = remotePosition
            }
            val resolvedPosition = BiliPlaybackProgressStore.resumablePositionMs(
                positionMs = selectedResumePosition,
                durationMs = selectedResumeVideo.durationSeconds * 1000L,
            )
            // Publish episodes and their resolved resume together, with no suspension in between.
            // A recreated parent starts from this snapshot while remote progress refreshes.
            val refreshedPage = state.cachePageForSeriesRefresh(page)
            val publishedResume = state.reconcileRemoteResume(
                episodes = freshEpisodes,
                remoteSelection = DetailResumeSelection(selectedResumeVideo, resolvedPosition),
            )
            displayVideo = page.video
            if (video.isPgc || video.seasonId > 0L) {
                officialCardSubtitle = page.video.officialSubtitle
                    .trim()
                    .ifBlank { video.officialSubtitle.trim() }
            }
            episodes = freshEpisodes
            series = state.page?.series.orEmpty()
            stats = page.stats
            isFollowing = page.isFollowing
            resumeVideo = publishedResume.video
            resumePositionMs = publishedResume.positionMs
            loadedPage = refreshedPage
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // Keep the source item visible when the detail API is temporarily unavailable.
        }
    }

    // Publish the playable page first. These independent shelves can load afterwards, and are
    // cancelled when leaving this detail/account. Keep their cache updates separate from resume.
    LaunchedEffect(state, loadedPage) {
        val page = loadedPage ?: return@LaunchedEffect
        val enriched = BiliApiClient.enrichPgcSeriesRatings(page.series, authStore.cookie, page.video.seasonId)
        series = enriched
        state.page = state.page?.copy(series = enriched)
    }
    LaunchedEffect(state, loadedPage) {
        val page = loadedPage ?: return@LaunchedEffect
        relatedVideos = try {
            BiliApiClient.related(page.video, authStore.cookie).take(12)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            emptyList()
        }
        state.related = relatedVideos
    }

    val playableVideo = resumeVideo ?: episodes.firstOrNull() ?: displayVideo
    // 方案一：不加区间栏、不改变布局，保留现有横向选集。目标为当前 selected resume 集
    // （优先稳定 epId，必要时退回 id），无目标/目标缺失则第一集。
    val episodeTargetIndex = detailEpisodeTargetIndex(episodes, resumeVideo)
    val showFollowAction = displayVideo.seasonId > 0L
    val otherSeries = series.filterNot { item -> item.seasonId == displayVideo.seasonId }
    // Lazy content may recompose before the parent after a background response. Capture cards
    // and their handles together; never read a newer mutable list against an older focus map.
    val shelfFocusRegistry = remember(state) { DetailShelfFocusRegistry() }
    val seriesShelfItems = shelfFocusRegistry.snapshot("series", otherSeries)
    val relatedShelfItems = shelfFocusRegistry.snapshot("related", relatedVideos)
    val shelfRequesters = (seriesShelfItems + relatedShelfItems).associate { it.key to it.focusRequester }
    var focusedShelf by remember(state) { mutableStateOf<String?>(null) }
    LaunchedEffect(state, shelfRequesters) {
        val target = state.returnTarget ?: return@LaunchedEffect
        val requester = shelfRequesters[target] ?: return@LaunchedEffect
        detailListState.scrollToItem(state.verticalIndex, state.verticalOffset)
        withFrameNanos { }
        if (requestFocusConfirmed(requester, isFocused = { focusedShelf == target })) {
            state.returnTarget = null
        }
    }
    val playLabel = detailPlayLabel(
        episode = playableVideo,
        episodeCount = episodes.size,
        hasProgress = resumePositionMs > 0L,
    )
    val progressFraction = if (resumePositionMs > 0L && playableVideo.durationSeconds > 0L) {
        (resumePositionMs.toFloat() / (playableVideo.durationSeconds * 1000L)).coerceIn(0f, 1f)
    } else {
        0f
    }

    // 选集无动画定位到目标索引（scrollToItem，绝不用 animateScrollToItem）：目标集一进入
    // 视口即位于正确位置，firstShelfFocus 挂到目标集后从顶部向下进入选集直接聚焦目标集。
    // 键含 video.id / episodeListState / episodes.size：切换两个目标索引相同的详情时（如都
    // 定位第 0 集），新视频的 episodeListState 也必须重新执行定位，而不是因索引未变而跳过。
    LaunchedEffect(video.id, episodeListState, episodeTargetIndex, episodes.size) {
        if (!returning && episodes.size > 1) {
            episodeListState.scrollToItem(episodeTargetIndex)
        }
    }

    LaunchedEffect(video.id, relatedListState) {
        if (!returning) relatedListState.scrollToItem(0)
    }

    LaunchedEffect(playableVideo.aid, authStore.cookie) {
        engagementState = runCatching {
            BiliApiClient.videoEngagementState(playableVideo, authStore.cookie)
        }.getOrDefault(BiliApiClient.VideoEngagementState())
    }

    LaunchedEffect(showFavoriteDialog, playableVideo.aid, favoriteRetryKey) {
        if (!showFavoriteDialog) return@LaunchedEffect
        favoriteLoading = true
        try {
        runCatching {
            BiliApiClient.favoriteFolderOptions(playableVideo, authStore.cookie)
        }.onSuccess { options ->
            favoriteError = null
            favoriteFolders = options
            selectedFavoriteFolderIds = options
                .filter(BiliApiClient.FavoriteFolderOption::selected)
                .mapTo(linkedSetOf(), BiliApiClient.FavoriteFolderOption::id)
            engagementState = engagementState.copy(favoriteFolderIds = selectedFavoriteFolderIds)
        }.onFailure { error ->
            if (error is CancellationException) throw error
            favoriteError = error.message ?: "收藏夹加载失败"
        }
        } finally {
            favoriteLoading = false
        }
    }

    LaunchedEffect(actionMessage) {
        if (actionMessage != null) {
            delay(3_000)
            actionMessage = null
        }
    }

    fun performAction(action: DetailAction) {
        if (actionBusy != null) return
        if (action == DetailAction.FAVORITE) {
            showFavoriteDialog = true
            return
        }
        actionBusy = action
        val nextLiked = !engagementState.liked
        val nextFollowing = !isFollowing
        val operationCookie = authStore.cookie
        scope.launch {
            val result = runCatching {
                when (action) {
                    DetailAction.FOLLOW -> BiliApiClient.setPgcFollowing(
                        seasonId = displayVideo.seasonId,
                        cookie = operationCookie,
                        following = nextFollowing,
                        seasonType = displayVideo.seasonType,
                    )
                    DetailAction.LIKE -> BiliApiClient.likeVideo(playableVideo, operationCookie, nextLiked)
                    DetailAction.COIN -> BiliApiClient.coinVideo(playableVideo, operationCookie)
                    DetailAction.FAVORITE -> error("收藏操作应通过收藏夹选择器完成")
                    DetailAction.WATCH_LATER -> {
                        if (!watchLater.snapshot.value.loaded || watchLater.snapshot.value.error != null) {
                            watchLater.refresh(sessionRevision, operationCookie, force = true)
                            watchLater.snapshot.value.error?.let { error(it) }
                        }
                        val added = watchLater.snapshot.value.resources.none { it.key == playableVideo.aid.toString() }
                        watchLater.set(playableVideo, sessionRevision, operationCookie, added)
                    }
                }
            }
            result.onSuccess { message ->
                currentCoroutineContext().ensureActive()
                if (authStore.cookie != operationCookie) return@launch
                engagementState = when (action) {
                    DetailAction.FOLLOW -> engagementState
                    DetailAction.LIKE -> engagementState.copy(liked = nextLiked)
                    DetailAction.COIN -> engagementState.copy(coinCount = maxOf(1, engagementState.coinCount))
                    DetailAction.FAVORITE, DetailAction.WATCH_LATER -> engagementState
                }
                if (action == DetailAction.FOLLOW) {
                    isFollowing = nextFollowing
                    // Keep the season poster for Mine while giving Home's official-style rail the
                    // current episode's landscape artwork when the detail payload provides it.
                    val followedCard = displayVideo.copy(
                        landscapeCoverUrl = playableVideo.coverUrl.ifBlank {
                            displayVideo.landscapeCoverUrl
                        },
                    )
                    onFollowChanged(followedCard, nextFollowing)
                }
                actionMessage = message
            }.onFailure { error ->
                if (error is CancellationException) throw error
                actionMessage = error.message ?: "操作失败，请稍后重试"
            }
            actionBusy = null
        }
    }

    fun saveFavoriteFolders() {
        if (actionBusy != null) return
        actionBusy = DetailAction.FAVORITE
        val previousFolderIds = favoriteFolders
            .filter(BiliApiClient.FavoriteFolderOption::selected)
            .mapTo(linkedSetOf(), BiliApiClient.FavoriteFolderOption::id)
        val operationCookie = authStore.cookie
        scope.launch {
            runCatching {
                BiliApiClient.updateFavoriteFolders(
                    video = playableVideo,
                    cookie = operationCookie,
                    previousFolderIds = previousFolderIds,
                    selectedFolderIds = selectedFavoriteFolderIds,
                )
            }.onSuccess { message ->
                currentCoroutineContext().ensureActive()
                if (authStore.cookie != operationCookie) return@launch
                engagementState = engagementState.copy(favoriteFolderIds = selectedFavoriteFolderIds)
                favoriteFolders = favoriteFolders.map { folder ->
                    folder.copy(selected = folder.id in selectedFavoriteFolderIds)
                }
                showFavoriteDialog = false
                onFavoriteChanged(playableVideo, previousFolderIds, selectedFavoriteFolderIds)
                actionMessage = message
            }.onFailure { error ->
                if (error is CancellationException) throw error
                favoriteError = error.message ?: "收藏操作失败，请稍后重试"
            }
            actionBusy = null
        }
    }

    BackHandler(enabled = !showFullDescription && !showFavoriteDialog) {
        // Release the focused item's pin while its nested lazy containers are still alive.
        // Disposing a focused nested list first can double-release its parent pin on Compose 1.7.
        focusManager.clearFocus(force = true)
        onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BiliBackground),
    ) {
        DetailBackdrop(displayVideo)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = detailListState,
            contentPadding = if (LocalCompactUi.current) {
                PaddingValues(horizontal = 24.dp, vertical = 20.dp)
            } else {
                PaddingValues(start = 64.dp, top = 26.dp, end = 64.dp, bottom = 60.dp)
            },
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item(key = "headerHero") {
                Column {
                    DetailHeader(displayVideo)
                    Spacer(Modifier.height(18.dp))
                    DetailHero(
                        video = displayVideo,
                        stats = stats,
                        headerSubtitle = officialCardSubtitle,
                        playLabel = playLabel,
                        progress = progressFraction,
                        playFocus = playFocus,
                        firstShelfFocus = firstShelfFocus.takeIf {
                            episodes.size > 1 || otherSeries.isNotEmpty() || relatedVideos.isNotEmpty()
                        },
                        actionBusy = actionBusy,
                        engagementState = engagementState,
                        showFollowAction = showFollowAction,
                        isFollowing = isFollowing,
                        inWatchLater = watchLaterSnapshot.resources.any { it.key == playableVideo.aid.toString() },
                        watchLaterLoading = watchLaterSnapshot.loading,
                        onPlay = { onPlay(playableVideo, state.authoritativePlayPositionMs()) },
                        onOpenDescription = { showFullDescription = true },
                        onAction = ::performAction,
                    )
                }
            }
            if (episodes.size > 1) {
                item(key = "episodes") {
                    DetailShelf(
                        title = "选集 · 共 ${episodes.size} 集",
                        listState = episodeListState,
                        rowHeight = 112.dp,
                    ) {
                        itemsIndexed(
                            items = episodes,
                            key = { _, item -> item.epId.takeIf { it > 0 } ?: item.id },
                        ) { index, episode ->
                            EpisodeButton(
                                episode = episode,
                                number = index + 1,
                                selected = episode == episodes.getOrNull(episodeTargetIndex),
                                modifier = if (episode == episodes.getOrNull(episodeTargetIndex)) {
                                    Modifier.focusRequester(firstShelfFocus)
                                } else {
                                    Modifier
                                },
                                progress = episodeProgress(
                                    episode = episode,
                                    resumeVideo = playableVideo,
                                    resumePositionMs = resumePositionMs,
                                    progressStore = progressStore,
                                ),
                                onClick = {
                                    state.invalidateResumeForPlayback()
                                    onPlay(episode, null)
                                },
                            )
                        }
                    }
                }
            }
            if (otherSeries.isNotEmpty()) {
                item(key = "series") {
                    DetailShelf(title = "系列 · 共 ${series.size} 部", listState = seriesListState, rowHeight = 224.dp) {
                        items(seriesShelfItems, key = { it.key }) { shelfItem ->
                            val item = shelfItem.video
                            VideoCard(
                                video = item,
                                onClick = {
                                    state.prepareReturn("series:${item.id}", detailListState, seriesListState, relatedListState, episodeListState)
                                    focusManager.clearFocus(force = true)
                                    onOpenVideo(item)
                                },
                                modifier = (if (episodes.size <= 1 && item == otherSeries.firstOrNull()) {
                                    Modifier.focusRequester(firstShelfFocus)
                                } else {
                                    Modifier
                                }).focusRequester(shelfItem.focusRequester)
                                    .onFocusChanged { if (it.isFocused) focusedShelf = "series:${item.id}" },
                                width = 218.dp,
                                imageUrl = detailShelfImageUrl(item),
                                coverCornerText = detailSeriesRatingText(item),
                            )
                        }
                    }
                }
            }
            if (relatedShelfItems.isNotEmpty()) {
                item(key = "recommendations") {
                    DetailShelf(
                        title = "更多推荐",
                        listState = relatedListState,
                        rowHeight = 224.dp,
                    ) {
                        items(relatedShelfItems, key = { it.key }) { shelfItem ->
                            val item = shelfItem.video
                            VideoCard(
                                video = item,
                                onClick = {
                                    state.prepareReturn("related:${item.id}", detailListState, seriesListState, relatedListState, episodeListState)
                                    focusManager.clearFocus(force = true)
                                    onOpenVideo(item)
                                },
                                modifier = (if (
                                    episodes.size <= 1 &&
                                    otherSeries.isEmpty() &&
                                    shelfItem == relatedShelfItems.firstOrNull()
                                ) {
                                    Modifier.focusRequester(firstShelfFocus)
                                } else {
                                    Modifier
                                }).focusRequester(shelfItem.focusRequester)
                                    .onFocusChanged { if (it.isFocused) focusedShelf = "related:${item.id}" },
                                width = 218.dp,
                                imageUrl = detailShelfImageUrl(item),
                            )
                        }
                    }
                }
            }
        }
        if (showFullDescription) {
            FullDescriptionDialog(
                title = displayVideo.title,
                description = displayVideo.description.ifBlank { "这部作品暂时没有简介。" },
                onDismiss = { showFullDescription = false },
            )
        }
        if (showFavoriteDialog) {
            FavoriteFolderDialog(
                folders = favoriteFolders,
                selectedFolderIds = selectedFavoriteFolderIds,
                loading = favoriteLoading,
                saving = actionBusy == DetailAction.FAVORITE,
                error = favoriteError,
                onRetry = { if (!favoriteLoading) favoriteRetryKey++ },
                onToggle = { folderId ->
                    selectedFavoriteFolderIds = if (folderId in selectedFavoriteFolderIds) {
                        selectedFavoriteFolderIds - folderId
                    } else {
                        selectedFavoriteFolderIds + folderId
                    }
                },
                onConfirm = ::saveFavoriteFolders,
                onDismiss = { if (actionBusy == null) showFavoriteDialog = false },
            )
        }
        if (actionMessage != null) {
            Text(
                text = actionMessage.orEmpty(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.52f),
                                Color.Black.copy(alpha = 0.8f),
                            ),
                        ),
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

internal data class DetailResumeSelection(
    val video: VideoItem,
    val positionMs: Long,
)

internal data class DetailLocalCheckpoint(
    val video: VideoItem,
    val positionMs: Long,
    val checkpointId: Long,
    val pendingReport: Boolean = true,
    val reconcileAfterMs: Long = 0L,
)

/**
 * Selects the episode shown by the detail-page play button.
 *
 * A valid account resume episode and its position are authoritative because they include seeking
 * and playback from phones and other devices. The TV-local record is only a fallback when the
 * server has no matching episode.
 */
internal fun selectDetailResume(
    episodes: List<VideoItem>,
    localResumeVideo: VideoItem?,
    localResumePositionMs: Long,
    serverResumeEpId: Long,
    serverResumePositionMs: Long,
    fallbackVideo: VideoItem,
): DetailResumeSelection {
    val serverResumeVideo = episodes.firstOrNull { item ->
        serverResumeEpId > 0L && item.epId == serverResumeEpId
    }
    return when {
        serverResumeVideo != null -> DetailResumeSelection(
            video = serverResumeVideo,
            positionMs = serverResumePositionMs,
        )
        localResumeVideo != null -> DetailResumeSelection(
            video = localResumeVideo,
            positionMs = localResumePositionMs,
        )
        else -> DetailResumeSelection(
            video = episodes.firstOrNull() ?: fallbackVideo,
            positionMs = 0L,
        )
    }
}

@Composable
private fun DetailBackdrop(video: VideoItem) {
    val backdropUrl = video.landscapeCoverUrl.ifBlank { video.coverUrl }

    Box(modifier = Modifier.fillMaxSize()) {
        if (backdropUrl.isNotBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            BiliBackground.copy(alpha = 0.99f),
                            BiliBackground.copy(alpha = 0.91f),
                            Color(video.accentStart).copy(alpha = 0.28f),
                            Color(video.accentEnd).copy(alpha = 0.18f),
                        ),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.12f),
                            Color.Transparent,
                            BiliBackground.copy(alpha = 0.94f),
                            BiliBackground,
                        ),
                    ),
                ),
        )
    }
}

@Composable
private fun DetailHeader(video: VideoItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BiliLogo(compact = true)
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.verticalGradient(listOf(BiliPink, Color(video.accentEnd))),
                ),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "作品详情",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(10.dp))
        if (video.category.isNotBlank()) {
            Text(
                text = video.category,
                color = BiliTextSecondary.copy(alpha = 0.82f),
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DetailHero(
    video: VideoItem,
    stats: BiliApiClient.PgcDetailStats,
    headerSubtitle: String,
    playLabel: String,
    progress: Float,
    playFocus: FocusRequester,
    firstShelfFocus: FocusRequester?,
    actionBusy: DetailAction?,
    engagementState: BiliApiClient.VideoEngagementState,
    showFollowAction: Boolean,
    isFollowing: Boolean,
    inWatchLater: Boolean,
    watchLaterLoading: Boolean,
    onPlay: () -> Unit,
    onOpenDescription: () -> Unit,
    onAction: (DetailAction) -> Unit,
) {
    if (LocalCompactUi.current) {
        CompactDetailHero(
            video = video, stats = stats, headerSubtitle = headerSubtitle,
            playLabel = playLabel, progress = progress, playFocus = playFocus,
            actionBusy = actionBusy, engagementState = engagementState,
            showFollowAction = showFollowAction, isFollowing = isFollowing,
            inWatchLater = inWatchLater, watchLaterLoading = watchLaterLoading,
            onPlay = onPlay, onOpenDescription = onOpenDescription, onAction = onAction,
        )
        return
    }
    var actionIndex by remember { mutableIntStateOf(0) }
    var controlsFocused by remember { mutableStateOf(false) }
    var descriptionSelected by remember { mutableStateOf(false) }
    val likeIndex = if (showFollowAction) 2 else 1
    val coinIndex = likeIndex + 1
    val favoriteIndex = coinIndex + 1
    val lastActionIndex = if (showFollowAction) favoriteIndex else favoriteIndex + 1

    LaunchedEffect(showFollowAction) {
        actionIndex = actionIndex.coerceAtMost(lastActionIndex)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(434.dp),
    ) {
        val posterWidth = (maxWidth * 0.31f).coerceIn(180.dp, 292.dp)
        // The stage intentionally starts behind the poster: it makes the artwork feel like part of
        // one cinematic composition instead of two unrelated columns.
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.88f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(30.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            Color(0xFF11182B).copy(alpha = 0.5f),
                            Color(0xFF0A1020).copy(alpha = 0.84f),
                        ),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(30.dp)),
        )
        PosterArtwork(
            video = video,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 6.dp)
                .width(posterWidth)
                .height(posterWidth * (428f / 292f)),
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxSize()
                .padding(start = posterWidth + 42.dp, top = 22.dp, end = 26.dp, bottom = 14.dp)
                .focusRequester(playFocus)
                .diagnosticFocus("DetailScreen:2").onFocusChanged { controlsFocused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> {
                            descriptionSelected = true
                            true
                        }

                        Key.DirectionDown -> {
                            if (descriptionSelected) {
                                descriptionSelected = false
                                true
                            } else if (firstShelfFocus != null) {
                                try {
                                    firstShelfFocus.requestFocus()
                                    true
                                } catch (_: IllegalStateException) {
                                    false
                                }
                            } else {
                                false
                            }
                        }

                        Key.DirectionLeft -> {
                            if (!descriptionSelected) {
                                actionIndex = (actionIndex - 1).coerceAtLeast(0)
                            }
                            true
                        }

                        Key.DirectionRight -> {
                            if (!descriptionSelected) {
                                actionIndex = (actionIndex + 1).coerceAtMost(lastActionIndex)
                            }
                            true
                        }

                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            if (descriptionSelected) {
                                onOpenDescription()
                            } else {
                                when (actionIndex) {
                                    0 -> onPlay()
                                    1 -> if (showFollowAction) {
                                        onAction(DetailAction.FOLLOW)
                                    } else {
                                        onAction(DetailAction.LIKE)
                                    }
                                    2 -> if (showFollowAction) {
                                        onAction(DetailAction.LIKE)
                                    } else {
                                        onAction(DetailAction.COIN)
                                    }
                                    3 -> if (showFollowAction) {
                                        onAction(DetailAction.COIN)
                                    } else {
                                        onAction(DetailAction.FAVORITE)
                                    }
                                    else -> if (actionIndex == lastActionIndex && !showFollowAction) {
                                        onAction(DetailAction.WATCH_LATER)
                                    } else onAction(DetailAction.FAVORITE)
                                }
                            }
                            true
                        }

                        else -> false
                    }
                }
                .focusable(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (video.badge.isNotBlank()) {
                    CoverBadge(text = video.badge, large = false)
                }
                Text(
                    text = video.category.ifBlank { "影视作品" },
                    color = BiliPink.copy(alpha = 0.95f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.4f)),
                )
                Text(
                    text = "BILI CINEMA",
                    color = BiliTextSecondary.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (headerSubtitle.isNotBlank() && headerSubtitle != video.title) {
                    Text(
                        text = headerSubtitle,
                        color = BiliTextSecondary.copy(alpha = 0.86f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(9.dp))
            Text(
                text = video.title,
                color = Color.White,
                fontSize = 42.sp,
                lineHeight = 48.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(11.dp))
            DetailMetaRow(video, stats)
            Spacer(Modifier.height(10.dp))
            DescriptionPreview(
                description = video.description.ifBlank { "这部作品暂时没有简介。" },
                onClick = onOpenDescription,
                visualFocused = controlsFocused && descriptionSelected,
            )
            Spacer(Modifier.weight(1f))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compactActions = maxWidth < 560.dp
                val engagementWidth = if (compactActions) 48.dp else 64.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFF1B1326).copy(alpha = 0.96f),
                                    Color(0xFF0A1220).copy(alpha = 0.9f),
                                ),
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compactActions) 6.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryPlayButton(
                        text = playLabel,
                        progress = progress,
                        visualFocused = controlsFocused && !descriptionSelected && actionIndex == 0,
                        canFocus = false,
                        compact = compactActions,
                        modifier = Modifier.weight(1f),
                        onClick = { actionIndex = 0; onPlay() },
                    )
                    if (showFollowAction) {
                        FollowActionButton(
                            following = isFollowing,
                            followLabel = pgcFollowLabel(video.seasonType),
                            busy = actionBusy == DetailAction.FOLLOW,
                            visualFocused = controlsFocused && !descriptionSelected && actionIndex == 1,
                            canFocus = false,
                            modifier = Modifier.width(if (compactActions) 88.dp else 104.dp),
                            onClick = {
                                actionIndex = 1
                                onAction(DetailAction.FOLLOW)
                            },
                        )
                    }
                    EngagementActionButton(
                        icon = EngagementIcon.LIKE,
                        value = stats.likes,
                        label = if (engagementState.liked) "已点赞" else "点赞",
                        busy = actionBusy == DetailAction.LIKE,
                        activated = engagementState.liked,
                        visualFocused = controlsFocused && !descriptionSelected && actionIndex == likeIndex,
                        canFocus = false,
                        modifier = Modifier.width(engagementWidth),
                        compact = compactActions,
                        onClick = {
                            actionIndex = likeIndex
                            onAction(DetailAction.LIKE)
                        },
                    )
                    EngagementActionButton(
                        icon = EngagementIcon.COIN,
                        value = stats.coins,
                        label = if (engagementState.coinCount > 0) "已投币" else "投币",
                        busy = actionBusy == DetailAction.COIN,
                        activated = engagementState.coinCount > 0,
                        visualFocused = controlsFocused && !descriptionSelected && actionIndex == coinIndex,
                        canFocus = false,
                        modifier = Modifier.width(engagementWidth),
                        compact = compactActions,
                        onClick = {
                            actionIndex = coinIndex
                            onAction(DetailAction.COIN)
                        },
                    )
                    EngagementActionButton(
                        icon = EngagementIcon.FAVORITE,
                        value = stats.favorites,
                        label = if (engagementState.favorited) "已收藏" else "收藏",
                        busy = actionBusy == DetailAction.FAVORITE,
                        activated = engagementState.favorited,
                        visualFocused = controlsFocused && !descriptionSelected && actionIndex == favoriteIndex,
                        canFocus = false,
                        modifier = Modifier.width(engagementWidth),
                        compact = compactActions,
                        onClick = {
                            actionIndex = favoriteIndex
                            onAction(DetailAction.FAVORITE)
                        },
                    )
                    if (!showFollowAction) {
                        WatchLaterActionButton(inWatchLater, watchLaterLoading || actionBusy == DetailAction.WATCH_LATER,
                            controlsFocused && !descriptionSelected && actionIndex == lastActionIndex, false,
                            modifier = Modifier.width(if (compactActions) 104.dp else 144.dp),
                            onClick = { actionIndex = lastActionIndex; onAction(DetailAction.WATCH_LATER) })
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CompactDetailHero(
    video: VideoItem,
    stats: BiliApiClient.PgcDetailStats,
    headerSubtitle: String,
    playLabel: String,
    progress: Float,
    playFocus: FocusRequester,
    actionBusy: DetailAction?,
    engagementState: BiliApiClient.VideoEngagementState,
    showFollowAction: Boolean,
    isFollowing: Boolean,
    inWatchLater: Boolean,
    watchLaterLoading: Boolean,
    onPlay: () -> Unit,
    onOpenDescription: () -> Unit,
    onAction: (DetailAction) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val posterWidth = (maxWidth * 0.24f).coerceIn(120.dp, 220.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Top,
        ) {
            PosterArtwork(video, Modifier.width(posterWidth).height(posterWidth * (428f / 292f)))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (video.badge.isNotBlank()) CoverBadge(video.badge, large = false)
                    Text(
                        text = headerSubtitle.ifBlank { video.category },
                        color = BiliTextSecondary, fontSize = 13.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = video.title, color = Color.White, fontSize = 32.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DetailMetaChip(video.category.ifBlank { "影视" }, highlighted = true)
                    if (stats.releaseText.isNotBlank()) DetailMetaChip(stats.releaseText)
                    CompactStat(CompactStatIcon.PLAY, stats.views.ifBlank { video.views })
                    CompactStat(CompactStatIcon.FAVORITE, stats.favorites)
                    if (stats.rating.isNotBlank()) DetailMetaChip("评分 ${stats.rating}")
                }
                DescriptionPreview(
                    description = video.description.ifBlank { "这部作品暂时没有简介。" },
                    onClick = onOpenDescription, visualFocused = false, canFocus = true,
                )
                Row(Modifier.fillMaxWidth().padding(4.dp)) {
                    PrimaryPlayButton(
                        text = playLabel, progress = progress, visualFocused = false,
                        canFocus = true, onClick = onPlay,
                        modifier = Modifier.focusRequester(playFocus),
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showFollowAction) {
                        FollowActionButton(
                            following = isFollowing, followLabel = pgcFollowLabel(video.seasonType), busy = actionBusy == DetailAction.FOLLOW,
                            visualFocused = false, canFocus = true,
                            onClick = { onAction(DetailAction.FOLLOW) },
                        )
                    }
                    EngagementActionButton(
                        icon = EngagementIcon.LIKE, value = stats.likes,
                        label = if (engagementState.liked) "已点赞" else "点赞",
                        busy = actionBusy == DetailAction.LIKE, activated = engagementState.liked,
                        visualFocused = false, canFocus = true, modifier = Modifier.width(74.dp),
                        onClick = { onAction(DetailAction.LIKE) },
                    )
                    EngagementActionButton(
                        icon = EngagementIcon.COIN, value = stats.coins,
                        label = if (engagementState.coinCount > 0) "已投币" else "投币",
                        busy = actionBusy == DetailAction.COIN, activated = engagementState.coinCount > 0,
                        visualFocused = false, canFocus = true, modifier = Modifier.width(74.dp),
                        onClick = { onAction(DetailAction.COIN) },
                    )
                    EngagementActionButton(
                        icon = EngagementIcon.FAVORITE, value = stats.favorites,
                        label = if (engagementState.favorited) "已收藏" else "收藏",
                        busy = actionBusy == DetailAction.FAVORITE, activated = engagementState.favorited,
                        visualFocused = false, canFocus = true, modifier = Modifier.width(74.dp),
                        onClick = { onAction(DetailAction.FAVORITE) },
                    )
                    if (!showFollowAction) {
                        WatchLaterActionButton(inWatchLater, watchLaterLoading || actionBusy == DetailAction.WATCH_LATER,
                            false, true, onClick = { onAction(DetailAction.WATCH_LATER) })
                    }
                }
            }
        }
    }
}

@Composable
private fun DescriptionPreview(
    description: String,
    onClick: () -> Unit,
    visualFocused: Boolean,
    canFocus: Boolean = false,
) {
    val background by animateColorAsState(
        if (visualFocused) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.2f),
        label = "descriptionPreviewBackground",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(
                width = 1.dp,
                color = if (visualFocused) Color.White.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(14.dp),
            )
            .focusProperties { this.canFocus = canFocus }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(15.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(BiliPink),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "剧情简介",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "查看全部  ›",
                color = if (visualFocused) Color.White else BiliPink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = description,
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FullDescriptionDialog(
    title: String,
    description: String,
    onDismiss: () -> Unit,
) {
    val descriptionFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    // The dialog opens with the description focused, and this TV only presents the dialog's
    // first frame reliably; later draw-only updates (e.g. the focused border) may not appear
    // until the next input event. Optimistically render the focused state from the first
    // composition, then let onFocusChanged correct it.
    var textFocused by remember { mutableStateOf(true) }
    val view = LocalView.current
    // This TV only presents dialog frames that are driven by a running animation (e.g. scroll).
    // A tiny invisible layout pulse keeps frames flowing so focus visuals update on screen.
    val framePump by rememberInfiniteTransition(label = "dialogFramePump")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 400),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dialogFramePumpValue",
        )

    LaunchedEffect(Unit) {
        // The dialog window is still transitioning focus when the effect starts; requests made
        // before the view reports window focus are silently dropped, so wait for it first.
        var waited = 0
        while (!view.hasWindowFocus() && waited++ < 100) {
            delay(16)
        }
        repeat(40) {
            runCatching { descriptionFocus.requestFocus() }
            withFrameNanos { }
            if (textFocused) return@LaunchedEffect
            delay(20)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("DetailScreen:dialog1")
        Column(
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .fillMaxHeight(0.82f)
                .shadow(32.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111522))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
                .padding(28.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 26.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "完整简介 · 使用上下方向键滚动，按返回键关闭",
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.055f))
                    .border(
                        2.dp,
                        if (textFocused) Color.White else Color.White.copy(alpha = 0.1f),
                        RoundedCornerShape(14.dp),
                    )
                    .focusRequester(descriptionFocus)
                    .focusProperties {
                        // The close button sits inside this box's horizontal span, so the
                        // geometry-based focus search can never find it with Left/Right, and
                        // with a short description Down has nothing to scroll. Redirect
                        // explicitly so the remote always has a way to reach the button.
                        this.down = closeFocus
                        this.right = closeFocus
                    }
                    .diagnosticFocus("DetailScreen:3").onFocusChanged { state -> textFocused = state.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val delta = when (event.key) {
                            Key.DirectionDown -> if (scrollState.value < scrollState.maxValue) 220f else 0f
                            Key.DirectionUp -> if (scrollState.value > 0) -220f else 0f
                            else -> 0f
                        }
                        if (delta == 0f) {
                            false
                        } else {
                            scope.launch { scrollState.animateScrollTo((scrollState.value + delta).toInt()) }
                            true
                        }
                    }
                    .focusable()
                    .verticalScroll(scrollState)
                    .padding(
                        start = 20.dp,
                        top = 20.dp,
                        end = 20.dp,
                        // A tiny continuously-changing content size keeps layout frames flowing;
                        // this TV only presents dialog frames produced by layout updates, so this
                        // carries the focus border/button color changes to the screen.
                        bottom = 20.dp + (framePump * 0.05f).dp,
                    ),
            ) {
                Text(
                    text = description,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 17.sp,
                    lineHeight = 29.sp,
                )
            }
            Spacer(Modifier.height(18.dp))
            FocusButton(
                text = "关闭简介",
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.End)
                    .focusRequester(closeFocus)
                    .focusProperties {
                        this.up = descriptionFocus
                        this.left = descriptionFocus
                    },
                primary = false,
            )
        }
    }
}

@Composable
private fun FavoriteFolderDialog(
    folders: List<BiliApiClient.FavoriteFolderOption>,
    selectedFolderIds: Set<Long>,
    loading: Boolean,
    saving: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onToggle: (Long) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFolderFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("DetailScreen:dialog2")
        LaunchedEffect(loading, folders, error) {
            if (loading || error != null) return@LaunchedEffect
            val target = if (folders.isNotEmpty()) firstFolderFocus else cancelFocus
            repeat(12) {
                withFrameNanos { }
                if (runCatching { target.requestFocus() }.isSuccess) return@LaunchedEffect
                delay(35)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth(0.56f)
                .fillMaxHeight(0.78f)
                .shadow(32.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111522))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
                .padding(26.dp),
        ) {
            Text(
                text = "选择收藏夹",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "勾选要收藏到的收藏夹；取消全部勾选即可取消收藏",
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(18.dp))

            when {
                loading && error == null -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("正在加载收藏夹…", color = BiliTextSecondary, fontSize = 15.sp)
                }

                error != null -> TvErrorState(message = error, onRetry = onRetry,
                    loading = loading, modifier = Modifier.weight(1f), title = "收藏夹加载失败")

                folders.isEmpty() -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前账号没有可用的收藏夹", color = BiliTextSecondary, fontSize = 15.sp)
                }

                else -> FavoriteFolderPicker(
                    options = folders,
                    selectedFolderIds = selectedFolderIds,
                    onToggle = onToggle,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    firstFocusRequester = firstFolderFocus,
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FocusButton(
                    text = "取消",
                    onClick = onDismiss,
                    primary = false,
                    focusRequester = cancelFocus,
                )
                FocusButton(
                    text = if (saving) "保存中…" else "确定",
                    onClick = {
                        if (!loading && error == null && !saving && folders.isNotEmpty()) onConfirm()
                    },
                )
            }
        }
    }
}

@Composable
private fun DetailMetaRow(video: VideoItem, stats: BiliApiClient.PgcDetailStats) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        DetailMetaChip(
            text = video.category.ifBlank { "影视" },
            highlighted = true,
        )
        if (stats.releaseText.isNotBlank()) {
            DetailMetaChip(text = stats.releaseText)
        }
        MetaDot()
        CompactStat(icon = CompactStatIcon.PLAY, value = stats.views.ifBlank { video.views })
        MetaDot()
        CompactStat(icon = CompactStatIcon.FAVORITE, value = stats.favorites)
        if (stats.rating.isNotBlank()) {
            Spacer(Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFFF8A34).copy(alpha = 0.14f))
                    .border(1.dp, Color(0xFFFFA15C).copy(alpha = 0.35f), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "评分 ${stats.rating}",
                    color = Color(0xFFFFA15C),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DetailMetaChip(text: String, highlighted: Boolean = false) {
    if (text.isBlank()) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (highlighted) BiliPink.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f),
            )
            .border(
                1.dp,
                if (highlighted) BiliPink.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.11f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            color = if (highlighted) Color.White else BiliTextSecondary,
            fontSize = 12.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactStat(icon: CompactStatIcon, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        CompactStatIconGraphic(icon)
        Text(value, color = BiliTextSecondary, fontSize = 14.sp)
    }
}

@Composable
private fun CompactStatIconGraphic(icon: CompactStatIcon) {
    Canvas(
        modifier = Modifier
            .width(17.dp)
            .height(14.dp),
    ) {
        val w = size.width
        val h = size.height
        val color = BiliTextSecondary.copy(alpha = 0.9f)
        val stroke = 1.35.dp.toPx()
        when (icon) {
            CompactStatIcon.PLAY -> {
                val inset = stroke / 2f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(inset, inset),
                    size = Size(w - stroke, h - stroke),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    style = Stroke(width = stroke),
                )
                val play = Path().apply {
                    moveTo(w * 0.42f, h * 0.29f)
                    lineTo(w * 0.69f, h * 0.5f)
                    lineTo(w * 0.42f, h * 0.71f)
                    close()
                }
                drawPath(play, color)
            }

            CompactStatIcon.FAVORITE -> {
                val heart = Path().apply {
                    moveTo(w * 0.5f, h * 0.86f)
                    cubicTo(w * 0.4f, h * 0.76f, w * 0.12f, h * 0.58f, w * 0.12f, h * 0.34f)
                    cubicTo(w * 0.12f, h * 0.13f, w * 0.38f, h * 0.08f, w * 0.5f, h * 0.28f)
                    cubicTo(w * 0.62f, h * 0.08f, w * 0.88f, h * 0.13f, w * 0.88f, h * 0.34f)
                    cubicTo(w * 0.88f, h * 0.58f, w * 0.6f, h * 0.76f, w * 0.5f, h * 0.86f)
                    close()
                }
                drawPath(path = heart, color = color, style = Stroke(width = stroke))
            }
        }
    }
}

@Composable
private fun FollowActionButton(
    following: Boolean,
    followLabel: String,
    busy: Boolean,
    visualFocused: Boolean,
    canFocus: Boolean,
    modifier: Modifier = Modifier,
    buttonText: String? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val displayedFocus = visualFocused || focused
    val scale by animateFloatAsState(if (displayedFocus) TV_FOCUS_BUTTON_SCALE else 1f, label = "followActionScale")
    val background by animateColorAsState(
        when {
            following && displayedFocus -> Color.White.copy(alpha = 0.16f)
            following -> Color(0xFF1C2230)
            displayedFocus -> Color(0xFFFF6B95)
            else -> BiliPink
        },
        label = "followActionBackground",
    )
    val borderColor by animateColorAsState(
        when {
            following -> BiliPink.copy(alpha = if (displayedFocus) 1f else 0.78f)
            displayedFocus -> Color.White.copy(alpha = 0.94f)
            else -> BiliPink
        },
        label = "followActionBorder",
    )

    Box(
        modifier = modifier
            .width(if (buttonText == null) 104.dp else 144.dp)
            .height(64.dp)
            .focusProperties { this.canFocus = canFocus }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
            .diagnosticFocus("DetailScreen:4").onFocusChanged { focused = it.isFocused }
            .clickable(enabled = !busy, onClick = onClick, role = Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = when {
                busy -> "处理中…"
                buttonText != null -> buttonText
                following -> "✓ 已$followLabel"
                else -> "+ $followLabel"
            },
            color = if (following) BiliPink else Color.White,
            fontSize = if (buttonText == null) 15.sp else 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PrimaryPlayButton(
    text: String,
    progress: Float,
    visualFocused: Boolean,
    canFocus: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val displayedFocus = visualFocused || focused
    val scale by animateFloatAsState(if (displayedFocus) TV_FOCUS_BUTTON_SCALE else 1f, label = "detailPlayScale")
    val buttonBrush = if (displayedFocus) {
        Brush.horizontalGradient(
            listOf(Color(0xFFFF628F), BiliPink, Color(0xFFFF91B1)),
        )
    } else {
        Brush.horizontalGradient(
            listOf(Color(0xFF6D354F), Color(0xFF3A293B)),
        )
    }
    val outline = if (displayedFocus) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.16f)

    Box(
        modifier = modifier
            .width(258.dp)
            .height(64.dp)
            .focusProperties { this.canFocus = canFocus }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(if (displayedFocus) 20.dp else 8.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(brush = buttonBrush, shape = RoundedCornerShape(16.dp))
            .border(1.5.dp, outline, RoundedCornerShape(16.dp))
            .diagnosticFocus("DetailScreen:5").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 26.dp else 34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = if (displayedFocus) 0.22f else 0.1f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(18.dp)) {
                    val play = Path().apply {
                        moveTo(size.width * 0.28f, size.height * 0.16f)
                        lineTo(size.width * 0.82f, size.height * 0.5f)
                        lineTo(size.width * 0.28f, size.height * 0.84f)
                        close()
                    }
                    drawPath(play, Color.White)
                }
            }
            Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
            Text(
                text = text,
                modifier = Modifier.weight(1f).then(
                    if (displayedFocus) Modifier.basicMarquee(
                        iterations = Int.MAX_VALUE,
                        initialDelayMillis = 800,
                    ) else Modifier,
                ),
                color = Color.White,
                fontSize = if (compact) 15.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = if (displayedFocus) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
            if (!compact) Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (displayedFocus) 0.18f else 0.07f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "›",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 24.sp,
                    lineHeight = 24.sp,
                    fontWeight = FontWeight.Light,
                )
            }
        }
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.White.copy(alpha = 0.2f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(if (displayedFocus) Color.White else BiliPink),
                )
            }
        }
    }
}

@Composable
private fun DetailShelf(
    title: String,
    listState: LazyListState? = null,
    rowHeight: Dp,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val helperText = when {
        title.startsWith("选集") -> "EPISODES · 从上次播放位置继续"
        title.startsWith("系列") -> "COLLECTION · 更多作品"
        else -> "RECOMMENDED · 继续探索"
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(31.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.verticalGradient(listOf(BiliPink, Color(0xFFA78BFA)))),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = helperText,
                    color = BiliTextSecondary.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.weight(1f))
            if (title.startsWith("选集")) {
                Text(
                    text = "左右选择 · 确定播放",
                    color = BiliTextSecondary.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (listState != null) {
            LazyRow(
                state = listState,
                modifier = Modifier.height(rowHeight),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        } else {
            LazyRow(
                modifier = Modifier.height(rowHeight),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

/**
 * 详情选集目标索引（方案一）：返回选集 LazyRow 应定位/聚焦的索引。目标是当前 selected
 * resume 集——优先稳定 epId 匹配，必要时退回 id 匹配；无 resume 记录、目标缺失或空列表
 * 一律回到 0（第一集）。纯函数，便于回归测试。
 */
internal fun detailEpisodeTargetIndex(
    episodes: List<VideoItem>,
    resumeVideo: VideoItem?,
): Int {
    if (episodes.isEmpty()) return 0
    val target = resumeVideo ?: return 0
    val byEpId = episodes.indexOfFirst { it.epId > 0L && it.epId == target.epId }
    if (byEpId >= 0) return byEpId
    val byId = episodes.indexOfFirst { it.id == target.id }
    return if (byId >= 0) byId else 0
}

/** Uses Bilibili's official landscape keyframe when available, otherwise preserves the poster. */
internal fun detailShelfImageUrl(video: VideoItem): String =
    video.landscapeCoverUrl.ifBlank { video.coverUrl }

internal fun detailSeriesRatingText(video: VideoItem): String {
    val rating = video.rating.trim()
    return when {
        rating.isBlank() || rating == "0" || rating == "0.0" -> "暂无评分"
        rating.endsWith("分") -> rating
        else -> "${rating}分"
    }
}

@Composable
private fun PosterArtwork(video: VideoItem, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .shadow(30.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(video.accentStart), Color(video.accentEnd)),
                ),
            ),
    ) {
        if (video.coverUrl.isNotBlank()) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.04f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.82f),
                        ),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(17.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(BiliPink),
            )
            Text(
                text = video.category.ifBlank { "BILI" },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun EpisodeButton(
    episode: VideoItem,
    number: Int,
    progress: Float,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = "episodeScale")
    val background by animateColorAsState(
        when {
            focused -> Color.White.copy(alpha = 0.96f)
            selected -> BiliPink.copy(alpha = 0.15f)
            else -> BiliSurface.copy(alpha = 0.84f)
        },
        label = "episodeBackground",
    )
    val foreground = if (focused) Color(0xFF111827) else Color.White
    val outline = when {
        focused -> Color.White
        selected -> BiliPink.copy(alpha = 0.78f)
        else -> Color.White.copy(alpha = 0.1f)
    }

    Box(
        modifier = modifier
            .width(184.dp)
            .height(90.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(if (focused) 15.dp else 0.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(if (focused) 2.dp else 1.dp, outline, RoundedCornerShape(16.dp))
            .diagnosticFocus("DetailScreen:6").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 28.dp, end = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!episode.isPgc || episode.episodeIndexLabel.isNotBlank()) Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (episode.isPgc) episode.episodeIndexLabel else number.toString().padStart(2, '0'),
                    color = if (focused) BiliPink else Color.White.copy(alpha = 0.82f),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                )
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (selected) BiliPink else Color.White.copy(alpha = 0.18f)),
                )
            }
            if (!episode.isPgc || episode.episodeIndexLabel.isNotBlank()) Spacer(Modifier.width(11.dp))
            Column(
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(BiliPink),
                        )
                    }
                    Text(
                        text = episode.subtitle.ifBlank { episode.title },
                        modifier = Modifier.weight(1f).then(
                            if (focused) Modifier.basicMarquee(
                                iterations = Int.MAX_VALUE,
                                initialDelayMillis = 800,
                            ) else Modifier,
                        ),
                        color = foreground,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        selected && progress > 0f -> "上次看到 ${(progress * 100).toInt()}%"
                        progress > 0f -> "已观看 ${(progress * 100).toInt()}%"
                        else -> episode.duration
                    },
                    color = if (focused) Color(0xFF4B5563) else BiliTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
        if (episode.requiresVip) {
            CoverBadge(
                text = "会员",
                compact = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp),
            )
        }
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(BiliPink.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(BiliPink),
                )
            }
        }
    }
}

private fun detailPlayLabel(
    episode: VideoItem,
    episodeCount: Int,
    hasProgress: Boolean,
): String {
    val episodeName = episode.subtitle.ifBlank { episode.duration }.ifBlank { "正片" }
    return when {
        hasProgress && episodeCount > 1 -> "继续播放（$episodeName）"
        hasProgress -> "继续播放"
        episodeCount > 1 -> "播放 $episodeName"
        else -> "立即播放"
    }
}

private fun episodeProgress(
    episode: VideoItem,
    resumeVideo: VideoItem,
    resumePositionMs: Long,
    progressStore: BiliPlaybackProgressStore,
): Float {
    val positionMs = if (episode.epId > 0L && episode.epId == resumeVideo.epId) {
        resumePositionMs
    } else {
        progressStore.positionMs(episode)
    }
    if (positionMs <= 0L || episode.durationSeconds <= 0L) return 0f
    return (positionMs.toFloat() / (episode.durationSeconds * 1000L)).coerceIn(0f, 1f)
}

@Composable
private fun MetaDot() {
    Text("•", color = BiliPink, fontSize = 13.sp)
}

private enum class CompactStatIcon {
    PLAY,
    FAVORITE,
}

private enum class DetailAction {
    FOLLOW,
    LIKE,
    COIN,
    FAVORITE,
    WATCH_LATER,
}

internal fun pgcFollowLabel(seasonType: Int): String = if (seasonType in setOf(1, 4)) "追番" else "追剧"

@Composable
private fun WatchLaterActionButton(added: Boolean, busy: Boolean, visualFocused: Boolean, canFocus: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FollowActionButton(following = added, followLabel = "稍后再看", busy = busy,
        visualFocused = visualFocused, canFocus = canFocus,
        modifier = modifier,
        buttonText = if (added) "移出稍后再看" else "加入稍后再看", onClick = onClick)
}
