package com.bili.tv.ui.screens

import com.bili.tv.ui.components.rememberRequestCoverFrame
import com.bili.tv.ui.components.tvCardFocusMotion
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.VideoCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun dashboardChosenFolders(folders: List<FavoriteFolder>, ids: List<Long>): List<FavoriteFolder> {
    val byId = folders.associateBy { it.id }
    return ids.distinct().take(5).mapNotNull(byId::get)
}

internal fun dashboardFolderVideo(folder: FavoriteFolder) = VideoItem(
    "folder:${folder.id}", folder.title, "", "${folder.mediaCount} 个内容", "", "", "", 0, 0, "",
    authorId = folder.id, coverUrl = folder.coverUrl)

@Composable
internal fun DashboardFolderCard(video: VideoItem, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val coverRequest = remember(context, video.coverUrl) {
        ImageRequest.Builder(context).data(video.coverUrl).size(Size.ORIGINAL).build()
    }
    val frame = rememberRequestCoverFrame()
    Column(modifier.tvCardFocusMotion(focused).onFocusChanged { focused = it.isFocused; frame() }
        .clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).testTag("dashboard-folder-cover").background(
            if (focused) Color(0xFF392439) else Color(0xFF1B2230), RoundedCornerShape(12.dp))
            .border(1.dp, if (focused) com.bili.tv.ui.theme.BiliPink else Color(0xFF394154), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            if (video.coverUrl.isNotBlank()) AsyncImage(coverRequest, video.title,
                contentScale = ContentScale.Crop, onSuccess = { frame() },
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
            else Text("☆", color = Color(0xFFFFC680), fontSize = 38.sp)
        }
        Text(video.title, color = if (focused) com.bili.tv.ui.theme.BiliPink else Color.White,
            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(video.description, color = Color(0xFF929AB0), fontSize = 12.sp)
    }
}

internal class FavoriteCollectionState {
    var resources by mutableStateOf<List<FavoriteResource>>(emptyList())
    var page by mutableIntStateOf(0)
    var more by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var selected by mutableStateOf<String?>(null)
    var sharedSuccessfulAt = 0L
    val grid = androidx.compose.foundation.lazy.grid.LazyGridState()
    fun applyFavoriteChange(video: VideoItem, added: Boolean) {
        val matches: (FavoriteResource) -> Boolean = { it.video?.id == video.id || (video.aid > 0 && it.video?.aid == video.aid) }
        val oldIndex = resources.indexOfFirst { it.key == selected }
        resources = if (!added) resources.filterNot(matches) else if (resources.any(matches)) resources else
            listOf(FavoriteResource("local:${video.id}", video.title, video.coverUrl,
                FavoriteResource.Kind.VIDEO, FavoriteResource.Status.PLAYABLE, "", video)) + resources
        if (resources.none { it.key == selected }) selected = resources.getOrNull(oldIndex.coerceAtLeast(0)
            .coerceAtMost(resources.lastIndex.coerceAtLeast(0)))?.key
    }
}

/** A separate folder destination; its retained composition preserves scroll and selection on return. */
@Composable
internal fun FavoriteCollectionScreen(folder: FavoriteFolder, cookie: String, session: Int,
    onBack: () -> Unit, onOpenVideo: (VideoItem) -> Unit, state: FavoriteCollectionState) {
    val active = LocalRouteActive.current
    val activation = com.bili.tv.ui.LocalRouteActivation.current
    val library = LocalAccountLibrary.current ?: remember { com.bili.tv.data.AccountLibraryRepository() }
    library.startSession(session, cookie)
    val scope = rememberCoroutineScope()
    val requesters = remember(session, folder.id) { mutableMapOf<String, FocusRequester>() }
    val frame = rememberRequestCoverFrame()
    suspend fun load() {
        if (state.loading || cookie.isBlank()) return
        state.loading = true
        state.error = null
        try {
            val result = if (state.page == 0) library.readFolderPage(cookie, folder) else
                BiliApiClient.favoriteFolderPage(cookie, folder.id, state.page + 1,
                    knownKeys = state.resources.map { it.key }.toSet(), knownTotal = folder.mediaCount)
            state.resources = (state.resources + result.items).distinctBy { it.key }
            state.page = result.page
            state.more = result.hasMore
            if (state.selected == null) state.selected = state.resources.firstOrNull()?.key
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { state.error = e.message ?: "收藏内容加载失败" }
        finally { state.loading = false; frame() }
    }
    LaunchedEffect(library, session, folder.id) {
        library.folderPage(folder.id).snapshot.collect { snapshot ->
            val first = snapshot.value ?: return@collect
            if (snapshot.loading || snapshot.error != null || snapshot.successfulAtMs <= 0L || state.sharedSuccessfulAt == snapshot.successfulAtMs) return@collect
            val selectedIndex = state.resources.indexOfFirst { it.key == state.selected }
            val tail = if (first.hasMore) state.resources.drop(first.pageSize) else emptyList()
            state.resources = (first.items + tail).distinctBy { it.key }
            state.sharedSuccessfulAt = snapshot.successfulAtMs
            state.page = state.page.coerceAtLeast(1)
            state.more = first.hasMore && (first.total <= 0 || state.resources.size < first.total)
            if (state.resources.none { it.key == state.selected }) state.selected =
                state.resources.getOrNull(selectedIndex.coerceAtLeast(0).coerceAtMost(state.resources.lastIndex.coerceAtLeast(0)))?.key
        }
    }
    LaunchedEffect(active, session, folder.id, activation.sequence) {
        if (active && state.page == 0) load()
        else if (active && cookie.isNotBlank()) {
            val snapshot = library.folderPage(folder.id).snapshot.value
            if (snapshot.value != null && (activation.shouldRefreshStaleContent || snapshot.successfulAtMs == 0L)) {
                state.loading = true
                try { library.readFolderPage(cookie, folder) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { state.error = e.message ?: "收藏内容加载失败" }
                finally { state.loading = false }
            }
        }
        if (active) {
            repeat(12) {
                withFrameNanos { }
                val requester = state.selected?.let(requesters::get)
                if (requester != null) { runCatching { requester.requestFocus() }; return@LaunchedEffect }
            }
        }
    }
    BackHandler(enabled = active, onBack = onBack)
        LazyVerticalGrid(GridCells.Fixed(4), state = state.grid,
            modifier = Modifier.fillMaxSize().padding(horizontal = 36.dp),
            contentPadding = PaddingValues(vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item(key = "folder-heading", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text(folder.title, color = Color.White, fontSize = 26.sp)
                    if (cookie.isBlank()) Text("请先登录", color = Color.White)
                    if (!state.loading && state.error == null && state.resources.isEmpty())
                        Text("这个收藏夹还没有内容", color = Color(0xFF929AB0))
                }
            }
            itemsIndexed(state.resources, key = { _, resource -> resource.key }) { _, resource ->
                val requester = remember(resource.key) { FocusRequester() }
                DisposableEffect(resource.key) {
                    requesters[resource.key] = requester
                    onDispose { requesters.remove(resource.key) }
                }
                val modifier = Modifier.focusRequester(requester).onFocusChanged {
                    if (it.isFocused) { state.selected = resource.key; frame() }
                }
                val video = resource.video
                if (resource.isPlayable && video != null) VideoCard(video, { onOpenVideo(video) }, modifier = modifier, width = null)
                else FocusButton("${resource.title}\n${resource.statusText}", {}, primary = false, modifier = modifier)
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                InfiniteLoadTrigger(state.resources.size, state.loading, state.more, state.error,
                    autoLoad = active, onLoadMore = { scope.launch { load() } })
            }
        }
}
