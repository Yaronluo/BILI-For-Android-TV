package com.bili.tv.player

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.diagnosticFocus
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.theme.BiliPink

@Composable
internal fun ResumePlaybackPrompt(
    positionMs: Long,
) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.54f),
                        Color(0xFF1B1B1F).copy(alpha = 0.82f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.13f), shape)
            .padding(horizontal = 18.dp, vertical = 13.dp)
            .semantics {
                contentDescription = "已为您定位到 ${formatPlaybackTime(positionMs)}，快速按两次左键从头播放"
            },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "已为您定位到${formatPlaybackTime(positionMs)}",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = "快速按两次左键从头播放",
            color = BiliPink,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PlayerPublishTimeIcon() {
    Canvas(modifier = Modifier.size(15.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.4.dp.toPx()
        val color = Color.White.copy(alpha = 0.62f)
        drawCircle(
            color = color,
            radius = w / 2f,
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = Offset(w / 2f, h * 0.32f),
            end = Offset(w / 2f, h * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(w / 2f, h * 0.5f),
            end = Offset(w * 0.68f, h * 0.62f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun PlayerOnlineViewersIcon() {
    Canvas(modifier = Modifier.size(15.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.4.dp.toPx()
        val color = BiliPink
        drawArc(
            color = color,
            startAngle = -40f,
            sweepAngle = 260f,
            useCenter = false,
            topLeft = Offset(w * 0.06f, h * 0.2f),
            size = Size(w * 0.88f, h * 0.6f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawCircle(
            color = color,
            radius = w * 0.1f,
            center = Offset(w * 0.5f, h * 0.5f),
            style = Stroke(width = stroke),
        )
    }
}

@Composable
internal fun PlayerControlBar(
    video: VideoItem,
    isLive: Boolean,
    isPlaying: Boolean,
    currentPosition: Long,
    totalDuration: Long,
    displayDuration: Long,
    hasCollection: Boolean,
    showCreator: Boolean,
    repeatEnabled: Boolean,
    skipOpeningEndingEnabled: Boolean,
    speedSupported: Boolean,
    subtitleAvailable: Boolean,
    skipSegments: List<BiliApiClient.PlaybackSkipSegment>,
    publishedText: String?,
    onlineViewerLabel: String?,
    resumePromptVisible: Boolean,
    playFocus: FocusRequester,
    progressFocus: FocusRequester,
    onMounted: () -> Unit,
    onPlayFocusChanged: (Boolean) -> Unit,
    onProgressFocusChanged: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onOpenRecommendations: () -> Unit,
    previewActive: Boolean,
    previewTargetMs: Long,
    onPreviewKeyDown: (Int) -> Unit,
    onPreviewKeyUp: () -> Unit,
    onPreviewCancel: () -> Unit,
    fineModeActive: Boolean,
    onFineMode: () -> Unit,
    onNext: () -> Unit,
    onDanmaku: () -> Unit,
    onQuality: () -> Unit,
    onSpeed: () -> Unit,
    onSubtitle: () -> Unit,
    onCollection: () -> Unit,
    onCreator: () -> Unit,
    onMore: () -> Unit,
    onRepeat: () -> Unit,
    onSkipOpeningEnding: () -> Unit,
    onExit: () -> Unit,
) {
    val progress = if (totalDuration > 0) {
        (currentPosition.toFloat() / totalDuration).coerceIn(0f, 1f)
    } else {
        0f
    }
    var progressFocused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onMounted()
        onDispose {
            onPlayFocusChanged(false)
            onProgressFocusChanged(false)
        }
    }
    val titlePresentation = remember(video.id, video.title, video.subtitle, video.isPgc, video.seasonId) {
        playerTitlePresentation(video)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)),
                ),
            )
            .then(
                if (LocalCompactUi.current) Modifier.windowInsetsPadding(WindowInsets.displayCutout)
                else Modifier,
            )
            .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 20.dp),
    ) {
        Text(
            text = titlePresentation.text,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (publishedText != null || onlineViewerLabel != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (publishedText != null) {
                    PlayerPublishTimeIcon()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = publishedText,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 13.sp,
                        maxLines = 1,
                    )
                }
                if (publishedText != null && onlineViewerLabel != null) {
                    Spacer(Modifier.width(18.dp))
                }
                if (onlineViewerLabel != null) {
                    PlayerOnlineViewersIcon()
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "$onlineViewerLabel 人在看",
                        color = BiliPink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
        if (!isLive) {
            Spacer(Modifier.height(12.dp))
            PlayerProgressBar(
                progress = progress,
                currentPosition = currentPosition,
                totalDuration = totalDuration,
                skipSegments = skipSegments,
                showSkipSegments = skipOpeningEndingEnabled,
                focusRequester = progressFocus,
                downFocusRequester = playFocus,
                previewActive = previewActive,
                previewTargetMs = previewTargetMs,
                onPreviewKeyDown = onPreviewKeyDown,
                onPreviewKeyUp = onPreviewKeyUp,
                onPreviewCancel = onPreviewCancel,
                fineModeActive = fineModeActive,
                onFineMode = onFineMode,
                onProgressFocusChanged = { focused ->
                    progressFocused = focused
                    onProgressFocusChanged(focused)
                },
            )
            // Visible affordance next to the focused progress bar: 5s per press, hold to scrub,
            // OK enters fine positioning. In fine mode the text switches to the fine gestures so
            // the active level is always self-explanatory.
            if (progressFocused || fineModeActive) {
                Spacer(Modifier.height(9.dp))
                Text(
                    text = if (fineModeActive) {
                        "← → 每次1秒 · 长按慢速移动 · OK播放这里 · 返回取消"
                    } else {
                        "← → 每次5秒 · 长按快速移动 · OK精细定位"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    color = if (fineModeActive) BiliPink else Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        Spacer(Modifier.height(13.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Pressing DOWN while any toolbar button is focused opens the related-video
                // recommendations (the progress bar above is a sibling, so it is unaffected).
                .then(
                    if (LocalCompactUi.current) Modifier.horizontalScroll(rememberScrollState())
                    else Modifier,
                )
                .onPreviewKeyEvent { event ->
                    if (!isLive && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        onOpenRecommendations()
                        true
                    } else {
                        false
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerControlButton(
                label = if (isPlaying) "暂停" else "播放",
                icon = if (isPlaying) PlayerIcon.PAUSE else PlayerIcon.PLAY,
                focusRequester = playFocus,
                onFocusChanged = onPlayFocusChanged,
                upFocusRequester = progressFocus.takeUnless { isLive },
                // While the resume prompt is visible, LEFT must reach the player root so the
                // double-left restart gesture keeps working; otherwise block it at the edge.
                blockLeftFocus = !resumePromptVisible,
                onClick = onPlayPause,
            )
            if (!isLive) {
                PlayerControlButton(label = "下一个", icon = PlayerIcon.NEXT, onClick = onNext)
            }
            PlayerControlButton(label = "弹幕", icon = PlayerIcon.DANMAKU, onClick = onDanmaku)
            PlayerControlButton(label = "画质", icon = PlayerIcon.QUALITY, onClick = onQuality)
            if (!isLive) {
                if (speedSupported) {
                    PlayerControlButton(label = "倍速", icon = PlayerIcon.SPEED, onClick = onSpeed)
                }
                if (subtitleAvailable) {
                    PlayerControlButton(label = "字幕", icon = PlayerIcon.SUBTITLE, onClick = onSubtitle)
                }
                if (hasCollection) {
                    PlayerControlButton(label = "合集", icon = PlayerIcon.COLLECTION, onClick = onCollection)
                }
            }
            if (showCreator) {
                PlayerControlButton(label = "UP主", icon = PlayerIcon.CREATOR, onClick = onCreator)
            }
            if (!isLive) {
                PlayerControlButton(label = "更多", icon = PlayerIcon.MORE, onClick = onMore)
            }
            if (!isLive && skipSegments.isNotEmpty()) {
                PlayerControlButton(
                    label = if (skipOpeningEndingEnabled) "关闭跳过片头片尾" else "开启跳过片头片尾",
                    icon = PlayerIcon.SKIP_OPENING_ENDING,
                    selected = skipOpeningEndingEnabled,
                    onClick = onSkipOpeningEnding,
                )
            }
            if (!isLive) {
                PlayerControlButton(
                    label = "循环",
                    icon = PlayerIcon.LOOP,
                    selected = repeatEnabled,
                    onClick = onRepeat,
                )
            }
            PlayerControlButton(label = "退出", icon = PlayerIcon.EXIT, onClick = onExit)
            Spacer(Modifier.weight(1f))
            Text(
                text = if (isLive) "直播中" else {
                    "${formatPlaybackTime(currentPosition)} / ${formatPlaybackTime(displayDuration)}"
                },
                color = if (isLive) BiliPink else Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun formatSignedOffset(previewMs: Long, currentMs: Long): String {
    val delta = previewMs - currentMs
    if (delta == 0L) return "±0:00"
    val sign = if (delta > 0L) "+" else "-"
    return "$sign${formatPlaybackTime(kotlin.math.abs(delta))}"
}

/**
 * Direction clause for the hidden-controls commit-result HUD: "前进 02:18" / "后退 00:10".
 * Returns null when the commit did not move (clamped at 0/duration), so the result text never
 * shows "±0".
 */
internal fun formatResultOffsetText(offsetMs: Long): String? {
    if (offsetMs == 0L) return null
    val prefix = if (offsetMs > 0L) "前进" else "后退"
    return "$prefix ${formatPlaybackTime(kotlin.math.abs(offsetMs))}"
}

/**
 * Compact scrub bubble shown while hidden controls preview Left/Right scrubbing: a thin progress
 * bar with a thumb at the preview target plus the target time and the relative +/- offset. It
 * deliberately does NOT include the full toolbar. After a commit seek the same bubble switches
 * to the result snapshot (final target + 前进/后退 offset) for PREVIEW_RESULT_HOLD_MS before the
 * ~200ms fade.
 */
@Composable
internal fun PlayerScrubHud(
    previewTargetMs: Long,
    currentPositionMs: Long,
    totalDurationMs: Long,
    displayDurationMs: Long,
    resultTargetMs: Long = -1L,
    resultOffsetMs: Long = 0L,
) {
    val resultMode = resultTargetMs >= 0L
    val displayTargetMs = if (resultMode) resultTargetMs else previewTargetMs
    val fraction = if (totalDurationMs > 0L) {
        (displayTargetMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.66f),
                        Color.Black.copy(alpha = 0.82f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .semantics {
                contentDescription = if (resultMode) {
                    "已定位到 ${formatPlaybackTime(resultTargetMs)}"
                } else {
                    "预览进度 ${formatPlaybackTime(previewTargetMs)}"
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (resultMode) {
                buildString {
                    append("已定位到 ${formatPlaybackTime(resultTargetMs)}")
                    formatResultOffsetText(resultOffsetMs)?.let { append(" · $it") }
                }
            } else {
                "${formatPlaybackTime(previewTargetMs)} / ${formatPlaybackTime(displayDurationMs)}  " +
                    formatSignedOffset(previewTargetMs, currentPositionMs)
            },
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(
            modifier = Modifier
                .width(280.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.28f)),
        ) {
            val barWidth = maxWidth
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceAtLeast(0.001f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(BiliPink),
            )
            Box(
                modifier = Modifier
                    .offset(
                        x = (barWidth * fraction - 4.dp).coerceIn(0.dp, (barWidth - 8.dp).coerceAtLeast(0.dp)),
                    )
                    .align(Alignment.CenterStart)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
        // Concise always-on discoverability hint: no popup, no first-time flag — the two gestures
        // are stated right inside the compact bubble so hidden-controls scrubbing is self-evident.
        Spacer(Modifier.height(7.dp))
        Text(
            text = "← → 快退/快进 10 秒 · ↑/↓ 打开控制栏",
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/**
 * Lightweight play/pause status feedback shown while controls are hidden and OK toggled
 * playback: a centered play triangle / pause bars icon on a translucent disc plus a thin bottom
 * progress strip with the current/total times and a concise "↑/↓ 打开控制栏" hint. Deliberately
 * NOT the full toolbar: no buttons, no focusable elements, no input interception, so a repeated
 * OK keeps toggling and the fade (pause 1500ms / resume 800ms) never touches the playback state.
 */
@Composable
internal fun PlaybackFeedbackOverlay(
    paused: Boolean,
    currentPositionMs: Long,
    totalDurationMs: Long,
    displayDurationMs: Long,
    showProgress: Boolean = true,
) {
    val fraction = if (totalDurationMs > 0L) {
        (currentPositionMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(96.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.48f)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(52.dp)) {
                val w = size.width
                val h = size.height
                if (paused) {
                    // Pause: two rounded vertical bars.
                    val barWidth = w * 0.26f
                    val gap = w * 0.14f
                    val top = h * 0.16f
                    val barHeight = h * 0.68f
                    val corner = CornerRadius(barWidth * 0.3f)
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(w * 0.16f, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(w * 0.16f + barWidth + gap, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = corner,
                    )
                } else {
                    // Play: a solid triangle.
                    val path = Path().apply {
                        moveTo(w * 0.22f, h * 0.1f)
                        lineTo(w * 0.22f, h * 0.9f)
                        lineTo(w * 0.9f, h * 0.5f)
                        close()
                    }
                    drawPath(path = path, color = Color.White)
                }
            }
        }
        if (showProgress) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "${formatPlaybackTime(currentPositionMs)} / ${formatPlaybackTime(displayDurationMs)}",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .width(280.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.28f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction.coerceAtLeast(0.001f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(BiliPink),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "↑/↓ 打开控制栏",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * Fine positioning overlay shown while the progress bar is focused and OK has been pressed: the
 * video is paused and Left/Right move the preview target by +/-1s with a very slow hold curve.
 * It states the mode, the target time, the restore point, the fine-adjust gesture and the
 * OK/Back actions, so the mode is fully self-explanatory without any popup.
 */
@Composable
internal fun FinePositioningOverlay(
    targetMs: Long,
    entryMs: Long,
    totalDurationMs: Long,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.72f),
                        Color.Black.copy(alpha = 0.86f),
                    ),
                ),
            )
            .border(1.5.dp, BiliPink.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(horizontal = 26.dp, vertical = 14.dp)
            .semantics {
                contentDescription = "精细定位 目标 ${formatPlaybackTime(targetMs)}"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "精细定位",
            color = BiliPink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "目标 ${formatPlaybackTime(targetMs)} / ${formatPlaybackTime(totalDurationMs)}",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "返回恢复 ${formatPlaybackTime(entryMs)}",
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "← → 每次 1 秒 · 长按连续微调",
            color = Color.White.copy(alpha = 0.84f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "OK 播放这里 · 返回 取消",
            color = Color.White.copy(alpha = 0.84f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun PlayerProgressBar(
    progress: Float,
    currentPosition: Long,
    totalDuration: Long,
    skipSegments: List<BiliApiClient.PlaybackSkipSegment>,
    showSkipSegments: Boolean,
    focusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    previewActive: Boolean,
    previewTargetMs: Long,
    onPreviewKeyDown: (Int) -> Unit,
    onPreviewKeyUp: () -> Unit,
    onPreviewCancel: () -> Unit,
    fineModeActive: Boolean,
    onFineMode: () -> Unit,
    onProgressFocusChanged: (Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val textMeasurer = rememberTextMeasurer()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .focusRequester(focusRequester)
            .focusProperties { down = downFocusRequester }
            .diagnosticFocus("PlayerScreen:2").onFocusChanged {
                focused = it.isFocused
                onProgressFocusChanged(it.isFocused)
                // Leaving the bar cancels an in-flight preview without committing it.
                if (!it.isFocused) onPreviewCancel()
            }
            .onPreviewKeyEvent { event ->
                if (!focused) {
                    return@onPreviewKeyEvent false
                }
                when (event.key) {
                    Key.DirectionUp -> event.type == KeyEventType.KeyDown

                    Key.DirectionLeft -> {
                        if (totalDuration <= 0L) return@onPreviewKeyEvent true
                        when (event.type) {
                            KeyEventType.KeyDown -> onPreviewKeyDown(-1)
                            KeyEventType.KeyUp -> onPreviewKeyUp()
                            else -> Unit
                        }
                        true
                    }

                    Key.DirectionRight -> {
                        if (totalDuration <= 0L) return@onPreviewKeyEvent true
                        when (event.type) {
                            KeyEventType.KeyDown -> onPreviewKeyDown(1)
                            KeyEventType.KeyUp -> onPreviewKeyUp()
                            else -> Unit
                        }
                        true
                    }

                    // OK on the focused progress bar enters fine positioning; while fine mode is
                    // active the root handler already owns the key (commit), so this only fires
                    // on entry.
                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                        if (event.type == KeyEventType.KeyDown && !fineModeActive) {
                            onFineMode()
                        }
                        true
                    }

                    else -> false
                }
            }
            .semantics {
                contentDescription = "播放进度 ${formatPlaybackTime(currentPosition)}，短按左右键预览 5 秒，长按连续预览，按 OK 进入精细定位"
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeight = (if (focused) 6.dp else 4.dp).toPx()
            val trackTop = (size.height - trackHeight) / 2f
            val cornerRadius = CornerRadius(trackHeight / 2f)
            drawRoundRect(
                color = Color.White.copy(alpha = if (focused) 0.38f else 0.25f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = cornerRadius,
            )

            if (showSkipSegments && totalDuration > 0L) {
                skipSegments.forEach { segment ->
                    val startFraction = (segment.startMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                    val endFraction = (segment.endMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                    val startX = size.width * startFraction
                    val endX = size.width * endFraction
                    if (endX > startX) {
                        drawRoundRect(
                            color = BiliPink.copy(alpha = 0.34f),
                            topLeft = Offset(startX, trackTop),
                            size = Size(endX - startX, trackHeight),
                            cornerRadius = cornerRadius,
                        )
                    }
                }
            }

            val actualFraction = progress.coerceIn(0f, 1f)
            if (fineModeActive) {
                // Fine positioning reads visually distinct from a normal scrub preview: brighter
                // target fill, a soft pulse ring around an enlarged thumb, and a "精细定位" bubble.
                if (actualFraction > 0f) {
                    drawRoundRect(
                        color = BiliPink.copy(alpha = 0.5f),
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width * actualFraction, trackHeight),
                        cornerRadius = cornerRadius,
                    )
                }
                val previewFraction = if (totalDuration > 0L) {
                    (previewTargetMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                if (previewFraction > 0f) {
                    drawRoundRect(
                        color = BiliPink,
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width * previewFraction, trackHeight),
                        cornerRadius = cornerRadius,
                    )
                }
                val thumbRadius = 9.dp.toPx()
                val thumbX = (size.width * previewFraction).coerceIn(thumbRadius, size.width - thumbRadius)
                drawCircle(
                    color = BiliPink.copy(alpha = 0.35f),
                    radius = thumbRadius + 5.dp.toPx(),
                    center = Offset(thumbX, size.height / 2f),
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius,
                    center = Offset(thumbX, size.height / 2f),
                )
                drawCircle(
                    color = BiliPink,
                    radius = 4.5.dp.toPx(),
                    center = Offset(thumbX, size.height / 2f),
                )
                val bubbleText = "精细定位 ${formatPlaybackTime(previewTargetMs)}  " +
                    formatSignedOffset(previewTargetMs, currentPosition)
                val layout = textMeasurer.measure(
                    text = AnnotatedString(bubbleText),
                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                )
                val bubbleW = layout.size.width + 14.dp.toPx()
                val bubbleH = layout.size.height + 6.dp.toPx()
                val bubbleX = (thumbX - bubbleW / 2f).coerceIn(0f, (size.width - bubbleW).coerceAtLeast(0f))
                val bubbleY = (trackTop - bubbleH - 6.dp.toPx()).coerceAtLeast(0f)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.88f),
                    topLeft = Offset(bubbleX, bubbleY),
                    size = Size(bubbleW, bubbleH),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
                drawRoundRect(
                    color = BiliPink,
                    topLeft = Offset(bubbleX, bubbleY),
                    size = Size(bubbleW, 2.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx()),
                )
                drawText(
                    textMeasurer = textMeasurer,
                    text = AnnotatedString(bubbleText),
                    topLeft = Offset(bubbleX + 7.dp.toPx(), bubbleY + 3.dp.toPx()),
                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                )
            } else if (previewActive) {
                // Actual playback rendered dimly, preview target brightly.
                if (actualFraction > 0f) {
                    drawRoundRect(
                        color = BiliPink.copy(alpha = 0.55f),
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width * actualFraction, trackHeight),
                        cornerRadius = cornerRadius,
                    )
                }
                val previewFraction = if (totalDuration > 0L) {
                    (previewTargetMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                if (previewFraction > 0f) {
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width * previewFraction, trackHeight),
                        cornerRadius = cornerRadius,
                    )
                }
                val thumbRadius = 7.dp.toPx()
                val thumbX = (size.width * previewFraction).coerceIn(thumbRadius, size.width - thumbRadius)
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius,
                    center = Offset(thumbX, size.height / 2f),
                )
                drawCircle(
                    color = BiliPink,
                    radius = 3.5.dp.toPx(),
                    center = Offset(thumbX, size.height / 2f),
                )
                // Thumb time bubble with the relative +/- offset.
                val bubbleText = "${formatPlaybackTime(previewTargetMs)}  " +
                    formatSignedOffset(previewTargetMs, currentPosition)
                val layout = textMeasurer.measure(
                    text = AnnotatedString(bubbleText),
                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                )
                val bubbleW = layout.size.width + 14.dp.toPx()
                val bubbleH = layout.size.height + 6.dp.toPx()
                val bubbleX = (thumbX - bubbleW / 2f).coerceIn(0f, (size.width - bubbleW).coerceAtLeast(0f))
                val bubbleY = (trackTop - bubbleH - 6.dp.toPx()).coerceAtLeast(0f)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.85f),
                    topLeft = Offset(bubbleX, bubbleY),
                    size = Size(bubbleW, bubbleH),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
                drawRoundRect(
                    color = BiliPink.copy(alpha = 0.85f),
                    topLeft = Offset(bubbleX, bubbleY),
                    size = Size(bubbleW, 1.5.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx()),
                )
                drawText(
                    textMeasurer = textMeasurer,
                    text = AnnotatedString(bubbleText),
                    topLeft = Offset(bubbleX + 7.dp.toPx(), bubbleY + 3.dp.toPx()),
                    style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                )
            } else {
                if (actualFraction > 0f) {
                    drawRoundRect(
                        color = BiliPink,
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width * actualFraction, trackHeight),
                        cornerRadius = cornerRadius,
                    )
                }
                if (focused) {
                    val thumbRadius = 7.dp.toPx()
                    val thumbX = (size.width * actualFraction).coerceIn(thumbRadius, size.width - thumbRadius)
                    drawCircle(
                        color = Color.White,
                        radius = thumbRadius,
                        center = Offset(thumbX, size.height / 2f),
                    )
                    drawCircle(
                        color = BiliPink,
                        radius = 3.5.dp.toPx(),
                        center = Offset(thumbX, size.height / 2f),
                    )
                }
            }

            if (showSkipSegments && totalDuration > 0L) {
                skipSegments.forEach { segment ->
                    val fraction = (segment.startMs.toFloat() / totalDuration.toFloat()).coerceIn(0f, 1f)
                    val radius = (if (focused) 5.dp else 4.dp).toPx()
                    val x = (size.width * fraction).coerceIn(radius, size.width - radius)
                    drawCircle(
                        color = Color.White,
                        radius = radius,
                        center = Offset(x, size.height / 2f),
                    )
                    drawCircle(
                        color = BiliPink,
                        radius = radius * 0.52f,
                        center = Offset(x, size.height / 2f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerControlButton(
    label: String,
    icon: PlayerIcon,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    selected: Boolean = false,
    blockLeftFocus: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "playerControlScale")
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)
    val focusPropertiesModifier = if (upFocusRequester == null) {
        Modifier
    } else {
        Modifier.focusProperties { up = upFocusRequester }
    }
    val background = when {
        focused -> Color.White
        selected -> BiliPink.copy(alpha = 0.9f)
        else -> Color.White.copy(alpha = 0.12f)
    }
    val foreground = if (focused) Color(0xFF111827) else Color.White
    val outline = when {
        focused -> BiliPink
        selected -> Color.White.copy(alpha = 0.82f)
        else -> Color.White.copy(alpha = 0.18f)
    }

    Box(
        modifier = Modifier
            .then(focusModifier)
            .then(focusPropertiesModifier)
            .onPreviewKeyEvent { event ->
                focused && blockLeftFocus && event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = if (focused) 14.dp.toPx() else 0f
                shape = CircleShape
                clip = false
            }
            .size(50.dp)
            .clip(CircleShape)
            .background(background)
            .border(1.5.dp, outline, CircleShape)
            .diagnosticFocus("PlayerScreen:3").onFocusChanged {
                focused = it.isFocused
                onFocusChanged(it.isFocused)
            }
            .clickable(onClick = onClick, role = Role.Button)
            .semantics {
                role = Role.Button
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        PlayerIconGraphic(icon = icon, color = foreground)
    }
}

@Composable
internal fun PlayerIconGraphic(icon: PlayerIcon, color: Color) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        when (icon) {
            PlayerIcon.PLAY -> {
                val path = Path().apply {
                    moveTo(w * 0.28f, h * 0.18f)
                    lineTo(w * 0.78f, h * 0.5f)
                    lineTo(w * 0.28f, h * 0.82f)
                    close()
                }
                drawPath(path, color)
            }

            PlayerIcon.PAUSE -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.25f, h * 0.18f),
                    size = Size(w * 0.18f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.04f),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.57f, h * 0.18f),
                    size = Size(w * 0.18f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.04f),
                )
            }

            PlayerIcon.NEXT -> {
                val path = Path().apply {
                    moveTo(w * 0.18f, h * 0.2f)
                    lineTo(w * 0.66f, h * 0.5f)
                    lineTo(w * 0.18f, h * 0.8f)
                    close()
                }
                drawPath(path, color)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.7f, h * 0.18f),
                    size = Size(w * 0.13f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.03f),
                )
            }

            PlayerIcon.DANMAKU -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.08f, h * 0.18f),
                    size = Size(w * 0.84f, h * 0.62f),
                    cornerRadius = CornerRadius(w * 0.12f),
                    style = Stroke(width = stroke),
                )
                drawLine(color, Offset(w * 0.25f, h * 0.42f), Offset(w * 0.75f, h * 0.42f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.25f, h * 0.61f), Offset(w * 0.62f, h * 0.61f), stroke, StrokeCap.Round)
            }

            PlayerIcon.QUALITY -> {
                drawLine(color, Offset(w * 0.12f, h * 0.24f), Offset(w * 0.12f, h * 0.76f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.38f, h * 0.24f), Offset(w * 0.38f, h * 0.76f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.12f, h * 0.5f), Offset(w * 0.38f, h * 0.5f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.54f, h * 0.24f), Offset(w * 0.54f, h * 0.76f), stroke, StrokeCap.Round)
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.36f, h * 0.24f),
                    size = Size(w * 0.52f, h * 0.52f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }

            PlayerIcon.SPEED -> {
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                drawLine(color, Offset(w * 0.5f, h * 0.5f), Offset(w * 0.5f, h * 0.3f), stroke, StrokeCap.Round)
                drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.5f, h * 0.5f))
            }

            PlayerIcon.SUBTITLE -> {
                drawCircle(
                    color = color,
                    radius = w * 0.42f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = Stroke(width = stroke),
                )
                val cc = textMeasurer.measure(
                    text = AnnotatedString("CC"),
                    style = TextStyle(color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold),
                )
                drawText(
                    textLayoutResult = cc,
                    topLeft = Offset((w - cc.size.width) / 2f, (h - cc.size.height) / 2f),
                )
            }

            PlayerIcon.COLLECTION -> {
                repeat(3) { index ->
                    val y = h * (0.28f + index * 0.22f)
                    drawCircle(color, radius = w * 0.055f, center = Offset(w * 0.2f, y))
                    drawLine(color, Offset(w * 0.34f, y), Offset(w * 0.82f, y), stroke, StrokeCap.Round)
                }
            }

            PlayerIcon.CREATOR -> {
                drawCircle(color, radius = w * 0.18f, center = Offset(w * 0.5f, h * 0.34f))
                drawArc(
                    color = color,
                    startAngle = 190f,
                    sweepAngle = 160f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.46f),
                    size = Size(w * 0.64f, h * 0.5f),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }

            PlayerIcon.MORE -> {
                listOf(0.25f, 0.5f, 0.75f).forEach { x ->
                    drawCircle(color, radius = w * 0.075f, center = Offset(w * x, h * 0.5f))
                }
            }

            PlayerIcon.LOOP -> {
                drawLine(color, Offset(w * 0.2f, h * 0.32f), Offset(w * 0.72f, h * 0.32f), stroke, StrokeCap.Round)
                val topArrow = Path().apply {
                    moveTo(w * 0.68f, h * 0.18f)
                    lineTo(w * 0.86f, h * 0.32f)
                    lineTo(w * 0.68f, h * 0.46f)
                    close()
                }
                drawPath(topArrow, color)
                drawLine(color, Offset(w * 0.8f, h * 0.68f), Offset(w * 0.28f, h * 0.68f), stroke, StrokeCap.Round)
                val bottomArrow = Path().apply {
                    moveTo(w * 0.32f, h * 0.54f)
                    lineTo(w * 0.14f, h * 0.68f)
                    lineTo(w * 0.32f, h * 0.82f)
                    close()
                }
                drawPath(bottomArrow, color)
            }

            PlayerIcon.SKIP_OPENING_ENDING -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.1f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.04f),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.78f, h * 0.18f),
                    size = Size(w * 0.1f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.04f),
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.3f, h * 0.5f),
                    end = Offset(w * 0.68f, h * 0.5f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                val arrow = Path().apply {
                    moveTo(w * 0.56f, h * 0.34f)
                    lineTo(w * 0.72f, h * 0.5f)
                    lineTo(w * 0.56f, h * 0.66f)
                }
                drawPath(
                    path = arrow,
                    color = color,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }

            PlayerIcon.EXIT -> {
                drawLine(color, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), stroke, StrokeCap.Round)
            }
        }
    }
}


internal enum class PlayerIcon {
    PLAY,
    PAUSE,
    NEXT,
    DANMAKU,
    QUALITY,
    SPEED,
    SUBTITLE,
    COLLECTION,
    CREATOR,
    MORE,
    LOOP,
    SKIP_OPENING_ENDING,
    EXIT,
}
