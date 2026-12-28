package com.bili.tv.ui.components

import com.bili.tv.diagnostics.diagnosticFocus
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.R
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliStarPurple
import com.bili.tv.ui.theme.BiliSurfaceElevated
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.ui.theme.BiliWaveBlue
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Phase-1 landscape video-card focus motion: restrained but unmistakable. The card grows in the
// drawing layer (never a layout remeasure), the cover zooms slightly more inside its clipped
// frame, and the whole effect retargets through the shared high-damping focus spring.
internal const val TV_CARD_FOCUS_SCALE = 1.032f
internal const val TV_CARD_FOCUS_COVER_ZOOM = 1.018f

// Phase-2 normalized ten-foot focus tokens for non-player pages. Ordinary buttons and sidebar
// nav items settle at ~1.04, poster/collection cards at ~1.03, the sidebar avatar at 1.08 and
// large settings rows gain only a subtle ~1.018 drawing-layer scale. Every token still retargets
// through the shared high-damping focus spring (animateTvFocusFloatAsState), never a queued
// tween and never a layout remeasure.
internal const val TV_FOCUS_BUTTON_SCALE = 1.04f
internal const val TV_FOCUS_AVATAR_SCALE = 1.08f
internal const val TV_FOCUS_SETTING_ROW_SCALE = 1.018f

@Composable
fun animateTvFocusFloatAsState(targetValue: Float, label: String): State<Float> =
    animateFloatAsState(
        targetValue = targetValue,
        // A highly damped spring remains responsive when a remote key is held: a new
        // focus target retargets the current motion instead of queueing another tween.
        animationSpec = spring(
            dampingRatio = 0.9f,
            stiffness = 900f,
        ),
        label = label,
    )

// Transform the canvas, not LayoutCoordinates: graphicsLayer changes the focused rectangle
// seen by BringIntoView and makes parent lists chase the spring during rapid horizontal input.
// Keep navigation/accessibility bounds stable while preserving the visible lift and zoom.
internal fun Modifier.tvCardFocusMotion(progress: Float): Modifier =
    zIndex(if (progress > 0.001f) 1f else 0f).drawWithContent {
        val scale = 1f + progress * (TV_CARD_FOCUS_SCALE - 1f)
        val lift = -3.dp.toPx() * progress
        withTransform({
            translate(top = lift)
            scale(scaleX = scale, scaleY = scale, pivot = center)
        }) { this@drawWithContent.drawContent() }
    }

@Composable
internal fun Modifier.tvCardFocusMotion(focused: Boolean): Modifier {
    val progress by animateTvFocusFloatAsState(if (focused) 1f else 0f, "cardLift")
    return tvCardFocusMotion(progress)
}

@Composable
fun animateTvFocusColorAsState(targetValue: Color, label: String): State<Color> =
    animateColorAsState(
        targetValue = targetValue,
        animationSpec = tween(
            durationMillis = 110,
            easing = FastOutSlowInEasing,
        ),
        label = label,
    )

@Composable
fun CoverBadge(
    text: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    large: Boolean = false,
) {
    if (text.isBlank()) return
    val colors = remember(text) {
        when {
            text.contains("大会员") || text.contains("会员") ->
                listOf(Color(0xFFFF7AA2), Color(0xFFE94B7E))
            text.contains("出品") ->
                listOf(Color(0xFF9B7CF6), Color(0xFF7356D8))
            text.contains("独播") ->
                listOf(Color(0xFF28B7EC), Color(0xFF1685D1))
            text.contains("限免") || text.contains("免费") ->
                listOf(Color(0xFFFFA45A), Color(0xFFE87735))
            else -> listOf(Color(0xFF596579), Color(0xFF354052))
        }
    }
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .shadow(if (compact) 3.dp else if (large) 7.dp else 5.dp, shape)
            .clip(shape)
            .background(Brush.horizontalGradient(colors))
            .border(
                width = if (compact) 0.5.dp else if (large) 1.dp else 0.75.dp,
                color = Color.White.copy(alpha = 0.28f),
                shape = shape,
            )
            .padding(
                horizontal = if (compact) 6.dp else if (large) 11.dp else 8.dp,
                vertical = if (compact) 3.dp else if (large) 6.dp else 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else if (large) 6.dp else 5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 3.dp else if (large) 5.dp else 4.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.9f)),
        )
        Text(
            text = text,
            color = Color.White,
            fontSize = if (compact) 9.sp else if (large) 12.sp else 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun BiliLogo(compact: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher),
            contentDescription = "BILI",
            modifier = Modifier
                .size(if (compact) 36.dp else 48.dp)
                .clip(RoundedCornerShape(if (compact) 11.dp else 13.dp))
                .border(
                    1.dp,
                    Color.White.copy(alpha = 0.18f),
                    RoundedCornerShape(if (compact) 11.dp else 13.dp),
                ),
            contentScale = ContentScale.Fit,
        )
        if (!compact) {
            Text(
                text = "BILI",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
        }
    }
}

@Composable
fun BiliLoadingIndicator(
    modifier: Modifier = Modifier,
    message: String = "内容加载中…",
) {
    com.bili.tv.diagnostics.DiagnosticVisibleState("BiliLoadingIndicator", "loading")
    val transition = rememberInfiniteTransition(label = "biliLoading")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
        ),
        label = "loadingRotation",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "loadingPulse",
    )

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(72.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = rotation },
            ) {
                val strokeWidth = 4.dp.toPx()
                drawArc(
                    color = Color.White.copy(alpha = 0.10f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth),
                )
                drawArc(
                    color = BiliPink,
                    startAngle = -90f,
                    sweepAngle = 112f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
                drawArc(
                    color = BiliWaveBlue,
                    startAngle = 72f,
                    sweepAngle = 38f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
                drawArc(
                    color = BiliStarPurple,
                    startAngle = 132f,
                    sweepAngle = 24f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .clip(RoundedCornerShape(13.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(BiliPink, BiliStarPurple),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "B",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = message,
            color = BiliTextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** A small non-blocking error status used when a TV page cannot revalidate its snapshot. */
@Composable
fun TvRefreshStatus(
    modifier: Modifier = Modifier,
    errorMessage: String? = null,
    onRetry: (() -> Unit)? = null,
    loading: Boolean = false,
) {
    val text = errorMessage?.let { "更新失败 · ${it.take(60)}" } ?: return
    if (onRetry != null) {
        TvErrorState(message = text, onRetry = onRetry, modifier = modifier, loading = loading, compact = true)
        return
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            color = Color(0xFFFFA4B6),
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FocusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    focusRequester: FocusRequester? = null,
    visualFocused: Boolean? = null,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val focused = visualFocused ?: hasFocus
    val scale by animateTvFocusFloatAsState(
        if (focused) TV_FOCUS_BUTTON_SCALE else 1f,
        label = "buttonScale",
    )
    // Keep primary actions calm at rest and reveal the brand color on focus. This avoids large
    // saturated pink-purple slabs while retaining an unmistakable ten-foot focus state.
    val backgroundBrush: Brush = when {
        focused && primary -> Brush.horizontalGradient(
            listOf(Color(0xFFFF5F8F), Color(0xFFEE6D9D), Color(0xFFD978B7)),
        )
        focused -> Brush.horizontalGradient(
            listOf(Color(0xFFF8FAFF), Color(0xFFDDE5F2)),
        )
        primary -> Brush.horizontalGradient(
            listOf(Color(0xFF3B2937), Color(0xFF292638)),
        )
        else -> Brush.horizontalGradient(
            listOf(Color(0xFF242C3C), Color(0xFF191F2B)),
        )
    }
    val foreground = if (focused && !primary) Color(0xFF151B28) else Color.White
    val outline = when {
        focused -> Color.White.copy(alpha = 0.9f)
        primary -> BiliPink.copy(alpha = 0.5f)
        else -> Color.White.copy(alpha = 0.13f)
    }
    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)

    Box(
        modifier = modifier
            .then(focusModifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(if (focused) 16.dp else 4.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(backgroundBrush)
            .border(if (focused) 1.5.dp else 1.dp, outline, RoundedCornerShape(14.dp))
            .diagnosticFocus("TvComponents:2").onFocusChanged { focusState ->
                hasFocus = focusState.isFocused
                onFocusStateChanged?.invoke(focusState.isFocused)
            }
            .clickable(onClick = onClick, role = Role.Button)
            .padding(horizontal = 24.dp, vertical = 13.dp)
            .semantics {
                role = Role.Button
                contentDescription = text
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = foreground,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun VideoCard(
    video: VideoItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 252.dp,
    imageUrl: String = video.coverUrl,
    coverCornerText: String = video.duration,
) {
    var focused by remember { mutableStateOf(false) }
    val requestHostFrame = rememberRequestCoverFrame()
    // Shared landscape-card focus cue: drawing-layer card scale (~1.03),
    // crisp 2dp ring and cover-only zoom (~1.018), all retargeted by the shared high-damping
    // focus spring. The four-column grid footprint is never remeasured.
    val focus by animateTvFocusFloatAsState(
        if (focused) 1f else 0f,
        label = "videoCardFocus",
    )
    val coverZoom = 1f + focus * (TV_CARD_FOCUS_COVER_ZOOM - 1f)
    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .tvCardFocusMotion(focus)
            .diagnosticFocus("VideoCard").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = "${video.title}，$coverCornerText" },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(video.accentStart), Color(video.accentEnd)),
                        ),
                    ),
            ) {
                if (imageUrl.isNotBlank()) {
                    AsyncImage(
                        model = rememberVideoCoverImageRequest(
                            url = imageUrl,
                            width = VIDEO_COVER_WIDTH,
                            height = VIDEO_COVER_HEIGHT,
                        ),
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { requestHostFrame() },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = coverZoom
                                scaleY = coverZoom
                            },
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.76f)),
                            ),
                        ),
                )
                val separateCorner = video.isPgc || video.seasonId > 0L
                Row(
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VideoOverlayStats(
                        views = video.views,
                        danmaku = video.danmaku,
                        isLive = video.liveRoomId > 0L,
                        modifier = Modifier.weight(1f),
                        textSize = 11.sp,
                    )
                    if (!separateCorner && coverCornerText.isNotBlank()) {
                        Text(
                            text = coverCornerText,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 72.dp),
                        )
                    }
                }
                if (separateCorner && coverCornerText.isNotBlank()) Text(
                    text = coverCornerText,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(9.dp),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FocusRingOverlay(
                visibleAlpha = focus,
                cornerRadius = 12.dp,
                modifier = Modifier.matchParentSize(),
            )
            if (video.popularRank > 0) {
                Text(
                    text = video.popularRank.toString(), color = Color.White,
                    fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart)
                        .clip(RoundedCornerShape(topStart = 12.dp, bottomEnd = 12.dp))
                        .background(when (video.popularRank) {
                            1 -> Color(0xFFE4AB32)
                            2 -> Color(0xFF729BCB)
                            3 -> Color(0xFFC89A85)
                            else -> Color(0xFF667085)
                        })
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        VideoCardTitle(text = video.title)
        Spacer(Modifier.height(4.dp))
        VideoAuthorAndPublishTime(
            author = video.subtitle,
            publishedText = video.displayPublishedText(),
            // PGC shelves put rating/genre in subtitle rather than an uploader name.
            showUpBadge = !video.isPgc && video.seasonId <= 0L,
        )
        if (video.popularReason.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = "“ ${video.popularReason}", color = Color(0xFFFFCB75), fontSize = 11.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF352F26)).padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
fun VideoAuthorAndPublishTime(
    author: String,
    publishedText: String,
    modifier: Modifier = Modifier,
    showUpBadge: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = 12.sp,
) {
    if (author.isBlank() && publishedText.isBlank()) return
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showUpBadge && author.isNotBlank()) UpBadge()
        if (author.isNotBlank()) {
            Text(
                text = author,
                color = BiliTextSecondary,
                fontSize = fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (publishedText.isNotBlank()) {
            Text(
                text = publishedText,
                color = BiliTextSecondary,
                fontSize = fontSize,
                maxLines = 1,
            )
        }
    }
}

fun VideoItem.displayPublishedText(nowSeconds: Long = System.currentTimeMillis() / 1000): String {
    if (publishedText.isNotBlank()) return publishedText
    val timestamp = when {
        publishedAt <= 0L -> return ""
        publishedAt > 10_000_000_000L -> publishedAt / 1000
        else -> publishedAt
    }
    val elapsed = (nowSeconds - timestamp).coerceAtLeast(0)
    return when {
        elapsed < 60 -> "刚刚"
        elapsed < 3_600 -> "${elapsed / 60}分钟前"
        elapsed < 86_400 -> "${elapsed / 3_600}小时前"
        elapsed < 604_800 -> "${elapsed / 86_400}天前"
        else -> formatMonthDayWithYear(timestamp, nowSeconds)
    }
}

/**
 * Formats a publish timestamp as "M-d" when it falls in the same calendar year as the reference
 * clock ([nowSeconds]) and "yyyy-M-d" otherwise. The reference clock is the ONLY year source:
 * reading the real system year here would make the output depend on the device clock instead of
 * the caller's nowSeconds and would break deterministic tests.
 */
internal fun formatMonthDayWithYear(timestampSeconds: Long, nowSeconds: Long): String {
    val timestampMillis = timestampSeconds * 1000
    val calendar = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    val nowCalendar = Calendar.getInstance().apply { timeInMillis = nowSeconds * 1000 }
    val pattern = if (calendar.get(Calendar.YEAR) == nowCalendar.get(Calendar.YEAR)) {
        "M-d"
    } else {
        "yyyy-M-d"
    }
    return SimpleDateFormat(pattern, Locale.CHINA).format(Date(timestampMillis))
}

@Composable
fun SectionTitle(title: String, subtitle: String? = null) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        Brush.verticalGradient(listOf(BiliPink, BiliStarPurple)),
                    ),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (subtitle != null) {
            Spacer(Modifier.height(3.dp))
            Text(text = subtitle, color = BiliTextSecondary, fontSize = 12.sp)
        }
    }
}

/**
 * Shared video-card focus cue: a crisp white ring (2dp) over an unclipped overlay so the stroke
 * stays clean on the edge. Drive [visibleAlpha] with an existing focus animation helper.
 */
@Composable
fun FocusRingOverlay(
    visibleAlpha: Float,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    borderWidth: Dp = 2.dp,
) {
    Box(
        modifier = modifier
            .graphicsLayer { alpha = visibleAlpha }
            .border(
                width = borderWidth,
                color = Color.White,
                shape = RoundedCornerShape(cornerRadius),
            ),
    )
}

@Composable
fun SettingRow(
    title: String,
    description: String,
    value: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    // Large settings rows stay visually stable: the surface fill is deliberately constant (no
    // animated fill across nearly the full screen, which flashes on TV renderers). The only
    // focus cue is a subtle shared-spring drawing-layer scale inside the 1.015..1.02 band.
    val scale by animateTvFocusFloatAsState(
        if (focused) TV_FOCUS_SETTING_ROW_SCALE else 1f,
        label = "settingRowScale",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            // Keep this large surface stable while focus moves. Animating a translucent fill
            // across almost the full screen makes the page appear to flash on TV renderers.
            .background(BiliSurfaceElevated.copy(alpha = 0.88f))
            .border(
                width = 1.5.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(16.dp),
            )
            .diagnosticFocus("TvComponents:4").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(5.dp))
            Text(description, color = BiliTextSecondary, fontSize = 14.sp)
        }
        Spacer(Modifier.width(20.dp))
        Text(
            text = value,
            color = if (focused) Color.White else BiliPink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

internal fun formatChineseCount(value: Long, trimZeroDecimal: Boolean = false): String {
    val raw = when {
        value >= 100_000_000L -> String.format(java.util.Locale.ROOT, "%.1f亿", value / 100_000_000.0)
        value >= 10_000L -> String.format(java.util.Locale.ROOT, "%.1f万", value / 10_000.0)
        else -> value.toString()
    }
    return if (trimZeroDecimal) raw.replace(".0万", "万").replace(".0亿", "亿") else raw
}

internal fun formatByteSize(bytes: Long, includeSubMb: Boolean = false): String = when {
    includeSubMb && bytes < 1024L -> "${bytes.coerceAtLeast(0L)} B"
    includeSubMb && bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
    bytes <= 0L -> "0 MB"
    bytes >= 1024L * 1024L * 1024L -> String.format(
        java.util.Locale.US,
        "%.1f GB",
        bytes.toDouble() / (1024.0 * 1024.0 * 1024.0),
    )
    else -> String.format(
        java.util.Locale.US,
        "%.1f MB",
        bytes.toDouble() / (1024.0 * 1024.0),
    )
}
