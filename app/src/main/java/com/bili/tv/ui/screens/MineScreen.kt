package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import com.bili.tv.diagnostics.diagnosticFocus
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.mergeFreshHistoryPage
import com.bili.tv.data.mergeFreshHistoryPageFrozen
import com.bili.tv.data.mergePlaybackIntoHistory
import com.bili.tv.data.mergePlaybackIntoHistoryFrozen
import com.bili.tv.data.shouldRefreshMineTab
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.AccountInfo
import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.SectionTitle
import com.bili.tv.ui.components.StableFocusRow
import com.bili.tv.ui.components.StableFocusRowState
import com.bili.tv.ui.components.TvRefreshStatus
import com.bili.tv.ui.components.TvSectionPrefetchStrategy
import com.bili.tv.ui.components.TvEmptyState
import com.bili.tv.ui.components.animateBangumiFirstRowIntoView
import com.bili.tv.ui.components.animateContentRowIntoView
import com.bili.tv.ui.components.animateItemIntoView
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.rememberStableFocusRowState
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.scrollContentRowIntoView
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import java.util.Date
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class MineSection {
    HISTORY,
    BANGUMI,
    DRAMA,
    WATCH_LATER,
    FAVORITES,
}

@Stable
internal class MineSectionFocusState {
    internal val rowFocusState = StableFocusRowState()
    internal var selectedVideoId: String? = null
    internal var firstVisibleItemIndex: Int = 0
    internal var firstVisibleItemScrollOffset: Int = 0
    internal var restoreVideoFocus by mutableStateOf(false)
    internal var restoreFolderFocus by mutableStateOf(false)
    internal var requestSelectedVideoFocus: suspend () -> Boolean = { false }
    // Deliberately not snapshot state: changing it while Mine is leaving must not recompose the
    // outgoing content and let that old content claim the new saveable-state identity.
    internal var rootViewportRevision: Int = 0
}

private data class PendingBangumiFollowChange(
    val following: Boolean,
    val card: VideoItem,
)

@Stable
internal class MineScreenState(
    internal val watchLaterRepository: com.bili.tv.data.WatchLaterRepository = com.bili.tv.data.WatchLaterRepository(),
) {
    internal val followedDramaState = mutableStateOf<List<VideoItem>>(emptyList())
    internal val dramaLoadingState = mutableStateOf(false)
    internal val dramaHasMoreState = mutableStateOf(false)
    internal val dramaErrorState = mutableStateOf<String?>(null)
    internal val dramaSuccessfulAtState = mutableLongStateOf(0L)
    internal var dramaOrderFrozen = false
    private val pendingDramaFollowChanges = linkedMapOf<Long, PendingBangumiFollowChange>()
    internal fun applyLocalDramaFollowChange(video: VideoItem, following: Boolean) {
        val card = asFollowedBangumiCard(video)
        pendingDramaFollowChanges[video.seasonId] = PendingBangumiFollowChange(following, card)
        val current = followedDramaState.value
        followedDramaState.value = if (!following) current.filterNot { it.seasonId == video.seasonId }
            else if (current.any { it.seasonId == video.seasonId }) current else listOf(card) + current
    }
    internal fun acceptDramaSnapshot(videos: List<VideoItem>, complete: Boolean) {
        val next = videos.toMutableList()
        val confirmed = mutableListOf<Long>()
        pendingDramaFollowChanges.forEach { (seasonId, change) ->
            val present = videos.any { it.seasonId == seasonId }
            if (complete && present == change.following) confirmed += seasonId
            if (!change.following) next.removeAll { it.seasonId == seasonId }
            else if (!present) next.add(0, change.card)
        }
        confirmed.forEach(pendingDramaFollowChanges::remove)
        val current = followedDramaState.value
        val byId = next.associateBy(VideoItem::id)
        followedDramaState.value = if (!dramaOrderFrozen) next else
            current.mapNotNull { byId[it.id] } + next.filter { fresh -> current.none { it.id == fresh.id } }
    }
    internal fun clearDrama() {
        pendingDramaFollowChanges.clear()
        followedDramaState.value = emptyList()
        dramaErrorState.value = null
        dramaLoadingState.value = false
        dramaHasMoreState.value = false
        dramaSuccessfulAtState.longValue = 0L
        dramaOrderFrozen = false
    }
    internal val accountState = mutableStateOf<AccountInfo?>(null)
    internal val historyState = mutableStateOf<List<VideoItem>>(emptyList())
    internal val historyCursorState = mutableStateOf("")
    internal val historyHasMoreState = mutableStateOf(true)
    internal val historyLoadErrorState = mutableStateOf<String?>(null)
    internal val followedBangumiState = mutableStateOf<List<VideoItem>>(emptyList())
    internal val followedBangumiLoadErrorState = mutableStateOf<String?>(null)
    internal val favoriteFoldersState = mutableStateOf<List<FavoriteFolder>>(emptyList())
    // An empty list is a valid successful response, but it is not the same as a list that has
    // never completed its first request. Keep that distinction so a skipped/late refresh cannot
    // briefly render "暂无收藏夹" for an account that does have folders.
    internal val favoriteFoldersLoadedState = mutableStateOf(false)
    internal val favoriteFoldersLoadErrorState = mutableStateOf<String?>(null)
    internal val loadingState = mutableStateOf(false)
    internal val errorMessageState = mutableStateOf<String?>(null)
    internal val reloadKeyState = mutableIntStateOf(0)
    internal val bangumiPageState = mutableIntStateOf(1)
    internal val bangumiHasMoreState = mutableStateOf(false)
    internal val selectedFolderState = mutableStateOf<FavoriteFolder?>(null)
    internal val favoriteResourcesState = mutableStateOf<List<FavoriteResource>>(emptyList())
    internal val favoriteTotalCountState = mutableIntStateOf(0)
    internal val favoriteLoadingState = mutableStateOf(false)
    internal val favoritePageState = mutableIntStateOf(1)
    internal val favoriteHasMoreState = mutableStateOf(false)
    internal val favoriteErrorState = mutableStateOf<String?>(null)
    internal val accountLoadingMoreState = mutableStateOf(false)
    internal val accountLoadMoreKeyState = mutableIntStateOf(0)
    internal val accountLoadMoreErrorState = mutableStateOf<String?>(null)
    internal val historyLastCloudSyncAtState = mutableLongStateOf(0L)
    internal val bangumiLastCloudSyncAtState = mutableLongStateOf(0L)
    internal val bangumiCloudDirtyState = mutableStateOf(false)
    internal val favoritesLastCloudSyncAtState = mutableLongStateOf(0L)
    internal val favoritesCloudDirtyState = mutableStateOf(false)
    internal val favoriteFolderLastCloudSyncAtState = mutableStateOf<Map<Long, Long>>(emptyMap())
    internal val historyTabLoadingState = mutableStateOf(false)
    internal val bangumiTabLoadingState = mutableStateOf(false)
    internal val favoritesTabLoadingState = mutableStateOf(false)
    internal val historyCloudDirtyState = mutableStateOf(false)
    internal val pendingTabFocusState = mutableStateOf<MineSection?>(null)
    internal var loadedContentKey: String? = null
    internal var loadedFavoriteFolderId: Long? = null

    internal fun applyLocalFavoriteChange(video: VideoItem, previous: Set<Long>, selected: Set<Long>) {
        val changed = (previous - selected) + (selected - previous)
        if (changed.isEmpty()) return
        favoritesCloudDirtyState.value = true
        favoritesLastCloudSyncAtState.longValue = 0L
        favoriteFolderLastCloudSyncAtState.value = favoriteFolderLastCloudSyncAtState.value - changed
        favoriteFoldersState.value = favoriteFoldersState.value.map { folder ->
            if (folder.id !in changed) folder else folder.copy(mediaCount =
                (folder.mediaCount + if (folder.id in selected) 1 else -1).coerceAtLeast(0))
        }
        val folderId = selectedFolderState.value?.id ?: return
        selectedFolderState.value = favoriteFoldersState.value.firstOrNull { it.id == folderId } ?: selectedFolderState.value
        if (folderId !in changed) return
        val current = favoriteResourcesState.value
        val exists = current.any { it.video?.id == video.id || (video.aid > 0 && it.video?.aid == video.aid) }
        if (folderId !in selected) {
            favoriteResourcesState.value = current.filterNot { it.video?.id == video.id || (video.aid > 0 && it.video?.aid == video.aid) }
        } else if (!exists) {
            favoriteResourcesState.value = current + FavoriteResource("local:${video.id}", video.title, video.coverUrl,
                FavoriteResource.Kind.VIDEO, FavoriteResource.Status.PLAYABLE, "", video)
        }
        favoriteTotalCountState.intValue = (favoriteTotalCountState.intValue + if (folderId in selected) 1 else -1).coerceAtLeast(0)
    }
    internal var playbackHistorySessionRevision: Int? = null
    internal var latestPlaybackCheckpointId: Long = 0L
    // Only increments at a real Bangumi-tab/root entry. A player return changes routeActive but
    // must not be treated as a new entry, otherwise a cloud acknowledgement can reorder the grid
    // before the saved video viewport has been restored.
    internal var bangumiEntryRevision: Int = 0
    internal var lastBangumiReorderEntryRevision: Int = 0
    // 追番卡片采用和历史列表相同的“播放后冻结、重新进入后排序”语义：播放期间只更新
    // 卡片内容，不改变当前网格顺序；真正切回追番 Tab 或重新进入 Mine 时再把最近播放的
    // 已追番番剧移动到第一张卡。播放器返回路径不会调用 applyPendingBangumiReorder。
    internal var pendingBangumiReorderSeasonId: Long? = null
    internal var bangumiOrderFrozen: Boolean = false

    internal fun freezeBangumiOrder() {
        bangumiOrderFrozen = true
    }

    /** Every shared-list publication must respect the retained viewport, including partial pages. */
    internal fun acceptBangumiSnapshot(videos: List<VideoItem>, complete: Boolean, successfulAtMs: Long) {
        followedBangumiState.value = if (complete && successfulAtMs != bangumiLastCloudSyncAtState.longValue) {
            mergeBangumiRemoteSnapshot(videos)
        } else if (bangumiLastCloudSyncAtState.longValue == 0L && !bangumiOrderFrozen) {
            videos
        } else {
            val byId = videos.associateBy(VideoItem::id)
            val current = followedBangumiState.value
            val knownIds = current.mapTo(hashSetOf(), VideoItem::id)
            current.map { byId[it.id] ?: it } + videos.filter { it.id !in knownIds }
        }
        if (successfulAtMs > 0L) bangumiLastCloudSyncAtState.longValue = successfulAtMs
    }
    internal val mineTabRefreshMutex = Mutex()
    // 历史方案B冻结标记：从 History 播放已存在视频前开启，冻结期间 recordPlayback / 刷新只做
    // 原位更新与末尾追加，绝不改变已有条目索引（用户可见顺序与保存的 viewport 一致，返回时
    // 现有的 saved viewport + row focus 恢复路径无需任何新 scrollToItem(0) 即可落在原卡片）。
    // 离开 History tab、root 重新进入 Mine、账号/session/contentKey 切换时解除冻结并按
    // watchedAt 正常倒序。
    internal var historyOrderFrozen: Boolean = false
    // 冻结布局快照：freezeHistoryOrder 时捕获播放前每个 video.id 所属 dayStart 及原 section
    // 顺序（HistoryFrozenLayout）。冻结期间显示与三条路径（accountFocusRows /
    // historyFocusTarget / historyVideoSections）共用同一快照分组：已有条目即使 watchedAt
    // 更新（跨日期）仍留在原日期 section 原行，只刷新数据；冻结后新增 identity 按末尾追加，
    // 显示在所有原 section 之后的临时追加 section。unfreeze 时清空快照并按 watchedAt 倒序。
    internal var historyFrozenLayout: HistoryFrozenLayout? = null
    internal val accountLoadMoreGate = LoadMoreRequestGate()
    private val focusStates = mutableMapOf<MineSection, MineSectionFocusState>()
    private val pendingBangumiFollowChanges = linkedMapOf<Long, PendingBangumiFollowChange>()

    internal fun focusState(section: MineSection): MineSectionFocusState =
        focusStates.getOrPut(section) { MineSectionFocusState() }

    /**
     * Called right before a root-level navigation switches into [section] (sidebar "我的", the
     * Home "我的追番" entry, Dynamic's account entry). Clears the previous row selection / video id
     * / viewport so the re-entry composes its first frame at the top instead of replaying the old
     * scroll position. The next Mine composition receives a fresh saveable identity (via
     * [MineSectionFocusState.rootViewportRevision]) and therefore starts from index 0. Returns
     * from Detail/Player via back (restoreVideoFocus) are intentionally not reset here.
     */
    internal fun resetFocusForRootEntry(section: MineSection) {
        // root 重新进入 Mine 一律解除历史冻结（含从 History 之外进入的兜底路径）：冻结只在
        // 播放往返期间有意义，新的 root 会话必须按 watchedAt 正常倒序展示。
        unfreezeHistoryOrder()
        if (section == MineSection.DRAMA) dramaOrderFrozen = false
        if (section == MineSection.BANGUMI) {
            bangumiOrderFrozen = false
            bangumiEntryRevision++
        }
        resetSectionToTop(section)
    }

    /**
     * Called from the account tab bar right before the root nav switches to [section] (the target
     * of a tab change). The target must compose its first frame at the top instead of replaying its
     * stale viewport/selection and then animating back to the top. Unlike
     * [resetFocusForRootEntry], this is only ever applied to the newly selected section: the target
     * of a tab switch is never the section with a live Detail/Player back-restore (that restore
     * belongs to the currently shown [initialSection]-equivalent, which is left untouched), so
     * clearing `restoreVideoFocus` here only discards an already abandoned restore marker.
     */
    internal fun resetFocusForTabSwitch(section: MineSection) {
        // 只有离开 History tab（切到追番/收藏）才需要解除冻结；切回 History 保持冻结状态
        // 以支撑播放往返的 viewport 恢复。
        if (section != MineSection.HISTORY) unfreezeHistoryOrder()
        if (section == MineSection.DRAMA) dramaOrderFrozen = false
        if (section == MineSection.BANGUMI) {
            bangumiOrderFrozen = false
            bangumiEntryRevision++
        }
        resetSectionToTop(section)
    }

    /**
     * Commits the delayed Bangumi reorder at a real Bangumi-tab entry boundary. This deliberately
     * is not called from [recordPlayback], because returning from Detail/Player must keep the
     * saved viewport and focus target stable. If the season disappeared from the authoritative
     * list before the next entry, discard the pending marker instead of resurrecting it later.
     */
    internal fun applyPendingBangumiReorder() {
        if (bangumiOrderFrozen) return
        val seasonId = pendingBangumiReorderSeasonId ?: return
        val current = followedBangumiState.value
        val index = current.indexOfFirst { it.seasonId == seasonId }
        pendingBangumiReorderSeasonId = null
        if (index < 0) return
        // A late cloud response or optional metadata must not undo this entry's explicit order.
        bangumiOrderFrozen = true
        if (index == 0) return

        val item = current[index]
        followedBangumiState.value = buildList(current.size) {
            add(item)
            addAll(current.subList(0, index))
            addAll(current.subList(index + 1, current.size))
        }
    }

    private fun resetSectionToTop(section: MineSection) {
        focusState(section).apply {
            rowFocusState.clearSelection()
            selectedVideoId = null
            firstVisibleItemIndex = 0
            firstVisibleItemScrollOffset = 0
            restoreVideoFocus = false
            restoreFolderFocus = false
            // Lazy list scroll state is saveable independently from the snapshot above.
            // The next Mine composition receives a fresh identity and therefore starts at index 0.
            rootViewportRevision++
        }
    }
    internal fun freezeHistoryOrder() {
        // A second play of the same history item is still the same restore session. Re-capturing
        // here would use its newly updated watchedAt (today) and move it into the first date group.
        if (historyOrderFrozen) return
        historyOrderFrozen = true
        // 捕获播放前的用户可见分组：每个 id 的原 dayStart + 原 section 顺序（含标题）。
        // 此后 watchedAt 更新只改数据不改分组，行与 section 位置保持不动。
        historyFrozenLayout = HistoryFrozenLayout.capture(historyState.value)
    }

    internal fun unfreezeHistoryOrder() {
        if (!historyOrderFrozen) return
        historyOrderFrozen = false
        // 释放冻结必须清空快照：新的 root 会话按 watchedAt 正常倒序展示。
        historyFrozenLayout = null
        historyState.value = historyState.value.sortedByDescending(VideoItem::watchedAt)
    }

    internal fun recordPlayback(
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        finished: Boolean,
        sessionRevision: Int,
        checkpointId: Long,
    ) {
        historyState.value = if (historyOrderFrozen) {
            mergePlaybackIntoHistoryFrozen(
                currentHistory = historyState.value,
                video = video,
                positionMs = positionMs,
                durationMs = durationMs,
                finished = finished,
            )
        } else {
            mergePlaybackIntoHistory(
                currentHistory = historyState.value,
                video = video,
                positionMs = positionMs,
                durationMs = durationMs,
                finished = finished,
            )
        }
        val seasonId = video.seasonId.takeIf { it > 0L }
        if (
            seasonId != null &&
            followedBangumiState.value.any { it.seasonId == seasonId }
        ) {
            pendingBangumiReorderSeasonId = seasonId
        }
        playbackHistorySessionRevision = sessionRevision
        latestPlaybackCheckpointId = checkpointId
    }

    /**
     * Applies a successful follow/unfollow made on this TV to the retained Mine snapshot before
     * the next cloud request. A local mutation is deliberately marked dirty even when the card is
     * not currently loaded: the next real Bangumi-tab entry must perform one full cloud sync
     * regardless of the normal 60-second TTL.
     */
    internal fun applyLocalBangumiFollowChange(video: VideoItem, following: Boolean) {
        val seasonId = video.seasonId.takeIf { it > 0L } ?: return
        val card = asFollowedBangumiCard(video)
        pendingBangumiFollowChanges[seasonId] = PendingBangumiFollowChange(
            following = following,
            card = card,
        )

        val current = followedBangumiState.value
        followedBangumiState.value = if (following) {
            if (current.any { it.seasonId == seasonId }) {
                current
            } else {
                listOf(card) + current
            }
        } else {
            current.filterNot { it.seasonId == seasonId }
        }
        if (!following && pendingBangumiReorderSeasonId == seasonId) {
            pendingBangumiReorderSeasonId = null
        }
        bangumiCloudDirtyState.value = true
    }

    /**
     * Reconciles a complete cloud snapshot with a just-completed local follow mutation. Bilibili's
     * follow endpoint and list endpoint can become visible a little apart, so a temporarily stale
     * cloud snapshot must not erase the user's successful local action. The dirty flag remains set
     * until the list endpoint confirms every pending mutation on a later real Tab entry.
     */
    internal fun mergeBangumiRemoteSnapshot(remote: List<VideoItem>): List<VideoItem> {
        val preservePlaybackOrder = bangumiOrderFrozen || pendingBangumiReorderSeasonId != null
        val next = remote.toMutableList()
        val confirmedSeasonIds = mutableListOf<Long>()
        pendingBangumiFollowChanges.forEach { (seasonId, change) ->
            val remoteHasSeason = remote.any { it.seasonId == seasonId }
            if (change.following) {
                if (remoteHasSeason) {
                    confirmedSeasonIds += seasonId
                } else {
                    next.add(0, change.card)
                }
            } else {
                next.removeAll { it.seasonId == seasonId }
                if (!remoteHasSeason) {
                    confirmedSeasonIds += seasonId
                }
            }
        }
        confirmedSeasonIds.forEach(pendingBangumiFollowChanges::remove)
        bangumiCloudDirtyState.value = pendingBangumiFollowChanges.isNotEmpty()
        val merged = next.distinctBy(VideoItem::id)
        return if (preservePlaybackOrder) {
            preserveExistingBangumiOrder(
                current = followedBangumiState.value,
                fresh = merged,
            )
        } else {
            merged
        }
    }

    /**
     * A playback acknowledgement may refresh the complete remote snapshot while the user is
     * returning from the player. Keep existing seasons in their current positions, update their
     * contents from the remote response, and append genuinely new seasons at the end. The pending
     * reorder is committed later by the real Tab/root entry effect.
     */
    private fun preserveExistingBangumiOrder(
        current: List<VideoItem>,
        fresh: List<VideoItem>,
    ): List<VideoItem> {
        fun key(video: VideoItem): String = video.seasonId
            .takeIf { it > 0L }
            ?.let { "season:$it" }
            ?: "id:${video.id}"

        val freshByKey = fresh.associateBy(::key)
        val consumedKeys = mutableSetOf<String>()
        val orderedExisting = current.mapNotNull { existing ->
            val item = freshByKey[key(existing)] ?: return@mapNotNull null
            consumedKeys += key(existing)
            item
        }
        val appended = fresh.filter { consumedKeys.add(key(it)) }
        return (orderedExisting + appended).distinctBy(::key)
    }

    internal fun requestHistoryRefresh(checkpointId: Long) {
        if (checkpointId != latestPlaybackCheckpointId) return
        historyCloudDirtyState.value = true
    }

    /** A successful PGC report also invalidates the followed-season snapshot. */
    internal fun requestBangumiRefresh(checkpointId: Long) {
        if (checkpointId != latestPlaybackCheckpointId) return
        bangumiCloudDirtyState.value = true
    }
}

@Composable
internal fun MineScreen(
    state: MineScreenState,
    pgcPlaybackState: PgcPlaybackState,
    onOpenVideo: (VideoItem) -> Unit,
    onPlayHistoryVideo: (VideoItem) -> Unit,
    onSessionChanged: () -> Unit,
    onSectionChanged: (MineSection) -> Unit,
    sessionRevision: Int = 0,
    initialSection: MineSection = MineSection.HISTORY,
    forceLogin: Boolean = false,
    onOpenFavorites: ((FavoriteFolder) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authStore = remember(context) { BiliAuthStore(context) }
    var account by state.accountState
    val library = LocalAccountLibrary.current ?: remember { pgcPlaybackState.accountLibrary }
    library.startSession(sessionRevision, authStore.cookie)
    var history by state.historyState
    var historyCursor by state.historyCursorState
    var historyHasMore by state.historyHasMoreState
    var historyLoadError by state.historyLoadErrorState
    var followedBangumi by state.followedBangumiState
    var followedBangumiLoadError by state.followedBangumiLoadErrorState
    var favoriteFolders by state.favoriteFoldersState
    var favoriteFoldersLoadError by state.favoriteFoldersLoadErrorState
    var loading by state.loadingState
    var errorMessage by state.errorMessageState
    var reloadKey by state.reloadKeyState
    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current

    val contentKey = "$sessionRevision:$reloadKey:${authStore.isLoggedIn}"
    val latestMineContentKey by androidx.compose.runtime.rememberUpdatedState(contentKey)
    state.watchLaterRepository.startSession(sessionRevision, authStore.cookie)
    var retryingContent by remember(contentKey) { mutableStateOf(false) }

    LaunchedEffect(library, contentKey, account?.mid) {
        if (account == null || !authStore.isLoggedIn) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            launch { library.history.snapshot.collect { snapshot ->
                val page = snapshot.value ?: return@collect
                if (latestMineContentKey != contentKey || state.loadedContentKey != contentKey ||
                    snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L || snapshot.successfulAtMs == state.historyLastCloudSyncAtState.longValue) return@collect
                state.historyState.value = if (state.historyOrderFrozen) mergeFreshHistoryPageFrozen(state.historyState.value, page.items)
                    else mergeFreshHistoryPage(state.historyState.value, page.items)
                state.historyCursorState.value = page.nextCursor
                state.historyHasMoreState.value = page.hasMore
                state.historyLoadErrorState.value = null
                state.historyLastCloudSyncAtState.longValue = snapshot.successfulAtMs
                state.historyCloudDirtyState.value = false
            } }
            launch { library.folders.snapshot.collect { snapshot ->
                val folders = snapshot.value ?: return@collect
                if (latestMineContentKey != contentKey || state.loadedContentKey != contentKey ||
                    snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L || snapshot.successfulAtMs == state.favoritesLastCloudSyncAtState.longValue) return@collect
                val selectedId = state.selectedFolderState.value?.id
                state.favoriteFoldersState.value = folders
                state.favoriteFoldersLoadedState.value = true
                state.favoriteFoldersLoadErrorState.value = null
                state.selectedFolderState.value = folders.firstOrNull { it.id == selectedId }
                state.favoritesLastCloudSyncAtState.longValue = snapshot.successfulAtMs
                state.favoritesCloudDirtyState.value = false
                if (selectedId != null && state.selectedFolderState.value == null) {
                    state.favoriteResourcesState.value = emptyList()
                    state.loadedFavoriteFolderId = null
                }
            } }
        }
    }

    // Observe pages as they arrive; title enrichment never holds up the history response.
    LaunchedEffect(contentKey, authStore.isLoggedIn) {
        if (!authStore.isLoggedIn) return@LaunchedEffect
        val attempted = mutableSetOf<Pair<String, Long>>()
        val cache = mutableMapOf<Pair<String, Long>, VideoItem>()
        val permits = kotlinx.coroutines.sync.Semaphore(3)
        val cookie = authStore.cookie
        snapshotFlow { state.historyState.value }.collect { items ->
            items.filter { !it.isPgc && it.bvid.isNotBlank() && it.cid > 0 && it.partTitle.isBlank() }
                .forEach { item ->
                    val key = item.bvid to item.cid
                    val cached = cache[key]
                    if (cached != null) {
                        state.historyState.value = state.historyState.value.map { current ->
                            if (current.bvid == key.first && current.cid == key.second) current.copy(
                                partTitle = cached.partTitle, partNumber = cached.partNumber,
                            ) else current
                        }
                    } else if (attempted.add(key)) launch {
                        permits.acquire()
                        try {
                            val part = kotlinx.coroutines.withTimeoutOrNull(6_000L) {
                                try {
                                    BiliApiClient.resolveArchive(item, cookie)?.playlist
                                        ?.firstOrNull { it.cid == item.cid }
                                } catch (error: CancellationException) { throw error }
                                catch (_: Exception) { null }
                            } ?: return@launch
                            cache[key] = part
                            if (latestMineContentKey != contentKey) return@launch
                            state.historyState.value = state.historyState.value.map { current ->
                                if (current.bvid == key.first && current.cid == key.second) current.copy(
                                    partTitle = part.partTitle, partNumber = part.partNumber,
                                ) else current
                            }
                        } finally { permits.release() }
                    }
                }
        }
    }

    LaunchedEffect(routeActive,
        forceLogin,
        authStore.isLoggedIn,
        loading,
        account != null,
        errorMessage,
    ) {
        if (!routeActive) return@LaunchedEffect
        val terminalWithoutAccount = forceLogin ||
            !authStore.isLoggedIn ||
            errorMessage != null ||
            (!loading && account == null)
        if (terminalWithoutAccount) {
            // AccountContent owns these markers, but it is intentionally not composed while the
            // login/error/loading shell is visible. Clear them here so a session change or failed
            // account request cannot leave the root navigation suspended indefinitely.
            state.focusState(initialSection).apply {
                rowFocusState.clearSelection()
                selectedVideoId = null
                restoreVideoFocus = false
            }
            state.pendingTabFocusState.value = null
        }
    }

    suspend fun refreshHistoryIfNeeded(force: Boolean = false) {
        if (!authStore.isLoggedIn || state.loadedContentKey != contentKey || state.accountState.value == null) {
            return
        }
        state.mineTabRefreshMutex.withLock {
            if (latestMineContentKey != contentKey) return@withLock
            if (
                !force && !shouldRefreshMineTab(
                    lastCloudSyncAtMs = library.history.snapshot.value.successfulAtMs,
                    nowMs = System.currentTimeMillis(),
                )
            ) {
                return@withLock
            }
            state.historyTabLoadingState.value = true
            try {
                val page = library.history.read(force) { BiliApiClient.historyPage(authStore.cookie) }
                if (latestMineContentKey != contentKey) return@withLock
                val currentHistory = state.historyState.value
                state.historyState.value = if (state.historyOrderFrozen) {
                    mergeFreshHistoryPageFrozen(currentHistory, page.items)
                } else {
                    mergeFreshHistoryPage(currentHistory, page.items)
                }
                state.historyCursorState.value = page.nextCursor
                state.historyHasMoreState.value = page.hasMore
                state.historyLoadErrorState.value = null
                state.historyLastCloudSyncAtState.longValue = library.history.snapshot.value.successfulAtMs
                state.historyCloudDirtyState.value = false
                DiagnosticLogger.event(
                    category = "history",
                    name = "playback_refresh_success",
                    fields = mapOf("items" to page.items.size),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (latestMineContentKey != contentKey) return@withLock
                state.historyLoadErrorState.value = error.message ?: "观看历史加载失败"
                DiagnosticLogger.error(
                    category = "history",
                    name = "playback_refresh_failed",
                    throwable = error,
                )
            } finally {
                state.historyTabLoadingState.value = false
            }
        }
    }

    suspend fun refreshBangumiIfNeeded(force: Boolean = false) {
        val profile = state.accountState.value ?: return
        if (!authStore.isLoggedIn || state.loadedContentKey != contentKey) return
        pgcPlaybackState.followedBangumiRepository.refresh(
            pgcPlaybackState.followedBangumiScope ?: scope,
            authStore.cookie, profile.mid, sessionRevision,
            force = force || state.bangumiCloudDirtyState.value,
        )
        // Only the entry's reorder waits for membership reconciliation; cards are published by
        // the collector below as soon as the first page arrives.
        pgcPlaybackState.followedBangumiRepository.snapshot.first {
            it.sessionRevision == sessionRevision && it.mid == profile.mid && !it.loading
        }
    }

    LaunchedEffect(contentKey, account?.mid) {
        val profile = account ?: return@LaunchedEffect
        pgcPlaybackState.followedBangumiRepository.snapshot.collect { snapshot ->
            if (snapshot.sessionRevision != sessionRevision || snapshot.mid != profile.mid ||
                latestMineContentKey != contentKey) return@collect
            pgcPlaybackState.reconcileRemote(snapshot.resolvedProgress, sessionRevision, snapshot.progressFetchedAtMs)
            state.acceptBangumiSnapshot(snapshot.videos, snapshot.complete, snapshot.successfulAtMs)
            state.followedBangumiLoadErrorState.value = snapshot.error
            state.bangumiTabLoadingState.value = snapshot.loading
            state.bangumiHasMoreState.value = snapshot.hasMore
            state.bangumiPageState.intValue = snapshot.loadedPage
        }
    }

    suspend fun refreshDramaIfNeeded(force: Boolean = false) {
        val profile = state.accountState.value ?: return
        pgcPlaybackState.followedDramaRepository.refresh(
            pgcPlaybackState.followedBangumiScope ?: scope, authStore.cookie, profile.mid, sessionRevision, force,
        )
        pgcPlaybackState.followedDramaRepository.snapshot.first {
            it.sessionRevision == sessionRevision && it.mid == profile.mid && !it.loading
        }
    }

    LaunchedEffect(contentKey, account?.mid) {
        val profile = account ?: return@LaunchedEffect
        pgcPlaybackState.followedDramaRepository.snapshot.collect { snapshot ->
            if (snapshot.sessionRevision != sessionRevision || snapshot.mid != profile.mid ||
                latestMineContentKey != contentKey) return@collect
            pgcPlaybackState.reconcileRemote(snapshot.resolvedProgress, sessionRevision, snapshot.progressFetchedAtMs)
            state.acceptDramaSnapshot(snapshot.videos, snapshot.complete)
            state.dramaLoadingState.value = snapshot.loading
            state.dramaHasMoreState.value = snapshot.hasMore
            state.dramaErrorState.value = snapshot.error
            state.dramaSuccessfulAtState.longValue = snapshot.successfulAtMs
        }
    }

    suspend fun refreshFavoriteFolderIfNeeded(folder: FavoriteFolder, force: Boolean = false) {
        if (!authStore.isLoggedIn || state.loadedContentKey != contentKey) return
        state.mineTabRefreshMutex.withLock {
            if (latestMineContentKey != contentKey) return@withLock
            val sameFolder = state.loadedFavoriteFolderId == folder.id
            val lastSyncAt = state.favoriteFolderLastCloudSyncAtState.value[folder.id] ?: 0L
            if (
                !force && sameFolder && !shouldRefreshMineTab(
                    lastCloudSyncAtMs = lastSyncAt,
                    nowMs = System.currentTimeMillis(),
                )
            ) {
                return@withLock
            }
            state.favoriteLoadingState.value = true
            state.favoritePageState.intValue = 1
            state.favoriteHasMoreState.value = false
            if (!sameFolder) {
                state.favoriteResourcesState.value = emptyList()
                state.favoriteTotalCountState.intValue = 0
            }
            try {
                val page = library.readFolderPage(authStore.cookie, folder, force)
                if (latestMineContentKey != contentKey || state.selectedFolderState.value?.id != folder.id) return@withLock
                state.favoriteResourcesState.value = page.items
                state.favoriteTotalCountState.intValue = page.total.takeIf { it > 0 } ?: folder.mediaCount
                state.favoritePageState.intValue = page.page
                state.favoriteHasMoreState.value = page.hasMore
                state.favoriteErrorState.value = null
                state.loadedFavoriteFolderId = folder.id
                state.favoriteFolderLastCloudSyncAtState.value =
                    state.favoriteFolderLastCloudSyncAtState.value +
                        (folder.id to library.folderPage(folder.id).snapshot.value.successfulAtMs)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (latestMineContentKey != contentKey) return@withLock
                state.favoriteErrorState.value = error.message ?: "收藏夹加载失败"
                DiagnosticLogger.error(
                    category = "mine",
                    name = "favorite_folder_refresh_failed",
                    throwable = error,
                    fields = mapOf("folderId" to folder.id),
                )
            } finally {
                state.favoriteLoadingState.value = false
            }
        }
    }

    suspend fun refreshFavoritesIfNeeded(force: Boolean = false) {
        val profile = state.accountState.value ?: return
        if (!authStore.isLoggedIn || state.loadedContentKey != contentKey) return
        var selectedFolderToRefresh: FavoriteFolder? = null
        state.mineTabRefreshMutex.withLock {
            if (latestMineContentKey != contentKey) return@withLock
            if (
                !force && !shouldRefreshMineTab(
                    lastCloudSyncAtMs = library.folders.snapshot.value.successfulAtMs,
                    nowMs = System.currentTimeMillis(),
                )
            ) {
                return@withLock
            }
            state.favoritesTabLoadingState.value = true
            try {
                val folders = library.folders.read(force) { BiliApiClient.favoriteFolders(authStore.cookie, profile.mid) }
                if (latestMineContentKey != contentKey) return@withLock
                val selectedId = state.selectedFolderState.value?.id
                val selected = folders.firstOrNull { it.id == selectedId }
                state.favoriteFoldersState.value = folders
                state.favoriteFoldersLoadedState.value = true
                state.favoriteFoldersLoadErrorState.value = null
                state.selectedFolderState.value = selected
                state.favoritesLastCloudSyncAtState.longValue = library.folders.snapshot.value.successfulAtMs
                DiagnosticLogger.event(
                    category = "mine",
                    name = "favorite_folders_refresh_success",
                    fields = mapOf(
                        "folders" to folders.size,
                        "empty" to folders.isEmpty(),
                    ),
                )
                if (selected == null) {
                    state.favoriteResourcesState.value = emptyList()
                    state.favoriteTotalCountState.intValue = 0
                    state.loadedFavoriteFolderId = null
                    state.favoriteErrorState.value = null
                } else {
                    selectedFolderToRefresh = selected
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (latestMineContentKey != contentKey) return@withLock
                state.favoriteFoldersLoadErrorState.value = error.message ?: "收藏夹列表加载失败"
                DiagnosticLogger.error(
                    category = "mine",
                    name = "favorite_folders_refresh_failed",
                    throwable = error,
                )
            } finally {
                state.favoritesTabLoadingState.value = false
            }
        }
        // Folder contents have their own timestamp, but an actual Favorites-tab refresh also
        // refreshes the currently selected folder so its cards cannot remain an old snapshot.
        selectedFolderToRefresh?.let { refreshFavoriteFolderIfNeeded(it, force = true) }
    }

    fun retryCurrentSection() {
        if (retryingContent || loading) return
        val requestKey = contentKey
        val section = initialSection
        val folder = state.selectedFolderState.value
        val retryFolderList = state.favoriteFoldersLoadErrorState.value != null || folder == null
        retryingContent = true
        scope.launch {
            try {
                when (section) {
                    MineSection.HISTORY -> refreshHistoryIfNeeded(force = true)
                    MineSection.BANGUMI -> refreshBangumiIfNeeded(force = true)
                    MineSection.DRAMA -> refreshDramaIfNeeded(force = true)
                    MineSection.WATCH_LATER -> state.watchLaterRepository.refresh(sessionRevision, authStore.cookie, force = true)
                    MineSection.FAVORITES -> if (retryFolderList) refreshFavoritesIfNeeded(force = true)
                        else refreshFavoriteFolderIfNeeded(folder!!, force = true)
                }
            } finally {
                if (latestMineContentKey == requestKey) retryingContent = false
            }
        }
    }

    LaunchedEffect(contentKey) {
        if (state.loadedContentKey == contentKey && !loading) return@LaunchedEffect
        // 账号/session/contentKey 切换：解除历史冻结并恢复 watchedAt 倒序（旧的冻结顺序
        // 只服务于播放往返，新会话必须按正常倒序展示）。
        state.unfreezeHistoryOrder()
        account = null
        history = emptyList()
        historyCursor = ""
        historyHasMore = false
        historyLoadError = null
        state.clearDrama()
        followedBangumi = emptyList()
        followedBangumiLoadError = null
        favoriteFolders = emptyList()
        state.favoriteFoldersLoadedState.value = false
        favoriteFoldersLoadError = null
        state.favoriteResourcesState.value = emptyList()
        state.favoriteTotalCountState.intValue = 0
        state.favoriteErrorState.value = null
        state.favoritePageState.intValue = 1
        state.favoriteHasMoreState.value = false
        state.loadedFavoriteFolderId = null
        state.selectedFolderState.value = null
        state.historyLastCloudSyncAtState.longValue = 0L
        state.bangumiLastCloudSyncAtState.longValue = 0L
        state.favoritesLastCloudSyncAtState.longValue = 0L
        state.favoritesCloudDirtyState.value = false
        state.favoriteFolderLastCloudSyncAtState.value = emptyMap()
        state.historyTabLoadingState.value = false
        state.bangumiTabLoadingState.value = false
        state.favoritesTabLoadingState.value = false
        state.historyCloudDirtyState.value = false
        state.bangumiCloudDirtyState.value = false
        state.playbackHistorySessionRevision = null
        state.latestPlaybackCheckpointId = 0L
        state.pendingBangumiReorderSeasonId = null
        state.bangumiOrderFrozen = false
        if (!authStore.isLoggedIn) {
            loading = false
            state.loadedContentKey = contentKey
            return@LaunchedEffect
        }
        loading = true
        errorMessage = null
        runCatching {
            val profile = BiliApiClient.account(authStore.cookie)
                ?: error("账号登录状态已失效")
            account = profile
            state.loadedContentKey = contentKey
        }.onFailure {
            if (it is CancellationException) throw it
            errorMessage = it.message ?: "账号信息加载失败"
        }
        loading = false
    }

    // TTL is evaluated only when the selected tab becomes visible/active. Waiting on an already
    // visible tab does not create a background request.
    LaunchedEffect(routeActive,
        initialSection,
        contentKey,
        routeActivation.sequence,
        state.bangumiEntryRevision,
        loading,
        account?.mid,
        state.historyCloudDirtyState.value,
        state.bangumiCloudDirtyState.value,
        state.favoritesCloudDirtyState.value,
        state.favoriteFoldersLoadedState.value,
    ) {
        val localCloudMutationReturn =
            (initialSection == MineSection.HISTORY && state.historyCloudDirtyState.value) ||
                (initialSection == MineSection.BANGUMI && state.bangumiCloudDirtyState.value) ||
                (initialSection == MineSection.FAVORITES && state.favoritesCloudDirtyState.value)
        val favoriteFoldersNeedInitialLoad =
            initialSection == MineSection.FAVORITES &&
                !state.favoriteFoldersLoadedState.value
        val historyNeedsInitialLoad =
            initialSection == MineSection.HISTORY &&
                state.historyLastCloudSyncAtState.longValue == 0L &&
                state.historyState.value.isEmpty()
        val bangumiNeedsInitialLoad =
            initialSection == MineSection.BANGUMI &&
                state.bangumiLastCloudSyncAtState.longValue == 0L &&
                state.followedBangumiState.value.isEmpty()
        val bangumiEntryPending = initialSection == MineSection.BANGUMI &&
            state.lastBangumiReorderEntryRevision != state.bangumiEntryRevision
        if (
            !routeActive ||
            loading ||
            account == null ||
            !authStore.isLoggedIn ||
            state.loadedContentKey != contentKey ||
            (
                !routeActivation.shouldRefreshStaleContent &&
                    !localCloudMutationReturn &&
                    !favoriteFoldersNeedInitialLoad &&
                    !historyNeedsInitialLoad &&
                    !bangumiNeedsInitialLoad &&
                    !bangumiEntryPending &&
                    !(initialSection == MineSection.DRAMA && state.dramaSuccessfulAtState.longValue == 0L && state.followedDramaState.value.isEmpty()) &&
                    !(initialSection == MineSection.WATCH_LATER && !state.watchLaterRepository.snapshot.value.loaded)
            ) ||
            // Returning from any nested route is a restore path, not a real Tab re-entry. Do not let
            // an expired TTL refresh replace the list before the saved card focus is restored.
            // A successful local Bangumi follow/unfollow is the exception: its optimistic card is
            // already visible, and one cloud reconciliation is required on this return.
            (state.focusState(initialSection).restoreVideoFocus && !localCloudMutationReturn)
        ) {
            return@LaunchedEffect
        }
        // Mark the entry before any suspend point. If the user immediately opens a card and the
        // player-return path races with the first cloud request, that return must still be treated
        // as the same entry and must not commit the delayed reorder.
        val commitBangumiReorder = bangumiEntryPending
        if (commitBangumiReorder) {
            state.lastBangumiReorderEntryRevision = state.bangumiEntryRevision
            // Commit synchronously at the actual entry. A background snapshot can clear the
            // dirty flag and cancel this effect; it must not cancel the user's delayed reorder.
            state.applyPendingBangumiReorder()
        }
        when (initialSection) {
            MineSection.HISTORY -> {
                if (state.historyCloudDirtyState.value) delay(1_500L)
                refreshHistoryIfNeeded(force = state.historyCloudDirtyState.value)
            }
            MineSection.BANGUMI -> {
                refreshBangumiIfNeeded()
            }
            MineSection.DRAMA -> refreshDramaIfNeeded()
            MineSection.WATCH_LATER -> state.watchLaterRepository.refresh(sessionRevision, authStore.cookie)
            MineSection.FAVORITES -> {
                refreshFavoritesIfNeeded(force = state.favoritesCloudDirtyState.value)
                if (state.favoriteFoldersLoadErrorState.value == null && state.favoriteErrorState.value == null) state.favoritesCloudDirtyState.value = false
            }
        }
    }

    val selectedFolderId = state.selectedFolderState.value?.id
    LaunchedEffect(library, contentKey, selectedFolderId, account?.mid) {
        val id = selectedFolderId ?: return@LaunchedEffect
        if (account == null || !authStore.isLoggedIn) return@LaunchedEffect
        library.folderPage(id).snapshot.collect { snapshot ->
            val page = snapshot.value ?: return@collect
            if (latestMineContentKey != contentKey || state.selectedFolderState.value?.id != id ||
                snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L || snapshot.successfulAtMs == state.favoriteFolderLastCloudSyncAtState.value[id]) return@collect
            state.favoriteResourcesState.value = page.items
            state.favoriteTotalCountState.intValue = page.total
            state.favoritePageState.intValue = page.page
            state.favoriteHasMoreState.value = page.hasMore
            state.favoriteErrorState.value = null
            state.loadedFavoriteFolderId = id
            state.favoriteFolderLastCloudSyncAtState.value = state.favoriteFolderLastCloudSyncAtState.value + (id to snapshot.successfulAtMs)
        }
    }
    LaunchedEffect(routeActivation.sequence, contentKey, selectedFolderId, account?.mid) {
        val folder = state.selectedFolderState.value ?: return@LaunchedEffect
        if (
            !routeActivation.shouldRefreshStaleContent &&
                state.loadedFavoriteFolderId == folder.id
        ) {
            return@LaunchedEffect
        }
        if (
            !authStore.isLoggedIn ||
            state.loadedContentKey != contentKey ||
            state.accountState.value == null
        ) {
            return@LaunchedEffect
        }
        refreshFavoriteFolderIfNeeded(folder)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 34.dp, top = 24.dp, end = 40.dp),
    ) {
        SectionTitle(
            title = "我的",
            subtitle = if (account == null) "使用哔哩哔哩手机客户端扫码登录" else "B 站账号已同步",
        )
        Spacer(Modifier.height(16.dp))

        when {
            forceLogin || !authStore.isLoggedIn -> QrLoginPanel(
                modifier = Modifier.weight(1f),
                onLoggedIn = {
                    onSessionChanged()
                },
            )

            loading && errorMessage == null -> BiliLoadingIndicator(
                message = "正在同步账号与观看记录…",
                modifier = Modifier.weight(1f),
            )
            errorMessage != null -> {
                TvErrorState(message = errorMessage.orEmpty(), loading = loading,
                    onRetry = { if (!loading) reloadKey++ }, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    FocusButton(
                        text = "退出登录",
                        primary = false,
                        onClick = {
                            authStore.removeCurrentAccount()
                            onSessionChanged()
                        },
                    )
                }
            }

            account != null -> {
                val focusState = state.focusState(initialSection)
                // The viewport revision gives the section a fresh saveable identity on every root
                // entry (resetFocusForRootEntry bumps it), so rememberLazyListState initializes at
                // index 0 instead of restoring the old scroll position on the first frame.
                key(initialSection, focusState.rootViewportRevision) {
                    AccountContent(
                    modifier = Modifier.weight(1f),
                    state = state,
                    focusState = focusState,
                    account = account!!,
                history = history,
                initialHistoryCursor = historyCursor,
                initialHistoryHasMore = historyHasMore,
                historyError = historyLoadError,
                followedBangumi = followedBangumi,
                followedBangumiError = followedBangumiLoadError,
                pgcPlaybackState = pgcPlaybackState,
                sessionRevision = sessionRevision,
                favoriteFolders = favoriteFolders,
                favoriteFoldersError = favoriteFoldersLoadError,
                cookie = authStore.cookie,
                initialSection = initialSection,
                onSectionChanged = onSectionChanged,
                onOpenVideo = onOpenVideo,
                onOpenFavorites = onOpenFavorites,
                onPlayHistoryVideo = onPlayHistoryVideo,
                onLogout = {
                    authStore.removeCurrentAccount()
                    onSessionChanged()
                },
                onRetryAccountContent = ::retryCurrentSection,
                retryingContent = retryingContent,
            )
                }
            }
        }
    }
}


@Composable
private fun AccountSectionLoadError(
    message: String,
    loading: Boolean = false,
    onRetry: () -> Unit,
) {
    TvErrorState(message = message, onRetry = onRetry, loading = loading)
}

internal enum class AccountTab(val title: String) {
    History("观看历史"),
    Bangumi("我的追番"),
    Drama("我的追剧"),
    WatchLater("稍后再看"),
    Favorites("我的收藏"),
}

@Composable
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun AccountContent(
    modifier: Modifier = Modifier,
    state: MineScreenState,
    focusState: MineSectionFocusState,
    account: AccountInfo,
    history: List<VideoItem>,
    initialHistoryCursor: String,
    initialHistoryHasMore: Boolean,
    followedBangumi: List<VideoItem>,
    historyError: String?,
    followedBangumiError: String?,
    pgcPlaybackState: PgcPlaybackState,
    sessionRevision: Int,
    favoriteFolders: List<FavoriteFolder>,
    favoriteFoldersError: String?,
    cookie: String,
    initialSection: MineSection,
    onSectionChanged: (MineSection) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onPlayHistoryVideo: (VideoItem) -> Unit,
    onLogout: () -> Unit,
    onRetryAccountContent: () -> Unit,
    retryingContent: Boolean,
    onOpenFavorites: ((FavoriteFolder) -> Unit)?,
) {
    val selectedTab = initialSection.toAccountTab()
    val sharedLibrary = LocalAccountLibrary.current
    val inputModeManager = LocalInputModeManager.current
    val persistedRowFocusState = focusState.rowFocusState
    var loadedHistory by state.historyState
    var historyCursor by state.historyCursorState
    var historyHasMore by state.historyHasMoreState
    var loadedBangumi by state.followedBangumiState
    var bangumiHasMore by state.bangumiHasMoreState
    var selectedFolder by state.selectedFolderState
    var favoriteResources by state.favoriteResourcesState
    var favoriteTotalCount by state.favoriteTotalCountState
    var favoriteLoading by state.favoriteLoadingState
    var accountLoadingMore by state.accountLoadingMoreState
    var favoritePage by state.favoritePageState
    var favoriteHasMore by state.favoriteHasMoreState
    var favoriteError by state.favoriteErrorState
    var accountLoadMoreKey by state.accountLoadMoreKeyState
    var accountLoadMoreError by state.accountLoadMoreErrorState
    var pendingTabFocus by state.pendingTabFocusState
    val historyTabLoading = state.historyTabLoadingState.value
    val bangumiTabLoading = state.bangumiTabLoadingState.value
    val favoritesTabLoading = state.favoritesTabLoadingState.value
    val favoriteFoldersLoaded = state.favoriteFoldersLoadedState.value
    val displayedBangumi = pgcPlaybackState.applyTo(
        videos = loadedBangumi,
        sessionRevision = sessionRevision,
    )
    val displayedDrama = pgcPlaybackState.applyTo(state.followedDramaState.value, sessionRevision)
    val watchLaterSnapshot by state.watchLaterRepository.snapshot.collectAsState()
    val watchLaterResources = watchLaterSnapshot.resources
    var watchLaterDeleteTarget by remember { mutableStateOf<FavoriteResource?>(null) }
    var watchLaterDeleteLoading by remember { mutableStateOf(false) }
    var watchLaterDeleteError by remember { mutableStateOf<String?>(null) }
    val favoritePlayableVideos = favoriteResources.mapNotNull { resource ->
        resource.video.takeIf { resource.isPlayable }
    }
    var historyDeleteTarget by remember { mutableStateOf<VideoItem?>(null) }
    var historyDeleteLoading by remember { mutableStateOf(false) }
    var historyDeleteError by remember { mutableStateOf<String?>(null) }
    val accountScope = rememberCoroutineScope()
    val tabRefreshLoading = when (initialSection) {
        MineSection.HISTORY -> historyTabLoading
        MineSection.BANGUMI -> bangumiTabLoading
        MineSection.DRAMA -> state.dramaLoadingState.value
        MineSection.WATCH_LATER -> watchLaterSnapshot.loading
        MineSection.FAVORITES -> favoritesTabLoading || favoriteLoading
    }
    val tabRefreshError = when (initialSection) {
        MineSection.HISTORY -> historyError
        MineSection.BANGUMI -> followedBangumiError
        MineSection.DRAMA -> state.dramaErrorState.value
        MineSection.WATCH_LATER -> watchLaterSnapshot.error
        MineSection.FAVORITES -> favoriteFoldersError ?: favoriteError
    }
    val tabHasVisibleContent = when (initialSection) {
        MineSection.HISTORY -> loadedHistory.isNotEmpty()
        MineSection.BANGUMI -> displayedBangumi.isNotEmpty()
        MineSection.DRAMA -> displayedDrama.isNotEmpty()
        MineSection.WATCH_LATER -> watchLaterResources.isNotEmpty()
        MineSection.FAVORITES -> favoriteFolders.isNotEmpty() || favoriteResources.isNotEmpty()
    }

    LaunchedEffect(selectedTab) {
        state.accountLoadMoreGate.reset()
        accountLoadingMore = false
        accountLoadMoreError = null
        accountLoadMoreKey = 0
    }

    fun requestAccountLoadMore() {
        val hasMore = when (selectedTab) {
            AccountTab.History -> historyHasMore
            AccountTab.Bangumi -> bangumiHasMore
            AccountTab.Drama -> state.dramaHasMoreState.value
            AccountTab.WatchLater -> false
            AccountTab.Favorites -> selectedFolder != null && favoriteHasMore
        }
        val tabLoading = when (selectedTab) {
            AccountTab.History -> historyTabLoading
            AccountTab.Bangumi -> bangumiTabLoading
            AccountTab.Drama -> state.dramaLoadingState.value
            AccountTab.WatchLater -> watchLaterSnapshot.loading
            AccountTab.Favorites -> favoritesTabLoading
        }
        val tabError = when (initialSection) {
            MineSection.HISTORY -> historyError
            MineSection.BANGUMI -> followedBangumiError
            MineSection.DRAMA -> state.dramaErrorState.value
            MineSection.WATCH_LATER -> watchLaterSnapshot.error
            MineSection.FAVORITES -> favoriteFoldersError ?: favoriteError
        }
        if (state.accountLoadMoreGate.tryRequest(
                !favoriteLoading && !accountLoadingMore && !tabLoading && tabError == null && hasMore,
            )
        ) {
            accountLoadMoreKey++
        }
    }

    LaunchedEffect(accountLoadMoreKey, selectedTab, selectedFolder?.id) {
        if (accountLoadMoreKey == 0 || favoriteLoading || accountLoadingMore) {
            state.accountLoadMoreGate.complete()
            return@LaunchedEffect
        }
        accountLoadingMore = true
        try {
            when (selectedTab) {
                AccountTab.WatchLater -> Unit
                AccountTab.Drama -> if (state.dramaHasMoreState.value) {
                    val repository = pgcPlaybackState.followedDramaRepository
                    repository.loadMore(pgcPlaybackState.followedBangumiScope ?: accountScope,
                        cookie, account.mid, sessionRevision)
                    val snapshot = repository.snapshot.first {
                        it.sessionRevision != sessionRevision || it.mid != account.mid || !it.loadingMore
                    }
                    snapshot.loadMoreError?.let { error(it) }
                }
                AccountTab.History -> if (historyHasMore) {
                    val page = BiliApiClient.historyPage(cookie, historyCursor)
                    loadedHistory = if (state.historyOrderFrozen) {
                        // 冻结期间加载更多同样保序：已有条目原位更新、新条目追加末尾。
                        mergeFreshHistoryPageFrozen(loadedHistory, page.items)
                    } else {
                        mergeFreshHistoryPage(loadedHistory, page.items)
                    }
                    historyCursor = page.nextCursor
                    historyHasMore = page.hasMore
                }

                AccountTab.Bangumi -> if (bangumiHasMore) {
                    val repository = pgcPlaybackState.followedBangumiRepository
                    repository.loadMore(pgcPlaybackState.followedBangumiScope ?: accountScope,
                        cookie, account.mid, sessionRevision)
                    val snapshot = repository.snapshot.first {
                        it.sessionRevision != sessionRevision || it.mid != account.mid || !it.loadingMore
                    }
                    snapshot.loadMoreError?.let { error(it) }
                    // The shared collector appends cards without changing retained order/focus.
                }

                AccountTab.Favorites -> {
                    val folder = selectedFolder
                    if (folder != null && favoriteHasMore) {
                        val nextPage = favoritePage + 1
                        val page = BiliApiClient.favoriteFolderPage(
                            cookie = cookie,
                            folderId = folder.id,
                            page = nextPage,
                            knownKeys = favoriteResources.mapTo(hashSetOf(), FavoriteResource::key),
                            knownTotal = folder.mediaCount,
                        )
                        favoriteResources = appendDistinctBy(
                            favoriteResources,
                            page.items,
                            FavoriteResource::key,
                        )
                        favoritePage = page.page
                        favoriteTotalCount = maxOf(favoriteTotalCount, page.total)
                        favoriteHasMore = page.hasMore
                    }
                }
            }
            accountLoadMoreError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            accountLoadMoreError = error.message ?: "加载下一页失败"
            DiagnosticLogger.error(
                category = "mine",
                name = "load_more_failed",
                throwable = error,
                fields = mapOf("section" to selectedTab.name),
            )
        } finally {
            accountLoadingMore = false
            state.accountLoadMoreGate.complete()
        }
    }

    val accountPrefetchStrategy = remember { TvSectionPrefetchStrategy() }
    LaunchedEffect(accountPrefetchStrategy) {
        withFrameNanos { }
        delay(600L)
        accountPrefetchStrategy.enable()
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = focusState.firstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = focusState.firstVisibleItemScrollOffset,
        prefetchStrategy = accountPrefetchStrategy,
    )
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()
    val manualBringIntoViewSpec = com.bili.tv.ui.components.rememberNoOpTvBringIntoViewSpec()
    val posterTab = selectedTab == AccountTab.Bangumi || selectedTab == AccountTab.Drama
    var posterHorizontalScrollJob by remember { mutableStateOf<Job?>(null) }
    var posterTabEntryJob by remember { mutableStateOf<Job?>(null) }
    fun cancelPosterViewportMoves() {
        posterHorizontalScrollJob?.cancel()
        posterHorizontalScrollJob = null
        posterTabEntryJob?.cancel()
        posterTabEntryJob = null
    }
    val focusRows = remember(
        selectedTab,
        loadedHistory,
        displayedBangumi,
        displayedDrama,
        watchLaterResources,
        favoriteFolders,
        selectedFolder?.id,
        favoriteResources,
        state.historyFrozenLayout,
    ) {
        accountFocusRows(
            selectedTab = selectedTab,
            history = loadedHistory,
            bangumi = displayedBangumi,
            drama = displayedDrama,
            watchLater = watchLaterResources,
            favoriteFolders = favoriteFolders,
            selectedFolder = selectedFolder,
            favoriteResources = favoriteResources,
            frozenLayout = state.historyFrozenLayout,
        )
    }
    /**
     * The single Bangumi-first-row landing shared by both entry paths: an Up from the second
     * row (via the row-transition wiring) and a Down from the "我的追番" tab/标题 (via
     * [focusPosterFirstRowFromTabDown]) must end on the exact same bottom-aligned viewport.
     * Delegates to the dedicated [animateBangumiFirstRowIntoView] helper — never the generic
     * content-anchor scroll that would leave the first row's subtitle clipped.
     */
    suspend fun landPosterFirstRowIntoView(targetIndex: Int) {
        listState.animateBangumiFirstRowIntoView(targetIndex)
    }
    val rowFocusState = rememberStableFocusRowState(
        state = persistedRowFocusState,
        rowKeys = focusRows.keys,
        animateRowIntoView = { fromKey, rowKey ->
            cancelPosterViewportMoves()
            val fromIndex = focusRows.itemIndices[fromKey]
            val targetIndex = focusRows.itemIndices[rowKey]
            if (fromIndex != null && targetIndex != null) {
                val firstRowKey = focusRows.keys.firstOrNull()
                if (
                    posterTab &&
                    rowKey == firstRowKey &&
                    fromIndex > targetIndex
                ) {
                    // Up from the second row landing on the Bangumi first row: the profile card
                    // and tabs must be visible in the same action the first-row focus is
                    // requested (first card or preferred column). This is one of the two entry
                    // paths into the Bangumi first row (the other is a Down from the
                    // "我的追番" tab/标题); both must produce the identical bottom-aligned
                    // viewport via the single shared landing helper — the position that reveals
                    // as much of the profile/tabs above as physically possible without the
                    // beta05 scrollToItem(0) teleport that flashed the viewport and clipped the
                    // subtitle at the screen bottom.
                    landPosterFirstRowIntoView(targetIndex)
                } else if (posterTab) {
                    listState.animateItemIntoView(targetIndex)
                } else {
                    listState.animateContentRowIntoView(targetIndex)
                }
            }
        },
    ) { rowKey ->
        focusRows.itemIndices[rowKey]?.let { listState.scrollContentRowIntoView(it) }
    }
    val tabFocusRequesters = remember {
        AccountTab.entries.associateWith { FocusRequester() }
    }
    var focusedTab by remember { mutableStateOf<AccountTab?>(null) }
    val openVideoWithRestore: (VideoItem) -> Unit = { video ->
        if (selectedTab == AccountTab.Bangumi) state.freezeBangumiOrder()
        if (selectedTab == AccountTab.Drama) state.dramaOrderFrozen = true
        focusState.selectedVideoId = video.id
        focusState.restoreVideoFocus = true
        onOpenVideo(video)
    }
    val playHistoryVideoWithRestore: (VideoItem) -> Unit = { video ->
        focusState.selectedVideoId = video.id
        focusState.restoreVideoFocus = true
        // 历史方案B：从 History 打开已存在视频前开启冻结，播放期间的 checkpoint 与刷新
        // 都原位保序，返回时现有 saved viewport + row focus 恢复路径直接落在原卡片。
        if (loadedHistory.any { it.id == video.id }) {
            state.freezeHistoryOrder()
        }
        onPlayHistoryVideo(video)
    }

    suspend fun requestSelectedContentFocus(): Boolean {
        cancelPosterViewportMoves()
        rowFocusState.cancelVerticalMoves()
        if (!rowFocusState.hasSelectedItem()) {
            // No row to restore (e.g. the video is no longer in the list): fall back to the tab
            // bar at the very top. Like the Up-from-first-row path this must be a non-animated
            // scrollToItem so the list never slides visibly.
            runCatching { listState.scrollToItem(index = 0) }
            return requestFocusConfirmed(
                requester = tabFocusRequesters.getValue(selectedTab),
                isFocused = { focusedTab == selectedTab },
                attempts = 4,
            )
        }

        // Pin the saved pre-play viewport with a non-animated scrollToItem before AND after the
        // focus request: requestSelectedItem can trigger ensureRowVisible/anchor scrolling that
        // would otherwise slide the list away from the saved position. The video's row was
        // visible when the viewport was saved (the user just pressed play on it), so the pinned
        // viewport always recomposes that row and the focus lands without any list movement.
        val restoreIndex = focusState.firstVisibleItemIndex
        val restoreOffset = focusState.firstVisibleItemScrollOffset
        if (listState.firstVisibleItemIndex != restoreIndex || listState.firstVisibleItemScrollOffset != restoreOffset) {
            runCatching { listState.scrollToItem(restoreIndex, restoreOffset) }
        }
        val restored = rowFocusState.requestSelectedItem()
        if (listState.firstVisibleItemIndex != restoreIndex || listState.firstVisibleItemScrollOffset != restoreOffset) {
            runCatching { listState.scrollToItem(restoreIndex, restoreOffset) }
        }
        return restored
    }

    suspend fun focusSelectedTabAtTop() {
        rowFocusState.cancelVerticalMoves()
        cancelPosterViewportMoves()
        runCatching { listState.scrollToItem(index = 0) }
        withFrameNanos { }
        requestFocusConfirmed(
            requester = tabFocusRequesters.getValue(selectedTab),
            isFocused = { focusedTab == selectedTab },
            attempts = 8,
        )
    }

    /**
     * Down from the "我的追番" tab/标题 into the Bangumi first poster row. The beta06
     * second-row Up path animates a bottom-aligned landing so the whole first row (poster, title
     * and the "看到…" subtitle) rests on the viewport end; entering the same row from the tab
     * must produce the identical animated scroll and final viewport instead of Compose's spatial
     * search dropping focus onto the clipped row while the viewport stays at the absolute top.
     * Animates through the same [landPosterFirstRowIntoView] helper and transfers focus to the
     * first card as soon as the row becomes composed, preserving the preferred column like any
     * other vertical move.
     */
    suspend fun focusPosterFirstRowFromTabDown(): Boolean {
        val firstRowKey = focusRows.keys.firstOrNull() ?: return false
        val targetIndex = focusRows.itemIndices[firstRowKey] ?: return false
        rowFocusState.cancelVerticalMoves()
        cancelPosterViewportMoves()
        rowFocusState.markVerticalTarget(firstRowKey)
        val entryJob = currentCoroutineContext()[Job]
        posterTabEntryJob = entryJob
        try {
            return coroutineScope {
                val scrollJob = launch { landPosterFirstRowIntoView(targetIndex) }
                val focused = rowFocusState.requestRow(firstRowKey)
                scrollJob.join()
                focused || rowFocusState.requestRow(firstRowKey)
            }
        } finally {
            if (posterTabEntryJob === entryJob) posterTabEntryJob = null
        }
    }

    val ownedViewportRevision = focusState.rootViewportRevision
    DisposableEffect(focusState, rowFocusState, listState, ownedViewportRevision) {
        focusState.requestSelectedVideoFocus = {
            requestSelectedContentFocus()
        }
        onDispose {
            // resetFocusForRootEntry/resetFocusForTabSwitch increments the revision before the
            // old composition is disposed. Do not let that outgoing list write its stale
            // position over the freshly reset target viewport.
            if (focusState.rootViewportRevision == ownedViewportRevision) {
                focusState.firstVisibleItemIndex = listState.firstVisibleItemIndex
                focusState.firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
            }
            focusState.requestSelectedVideoFocus = { false }
        }
    }
    LaunchedEffect(listState, ownedViewportRevision) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            if (focusState.rootViewportRevision == ownedViewportRevision) {
                focusState.firstVisibleItemIndex = index
                focusState.firstVisibleItemScrollOffset = offset
            }
        }
    }
    LaunchedEffect(pendingTabFocus, selectedTab) {
        if (pendingTabFocus != initialSection) return@LaunchedEffect
        // The target section was already reset to the top before the route switch
        // (resetFocusForTabSwitch), so this is only a safety reposition. It must never animate:
        // the first frame already composes at index 0 and an animated scroll would replay a
        // visible bottom-to-top jump from the stale viewport.
        runCatching { listState.scrollToItem(index = 0) }
        val requester = tabFocusRequesters.getValue(selectedTab)
        val restored = requestFocusConfirmed(
            requester = requester,
            isFocused = { focusedTab == selectedTab },
            attempts = 4,
            retryDelayMs = 40L,
        )
        DiagnosticLogger.event(
            category = "focus",
            name = "mine_tab_focus_restore",
            fields = mapOf("restored" to restored, "section" to initialSection.name),
        )
        if (state.pendingTabFocusState.value == initialSection) {
            state.pendingTabFocusState.value = null
        }
    }
    val routeActive = LocalRouteActive.current
    LaunchedEffect(routeActive, focusState.restoreFolderFocus) {
        if (!routeActive || !focusState.restoreFolderFocus) return@LaunchedEffect
        if (!requestSelectedContentFocus()) focusSelectedTabAtTop()
        focusState.restoreFolderFocus = false
    }
    // Metadata/progress updates keep this value equal, so they cannot cancel a return restore.
    val returnFocusTarget = when (selectedTab) {
        AccountTab.History -> historyFocusTarget(loadedHistory, focusState.selectedVideoId, state.historyFrozenLayout)
            ?.let { AccountVideoFocusTarget(it.rowKey, it.itemIndex, it.itemCount) }
        AccountTab.Bangumi -> bangumiFocusTarget(loadedBangumi, focusState.selectedVideoId)
        AccountTab.Drama -> bangumiFocusTarget(displayedDrama, focusState.selectedVideoId, "drama")
        AccountTab.WatchLater -> favoriteResourceFocusTarget(0L, watchLaterResources, focusState.selectedVideoId, "watchlater")
        AccountTab.Favorites -> selectedFolder?.let { folder ->
            favoriteResourceFocusTarget(folder.id, favoriteResources, focusState.selectedVideoId)
        }
    }
    val returnFocusReady = mineReturnFocusReady(
        targetAvailable = returnFocusTarget != null,
        contentLoading = accountLoadingMore || favoriteLoading || tabRefreshLoading,
    )
    // Root-entry resets now happen before the route switch (MineScreenState.resetFocusForRootEntry)
    // so the first frame already composes at the top. A reset here would run after the first frame
    // and replay the stale viewport, so only the video-return restore below is kept.
    LaunchedEffect(routeActive,
        focusState.restoreVideoFocus,
        selectedTab,
        returnFocusTarget,
        returnFocusReady,
    ) {
        if (
            !routeActive ||
            !focusState.restoreVideoFocus ||
            !returnFocusReady
        ) {
            return@LaunchedEffect
        }
        // Rebuild the target from the current data only. If the old card disappeared, an old row
        // selection must not make requestSelectedContentFocus land on an unrelated card.
        rowFocusState.clearSelection()
        // Every Mine section maps the video the user pressed play on back to its grid row BEFORE
        // the focus request, so the saved viewport and the re-selected row key always agree: the
        // focus must land on the exact card that sits inside the pinned viewport, never on a row
        // that is off-screen or on a stale viewport that shows a different row.
        val startedAt = android.os.SystemClock.elapsedRealtime()
        returnFocusTarget?.let { target ->
            rowFocusState.selectItem(key = target.rowKey, index = target.itemIndex, itemCount = target.itemCount)
        }
        if (returnFocusTarget == null) {
            // The card may have been deleted, unfollowed, or omitted by a refreshed page. Clear
            // the stale id before the tab fallback so a later shell return cannot retry it.
            focusState.selectedVideoId = null
        }
        inputModeManager.requestInputMode(InputMode.Keyboard)
        // History, bangumi and favorites must ALL return to the exact pre-play viewport:
        // requestSelectedItem can trigger ensureRowVisible/anchor scrolling, so the saved
        // index/offset is pinned with a non-animated scrollToItem right before AND right after
        // the focus request. Never animate here — a visible top-to-bottom slide is exactly what
        // this restore is meant to prevent.
        val restored = requestSelectedContentFocus()
        if (!restored) focusSelectedTabAtTop()
        DiagnosticLogger.event(
            category = "focus",
            name = "mine_video_restore",
            fields = mapOf("restored" to restored, "section" to initialSection.name,
                "elapsedMs" to (android.os.SystemClock.elapsedRealtime() - startedAt)),
        )
        focusState.restoreVideoFocus = false
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides manualBringIntoViewSpec) {
        Box(modifier = modifier.fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("mine-scroll-content")
                    .throttleTvVerticalKeys(verticalKeyThrottle),
                contentPadding = PaddingValues(start = 4.dp, end = 14.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
        item(key = "profile") {
            Box(Modifier.testTag("mine-profile-card")) {
                AccountHeader(account = account, onLogout = onLogout)
            }
        }
        item(key = "account-tabs") {
            AccountTabBar(
                selectedTab = selectedTab,
                focusRequesters = tabFocusRequesters,
                onFocused = { tab, focused ->
                    if (focused) {
                        focusedTab = tab
                    } else if (focusedTab == tab) {
                        focusedTab = null
                    }
                },
                onDownFocusRequested = if (
                    (selectedTab == AccountTab.Bangumi || selectedTab == AccountTab.Drama) &&
                    focusRows.keys.firstOrNull() != null
                ) {
                    // Down from the "我的追番" tab/标题 enters the Bangumi first poster row: use
                    // the exact same bottom-aligned landing as the second-row Up path. History
                    // and Favorites keep their default traversal below the tab bar.
                    ::focusPosterFirstRowFromTabDown
                } else {
                    null
                },
                onSelect = { tab ->
                    val section = tab.toMineSection()
                    pendingTabFocus = section
                    if (section != initialSection) {
                        // Reset the target section synchronously, before the root nav switches to
                        // it, so the new composition's first frame is already at the top instead of
                        // replaying the stale viewport and then animating back down. The target is
                        // never the section with a pending Detail/Player back-restore (that restore
                        // belongs to the currently shown initialSection, which is left untouched).
                        state.resetFocusForTabSwitch(section)
                        onSectionChanged(section)
                    } else {
                        onRetryAccountContent()
                    }
                },
            )
        }
        when (selectedTab) {
            AccountTab.Bangumi, AccountTab.Drama -> {
                val drama = selectedTab == AccountTab.Drama
                val prefix = if (drama) "drama" else "bangumi"
                val label = if (drama) "追剧" else "追番"
                val videos = if (drama) displayedDrama else displayedBangumi
                val loading = if (drama) state.dramaLoadingState.value else bangumiTabLoading
                val error = if (drama) state.dramaErrorState.value else followedBangumiError
                when {
                    error != null && videos.isEmpty() -> item(key = "$prefix-load-error") {
                        AccountSectionLoadError(error, retryingContent || tabRefreshLoading, onRetryAccountContent)
                    }
                    loading && videos.isEmpty() -> item(key = "$prefix-loading") {
                        BiliLoadingIndicator(message = "正在加载${label}列表…", modifier = Modifier.fillMaxWidth().height(250.dp))
                    }
                    else -> {
                        accountVideoGrid(prefix, "全部$label", "暂无${label}内容",
                        "在作品详情页点击“$label”后，会显示在这里", videos, rowFocusState, poster = true,
                        onPosterHorizontalFocusMoved = { rowKey ->
                            cancelPosterViewportMoves()
                            posterHorizontalScrollJob = accountScope.launch {
                                withFrameNanos { }
                                focusRows.itemIndices[rowKey]?.let { listState.animateItemIntoView(it) }
                            }
                        },
                        onFirstRowUpFocusRequested = ::focusSelectedTabAtTop, onOpenVideo = openVideoWithRestore)
                        item(key = "$prefix-load-more") {
                            InfiniteLoadTrigger(
                                itemCount = videos.size,
                                loading = accountLoadingMore,
                                hasMore = if (drama) state.dramaHasMoreState.value else bangumiHasMore,
                                errorMessage = accountLoadMoreError,
                                onLoadMore = ::requestAccountLoadMore,
                            )
                        }
                    }
                }
            }
            AccountTab.WatchLater -> {
                item(key = "watchlater-heading") {
                    AccountSectionHeading(title = "稍后再看", subtitle = "长按确认键移除单条内容")
                }
                when {
                    watchLaterSnapshot.loading && watchLaterResources.isEmpty() -> item(key = "watchlater-loading") {
                        BiliLoadingIndicator(message = "正在加载稍后再看…", modifier = Modifier.fillMaxWidth().height(250.dp))
                    }
                    watchLaterSnapshot.error != null && watchLaterResources.isEmpty() -> item(key = "watchlater-error") {
                        AccountSectionLoadError(watchLaterSnapshot.error.orEmpty(), retryingContent || tabRefreshLoading, onRetryAccountContent)
                    }
                    else -> accountFavoriteResourceGrid("watchlater", watchLaterResources, rowFocusState,
                        "暂无稍后再看", "播放时打开「更多」，即可加入稍后再看", openVideoWithRestore,
                        onFirstRowUpFocusRequested = ::focusSelectedTabAtTop,
                        onRemove = { watchLaterDeleteTarget = it; watchLaterDeleteError = null })
                }
            }
            AccountTab.History -> {
                if (historyError != null && loadedHistory.isEmpty()) {
                    item(key = "history-load-error") {
                        AccountSectionLoadError(
                            message = historyError.orEmpty(),
                            onRetry = onRetryAccountContent,
                        loading = retryingContent || tabRefreshLoading,
                        )
                    }
                } else if (historyTabLoading && loadedHistory.isEmpty()) {
                    item(key = "history-loading") {
                        BiliLoadingIndicator(
                            message = "正在加载观看历史…",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp),
                        )
                    }
                } else {
                    historyVideoSections(
                        videos = loadedHistory,
                        focusState = rowFocusState,
                        frozenLayout = state.historyFrozenLayout,
                        onFirstRowUpFocusRequested = ::focusSelectedTabAtTop,
                        onOpenVideo = playHistoryVideoWithRestore,
                        onRequestDelete = {
                            historyDeleteError = null
                            historyDeleteTarget = it
                        },
                    )
                }
                if (historyError == null || loadedHistory.isNotEmpty()) {
                    item(key = "history-load-more") {
                        InfiniteLoadTrigger(
                            itemCount = loadedHistory.size,
                            loading = accountLoadingMore,
                            hasMore = historyHasMore,
                            errorMessage = accountLoadMoreError,
                            onLoadMore = ::requestAccountLoadMore,
                        )
                    }
                }
            }

            AccountTab.Favorites -> {
                item(key = "favorites-heading") {
                    AccountSectionHeading(
                        title = "收藏夹",
                        subtitle = if (favoriteFolders.isEmpty()) null else "${favoriteFolders.size} 个收藏夹",
                    )
                }
                if (favoriteFoldersError != null && favoriteFolders.isEmpty()) {
                    item(key = "favorites-load-error") {
                        AccountSectionLoadError(
                            message = favoriteFoldersError.orEmpty(),
                            onRetry = onRetryAccountContent,
                        loading = retryingContent || tabRefreshLoading,
                        )
                    }
                } else if ((!favoriteFoldersLoaded || favoritesTabLoading) && favoriteFolders.isEmpty()) {
                    item(key = "favorites-loading") {
                        BiliLoadingIndicator(
                            message = "正在加载收藏夹…",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(250.dp),
                        )
                    }
                } else if (favoriteFolders.isEmpty()) {
                    item(key = "favorites-empty") {
                        TvEmptyState(
                            title = "暂无收藏夹",
                            description = "收藏视频后，会显示在这里",
                            modifier = Modifier.height(250.dp),
                        )
                    }
                } else {
                    val folderRows = favoriteFolders.chunked(4)
                    val firstFolderRowKey = "folder-row-${folderRows.first().first().id}"
                    rowItems(folderRows, key = { row -> "folder-row-${row.first().id}" }) { row ->
                        val rowKey = "folder-row-${row.first().id}"
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val cardWidth = (maxWidth - 54.dp) / 4f
                            StableFocusRow(
                                itemCount = row.size,
                                state = rowFocusState,
                                rowKey = rowKey,
                                modifier = Modifier.fillMaxWidth(),
                                onUpFocusRequested = ::focusSelectedTabAtTop
                                    .takeIf { rowKey == firstFolderRowKey },
                            ) { index, focusModifier ->
                                val folder = row[index]
                                DashboardFolderCard(
                                    modifier = focusModifier.width(cardWidth),
                                    video = dashboardFolderVideo(folder),
                                    onClick = {
                                        focusState.firstVisibleItemIndex = listState.firstVisibleItemIndex
                                        focusState.firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset
                                        focusState.restoreFolderFocus = true
                                        onOpenFavorites?.invoke(folder)
                                    },
                                )
                            }
                        }
                    }
                }


            }
        }
        }
        if (tabHasVisibleContent && !(selectedTab == AccountTab.Favorites && favoriteError != null && favoriteResources.isEmpty())) {
            TvRefreshStatus(
                errorMessage = tabRefreshError,
                onRetry = onRetryAccountContent,
                loading = retryingContent || tabRefreshLoading,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp),
            )
        }
        }
    }

    watchLaterDeleteTarget?.let { resource ->
        WatchLaterRemoveDialog(resource.title, watchLaterDeleteLoading, watchLaterDeleteError,
            onDismiss = {
                if (!watchLaterDeleteLoading) { watchLaterDeleteTarget = null; watchLaterDeleteError = null
                    accountScope.launch { rowFocusState.requestSelectedItem() } }
            },
            onRemove = {
                if (!watchLaterDeleteLoading) {
                    watchLaterDeleteLoading = true
                    watchLaterDeleteError = null
                    accountScope.launch {
                        try {
                            val oldIndex = watchLaterResources.indexOfFirst { it.key == resource.key }
                            state.watchLaterRepository.set(resource.video ?: watchLaterRemovalVideo(resource), sessionRevision, cookie, false)
                            watchLaterDeleteTarget = null
                            watchLaterDeleteLoading = false
                            val updated = state.watchLaterRepository.snapshot.value.resources
                            val next = updated.getOrNull(oldIndex.coerceIn(0, (updated.size - 1).coerceAtLeast(0)))
                            rowFocusState.clearSelection()
                            withFrameNanos { }
                            if (next == null) focusSelectedTabAtTop() else {
                                resourceFocusTarget("watchlater", updated, next.key)?.let {
                                    rowFocusState.selectItem(it.rowKey, it.itemIndex, it.itemCount)
                                }
                                rowFocusState.requestSelectedItem(alignBeforeFocus = true)
                            }
                        } catch (error: CancellationException) { throw error }
                        catch (error: Exception) { watchLaterDeleteError = error.message ?: "移除失败，请重试" }
                        finally { watchLaterDeleteLoading = false }
                    }
                }
            })
    }

    historyDeleteTarget?.let { video ->
        HistoryDeleteDialog(
            video = video,
            loading = historyDeleteLoading,
            errorMessage = historyDeleteError,
            onDismiss = {
                if (!historyDeleteLoading) {
                    historyDeleteTarget = null
                    historyDeleteError = null
                }
            },
            onDelete = {
                if (historyDeleteLoading) return@HistoryDeleteDialog
                historyDeleteLoading = true
                historyDeleteError = null
                accountScope.launch {
                    runCatching { BiliApiClient.deleteHistory(video, cookie) }
                        .onSuccess {
                            val removedIndex = loadedHistory.indexOfFirst { it.id == video.id }
                            val updatedHistory = loadedHistory.filterNot { it.id == video.id }
                            loadedHistory = updatedHistory
                            sharedLibrary?.removeHistory(video.id)
                            historyDeleteTarget = null
                            historyDeleteLoading = false
                            if (updatedHistory.isEmpty()) {
                                rowFocusState.clearSelection()
                                runCatching { listState.animateScrollToItem(0) }
                                withFrameNanos { }
                                runCatching {
                                    tabFocusRequesters.getValue(AccountTab.History).requestFocus()
                                }
                            } else {
                                val nextIndex = removedIndex
                                    .coerceAtLeast(0)
                                    .coerceAtMost(updatedHistory.lastIndex)
                                val nextVideo = updatedHistory[nextIndex]
                                focusState.selectedVideoId = nextVideo.id
                                historyFocusTarget(updatedHistory, nextVideo.id, state.historyFrozenLayout)?.let { target ->
                                    rowFocusState.selectItem(
                                        key = target.rowKey,
                                        index = target.itemIndex,
                                        itemCount = target.itemCount,
                                    )
                                }
                                delay(80)
                                rowFocusState.requestSelectedItem(alignBeforeFocus = true)
                            }
                        }
                        .onFailure { error ->
                            historyDeleteLoading = false
                            historyDeleteError = error.message ?: "删除历史记录失败"
                        }
                }
            },
        )
    }
}


@Composable
private fun AccountHeader(account: AccountInfo, onLogout: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth(0.96f)
            .height(122.dp)
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFF191D2E),
                        Color(0xFF20294B),
                        Color(0xFF302342),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            ) {
                AsyncImage(
                    model = account.avatarUrl,
                    contentDescription = account.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(BiliSurface),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = account.name.ifBlank { "B站用户" },
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (account.vipLabel.isBlank()) {
                            Modifier.weight(1f)
                        } else {
                            Modifier.widthIn(max = 520.dp)
                        },
                    )
                    if (account.vipLabel.isNotBlank()) {
                        Text(
                            text = account.vipLabel,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(BiliPink)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "UID ${account.mid}  ·  Lv${account.level}",
                    color = BiliTextSecondary,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.14f))
                        .padding(horizontal = 13.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountStat(label = "硬币", value = formatCoins(account.coins))
                    AccountStat(label = "动态", value = formatAccountCount(account.dynamicCount))
                    AccountStat(label = "关注", value = formatAccountCount(account.following))
                    AccountStat(label = "粉丝", value = formatAccountCount(account.followers))
                }
            }

            ProfileActionButton(text = "退出登录", onClick = onLogout)
        }
    }
}

@Composable
private fun ProfileActionButton(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "profileActionScale")
    val background by animateColorAsState(
        if (focused) BiliPink else Color.White.copy(alpha = 0.08f),
        label = "profileActionBackground",
    )
    val borderColor by animateColorAsState(
        if (focused) BiliPink else Color.White.copy(alpha = 0.18f),
        label = "profileActionBorder",
    )

    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(11.dp))
            .diagnosticFocus("AccountPlaceholderScreens:5").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun AccountStat(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(value, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(label, color = BiliTextSecondary, fontSize = 11.sp)
    }
}

private data class AccountFocusRows(
    val keys: List<Any>,
    val itemIndices: Map<Any, Int>,
)

private fun accountFocusRows(
    selectedTab: AccountTab,
    history: List<VideoItem>,
    bangumi: List<VideoItem>,
    drama: List<VideoItem>,
    watchLater: List<FavoriteResource>,
    favoriteFolders: List<FavoriteFolder>,
    selectedFolder: FavoriteFolder?,
    favoriteResources: List<FavoriteResource>,
    frozenLayout: HistoryFrozenLayout?,
): AccountFocusRows {
    val itemIndices = linkedMapOf<Any, Int>()
    var itemIndex = 2 // Account profile and tab bar are always the first two items.

    fun addRow(key: Any) {
        itemIndices[key] = itemIndex++
    }

    when (selectedTab) {
        AccountTab.History -> {
            if (history.isEmpty()) {
                itemIndex++
            } else {
                historyDateSections(history, frozenLayout = frozenLayout).forEach { section ->
                    itemIndex++ // Date heading.
                    section.videos.chunked(4).forEach { row ->
                        addRow("history-${section.dayStart}-${row.first().id}")
                    }
                }
            }
        }

        AccountTab.Drama -> {
            itemIndex++
            drama.chunked(5).forEach { row -> addRow("drama-row-${row.first().id}") }
        }
        AccountTab.WatchLater -> {
            itemIndex++
            watchLater.chunked(4).forEach { row -> addRow("watchlater-row-${row.first().key}") }
        }
        AccountTab.Bangumi -> {
            itemIndex++ // Section heading.
            if (bangumi.isEmpty()) {
                itemIndex++
            } else {
                bangumi.chunked(5).forEach { row ->
                    addRow("bangumi-row-${row.first().id}")
                }
            }
        }

        AccountTab.Favorites -> {
            itemIndex++ // Folder heading.
            if (favoriteFolders.isEmpty()) {
                itemIndex++
            } else {
                favoriteFolders.chunked(4).forEach { row ->
                    addRow("folder-row-${row.first().id}")
                }
            }

            if (selectedFolder != null) {
                itemIndex++ // Selected folder heading.
                if (favoriteResources.isEmpty()) {
                    itemIndex++
                } else {
                    favoriteResources.chunked(4).forEach { row ->
                        addRow("favorite-${selectedFolder.id}-row-${row.first().key}")
                    }
                }
            }
        }
    }

    return AccountFocusRows(
        keys = itemIndices.keys.toList(),
        itemIndices = itemIndices,
    )
}

private fun MineSection.toAccountTab(): AccountTab = when (this) {
    MineSection.HISTORY -> AccountTab.History
    MineSection.BANGUMI -> AccountTab.Bangumi
    MineSection.DRAMA -> AccountTab.Drama
    MineSection.WATCH_LATER -> AccountTab.WatchLater
    MineSection.FAVORITES -> AccountTab.Favorites
}

private fun AccountTab.toMineSection(): MineSection = when (this) {
    AccountTab.History -> MineSection.HISTORY
    AccountTab.Bangumi -> MineSection.BANGUMI
    AccountTab.Drama -> MineSection.DRAMA
    AccountTab.WatchLater -> MineSection.WATCH_LATER
    AccountTab.Favorites -> MineSection.FAVORITES
}

@Composable
internal fun AccountTabBar(
    selectedTab: AccountTab,
    focusRequesters: Map<AccountTab, FocusRequester>,
    onFocused: (AccountTab, Boolean) -> Unit,
    onSelect: (AccountTab) -> Unit,
    onDownFocusRequested: (suspend () -> Boolean)? = null,
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .onPreviewKeyEvent { event ->
                if (
                    event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionDown &&
                    onDownFocusRequested != null
                ) {
                    // Intercept the Down so the first row is landed bottom-aligned instead of
                    // Compose's spatial search focusing the clipped row at the absolute top.
                    coroutineScope.launch {
                        if (!onDownFocusRequested()) focusManager.moveFocus(FocusDirection.Down)
                    }
                    true
                } else {
                    false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AccountTab.entries.forEach { tab ->
            AccountTabButton(
                tab = tab,
                selected = tab == selectedTab,
                onClick = { onSelect(tab) },
                onFocused = { focused -> onFocused(tab, focused) },
                modifier = Modifier.focusRequester(focusRequesters.getValue(tab)),
            )
        }
    }
}

@Composable
private fun AccountTabButton(
    tab: AccountTab,
    selected: Boolean,
    onClick: () -> Unit,
    onFocused: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        if (focused) Color.White.copy(alpha = 0.12f) else Color.Transparent,
        label = "accountTabBackground",
    )
    val foreground = when {
        focused -> Color.White
        selected -> BiliPink
        else -> BiliTextSecondary
    }

    Column(
        modifier = modifier
            .width(112.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .diagnosticFocus("AccountPlaceholderScreens:6").onFocusChanged {
                focused = it.isFocused
                onFocused(it.isFocused)
            }
            .clickable(onClick = onClick)
            .padding(top = 8.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(tab.title, color = foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) BiliPink else Color.Transparent),
        )
    }
}
