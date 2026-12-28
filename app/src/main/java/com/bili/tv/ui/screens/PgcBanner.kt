package com.bili.tv.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bili.tv.data.PgcWebBanner
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.delay

@Stable
internal class PgcBannerState {
    var items by mutableStateOf<List<PgcWebBanner>>(emptyList())
    var index by mutableIntStateOf(0)
    var attempted by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var refresh by mutableIntStateOf(0)
    var appliedRefresh = 0

    fun move(step: Int) {
        if (items.isNotEmpty()) index = (index + step + items.size) % items.size
    }
}

@Composable
internal fun PgcBanner(
    state: PgcBannerState,
    anime: Boolean,
    requester: FocusRequester,
    autoRotate: Boolean,
    onFocused: (Boolean) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onOpen: (PgcWebBanner) -> Unit,
    height: Dp? = null,
) {
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(autoRotate, focused, state.items) {
        if (!autoRotate || focused || state.items.size < 2) return@LaunchedEffect
        while (true) { delay(8_000); state.move(1) }
    }
    val current = state.items.getOrNull(state.index)
    var artworkAspectRatio by remember(current?.imageUrl) { mutableFloatStateOf(if (anime) 3f else 4f) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val imageWidth = with(LocalDensity.current) { maxWidth.roundToPx() }.coerceIn(640, 3840)
    Box(Modifier.fillMaxWidth().testTag("pgc-banner")) {
        Box(Modifier.fillMaxWidth()
            .then(when {
                height != null -> Modifier.height(height)
                current == null -> Modifier.height(160.dp)
                else -> Modifier.aspectRatio(if (anime) 3f else 4f)
            })
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; onFocused(it.isFocused) }
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (event.type == KeyEventType.KeyDown) state.move(if (event.key == Key.DirectionLeft) -1 else 1)
                        true
                    }
                    Key.DirectionUp -> { if (event.type == KeyEventType.KeyDown) onUp(); true }
                    Key.DirectionDown -> { if (event.type == KeyEventType.KeyDown) onDown(); true }
                    else -> false
                }
            }
            .testTag("pgc-banner-open")
            .clickable {
                if (current != null) onOpen(current)
                else if (!state.loading) state.refresh++
            }, contentAlignment = Alignment.Center) {
            if (current != null) {
                Crossfade(current, modifier = Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        val fade = Brush.verticalGradient(0f to Color.White, .68f to Color.White, 1f to Color.Transparent,
                            endY = minOf(size.height, size.width / artworkAspectRatio))
                        onDrawWithContent { drawContent(); drawRect(fade, blendMode = BlendMode.DstIn) }
                    }, animationSpec = tween(400), label = "pgcBannerArtwork") { banner ->
                    var imageFailed by remember(banner.imageUrl) { mutableStateOf(false) }
                    // Use the CDN's proportional resize, not its width/height crop. Original PNGs
                    // can be several MB; request only the pixels the current viewport can show.
                    val displayUrl = banner.imageUrl.substringBefore('@') + "@${imageWidth}w_90q.webp"
                    AsyncImage(displayUrl, contentDescription = banner.video.title,
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.TopCenter,
                        onSuccess = { result ->
                            val drawable = result.result.drawable
                            if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                                artworkAspectRatio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                            }
                        },
                        onError = { imageFailed = true })
                    if (imageFailed) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("${banner.video.title}\n图片暂不可用，仍可查看详情", color = BiliTextSecondary, fontSize = 16.sp)
                    }
                }
                // The image lives beneath the floating navigation, with a light scrim for labels.
                Box(Modifier.fillMaxWidth().height(76.dp).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .6f), Color.Transparent))))
            } else {
                Text(if (state.loading || !state.attempted) "正在加载精选横幅…" else "横幅暂未加载，按确认重试",
                    color = BiliTextSecondary, fontSize = 14.sp)
            }
        }
        if (current != null) {
            Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .padding(start = 46.dp, end = 56.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (focused) Box(Modifier.width(2.dp).height(12.dp).background(BiliPink))
                Text(current.category.label, color = if (focused) BiliPink else BiliTextSecondary,
                    fontSize = 12.sp, modifier = Modifier.testTag("pgc-banner-category"))
                Text(when {
                    state.loading -> "正在更新…"
                    state.error != null -> "暂未更新，已保留当前推荐"
                    focused -> "左右切换 · 确认查看详情"
                    else -> "精选推荐"
                }, color = BiliTextSecondary, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                state.items.forEachIndexed { index, _ ->
                    Box(Modifier.width(if (index == state.index) 16.dp else 5.dp).height(5.dp)
                        .clip(CircleShape).background(if (index == state.index) BiliPink else Color.White.copy(alpha = .22f)))
                }
                Text("${state.index + 1} / ${state.items.size}", color = BiliTextSecondary, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 4.dp).testTag("pgc-banner-count"))
            }
        }
    }
    }
}
