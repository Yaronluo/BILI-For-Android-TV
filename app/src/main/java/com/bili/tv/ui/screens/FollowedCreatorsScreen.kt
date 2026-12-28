@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.activity.compose.BackHandler
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.TV_FOLLOWED_CREATORS_REFRESH_TTL_MS
import com.bili.tv.data.shouldRefreshTvContent
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.FollowedCreator
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.LoadMoreRequestGate
import com.bili.tv.ui.components.TvRefreshStatus
import com.bili.tv.ui.components.TvEmptyState
import com.bili.tv.ui.components.appendDistinctBy
import com.bili.tv.ui.components.rememberStableFocusRequesters
import com.bili.tv.ui.components.rememberTvVerticalKeyThrottle
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.throttleTvVerticalKeys
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest

private const val FOLLOWED_CREATORS_PAGE_SIZE = 30

@Stable
internal class FollowedCreatorsScreenState {
    internal val creatorsState = mutableStateOf<List<FollowedCreator>>(emptyList())
    internal val totalState = mutableIntStateOf(0)
    internal val pageState = mutableIntStateOf(1)
    internal val hasMoreState = mutableStateOf(false)
    internal val loadingState = mutableStateOf(true)
    internal val loadingMoreState = mutableStateOf(false)
    internal val errorState = mutableStateOf<String?>(null)
    internal val loadMoreErrorState = mutableStateOf<String?>(null)
    internal val reloadKeyState = mutableIntStateOf(0)
    internal val loadMoreKeyState = mutableIntStateOf(0)
    internal var loadedContentKey: String? = null
    internal var loadedSessionRevision: Int? = null
    internal var loadedLoggedIn: Boolean? = null
    internal var lastSuccessfulAtMs: Long = 0L
    internal var sharedReloadKey = 0
    internal var selectedMid: Long? = null
    internal var focusedMid: Long? = null
    internal var firstVisibleItemIndex: Int = 0
    internal var firstVisibleItemScrollOffset: Int = 0
    internal var restoreFocus by mutableStateOf(false)
    // A session/content reset gets a new LazyGridState identity. Returning from a creator keeps
    // the same identity so the saved card and viewport can be restored in place.
    internal var viewportRevision by mutableIntStateOf(0)
    internal val loadMoreGate = LoadMoreRequestGate()
    internal fun applyLocalFollowChange(mid: Long, following: Boolean) {
        if (!following) creatorsState.value = creatorsState.value.filterNot { it.mid == mid }
        lastSuccessfulAtMs = 0L
        reloadKeyState.intValue++
    }
}

@Composable
internal fun FollowedCreatorsScreen(
    state: FollowedCreatorsScreenState,
    onBack: () -> Unit,
    onOpenCreator: (FollowedCreator) -> Unit,
    sessionRevision: Int,
) {
    val context = LocalContext.current
    val authStore = remember(context) { BiliAuthStore(context) }
    val library = LocalAccountLibrary.current ?: remember { com.bili.tv.data.AccountLibraryRepository() }
    library.startSession(sessionRevision, authStore.cookie)
    var creators by state.creatorsState
    var total by state.totalState
    var page by state.pageState
    var hasMore by state.hasMoreState
    var loading by state.loadingState
    var loadingMore by state.loadingMoreState
    var error by state.errorState
    var loadMoreError by state.loadMoreErrorState
    var reloadKey by state.reloadKeyState
    var loadMoreKey by state.loadMoreKeyState
    val contentKey = "$sessionRevision:$reloadKey:${authStore.isLoggedIn}"
    val backFocusRequester = remember { FocusRequester() }
    var backButtonFocused by remember { mutableStateOf(false) }
    var initialEntryFocusRequested by remember { mutableStateOf(false) }
    val inputModeManager = LocalInputModeManager.current
    val routeActive = LocalRouteActive.current
    val routeActivation = LocalRouteActivation.current

    LaunchedEffect(library, sessionRevision) {
        library.creatorPage().snapshot.collect { snapshot ->
            val result = snapshot.value ?: return@collect
            if (snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L ||
                state.loadedSessionRevision != sessionRevision || snapshot.successfulAtMs == state.lastSuccessfulAtMs) return@collect
            val retainedTail = if (result.hasMore) creators.drop(FOLLOWED_CREATORS_PAGE_SIZE) else emptyList()
            creators = (if (state.restoreFocus) {
                val freshByMid = result.items.associateBy(FollowedCreator::mid)
                creators.take(FOLLOWED_CREATORS_PAGE_SIZE).mapNotNull { freshByMid[it.mid] } + result.items.filterNot { item -> creators.any { it.mid == item.mid } }
            } else result.items) + retainedTail
            total = result.total; hasMore = result.hasMore && creators.size < total
            state.lastSuccessfulAtMs = snapshot.successfulAtMs
        }
    }
    LaunchedEffect(library, sessionRevision) {
        library.creators.collect { snapshot ->
            if (snapshot.loadedPages == 0 || snapshot.successfulAtMs <= 0L || state.loadedSessionRevision != sessionRevision) return@collect
            val limit = page.coerceAtLeast(1) * FOLLOWED_CREATORS_PAGE_SIZE
            val fresh = snapshot.items.take(limit)
            val known = creators
            val incompleteTail = if (snapshot.complete) emptyList() else known.drop(snapshot.loadedPages * FOLLOWED_CREATORS_PAGE_SIZE)
                .filterNot { previous -> fresh.any { it.mid == previous.mid } }
            val combined = fresh + incompleteTail
            creators = if (state.restoreFocus) {
                val byMid = combined.associateBy(FollowedCreator::mid)
                known.mapNotNull { byMid[it.mid] } + combined.filterNot { item -> known.any { it.mid == item.mid } }
            } else combined
            total = snapshot.total
            hasMore = creators.size < total
        }
    }

    LaunchedEffect(routeActive, sessionRevision, routeActivation.sequence) {
        if (!routeActive || !routeActivation.shouldRefreshStaleContent) return@LaunchedEffect
        if (
            state.loadedContentKey != contentKey ||
            loading ||
            loadingMore
        ) {
            return@LaunchedEffect
        }
        if (shouldRefreshTvContent(state.lastSuccessfulAtMs, System.currentTimeMillis(), TV_FOLLOWED_CREATORS_REFRESH_TTL_MS)) {
            reloadKey++
        }
    }

    BackHandler(onBack = onBack)

    LaunchedEffect(contentKey) {
        if (state.loadedContentKey == contentKey) return@LaunchedEffect
        val preserveVisibleContent =
            state.loadedSessionRevision == sessionRevision &&
                state.loadedLoggedIn == authStore.isLoggedIn &&
                creators.isNotEmpty()
        if (!preserveVisibleContent) {
            state.selectedMid = null
            state.focusedMid = null
            state.firstVisibleItemIndex = 0
            state.firstVisibleItemScrollOffset = 0
            state.restoreFocus = false
            state.viewportRevision++
        }
        loading = true
        loadMoreError = null
        state.loadMoreGate.reset()
        if (!preserveVisibleContent) {
            creators = emptyList()
            total = 0
            page = 1
            hasMore = false
        }
        try {
            val account = BiliApiClient.account(authStore.cookie)
                ?: throw IllegalStateException("请先登录 B 站账号")
            val result = library.readCreatorPage(authStore.cookie, account.mid, force = reloadKey != state.sharedReloadKey)
            state.sharedReloadKey = reloadKey
            error = null
            creators = result.items
            total = result.total
            page = result.page
            hasMore = result.hasMore
            state.loadedContentKey = contentKey
            state.loadedSessionRevision = sessionRevision
            state.loadedLoggedIn = authStore.isLoggedIn
            state.lastSuccessfulAtMs = library.creatorPage().snapshot.value.successfulAtMs
        } catch (throwable: CancellationException) {
            throw throwable
        } catch (throwable: Throwable) {
            if (!preserveVisibleContent) {
                creators = emptyList()
                hasMore = false
            }
            error = throwable.message ?: "全部关注列表加载失败"
        } finally {
            loading = false
        }
    }

    fun requestLoadMore() {
        if (state.loadMoreGate.tryRequest(!loading && !loadingMore && error == null && hasMore)) {
            loadMoreKey++
        }
    }

    LaunchedEffect(loadMoreKey, contentKey) {
        if (
            loadMoreKey == 0 ||
            loadingMore ||
            error != null ||
            !hasMore ||
            state.loadedContentKey != contentKey
        ) {
            state.loadMoreGate.complete()
            return@LaunchedEffect
        }
        loadingMore = true
        val nextPage = page + 1
        try {
            val account = BiliApiClient.account(authStore.cookie)
                ?: throw IllegalStateException("请先登录 B 站账号")
            val result = library.readCreatorPage(authStore.cookie, account.mid, nextPage)
            creators = appendDistinctBy(creators, result.items, FollowedCreator::mid)
            total = result.total
            page = result.page
            hasMore = result.hasMore
            loadMoreError = null
        } catch (throwable: CancellationException) {
            throw throwable
        } catch (throwable: Throwable) {
            loadMoreError = throwable.message ?: "下一页关注列表加载失败"
        } finally {
            loadingMore = false
            state.loadMoreGate.complete()
        }
    }

    val sameLoadedSession =
        state.loadedSessionRevision == sessionRevision && state.loadedLoggedIn == authStore.isLoggedIn
    val initialViewportIndex = if (sameLoadedSession) {
        state.firstVisibleItemIndex
    } else {
        0
    }
    val initialViewportOffset = if (sameLoadedSession) {
        state.firstVisibleItemScrollOffset
    } else {
        0
    }
    val gridState = remember(sessionRevision, authStore.isLoggedIn, state.viewportRevision) {
        LazyGridState(
            firstVisibleItemIndex = initialViewportIndex,
            firstVisibleItemScrollOffset = initialViewportOffset,
        )
    }
    val creatorIds = remember(creators) { creators.map { it.mid.toString() } }
    val requesters = rememberStableFocusRequesters(creatorIds)
    val verticalKeyThrottle = rememberTvVerticalKeyThrottle()

    val ownedViewportRevision = state.viewportRevision
    DisposableEffect(state, gridState, ownedViewportRevision) {
        onDispose {
            if (state.viewportRevision == ownedViewportRevision) {
                state.firstVisibleItemIndex = gridState.firstVisibleItemIndex
                state.firstVisibleItemScrollOffset = gridState.firstVisibleItemScrollOffset
            }
        }
    }
    LaunchedEffect(gridState, ownedViewportRevision) {
        snapshotFlow {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        }.collectLatest { (index, offset) ->
            if (state.viewportRevision == ownedViewportRevision) {
                state.firstVisibleItemIndex = index
                state.firstVisibleItemScrollOffset = offset
            }
        }
    }
    LaunchedEffect(routeActive, state.restoreFocus, loading, creators, error) {
        if (!routeActive || !state.restoreFocus || loading) return@LaunchedEffect
        // Claim this route activation before the async restore begins. Otherwise
        // clearing restoreFocus below can restart the entry effect and make it
        // steal focus back from the restored creator card.
        initialEntryFocusRequested = true
        val selectedMid = state.selectedMid
        val itemIndex = creators.indexOfFirst { it.mid == selectedMid }
        val requester = selectedMid?.let { requesters[it.toString()] }
        var restored = false
        // Detail return can also be triggered from a pointer/ADB path. Keep every
        // programmatic restore on the TV keyboard input mode before touching a
        // clickable focus target, including the preferred card target.
        inputModeManager.requestInputMode(InputMode.Keyboard)
        if (selectedMid != null && itemIndex >= 0 && requester != null) {
            runCatching { gridState.scrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }
            restored = requestFocusConfirmed(
                requester = requester,
                isFocused = { state.focusedMid == selectedMid },
                attempts = 12,
                retryDelayMs = 35L,
            )
        }
        if (!restored) {
            requestFocusConfirmed(
                requester = backFocusRequester,
                isFocused = { backButtonFocused },
                attempts = 12,
            )
        }
        DiagnosticLogger.event(
            category = "focus",
            name = "followed_creator_restore",
            fields = mapOf("restored" to restored, "mid" to selectedMid),
        )
        state.restoreFocus = false
    }
    LaunchedEffect(routeActive, state.restoreFocus, loading, creators.size, error) {
        if (!routeActive) {
            initialEntryFocusRequested = false
            return@LaunchedEffect
        }
        // A route transition can leave the first 80ms request in the outgoing focus tree. Keep
        // one guarded entry request alive long enough for the new route to attach, but never run
        // it after a creator/detail return or a successful initial request.
        if (state.restoreFocus) {
            // The restore effect owns this activation. Mark it consumed now so
            // the restore effect cannot trigger a second request after it clears
            // the flag when the card has been restored.
            initialEntryFocusRequested = true
            return@LaunchedEffect
        }
        if (initialEntryFocusRequested || loading) return@LaunchedEffect
        initialEntryFocusRequested = true
        // Route entry may follow a pointer/ADB tap rather than a DPAD key. clickable intentionally
        // disables its focus target in Touch mode, so make the mode explicit before restoring the
        // page's first focus target.
        inputModeManager.requestInputMode(InputMode.Keyboard)
        val restored = requestFocusConfirmed(
            requester = backFocusRequester,
            isFocused = { backButtonFocused },
            attempts = 60,
            retryDelayMs = 16L,
        )
        DiagnosticLogger.event(
            category = "focus",
            name = "followed_creator_initial_restore",
            fields = mapOf("restored" to restored, "routeActive" to routeActive),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BiliBackground)
            .padding(horizontal = 50.dp, vertical = 28.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FocusButton(
                text = "返回",
                onClick = onBack,
                primary = false,
                focusRequester = backFocusRequester,
                onFocusStateChanged = { focused ->
                    backButtonFocused = focused
                    // The restore path only needs a deterministic fallback target. Keeping the
                    // callback explicit also makes the focus result observable during TV QA.
                    if (focused) state.focusedMid = null
                },
            )
            Spacer(Modifier.width(24.dp))
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(BiliPink),
            )
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "全部已关注 UP", color = Color.White, fontSize = 26.sp,
                    lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "你关注的创作者都在这里",
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
            }
            if (total > 0) {
                Text(
                    text = "$total 位 UP 主",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(BiliSurface)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        when {
            loading && creators.isEmpty() && error == null -> BiliLoadingIndicator(
                message = "正在加载全部关注 UP…",
                modifier = Modifier
                    .weight(1f)
                    .throttleTvVerticalKeys(verticalKeyThrottle),
            )
            error != null && creators.isEmpty() -> TvErrorState(
                message = error.orEmpty(), onRetry = { if (!loading) reloadKey++ },
                loading = loading, modifier = Modifier.weight(1f))
            creators.isEmpty() -> TvEmptyState(
                title = "暂无关注的 UP 主",
                description = "关注 UP 主后，这里会显示他们的主页",
                modifier = Modifier.weight(1f),
            )
            else -> Box(modifier = Modifier.weight(1f)) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    state = gridState,
                    modifier = Modifier
                        .fillMaxSize()
                        .throttleTvVerticalKeys(verticalKeyThrottle),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(creators, key = FollowedCreator::mid) { creator ->
                        val requester = requesters.getOrPut(creator.mid.toString()) { FocusRequester() }
                        FollowedCreatorCard(
                            creator = creator,
                            modifier = Modifier
                                .focusRequester(requester)
                                .diagnosticFocus("FollowedCreatorsScreen:2").onFocusChanged { focus ->
                                    if (focus.isFocused) {
                                        state.focusedMid = creator.mid
                                        state.selectedMid = creator.mid
                                    }
                                },
                            onClick = {
                                state.selectedMid = creator.mid
                                state.restoreFocus = true
                                onOpenCreator(creator)
                            },
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        InfiniteLoadTrigger(
                            itemCount = creators.size,
                            loading = loadingMore,
                            hasMore = hasMore && error == null,
                            errorMessage = loadMoreError,
                            onLoadMore = ::requestLoadMore,
                        )
                    }
                }
                TvRefreshStatus(
                    errorMessage = error,
                    onRetry = { if (!loading) reloadKey++ },
                    loading = loading,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun FollowedCreatorCard(
    creator: FollowedCreator,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.015f else 1f, label = "followedCreatorScale")
    val background by animateColorAsState(
        if (focused) Color(0xFF273044) else BiliSurface,
        label = "followedCreatorBackground",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(112.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(1.5.dp, if (focused) Color.White else Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .diagnosticFocus("FollowedCreatorsScreen:3").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(Color(0xFF2C354A)),
            contentAlignment = Alignment.Center,
        ) {
            if (creator.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = creator.avatarUrl,
                    contentDescription = creator.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(creator.name.take(1), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(18.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = creator.name,
                color = Color.White,
                fontSize = 19.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = creator.signature.ifBlank { "这位 UP 主暂时没有填写签名" },
                color = if (creator.signature.isBlank()) {
                    BiliTextSecondary.copy(alpha = 0.65f)
                } else {
                    Color.White.copy(alpha = 0.68f)
                },
                fontSize = 13.sp,
                lineHeight = 19.sp,
                // Reserve two text lines so both columns align without clipping font padding.
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text("›", color = if (focused) BiliPink else BiliTextSecondary.copy(alpha = 0.55f), fontSize = 24.sp)
    }
}
