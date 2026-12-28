package com.bili.tv.player

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.annotation.OptIn
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.SubtitleFontSize
import com.bili.tv.data.DanmakuFontSize
import com.bili.tv.data.DanmakuSpeed
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.components.PlayerEngagementActionCard
import com.bili.tv.ui.components.EngagementIcon
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.FavoriteFolderPicker
import com.bili.tv.ui.components.TvErrorState
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.delay

@Composable
internal fun DanmakuPanel(
    enabled: Boolean,
    specialEnabled: Boolean = true,
    areaPercent: Int,
    size: DanmakuFontSize,
    opacity: Int,
    speed: DanmakuSpeed,
    filters: DanmakuFilters,
    settingPage: DanmakuSettingPage?,
    itemCount: Int,
    totalCount: Long = 0L,
    windowComplete: Boolean = true,
    loading: Boolean,
    error: String?,
    retryable: Boolean,
    realtime: Boolean = false,
    onRetry: () -> Unit,
    onToggle: () -> Unit,
    onSpecialToggle: () -> Unit = {},
    onOpenSetting: (DanmakuSettingPage) -> Unit,
    onAreaSelected: (Int) -> Unit,
    onOpacitySelected: (Int) -> Unit,
    onSizeSelected: (DanmakuFontSize) -> Unit,
    onSpeedSelected: (DanmakuSpeed) -> Unit,
    onFilterScrollChanged: (Boolean) -> Unit,
    onFilterTopChanged: (Boolean) -> Unit,
    onFilterBottomChanged: (Boolean) -> Unit,
    onFilterColorChanged: (Boolean) -> Unit,
    onBackToSettings: () -> Unit,
    onClose: () -> Unit,
) {
    when (settingPage) {
        DanmakuSettingPage.AREA -> {
            DanmakuChoicePanel(
                title = "显示区域",
                hint = "选择弹幕在画面中占用的垂直区域",
                options = DANMAKU_PERCENT_OPTIONS.map { DanmakuChoice(it, "$it%") },
                selected = areaPercent,
                onSelect = onAreaSelected,
                onBack = onBackToSettings,
            )
            return
        }

        DanmakuSettingPage.OPACITY -> {
            DanmakuChoicePanel(
                title = "不透明度",
                hint = "选择弹幕文字的透明程度",
                options = DANMAKU_PERCENT_OPTIONS.map { DanmakuChoice(it, "$it%") },
                selected = opacity,
                onSelect = onOpacitySelected,
                onBack = onBackToSettings,
            )
            return
        }

        DanmakuSettingPage.SIZE -> {
            DanmakuChoicePanel(
                title = "弹幕字号",
                hint = "选择适合电视观看距离的字号",
                options = DanmakuFontSize.entries.map { DanmakuChoice(it, it.label) },
                selected = size,
                onSelect = onSizeSelected,
                onBack = onBackToSettings,
            )
            return
        }

        DanmakuSettingPage.SPEED -> {
            DanmakuChoicePanel(
                title = "弹幕速度",
                hint = "选择滚动弹幕的滚动时长；顶部/底部固定弹幕时长不受影响",
                options = DanmakuSpeed.entries.map { DanmakuChoice(it, it.label) },
                selected = speed,
                onSelect = onSpeedSelected,
                onBack = onBackToSettings,
            )
            return
        }

        null -> Unit
    }

    val listState = rememberLazyListState()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching { firstFocus.requestFocus() }
    }
    PlayerSidePanel(title = "弹幕设置", onClose = onClose) {
        Text(
            text = danmakuPanelStatusText(
                enabled = enabled,
                realtime = realtime,
                loading = loading,
                error = error,
                itemCount = itemCount,
                totalCount = totalCount,
                windowComplete = windowComplete,
            ),
            color = if (error == null) BiliPink else Color(0xFFFFB4B4),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(14.dp))
        // 主设置项以可滚动 LazyColumn 呈现：10 张卡片在 Android TV 有限高度下可被方向键
        // 全部遍历，聚焦项由 LazyColumn 自动 bring-into-view；默认焦点落在首项。
        val cards = listOf(
            DanmakuSettingItem(
                iconText = "弹",
                title = "弹幕开关",
                value = if (enabled) "已开启" else "已关闭",
                toggleValue = enabled,
                onClick = onToggle,
            ),
            DanmakuSettingItem(
                iconText = "特",
                title = "特效弹幕",
                value = if (specialEnabled) "已开启" else "已关闭",
                toggleValue = specialEnabled,
                onClick = onSpecialToggle,
            ),
            DanmakuSettingItem(
                iconText = "域",
                title = "显示区域",
                value = "$areaPercent%",
                onClick = { onOpenSetting(DanmakuSettingPage.AREA) },
            ),
            DanmakuSettingItem(
                iconText = "透",
                title = "不透明度",
                value = "$opacity%",
                onClick = { onOpenSetting(DanmakuSettingPage.OPACITY) },
            ),
            DanmakuSettingItem(
                iconText = "字",
                title = "弹幕字号",
                value = size.label,
                onClick = { onOpenSetting(DanmakuSettingPage.SIZE) },
            ),
            DanmakuSettingItem(
                iconText = "速",
                title = "弹幕速度",
                value = speed.label,
                onClick = { onOpenSetting(DanmakuSettingPage.SPEED) },
            ),
            DanmakuSettingItem(
                iconText = "滚",
                title = "屏蔽滚动弹幕",
                value = if (filters.hideScroll) "已屏蔽" else "显示",
                toggleValue = filters.hideScroll,
                onClick = { onFilterScrollChanged(!filters.hideScroll) },
            ),
            DanmakuSettingItem(
                iconText = "顶",
                title = "屏蔽顶部弹幕",
                value = if (filters.hideTop) "已屏蔽" else "显示",
                toggleValue = filters.hideTop,
                onClick = { onFilterTopChanged(!filters.hideTop) },
            ),
            DanmakuSettingItem(
                iconText = "底",
                title = "屏蔽底部弹幕",
                value = if (filters.hideBottom) "已屏蔽" else "显示",
                toggleValue = filters.hideBottom,
                onClick = { onFilterBottomChanged(!filters.hideBottom) },
            ),
            DanmakuSettingItem(
                iconText = "彩",
                title = "屏蔽彩色弹幕",
                value = if (filters.hideColor) "已屏蔽" else "显示",
                toggleValue = filters.hideColor,
                onClick = { onFilterColorChanged(!filters.hideColor) },
            ),
        )
        LazyColumn(
            modifier = Modifier.weight(1f),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (error != null && retryable) {
                item(key = "retry") {
                    TvErrorState(message = error.orEmpty(), onRetry = onRetry, loading = loading,
                        compact = true, focusRequester = firstFocus)
                }
            }
            itemsIndexed(cards, key = { _, card -> card.title }) { index, card ->
                DanmakuSettingCard(
                    iconText = card.iconText,
                    title = card.title,
                    value = card.value,
                    toggleValue = card.toggleValue,
                    onClick = card.onClick,
                    focusRequester = if (index == 0 && (error == null || !retryable)) {
                        firstFocus
                    } else {
                        null
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "仅对本次播放生效；按确认键打开选项",
            color = BiliTextSecondary,
            fontSize = 13.sp,
        )
    }
}

/** 弹幕主设置页的一张卡片数据；onClick 在点击/确认时触发。 */
private data class DanmakuSettingItem(
    val iconText: String,
    val title: String,
    val value: String,
    val toggleValue: Boolean? = null,
    val onClick: () -> Unit,
)

@Composable
private fun DanmakuSettingCard(
    iconText: String,
    title: String,
    value: String,
    onClick: () -> Unit,
    toggleValue: Boolean? = null,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.018f else 1f, label = "danmakuSettingScale")
    val focusModifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
    val background = when {
        focused -> Color.White
        toggleValue == true -> BiliPink.copy(alpha = 0.14f)
        else -> Color.White.copy(alpha = 0.075f)
    }
    val borderColor = when {
        focused -> BiliPink
        toggleValue == true -> BiliPink.copy(alpha = 0.42f)
        else -> Color.White.copy(alpha = 0.09f)
    }
    val foreground = if (focused) Color(0xFF171B27) else Color.White
    val secondary = if (focused) Color(0xFF5D6472) else BiliTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focusModifier)
            .onPreviewKeyEvent { event -> focused && event.key == Key.DirectionLeft }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = if (focused) 12.dp.toPx() else 0f
                shape = RoundedCornerShape(16.dp)
            }
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .border(1.4.dp, borderColor, RoundedCornerShape(16.dp))
            .diagnosticFocus("PlayerScreen:4").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (focused) BiliPink else BiliPink.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = iconText,
                color = if (focused) Color.White else BiliPink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(13.dp))
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = foreground,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            color = secondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(10.dp))
        if (toggleValue != null) {
            DanmakuSwitchIndicator(enabled = toggleValue, focused = focused)
        } else {
            Text(
                text = "›",
                color = if (focused) BiliPink else Color.White.copy(alpha = 0.62f),
                fontSize = 26.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Light,
            )
        }
    }
}

@Composable
private fun DanmakuSwitchIndicator(enabled: Boolean, focused: Boolean) {
    Canvas(
        modifier = Modifier
            .width(40.dp)
            .height(22.dp),
    ) {
        val trackColor = when {
            enabled -> BiliPink
            focused -> Color(0xFFB8BEC9)
            else -> Color.White.copy(alpha = 0.22f)
        }
        drawRoundRect(
            color = trackColor,
            cornerRadius = CornerRadius(size.height / 2f),
        )
        val radius = 8.dp.toPx()
        val centerX = if (enabled) size.width - 11.dp.toPx() else 11.dp.toPx()
        drawCircle(
            color = Color.White,
            radius = radius,
            center = Offset(centerX, size.height / 2f),
        )
    }
}

@Composable
private fun <T> DanmakuChoicePanel(
    title: String,
    hint: String,
    options: List<DanmakuChoice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    onBack: () -> Unit,
) {
    val selectedFocus = remember(options, selected) { FocusRequester() }
    val selectedIndex = options.indexOfFirst { it.value == selected }.coerceAtLeast(0)
    LaunchedEffect(options, selected) {
        delay(100)
        runCatching { if (options.isNotEmpty()) selectedFocus.requestFocus() }
    }
    PlayerSidePanel(title = title, onClose = onBack) {
        Text(hint, color = BiliTextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(options, key = { _, option -> option.label }) { index, option ->
                DanmakuChoiceRow(
                    label = option.label,
                    selected = option.value == selected,
                    focusRequester = if (index == selectedIndex) selectedFocus else null,
                    onClick = { onSelect(option.value) },
                )
            }
        }
    }
}

@Composable
private fun DanmakuChoiceRow(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.018f else 1f, label = "danmakuChoiceScale")
    val focusModifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
    val background = when {
        focused -> Color.White
        selected -> BiliPink.copy(alpha = 0.2f)
        else -> Color.White.copy(alpha = 0.075f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focusModifier)
            .onPreviewKeyEvent { event -> focused && event.key == Key.DirectionLeft }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(15.dp))
            .background(background)
            .border(
                1.4.dp,
                when {
                    focused -> BiliPink
                    selected -> BiliPink.copy(alpha = 0.55f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
                RoundedCornerShape(15.dp),
            )
            .diagnosticFocus("PlayerScreen:5").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (focused) Color(0xFF171B27) else Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Canvas(modifier = Modifier.size(22.dp)) {
            val indicatorColor = when {
                selected -> BiliPink
                focused -> Color(0xFFB8BEC9)
                else -> Color.White.copy(alpha = 0.2f)
            }
            if (selected) {
                drawCircle(color = indicatorColor, radius = size.minDimension / 2f)
                drawLine(
                    color = Color.White,
                    start = Offset(size.width * 0.28f, size.height * 0.52f),
                    end = Offset(size.width * 0.44f, size.height * 0.68f),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color.White,
                    start = Offset(size.width * 0.44f, size.height * 0.68f),
                    end = Offset(size.width * 0.74f, size.height * 0.34f),
                    strokeWidth = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            } else {
                drawCircle(
                    color = indicatorColor,
                    radius = size.minDimension / 2f - 1.dp.toPx(),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
    }
}

@Composable
internal fun QualityPanel(
    qualities: List<BiliApiClient.PlaybackQuality>,
    currentQuality: BiliApiClient.PlaybackQuality,
    switchingId: Int?,
    onSelect: (BiliApiClient.PlaybackQuality) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember(qualities, currentQuality.id) { FocusRequester() }
    val focusedQualityId = qualities.firstOrNull { it.id == currentQuality.id }?.id
        ?: qualities.firstOrNull()?.id
    LaunchedEffect(qualities, currentQuality.id) {
        if (qualities.isNotEmpty()) {
            delay(100)
            runCatching { firstFocus.requestFocus() }
        }
    }
    PlayerSidePanel(title = "画质设置", onClose = onClose) {
        Text(
            text = "当前画质：${currentQuality.label}",
            color = BiliPink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(14.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(qualities, key = { _, quality -> quality.id }) { _, quality ->
                PanelActionRow(
                    title = quality.label,
                    value = when {
                        switchingId == quality.id -> "切换中…"
                        quality.id == currentQuality.id -> "正在播放"
                        quality.detail.isNotBlank() -> quality.detail
                        else -> "切换"
                    },
                    selected = quality.id == currentQuality.id,
                    focusRequester = if (quality.id == focusedQualityId) firstFocus else null,
                    onClick = { if (switchingId == null) onSelect(quality) },
                )
            }
            item {
                Text(
                    text = if (currentQuality.id <= 0) {
                        "当前视频仅提供固定画质"
                    } else {
                        "仅对本次播放生效；切换后会从当前进度继续播放"
                    },
                    modifier = Modifier.padding(top = 10.dp),
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
internal fun SpeedPanel(
    currentSpeed: Float,
    onSelect: (Float) -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember(currentSpeed) { FocusRequester() }
    LaunchedEffect(currentSpeed) {
        delay(100)
        runCatching { firstFocus.requestFocus() }
    }
    PlayerSidePanel(title = "倍速设置", onClose = onClose) {
        Text(
            text = "当前倍速：${officialPlaybackSpeedLabel(currentSpeed)}",
            color = BiliPink,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(14.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(OFFICIAL_PLAYBACK_SPEEDS, key = { _, speed -> speed }) { _, speed ->
                PanelActionRow(
                    title = officialPlaybackSpeedLabel(speed),
                    value = if (speed == currentSpeed) "正在播放" else "切换",
                    selected = speed == currentSpeed,
                    focusRequester = if (speed == currentSpeed) firstFocus else null,
                    onClick = { onSelect(speed) },
                )
            }
            item {
                Text(
                    text = "仅对本次播放生效",
                    modifier = Modifier.padding(top = 10.dp),
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
internal fun SubtitlePanel(
    tracks: List<BiliApiClient.SubtitleTrack>,
    activeTrackId: String?,
    retryableTrackIds: Set<String>,
    notice: String?,
    enabled: Boolean,
    loading: Boolean,
    error: String?,
    fontSize: SubtitleFontSize,
    backgroundEnabled: Boolean,
    onSelect: (BiliApiClient.SubtitleTrack?) -> Unit,
    onRetry: () -> Unit,
    onFontSizeChanged: (SubtitleFontSize) -> Unit,
    onBackgroundEnabledChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val currentId = activeTrackId
    val firstFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    LaunchedEffect(currentId, error, tracks) {
        val focusIndex = if (error != null || currentId == null) 0
            else (tracks.indexOfFirst { it.id == currentId } + 1).coerceAtLeast(0)
        listState.scrollToItem(focusIndex)
        repeat(2) { withFrameNanos { } }
        runCatching { firstFocus.requestFocus() }
    }
    PlayerSidePanel(title = "字幕设置", onClose = onClose) {
        Text(
            text = when {
                loading -> "正在加载字幕…"
                error != null -> error
                notice != null -> notice
                enabled -> "字幕已开启"
                currentId != null -> "该轨道暂无字幕内容"
                tracks.isEmpty() -> "该视频暂无官方字幕"
                else -> "字幕已关闭"
            },
            color = if (error == null) BiliPink else Color(0xFFFFB4B4),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(14.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (error != null) {
                item(key = "retry") {
                    TvErrorState(message = error.orEmpty(), onRetry = onRetry, loading = loading,
                        compact = true, focusRequester = firstFocus)
                }
            }
            val hasSelectedTrack = currentId != null && tracks.any { it.id == currentId }
            item(key = "off") {
                PanelActionRow(
                    title = "关闭",
                    value = if (currentId == null) "当前" else "关闭",
                    selected = currentId == null,
                    focusRequester = if (!hasSelectedTrack && error == null) firstFocus else null,
                    onClick = { onSelect(null) },
                )
            }
            itemsIndexed(tracks, key = { _, track -> track.id }) { _, track ->
                PanelActionRow(
                    title = track.lanDoc,
                    value = when {
                        track.id == currentId -> "当前"
                        track.id in retryableTrackIds -> "重试"
                        else -> "切换"
                    },
                    selected = track.id == currentId,
                    focusRequester = if (hasSelectedTrack && track.id == currentId && error == null) firstFocus else null,
                    onClick = { onSelect(track) },
                )
            }
            item(key = "background") {
                PanelActionRow(
                    title = "字幕黑底",
                    value = if (backgroundEnabled) "开启" else "关闭",
                    selected = backgroundEnabled,
                    onClick = { onBackgroundEnabledChanged(!backgroundEnabled) },
                )
            }
            item(key = "font_size_header") {
                Text(
                    text = "字幕大小",
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    color = BiliTextSecondary,
                    fontSize = 14.sp,
                )
            }
            itemsIndexed(SubtitleFontSize.entries, key = { _, size -> size.name }) { _, size ->
                PanelActionRow(
                    title = size.label,
                    value = if (size == fontSize) "当前" else "选择",
                    selected = size == fontSize,
                    onClick = { onFontSizeChanged(size) },
                )
            }
            item(key = "session_note") {
                Text(
                    text = "样式调整仅对当前视频生效",
                    modifier = Modifier.padding(top = 10.dp),
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun SubtitleOverlay(
    cues: List<BiliApiClient.SubtitleCue>,
    enabled: Boolean,
    player: ExoPlayer,
    fontSize: SubtitleFontSize,
    backgroundEnabled: Boolean,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    if (!enabled || cues.isEmpty()) return
    // Only a cue change recomposes the subtitle. Polling the player here keeps subtitles in sync
    // even when the control bar uses its slower, hidden-state position refresh.
    var activeCue by remember(player, cues) {
        mutableStateOf(activeSubtitleCue(cues, player.currentPosition.coerceAtLeast(0L)))
    }
    LaunchedEffect(player, cues) {
        while (!player.isReleased) {
            val nextCue = activeSubtitleCue(cues, player.currentPosition.coerceAtLeast(0L))
            if (activeCue != nextCue) activeCue = nextCue
            delay(if (player.isPlaying) 50L else 150L)
        }
    }
    val cue = activeCue ?: return
    val density = LocalDensity.current
    val textShadow = remember(density) {
        Shadow(
            color = Color.Black,
            offset = Offset(0f, with(density) { 2.dp.toPx() }),
            blurRadius = with(density) { 6.dp.toPx() },
        )
    }
    Text(
        text = cue.content,
        modifier = modifier
            .padding(start = 56.dp, end = 56.dp, bottom = bottomPadding)
            .widthIn(max = 1_100.dp)
            .then(
                if (backgroundEnabled) {
                    Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        color = Color.White,
        fontSize = fontSize.textSp.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(shadow = textShadow),
    )
}

@Composable
internal fun CollectionPanel(
    items: List<VideoItem>,
    currentIndex: Int,
    onSelect: (VideoItem) -> Unit,
    onClose: () -> Unit,
) {
    val selectedFocus = remember(items, currentIndex) { FocusRequester() }
    val listState = rememberLazyListState()
    val focusIndex = currentIndex.coerceIn(0, (items.lastIndex).coerceAtLeast(0))
    LaunchedEffect(items, currentIndex) {
        if (items.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(focusIndex)
        repeat(2) { withFrameNanos { } }
        runCatching { selectedFocus.requestFocus() }
    }
    PlayerSidePanel(title = "合集 · ${items.size}", onClose = onClose) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                items = items,
                key = { index, item ->
                    "${item.epId.takeIf { it > 0 } ?: item.cid.takeIf { it > 0 } ?: item.id}-$index"
                },
            ) { index, item ->
                PanelActionRow(
                    title = item.title,
                    value = if (index == currentIndex) "正在播放" else item.duration,
                    selected = index == currentIndex,
                    focusRequester = if (index == focusIndex) selectedFocus else null,
                    onClick = { onSelect(item) },
                )
            }
        }
    }
}

@Composable
internal fun RecommendationsRow(
    loading: Boolean,
    videos: List<VideoItem>,
    onSelect: (VideoItem) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    LaunchedEffect(videos) {
        if (videos.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f)),
                ),
            )
            .padding(top = 40.dp, bottom = 26.dp),
    ) {
        Text(
            text = "更多推荐",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 24.dp),
        )
        Spacer(Modifier.height(14.dp))
        when {
            loading && videos.isEmpty() -> BiliLoadingIndicator(
                message = "正在加载…",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
            )

            videos.isEmpty() -> Text(
                text = "暂无相关推荐",
                color = BiliTextSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(start = 24.dp, top = 8.dp),
            )

            else -> LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 24.dp),
            ) {
                itemsIndexed(videos, key = { _, item -> item.id }) { index, item ->
                    RecommendationCard(
                        video = item,
                        onClick = { onSelect(item) },
                        blockLeftFocus = index == 0,
                        modifier = if (index == 0) {
                            Modifier.focusRequester(firstFocus)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    blockLeftFocus: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    VideoCard(
        video = video,
        onClick = onClick,
        width = 240.dp,
        imageUrl = playerRecommendationImageUrl(video),
        modifier = modifier
            .onPreviewKeyEvent { event ->
                focused && blockLeftFocus && event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionLeft
            }
            .diagnosticFocus("PlayerScreen:6").onFocusChanged { focused = it.isFocused },
    )
}

private fun playerRecommendationImageUrl(video: VideoItem): String =
    video.landscapeCoverUrl.ifBlank { video.coverUrl }

@Composable
internal fun CreatorPanel(
    video: VideoItem,
    loading: Boolean,
    videos: List<VideoItem>,
    onPlayVideo: (VideoItem) -> Unit,
    onOpenCreator: () -> Unit,
    onClose: () -> Unit,
) {
    val homeFocus = remember(video.authorId) { FocusRequester() }
    val firstVideoFocus = remember(videos) { FocusRequester() }
    LaunchedEffect(videos, loading) {
        if (!loading) {
            delay(100)
            runCatching {
                if (video.authorId > 0) homeFocus.requestFocus() else firstVideoFocus.requestFocus()
            }
        }
    }
    PlayerSidePanel(title = "UP主详情", onClose = onClose) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (video.authorAvatarUrl.isNotBlank()) {
                AsyncImage(
                    model = video.authorAvatarUrl,
                    contentDescription = video.subtitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(BiliPink),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("UP", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.subtitle.ifBlank { "B站UP主" },
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (video.authorId > 0) "UID ${video.authorId}" else "UP主投稿",
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                )
            }
            if (video.authorId > 0) {
                Spacer(Modifier.width(10.dp))
                CreatorHomepageButton(
                    focusRequester = homeFocus,
                    onClick = onOpenCreator,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("最新投稿", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        when {
            loading -> Text("正在加载…", color = BiliTextSecondary, fontSize = 14.sp)
            videos.isEmpty() -> PanelActionRow(
                title = "暂无更多投稿信息",
                value = "返回播放器",
                focusRequester = if (video.authorId > 0) null else firstVideoFocus,
                onClick = onClose,
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(videos.take(5), key = { _, item -> item.id }) { index, item ->
                    CreatorSubmissionRow(
                        video = item,
                        focusRequester = if (index == 0) firstVideoFocus else null,
                        onClick = { onPlayVideo(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CreatorHomepageButton(
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "creatorHomepageScale")
    Box(
        modifier = Modifier
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event -> focused && event.key == Key.DirectionLeft }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else BiliPink)
            .diagnosticFocus("PlayerScreen:7").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 13.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "查看主页",
            color = if (focused) Color(0xFF151A26) else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CreatorSubmissionRow(
    video: VideoItem,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "creatorSubmissionScale")
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)
    Row(
        modifier = Modifier
            .then(focusModifier)
            .fillMaxWidth()
            .height(72.dp)
            .onPreviewKeyEvent { event -> focused && event.key == Key.DirectionLeft }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f))
            .border(
                1.5.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.06f),
                RoundedCornerShape(12.dp),
            )
            .diagnosticFocus("PlayerScreen:8").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(112.dp)
                .fillMaxHeight()
                .background(Brush.linearGradient(listOf(Color(video.accentStart), Color(video.accentEnd)))),
        ) {
            AsyncImage(
                model = video.coverUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))),
            )
            if (video.duration.isNotBlank()) {
                Text(
                    text = video.duration,
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text(
                text = video.title,
                color = if (focused) Color(0xFF151A26) else Color.White,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = listOf(video.views, video.publishedText).filter(String::isNotBlank).joinToString(" · "),
                color = if (focused) Color(0xFF596274) else BiliTextSecondary,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
@kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun MorePanel(
    busy: MoreAction?,
    engagementState: BiliApiClient.VideoEngagementState,
    onAction: (MoreAction) -> Unit,
    onFavorite: () -> Unit,
    watchLaterSupported: Boolean,
    inWatchLater: Boolean,
    watchLaterLoading: Boolean,
    watchLaterError: String?,
    onClose: () -> Unit,
    initialAction: MoreAction = MoreAction.LIKE,
) {
    val firstFocus = remember { FocusRequester() }
    val coinFocus = remember { FocusRequester() }
    val favoriteFocus = remember { FocusRequester() }
    val watchFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    fun rowModifier(upTarget: FocusRequester, downTarget: FocusRequester) = Modifier
        .fillMaxWidth()
        .focusProperties {
            up = upTarget
            down = downTarget
            left = FocusRequester.Cancel
            right = FocusRequester.Cancel
        }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching {
            when (initialAction) {
                MoreAction.LIKE -> firstFocus
                MoreAction.COIN -> coinFocus
                MoreAction.FAVORITE -> favoriteFocus
                MoreAction.WATCH_LATER -> if (watchLaterSupported) watchFocus else firstFocus
            }.requestFocus()
        }
    }
    PlayerSidePanel(
        title = "更多",
        onClose = onClose,
        closeFocusRequester = closeFocus,
    ) {
        Text(
            text = "常用操作",
            color = BiliTextSecondary,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(18.dp))
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlayerEngagementActionCard(
                icon = EngagementIcon.LIKE,
                label = "点赞",
                busy = busy == MoreAction.LIKE,
                activated = engagementState.liked,
                focusRequester = firstFocus,
                horizontal = true,
                modifier = rowModifier(closeFocus, coinFocus),
                onClick = { onAction(MoreAction.LIKE) },
            )
            PlayerEngagementActionCard(
                icon = EngagementIcon.COIN,
                label = "投币",
                busy = busy == MoreAction.COIN,
                activated = engagementState.coinCount > 0,
                horizontal = true,
                focusRequester = coinFocus,
                modifier = rowModifier(firstFocus, favoriteFocus),
                onClick = { onAction(MoreAction.COIN) },
            )
            PlayerEngagementActionCard(
                icon = EngagementIcon.FAVORITE,
                label = "收藏",
                busy = busy == MoreAction.FAVORITE,
                activated = engagementState.favorited,
                horizontal = true,
                focusRequester = favoriteFocus,
                modifier = rowModifier(coinFocus, if (watchLaterSupported) watchFocus else FocusRequester.Cancel),
                onClick = onFavorite,
            )
            if (watchLaterSupported) {
                PlayerEngagementActionCard(
                    icon = EngagementIcon.WATCH_LATER,
                    label = if (inWatchLater) "移出稍后再看" else "加入稍后再看",
                    busy = watchLaterLoading || busy == MoreAction.WATCH_LATER,
                    activated = inWatchLater,
                    horizontal = true,
                    statusOverride = if (watchLaterError != null) "加载失败，确定重试" else "保存到「我的」，以后再看",
                    focusRequester = watchFocus,
                    modifier = rowModifier(favoriteFocus, FocusRequester.Cancel),
                    onClick = { onAction(MoreAction.WATCH_LATER) },
                )
            }
        }
    }
}

@Composable
internal fun FavoritePanel(
    folders: List<BiliApiClient.FavoriteFolderOption>,
    selectedFolderIds: Set<Long>,
    initialSelectedFolderIds: Set<Long>,
    loading: Boolean,
    saving: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onToggle: (Long) -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    val firstFocus = remember(folders) { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(loading, folders, error) {
        if (loading) return@LaunchedEffect
        delay(100)
        runCatching {
            if (error != null || folders.isNotEmpty()) firstFocus.requestFocus() else closeFocus.requestFocus()
        }
    }

    PlayerSidePanel(title = "选择收藏夹", onClose = onClose, closeFocusRequester = closeFocus) {
        Text(
            text = "勾选收藏夹；取消全部勾选即可取消收藏",
            color = BiliTextSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            // 已选数量摘要：未选时灰显，选中后数字以品牌粉强调。
            text = buildAnnotatedString {
                append("已选 ")
                withStyle(
                    SpanStyle(
                        color = if (selectedFolderIds.isEmpty()) BiliTextSecondary else BiliPink,
                        fontWeight = FontWeight.SemiBold,
                    ),
                ) {
                    append(selectedFolderIds.size.toString())
                }
                append(" 个收藏夹")
            },
            color = BiliTextSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(16.dp))
        when {
            loading && error == null -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text("正在加载收藏夹…", color = BiliTextSecondary, fontSize = 14.sp)
            }

            error != null -> TvErrorState(message = error, onRetry = onRetry,
                loading = loading, modifier = Modifier.weight(1f), title = "收藏夹加载失败",
                focusRequester = firstFocus)

            folders.isEmpty() -> Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text("当前账号没有可用的收藏夹", color = BiliTextSecondary, fontSize = 14.sp)
            }

            else -> FavoriteFolderPicker(
                options = folders,
                selectedFolderIds = selectedFolderIds,
                onToggle = onToggle,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                firstFocusRequester = firstFocus,
            )
        }
        Spacer(Modifier.height(12.dp))
        // 保存按钮保持固定；仅当选择与初始已选集合有差异时才强调并可保存，
        // 无变化时显示“无需保存”且点击不触发任何操作。
        val hasChanges = selectedFolderIds != initialSelectedFolderIds
        val saveEnabled = folders.isNotEmpty() && error == null && !loading && !saving && hasChanges
        FocusButton(
            text = when {
                saving -> "保存中…"
                hasChanges -> "保存收藏夹"
                else -> "无需保存"
            },
            primary = hasChanges && !saving,
            onClick = {
                if (saveEnabled) onConfirm()
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun PlayerSidePanel(
    title: String,
    onClose: () -> Unit,
    closeFocusRequester: FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(390.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.48f),
                        Color(0xFF111724).copy(alpha = 0.9f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.08f))
            .focusGroup()
            .padding(horizontal = 24.dp, vertical = 26.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                color = Color.White,
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
            )
            SmallCloseButton(onClick = onClose, focusRequester = closeFocusRequester)
        }
        Spacer(Modifier.height(24.dp))
        content()
    }
}

@Composable
private fun SmallCloseButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)
    Box(
        modifier = Modifier
            .then(focusModifier)
            .onPreviewKeyEvent { event ->
                focused && (
                    event.key == Key.DirectionLeft ||
                        (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp)
                    )
            }
            .size(40.dp)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.12f))
            .diagnosticFocus("PlayerScreen:9").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        PlayerIconGraphic(
            icon = PlayerIcon.EXIT,
            color = if (focused) Color(0xFF111827) else Color.White,
        )
    }
}

@Composable
internal fun PanelActionRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)
    val background = when {
        focused -> Color.White
        selected -> BiliPink.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val foreground = if (focused) Color(0xFF111827) else Color.White
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focusModifier)
            .onPreviewKeyEvent { event -> focused && event.key == Key.DirectionLeft }
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .diagnosticFocus("PlayerScreen:10").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = foreground,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = if (focused) Color(0xFF374151) else BiliTextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}
