package com.bili.tv.ui.screens

import com.bili.tv.ui.components.tvCardFocusMotion
import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import com.bili.tv.ui.components.animateTvFocusColorAsState as animateColorAsState
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.bili.tv.data.historyPartLabel
import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.CoverBadge
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.StableFocusRow
import com.bili.tv.ui.components.StableFocusRowState
import com.bili.tv.ui.components.TV_CARD_FOCUS_COVER_ZOOM
import com.bili.tv.ui.components.TV_FOCUS_BUTTON_SCALE
import com.bili.tv.ui.components.TvEmptyState
import com.bili.tv.ui.components.UpBadge
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.first

internal fun LazyListScope.accountVideoGrid(
    keyPrefix: String,
    title: String?,
    emptyMessage: String,
    emptyDescription: String,
    videos: List<VideoItem>,
    focusState: StableFocusRowState,
    poster: Boolean = false,
    onFirstRowUpFocusRequested: (suspend () -> Unit)? = null,
    onOpenVideo: (VideoItem) -> Unit,
    onPosterHorizontalFocusMoved: (Any) -> Unit = {},
) {
    if (title != null) {
        item(key = "$keyPrefix-heading") {
            AccountSectionHeading(title = title)
        }
    }
    if (videos.isEmpty()) {
        item(key = "$keyPrefix-empty") {
            TvEmptyState(
                title = emptyMessage,
                description = emptyDescription,
                modifier = Modifier.height(250.dp),
            )
        }
    } else {
        val columnCount = if (poster) 5 else 4
        val videoRows = videos.chunked(columnCount)
        val firstRowKey = "$keyPrefix-row-${videoRows.first().first().id}"
        rowItems(videoRows, key = { row -> "$keyPrefix-row-${row.first().id}" }) { row ->
            val rowKey = "$keyPrefix-row-${row.first().id}"
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (poster) 5.dp else 0.dp, vertical = if (poster) 6.dp else 0.dp),
            ) {
                val totalSpacing = 18.dp * (columnCount - 1).toFloat()
                val cardWidth = (maxWidth - totalSpacing) / columnCount.toFloat()
                StableFocusRow(
                    itemCount = row.size,
                    state = focusState,
                    rowKey = rowKey,
                    modifier = Modifier.fillMaxWidth(),
                    onUpFocusRequested = onFirstRowUpFocusRequested.takeIf { rowKey == firstRowKey },
                    onHorizontalFocusMoved = if (poster) {
                        { onPosterHorizontalFocusMoved(rowKey) }
                    } else null,
                ) { index, focusModifier ->
                    val video = row[index]
                    if (poster) {
                        BangumiPosterCard(
                            video = video,
                            onClick = { onOpenVideo(video) },
                            modifier = focusModifier.width(cardWidth),
                        )
                    } else {
                        VideoCard(
                            video = video,
                            onClick = { onOpenVideo(video) },
                            modifier = focusModifier,
                            width = cardWidth,
                        )
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.accountFavoriteResourceGrid(
    keyPrefix: String,
    resources: List<FavoriteResource>,
    focusState: StableFocusRowState,
    emptyMessage: String,
    emptyDescription: String,
    onOpenVideo: (VideoItem) -> Unit,
    onFirstRowUpFocusRequested: (suspend () -> Unit)? = null,
    onRemove: ((FavoriteResource) -> Unit)? = null,
) {
    if (resources.isEmpty()) {
        item(key = "$keyPrefix-empty") {
            TvEmptyState(
                title = emptyMessage,
                description = emptyDescription,
                modifier = Modifier
                    .height(190.dp),
                compact = true,
            )
        }
        return
    }
    val resourceRows = resources.chunked(4)
    val firstRowKey = "$keyPrefix-row-${resourceRows.first().first().key}"
    rowItems(resourceRows, key = { row -> "$keyPrefix-row-${row.first().key}" }) { row ->
        val rowKey = "$keyPrefix-row-${row.first().key}"
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            val cardWidth = (maxWidth - 54.dp) / 4f
            StableFocusRow(
                itemCount = row.size,
                state = focusState,
                rowKey = rowKey,
                modifier = Modifier.fillMaxWidth(),
                onUpFocusRequested = onFirstRowUpFocusRequested.takeIf { rowKey == firstRowKey },
            ) { index, focusModifier ->
                val resource = row[index]
                val video = resource.video
                val cardModifier = if (onRemove == null) focusModifier else focusModifier.watchLaterCardActions(
                    onOpen = { if (resource.isPlayable && video != null) onOpenVideo(video) else onRemove(resource) },
                    onRemove = { onRemove(resource) },
                )
                if (resource.isPlayable && video != null) {
                    FeedVideoCard(
                        video = video,
                        onClick = { onOpenVideo(video) },
                        modifier = cardModifier.width(cardWidth),
                    )
                } else {
                    FavoriteUnavailableCard(
                        resource = resource,
                        modifier = cardModifier,
                        width = cardWidth,
                        height = cardWidth * 0.5625f,
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoriteUnavailableCard(
    resource: FavoriteResource,
    modifier: Modifier,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
) {
    var focused by remember { mutableStateOf(false) }
    val focus by animateFloatAsState(
        if (focused) 1f else 0f,
        label = "favoriteUnavailableFocus",
    )
    Column(
        modifier = modifier
            .width(width)
            .tvCardFocusMotion(focus)
            .diagnosticFocus("AccountPlaceholderScreens:7").onFocusChanged { focused = it.isFocused }
            .focusable(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF3A3044), Color(0xFF1C2133)),
                    ),
                )
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Color.White else Color.White.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(14.dp),
                ),
        ) {
            if (resource.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = resource.coverUrl,
                    contentDescription = resource.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.32f },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC111522)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(resource.statusText, color = Color.White, fontSize = 14.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(resource.kind.label, color = BiliTextSecondary, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = resource.title,
            color = Color.White.copy(alpha = 0.82f),
            fontSize = 15.sp,
            lineHeight = 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(38.dp),
        )
    }
}

@Composable
internal fun BangumiPosterCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    // Poster card: normalized ~1.03 drawing-layer scale retargeted by the shared high-damping
    // focus spring (no instant teleport), with the crisp 2dp white ring on the clipped frame.
    val borderColor = if (focused) Color.White else Color.White.copy(alpha = 0.08f)

    Column(
        modifier = modifier
            .tvCardFocusMotion(focused)
            .diagnosticFocus("AccountPlaceholderScreens:8").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(13.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(video.accentStart), Color(video.accentEnd)),
                    ),
                )
                .border(2.dp, borderColor, RoundedCornerShape(13.dp)),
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
                            listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                        ),
                    ),
            )
            CoverBadge(
                text = video.badge.ifBlank { "会员".takeIf { video.requiresVip }.orEmpty() },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                compact = true,
            )
            Text(
                text = followedBangumiEpisodeCountText(video),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = video.title,
            modifier = Modifier.height(38.dp),
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = followedBangumiProgressText(video),
            color = BiliTextSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal data class HistoryDateSection(
    val dayStart: Long,
    val title: String,
    val videos: List<VideoItem>,
)

/**
 * 历史方案B冻结布局快照：freezeHistoryOrder 时捕获播放前的用户可见分组——每个已存在
 * video.id 所属 dayStart（[idToDayStart]）与原始 section 顺序（[sections]，含标题与
 * 组内原行序）。冻结期间显示与三条路径（accountFocusRows / historyFocusTarget /
 * historyVideoSections）共用同一快照分组：已有条目即使 watchedAt 跨日期更新仍留在原
 * section 原行；[idToDayStart] 用于识别冻结后新增 identity（追加到所有原 section 之后
 * 的临时 section，即使日期与原 section 相同也不插入原 section 推移后续行）。
 */
internal data class HistoryFrozenLayout(
    val idToDayStart: Map<String, Long>,
    val sections: List<HistoryDateSection>,
) {
    companion object {
        fun capture(videos: List<VideoItem>): HistoryFrozenLayout {
            val now = System.currentTimeMillis() / 1000
            val todayStart = localDayStart(now)
            val yesterdayStart = Calendar.getInstance(historyTimeZone).run {
                timeInMillis = todayStart * 1000
                add(Calendar.DAY_OF_YEAR, -1)
                timeInMillis / 1000
            }
            val dateFormatter = historyDateFormat("M月d日")
            val sections = videos
                .groupBy { localDayStart(it.watchedAt) }
                .map { (dayStart, dayVideos) ->
                    HistoryDateSection(
                        dayStart = dayStart,
                        title = historySectionTitle(dayStart, todayStart, yesterdayStart, dateFormatter),
                        videos = dayVideos,
                    )
                }
            return HistoryFrozenLayout(
                idToDayStart = videos.associate { it.id to localDayStart(it.watchedAt) },
                sections = sections,
            )
        }
    }
}

internal data class HistoryFocusTarget(
    val rowKey: String,
    val itemIndex: Int,
    val itemCount: Int,
    val lazyListItemIndex: Int,
)

internal val historyTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

/**
 * 生成 history LazyColumn 的 section heading key。冻结期间原 section 与临时追加 section
 * 可能共享同一 dayStart（见 [historyDateSections] 追加分支：新 identity 即使日期与原
 * section 相同也追加在所有原 section 之后），仅用 dayStart 会在 LazyColumn 产生重复 key。
 * 叠加 section 首个 video.id 后两个同 dayStart 的 section key 必不相同——追加 identity 不在
 * 冻结快照 [HistoryFrozenLayout.idToDayStart] 内，而原 section 首个 video 必在快照内，首
 * video.id 不可能重合；普通非冻结路径同日 section 唯一，dayStart 已足够，叠加首 video.id
 * 只是让 key 随 section 内容稳定。
 */
internal fun historySectionHeadingKey(section: HistoryDateSection): String =
    section.videos.firstOrNull()
        ?.let { "history-day-${section.dayStart}-${it.id}" }
        ?: "history-day-${section.dayStart}"

internal fun LazyListScope.historyVideoSections(
    videos: List<VideoItem>,
    focusState: StableFocusRowState,
    frozenLayout: HistoryFrozenLayout? = null,
    onFirstRowUpFocusRequested: (suspend () -> Unit)? = null,
    onOpenVideo: (VideoItem) -> Unit,
    onRequestDelete: (VideoItem) -> Unit,
) {
    if (videos.isEmpty()) {
        item(key = "history-empty") {
            TvEmptyState(
                title = "暂无观看历史",
                description = "播放过的视频会显示在这里",
                modifier = Modifier.height(250.dp),
            )
        }
        return
    }

    val sections = historyDateSections(videos, frozenLayout = frozenLayout)
    val firstRowKey = sections.firstOrNull()
        ?.let { section -> section.videos.firstOrNull()?.let { "history-${section.dayStart}-${it.id}" } }
    sections.forEachIndexed { sectionIndex, section ->
        item(key = historySectionHeadingKey(section)) {
            // 删除操作提示只出现在首个日期标题的辅助文字：不新增焦点节点/列表 item，
            // 不改变 LazyColumn 索引与历史焦点恢复；后续日期不再重复。
            AccountSectionHeading(
                title = section.title,
                subtitle = if (sectionIndex == 0) "长按确认键可删除记录" else null,
            )
        }
        val rows = section.videos.chunked(4)
        rowItems(rows, key = { row -> "history-${section.dayStart}-${row.first().id}" }) { row ->
            val rowKey = "history-${section.dayStart}-${row.first().id}"
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val cardWidth = (maxWidth - 54.dp) / 4f
                StableFocusRow(
                    itemCount = row.size,
                    state = focusState,
                    rowKey = rowKey,
                    modifier = Modifier.fillMaxWidth(),
                    onUpFocusRequested = onFirstRowUpFocusRequested.takeIf { rowKey == firstRowKey },
                ) { index, focusModifier ->
                    val video = row[index]
                    HistoryVideoCard(
                        modifier = focusModifier.width(cardWidth),
                        video = video,
                        onClick = { onOpenVideo(video) },
                        onLongClick = { onRequestDelete(video) },
                    )
                }
            }
        }
    }
}

internal fun historyFocusTarget(
    videos: List<VideoItem>,
    selectedVideoId: String?,
    frozenLayout: HistoryFrozenLayout? = null,
): HistoryFocusTarget? {
    if (selectedVideoId.isNullOrBlank()) return null
    var lazyListItemIndex = 2
    historyDateSections(videos, frozenLayout = frozenLayout).forEach { section ->
        lazyListItemIndex++
        section.videos.chunked(4).forEach { row ->
            val itemIndex = row.indexOfFirst { it.id == selectedVideoId }
            if (itemIndex >= 0) {
                return HistoryFocusTarget(
                    rowKey = "history-${section.dayStart}-${row.first().id}",
                    itemIndex = itemIndex,
                    itemCount = row.size,
                    lazyListItemIndex = lazyListItemIndex,
                )
            }
            lazyListItemIndex++
        }
    }
    return null
}

internal data class AccountVideoFocusTarget(
    val rowKey: String,
    val itemIndex: Int,
    val itemCount: Int,
)

/** Cached return targets are focusable while unrelated pages/metadata are still loading. */
internal fun mineReturnFocusReady(targetAvailable: Boolean, contentLoading: Boolean): Boolean =
    targetAvailable || !contentLoading

/**
 * Maps the video the user pressed play on back to its favorites grid row. The row key must match
 * accountFavoriteResourceGrid's "favorite-${folderId}-row-${row.first().key}" scheme so the
 * restore can re-select the exact card before requestSelectedItem pins the saved viewport.
 */
internal fun favoriteResourceFocusTarget(
    folderId: Long,
    resources: List<FavoriteResource>,
    selectedVideoId: String?,
    keyPrefix: String = "favorite-$folderId",
): AccountVideoFocusTarget? {
    if (selectedVideoId.isNullOrBlank()) return null
    resources.chunked(4).forEach { row ->
        val itemIndex = row.indexOfFirst { it.video?.id == selectedVideoId }
        if (itemIndex >= 0) {
            return AccountVideoFocusTarget(
                rowKey = "$keyPrefix-row-${row.first().key}",
                itemIndex = itemIndex,
                itemCount = row.size,
            )
        }
    }
    return null
}

/**
 * Maps the video the user pressed play on back to its 追番 poster row (5 posters per row). The
 * row key must match accountVideoGrid's "bangumi-row-${row.first().id}" scheme so the restore
 * can re-select the exact card before requestSelectedItem pins the saved viewport.
 */
internal fun bangumiFocusTarget(
    videos: List<VideoItem>,
    selectedVideoId: String?,
    keyPrefix: String = "bangumi",
): AccountVideoFocusTarget? {
    if (selectedVideoId.isNullOrBlank()) return null
    videos.chunked(5).forEach { row ->
        val itemIndex = row.indexOfFirst { it.id == selectedVideoId }
        if (itemIndex >= 0) {
            return AccountVideoFocusTarget(
                rowKey = "$keyPrefix-row-${row.first().id}",
                itemIndex = itemIndex,
                itemCount = row.size,
            )
        }
    }
    return null
}

internal fun historyMovieTitleOnly(video: VideoItem): Boolean = video.isPgc &&
    (video.seasonType == 2 || video.category == "电影" || video.episodeCount == 1 ||
        "剧场版" in video.title || video.subtitle == "原版")

@Composable
internal fun HistoryVideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var longPressHandled by remember { mutableStateOf(false) }
    // Phase-2: shared video-card recipe — drawing-layer card scale (~1.032) plus cover-only zoom
    // (~1.018) through the shared high-damping focus spring; the 2dp white ring stays on the
    // clipped cover frame.
    val focus by animateFloatAsState(if (focused) 1f else 0f, label = "historyCardFocus")
    val coverZoom = 1f + focus * (TV_CARD_FOCUS_COVER_ZOOM - 1f)
    val borderColor = if (focused) Color.White else Color.Transparent
    val progressFraction = if (video.durationSeconds > 0) {
        video.progressSeconds.toFloat().div(video.durationSeconds).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier
            .tvCardFocusMotion(focus)
            .diagnosticFocus("AccountPlaceholderScreens:9").onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (onLongClick == null) return@onPreviewKeyEvent false
                if (event.key !in setOf(Key.DirectionCenter, Key.Enter, Key.Spacebar)) {
                    return@onPreviewKeyEvent false
                }
                when (event.type) {
                    KeyEventType.KeyDown -> {
                        if (
                            !longPressHandled &&
                            (event.nativeKeyEvent.isLongPress || event.nativeKeyEvent.repeatCount > 0)
                        ) {
                            longPressHandled = true
                            onLongClick()
                        }
                        true
                    }

                    KeyEventType.KeyUp -> {
                        if (longPressHandled) {
                            longPressHandled = false
                        } else {
                            onClick()
                        }
                        true
                    }

                    else -> false
                }
            }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(video.accentStart), Color(video.accentEnd)),
                    ),
                )
                .border(2.dp, borderColor, RoundedCornerShape(10.dp)),
        ) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = coverZoom
                        scaleY = coverZoom
                    },
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                        ),
                    ),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 9.dp, end = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = formatHistoryWatchTime(video.watchedAt),
                        color = Color.White,
                        fontSize = 10.sp,
                        lineHeight = 10.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Text(
                    text = historyProgressText(video),
                    color = Color.White,
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.26f)),
            )
            if (progressFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progressFraction)
                        .height(3.dp)
                        .background(BiliPink),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = video.title,
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!historyMovieTitleOnly(video)) {
            val partLabel = historyPartLabel(video)
            if (partLabel.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = partLabel,
                    color = BiliTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Cloud PGC history can omit season type and episode metadata. Its generic
            // fallback is not a source/episode label and must not appear under the title.
            if (!video.isPgc || (video.subtitle.isNotBlank() && video.subtitle != "番剧影视")) {
                Spacer(Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (!video.isPgc) UpBadge()
                    Text(
                        text = video.subtitle,
                        color = BiliTextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HistoryDeleteDialog(
    video: VideoItem,
    loading: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val cancelFocusRequester = remember { FocusRequester() }
    val deleteFocusRequester = remember { FocusRequester() }
    var deleteActionSelected by remember(video.id) { mutableStateOf(false) }
    var freshConfirmPressStarted by remember(video.id) { mutableStateOf(false) }
    val framePump by rememberInfiniteTransition(label = "historyDeleteDialogFramePump")
        .animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 400),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "historyDeleteDialogFramePumpValue",
        )

    LaunchedEffect(video.id) {
        withFrameNanos { }
        runCatching { cancelFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("AccountPlaceholderScreens:dialog1")
        Column(
            modifier = Modifier
                .width(620.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.DirectionLeft -> {
                                deleteActionSelected = false
                                runCatching { cancelFocusRequester.requestFocus() }
                                return@onPreviewKeyEvent true
                            }

                            Key.DirectionRight -> {
                                deleteActionSelected = true
                                runCatching { deleteFocusRequester.requestFocus() }
                                return@onPreviewKeyEvent true
                            }

                            else -> Unit
                        }
                    }
                    val isConfirmKey = event.key in setOf(
                        Key.DirectionCenter,
                        Key.Enter,
                        Key.Spacebar,
                    )
                    if (!isConfirmKey) {
                        return@onPreviewKeyEvent false
                    }
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            if (
                                event.nativeKeyEvent.repeatCount == 0 &&
                                !event.nativeKeyEvent.isLongPress
                            ) {
                                freshConfirmPressStarted = true
                                false
                            } else {
                                true
                            }
                        }

                        KeyEventType.KeyUp -> {
                            if (freshConfirmPressStarted) {
                                freshConfirmPressStarted = false
                                false
                            } else {
                                true
                            }
                        }

                        else -> false
                    }
                }
                .shadow(32.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111522))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))
                .padding(28.dp),
        ) {
            // 顶部粉红危险强调条（纯静态小标识，不参与交互，无持续装饰动画）。
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(HistoryDangerRed),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "移除观看记录？",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            // 视频标题放入深色次级卡片，与主文案形成层级；卡片纯静态，无焦点节点。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1A2132))
                    .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "即将移除",
                    color = BiliTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = video.title,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "将同步从 B 站账号历史中移除，且无法撤销。",
                color = BiliTextSecondary,
                fontSize = 14.sp,
            )
            if (errorMessage != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = errorMessage,
                    color = Color(0xFFFF8FA3),
                    fontSize = 14.sp,
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FocusButton(
                    text = "取消",
                    onClick = onDismiss,
                    primary = false,
                    focusRequester = cancelFocusRequester,
                    visualFocused = !deleteActionSelected,
                )
                HistoryDangerButton(
                    text = if (loading) "删除中…" else "移除记录",
                    onClick = { if (!loading) onDelete() },
                    focusRequester = deleteFocusRequester,
                    visualFocused = deleteActionSelected,
                )
            }
            // 设备焦点重绘兼容帧泵（不可见、不参与布局，仅驱动重绘），保持不变。
            Spacer(
                modifier = Modifier
                    .size(1.dp)
                    .offset(y = framePump.dp)
                    .graphicsLayer { alpha = 0f },
            )
        }
    }
}

private val HistoryDangerRed = Color(0xFFE5484D)

@Composable
private fun HistoryDangerButton(
    text: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    visualFocused: Boolean,
) {
    // 危险删除按钮：粉红/红语义（未聚焦红底白字、聚焦白底深字，与应用统一焦点语言一致），
    // 复用现有 FocusRequester/焦点节点，不新增依赖、图片、实时模糊或持续动画。
    val scale by animateFloatAsState(
        if (visualFocused) TV_FOCUS_BUTTON_SCALE else 1f,
        label = "historyDangerScale",
    )
    val background by animateColorAsState(
        if (visualFocused) Color.White else HistoryDangerRed,
        label = "historyDangerBackground",
    )
    Box(
        modifier = Modifier
            .focusRequester(focusRequester)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(
                1.dp,
                if (visualFocused) Color.White else HistoryDangerRed.copy(alpha = 0.55f),
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (visualFocused) Color(0xFF111827) else Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

internal fun historyDateSections(
    videos: List<VideoItem>,
    frozenLayout: HistoryFrozenLayout? = null,
): List<HistoryDateSection> {
    val now = System.currentTimeMillis() / 1000
    val todayStart = localDayStart(now)
    val yesterdayStart = Calendar.getInstance(historyTimeZone).run {
        timeInMillis = todayStart * 1000
        add(Calendar.DAY_OF_YEAR, -1)
        timeInMillis / 1000
    }
    val dateFormatter = historyDateFormat("M月d日")

    if (frozenLayout != null) {
        // 冻结显示（历史方案B）：物理分组与行序完全由播放前快照决定——已有条目即使
        // watchedAt 跨日期更新仍留在原日期 section 原行（只刷新数据）；冻结后新增
        // identity 一律追加到所有原 section 之后的临时追加 section（即使日期与原 section
        // 相同也不插入原 section，避免推移后续行）。
        val sections = frozenLayout.sections.mapNotNull { section ->
            val present = section.videos.mapNotNull { frozen ->
                videos.firstOrNull { it.id == frozen.id }
            }
            if (present.isEmpty()) null else section.copy(videos = present)
        }
        val appended = videos.filterNot { video -> frozenLayout.idToDayStart.containsKey(video.id) }
        if (appended.isEmpty()) return sections
        val dayStart = localDayStart(appended.first().watchedAt)
        return sections + HistoryDateSection(
            dayStart = dayStart,
            title = historySectionTitle(dayStart, todayStart, yesterdayStart, dateFormatter),
            videos = appended,
        )
    }

    return videos
        .sortedByDescending { it.watchedAt }
        .groupBy { localDayStart(it.watchedAt) }
        .map { (dayStart, dayVideos) ->
            HistoryDateSection(
                dayStart = dayStart,
                title = historySectionTitle(dayStart, todayStart, yesterdayStart, dateFormatter),
                videos = dayVideos,
            )
        }
}

private fun historySectionTitle(
    dayStart: Long,
    todayStart: Long,
    yesterdayStart: Long,
    dateFormatter: SimpleDateFormat,
): String = when (dayStart) {
    todayStart -> "今天"
    yesterdayStart -> "昨天"
    else -> dateFormatter.format(Date(dayStart * 1000))
}

internal fun localDayStart(timestampSeconds: Long): Long = Calendar.getInstance(historyTimeZone).run {
    timeInMillis = timestampSeconds.coerceAtLeast(0) * 1000
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis / 1000
}

internal fun formatHistoryWatchTime(timestampSeconds: Long): String {
    if (timestampSeconds <= 0) return "历史记录"
    val now = System.currentTimeMillis() / 1000
    val dayStart = localDayStart(timestampSeconds)
    val todayStart = localDayStart(now)
    val yesterdayStart = Calendar.getInstance(historyTimeZone).run {
        timeInMillis = todayStart * 1000
        add(Calendar.DAY_OF_YEAR, -1)
        timeInMillis / 1000
    }
    val prefix = when (dayStart) {
        todayStart -> "今天"
        yesterdayStart -> "昨天"
        else -> historyDateFormat("M月d日").format(Date(timestampSeconds * 1000))
    }
    val time = historyDateFormat("HH:mm").format(Date(timestampSeconds * 1000))
    return "$prefix $time"
}

private fun historyDateFormat(pattern: String): SimpleDateFormat =
    SimpleDateFormat(pattern, Locale.CHINA).apply { timeZone = historyTimeZone }

internal fun historyProgressText(video: VideoItem): String {
    val total = video.durationSeconds.takeIf { it > 0 }?.let(::formatHistoryDuration)
        ?: video.duration
    return "${formatHistoryDuration(video.progressSeconds)}/$total"
}

internal fun followedBangumiProgressText(video: VideoItem): String {
    val episodeLabel = video.watchedEpisodeLabel
        .ifBlank { extractFollowedEpisodeLabel(video.subtitle) }
        .let(::normalizeFollowedEpisodeLabel)
    val position = formatHistoryDuration(video.progressSeconds)
    return when {
        episodeLabel.isNotBlank() && video.progressSeconds == 0L && !video.watchProgressResolved -> "看到$episodeLabel"
        episodeLabel.isNotBlank() -> "看到$episodeLabel · $position"
        video.progressSeconds > 0L -> "看到 $position"
        !video.watchProgressResolved -> "观看进度待同步"
        else -> "尚未观看"
    }
}

internal fun followedBangumiEpisodeCountText(video: VideoItem): String {
    val count = video.episodeCount.takeIf { it > 0 }
        ?: extractFollowedEpisodeCount(video.duration)
    return count?.let { "全${it}话" } ?: "剧集"
}

private fun extractFollowedEpisodeLabel(text: String): String =
    Regex("第\\s*\\d+\\s*[话集]?")
        .find(text)
        ?.value
        .orEmpty()

private fun normalizeFollowedEpisodeLabel(label: String): String =
    label.trim()
        .substringBefore(" · ")
        .replace(Regex("\\s+"), "")
        .let { value -> if (value.endsWith("集")) value.dropLast(1) + "话" else value }

private fun extractFollowedEpisodeCount(text: String): Int? =
    Regex("""(?:全|共)\s*(\d+)\s*[话集]""")
        .find(text)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()

internal fun formatHistoryDuration(seconds: Long): String {
    val safeSeconds = seconds.coerceAtLeast(0)
    val hours = safeSeconds / 3600
    val minutes = (safeSeconds % 3600) / 60
    val remaining = safeSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, remaining)
    } else {
        "%02d:%02d".format(minutes, remaining)
    }
}

@Composable
internal fun AccountSectionHeading(title: String, subtitle: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, color = BiliTextSecondary, fontSize = 13.sp)
        }
    }
}

internal fun formatCoins(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else String.format(java.util.Locale.ROOT, "%.1f", value)

internal fun formatAccountCount(value: Int): String =
    com.bili.tv.ui.components.formatChineseCount(value.toLong())
