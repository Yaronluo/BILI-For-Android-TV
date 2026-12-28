package com.bili.tv.ui.components

import com.bili.tv.diagnostics.diagnosticFocus
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.data.BiliApiClient
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.ui.theme.BiliPink
import kotlin.math.cos
import kotlin.math.sin

enum class EngagementIcon {
    LIKE,
    COIN,
    FAVORITE,
    WATCH_LATER,
}

@Composable
fun EngagementActionButton(
    icon: EngagementIcon,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    busy: Boolean = false,
    activated: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    visualFocused: Boolean? = null,
    canFocus: Boolean = true,
    compact: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val displayedFocus = visualFocused ?: focused
    val scale by animateTvFocusFloatAsState(if (displayedFocus) 1.055f else 1f, label = "engagementScale")
    val background by animateTvFocusColorAsState(
        when {
            displayedFocus -> Color.White.copy(alpha = 0.16f)
            activated -> BiliPink.copy(alpha = 0.16f)
            else -> Color.Transparent
        },
        label = "engagementBackground",
    )
    val borderColor by animateTvFocusColorAsState(
        if (activated) BiliPink.copy(alpha = if (displayedFocus) 1f else 0.72f) else Color.Transparent,
        label = "engagementBorder",
    )
    val focusModifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
    val description = listOf(label, value, if (activated) "已完成" else "")
        .filter(String::isNotBlank)
        .joinToString("，")

    Column(
        modifier = modifier
            .then(focusModifier)
            .focusProperties { this.canFocus = canFocus }
            .width(84.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(background, RoundedCornerShape(12.dp))
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .diagnosticFocus("EngagementActions:2").onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(enabled = !busy, onClick = onClick, role = Role.Button)
            .semantics {
                role = Role.Button
                contentDescription = description
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        EngagementIconGraphic(
            icon = icon,
            color = if (activated) BiliPink else Color.White.copy(alpha = if (displayedFocus) 1f else 0.92f),
            activated = activated,
            modifier = Modifier.size(27.dp),
        )
        Spacer(Modifier.height(5.dp))
        if (!compact) Text(
            text = if (busy) "处理中…" else value,
            color = when {
                activated -> if (displayedFocus) Color.White else BiliPink
                displayedFocus -> Color.White
                else -> BiliTextSecondary
            },
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        if (label.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (busy && compact) "处理中…" else label,
                color = Color.White.copy(alpha = if (displayedFocus) 0.95f else 0.72f),
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun EngagementIconGraphic(
    icon: EngagementIcon,
    color: Color,
    modifier: Modifier = Modifier,
    activated: Boolean = false,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.9.dp.toPx()
        when (icon) {
            EngagementIcon.LIKE -> {
                val thumb = Path().apply {
                    moveTo(w * 0.34f, h * 0.43f)
                    lineTo(w * 0.44f, h * 0.19f)
                    quadraticTo(w * 0.49f, h * 0.08f, w * 0.58f, h * 0.13f)
                    quadraticTo(w * 0.65f, h * 0.17f, w * 0.61f, h * 0.34f)
                    lineTo(w * 0.59f, h * 0.43f)
                    lineTo(w * 0.79f, h * 0.43f)
                    quadraticTo(w * 0.9f, h * 0.43f, w * 0.86f, h * 0.56f)
                    lineTo(w * 0.77f, h * 0.82f)
                    quadraticTo(w * 0.74f, h * 0.9f, w * 0.62f, h * 0.9f)
                    lineTo(w * 0.34f, h * 0.9f)
                    close()
                }
                drawPath(thumb, color)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.1f, h * 0.43f),
                    size = androidx.compose.ui.geometry.Size(w * 0.18f, h * 0.47f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.04f),
                )
            }

            EngagementIcon.COIN -> {
                drawCircle(color = color, radius = w * 0.4f, center = Offset(w / 2f, h / 2f), style = Stroke(stroke))
                drawLine(color, Offset(w * 0.33f, h * 0.35f), Offset(w * 0.67f, h * 0.35f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, h * 0.25f), Offset(w * 0.5f, h * 0.74f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.34f, h * 0.52f), Offset(w * 0.66f, h * 0.52f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.35f, h * 0.7f), Offset(w * 0.65f, h * 0.7f), stroke, StrokeCap.Round)
            }

            EngagementIcon.FAVORITE -> {
                val center = Offset(w / 2f, h / 2f)
                val path = Path()
                repeat(10) { index ->
                    val radius = if (index % 2 == 0) w * 0.43f else w * 0.2f
                    val angle = -Math.PI / 2 + index * Math.PI / 5
                    val point = Offset(
                        center.x + (cos(angle) * radius).toFloat(),
                        center.y + (sin(angle) * radius).toFloat(),
                    )
                    if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                path.close()
                drawPath(path, color)
            }
            EngagementIcon.WATCH_LATER -> {
                drawCircle(color, w * 0.4f, Offset(w / 2f, h / 2f), style = Stroke(stroke))
                drawLine(color, Offset(w * 0.5f, h * 0.26f), Offset(w * 0.5f, h * 0.5f), stroke, StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, h * 0.5f), Offset(w * 0.7f, h * 0.62f), stroke, StrokeCap.Round)
            }
        }

        if (activated) {
            val center = Offset(w * 0.82f, h * 0.18f)
            drawCircle(color = BiliPink, radius = w * 0.18f, center = center)
            drawLine(
                color = Color.White,
                start = Offset(center.x - w * 0.08f, center.y),
                end = Offset(center.x - w * 0.02f, center.y + h * 0.06f),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White,
                start = Offset(center.x - w * 0.02f, center.y + h * 0.06f),
                end = Offset(center.x + w * 0.09f, center.y - h * 0.07f),
                strokeWidth = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * 播放器 MorePanel 互动面板专用卡片（公共 EngagementActionButton 保持详情页旧基线不动）。
 * 三张等宽卡片由调用方以 weight(1f) 均分宽度：约 34dp 图标 + 主标签 + 固定高度状态槽；
 * 默认深色半透明细描边；焦点 ~1.04 绘制层缩放、白色高对比描边/提亮、图标 BiliPink、
 * 短动效（共享高阻尼 spring + 110ms 颜色 tween）；已完成淡粉底/粉色描边并保留勾。
 * 小状态由 activated/busy 派生：未操作且非 busy 显示“支持一下”，已操作显示
 * 已点赞/已投币/已收藏，busy 显示“处理中…”，状态行固定高度不跳动。
 */
@Composable
fun PlayerEngagementActionCard(
    icon: EngagementIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    activated: Boolean = false,
    focusRequester: FocusRequester? = null,
    horizontal: Boolean = false,
    statusOverride: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateTvFocusFloatAsState(if (focused) 1.04f else 1f, label = "engagementScale")
    val background by animateTvFocusColorAsState(
        when {
            focused -> if (activated) BiliPink.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.16f)
            activated -> BiliPink.copy(alpha = 0.16f)
            else -> Color(0xFF070B12).copy(alpha = 0.40f)
        },
        label = "engagementBackground",
    )
    val borderColor by animateTvFocusColorAsState(
        when {
            focused -> Color.White
            activated -> BiliPink.copy(alpha = 0.85f)
            else -> Color.White.copy(alpha = 0.10f)
        },
        label = "engagementBorder",
    )
    // 小状态由 icon/activated/busy 派生：默认“支持一下”，已操作显示对应动作文案，
    // busy 显示“处理中…”，全程占用固定高度槽位，文本原地替换不跳动。
    val statusText = when {
        busy -> "处理中…"
        activated -> when (icon) {
            EngagementIcon.LIKE -> "已点赞"
            EngagementIcon.COIN -> "已投币"
            EngagementIcon.FAVORITE -> "已收藏"
            EngagementIcon.WATCH_LATER -> "已加入"
        }
        else -> statusOverride ?: "支持一下"
    }
    val description = listOf(label, statusText, if (activated) "已完成" else "")
        .filter(String::isNotBlank)
        .joinToString("，")

    val cardModifier = modifier
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .background(background, RoundedCornerShape(12.dp))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp),
            )
            .diagnosticFocus("EngagementActions:3").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = { if (!busy) onClick() }, role = Role.Button)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
    if (horizontal) {
        Row(
            modifier = cardModifier.height(76.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EngagementIconGraphic(icon, if (focused || activated) BiliPink else Color.White.copy(alpha = 0.88f),
                Modifier.size(30.dp), activated)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(statusText, color = if (activated) BiliPink else BiliTextSecondary, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (activated) "✓" else "›", color = if (activated) BiliPink else BiliTextSecondary, fontSize = 20.sp)
        }
        return
    }
    Column(
        modifier = cardModifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(10.dp))
        EngagementIconGraphic(
            icon = icon,
            color = when {
                focused -> BiliPink
                activated -> BiliPink
                else -> Color.White.copy(alpha = 0.88f)
            },
            activated = activated,
            modifier = Modifier.size(34.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            color = if (focused) Color.White else Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        // 固定高度状态槽：支持一下/已点赞/已投币/已收藏/处理中… 短文本原地替换，卡片高度恒定不跳动。
        Box(
            modifier = Modifier.height(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = statusText,
                color = when {
                    busy -> Color.White.copy(alpha = 0.6f)
                    activated -> BiliPink
                    focused -> Color.White.copy(alpha = 0.85f)
                    else -> BiliTextSecondary
                },
                fontSize = 11.sp,
                fontWeight = if (activated || busy) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun FavoriteFolderPicker(
    options: List<BiliApiClient.FavoriteFolderOption>,
    selectedFolderIds: Set<Long>,
    onToggle: (Long) -> Unit,
    modifier: Modifier = Modifier,
    firstFocusRequester: FocusRequester? = null,
) {
    LazyColumn(modifier = modifier) {
        itemsIndexed(
            items = options,
            key = { _, folder -> folder.id },
        ) { index, folder ->
            var focused by remember(folder.id) { mutableStateOf(false) }
            val selected = folder.id in selectedFolderIds
            val focusModifier = if (index == 0 && firstFocusRequester != null) {
                Modifier.focusRequester(firstFocusRequester)
            } else {
                Modifier
            }
            val background by animateTvFocusColorAsState(
                when {
                    focused -> Color.White
                    selected -> BiliPink.copy(alpha = 0.22f)
                    else -> Color.White.copy(alpha = 0.07f)
                },
                label = "favoriteFolderBackground",
            )
            val foreground = if (focused) Color(0xFF111827) else Color.White

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .then(focusModifier)
                    .background(background, RoundedCornerShape(12.dp))
                    .border(
                        width = 1.5.dp,
                        color = when {
                            focused -> BiliPink
                            selected -> BiliPink.copy(alpha = 0.7f)
                            else -> Color.White.copy(alpha = 0.08f)
                        },
                        shape = RoundedCornerShape(12.dp),
                    )
                    .diagnosticFocus("EngagementActions:4").onFocusChanged { focused = it.isFocused }
                    .clickable(onClick = { onToggle(folder.id) }, role = Role.Checkbox)
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = folder.title,
                        color = foreground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${folder.mediaCount} 个内容",
                        color = if (focused) Color(0xFF4B5563) else BiliTextSecondary,
                        fontSize = 12.sp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                // 清晰圆角方形勾选框：选中淡粉底白勾，焦点白底深勾（与行内白底深字一致），
                // 空闲态为低透明白描边空框。
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(
                            when {
                                selected -> BiliPink
                                focused -> Color.White
                                else -> Color.Transparent
                            },
                            RoundedCornerShape(6.dp),
                        )
                        .border(
                            1.5.dp,
                            when {
                                selected -> BiliPink
                                focused -> Color(0xFF9CA3AF)
                                else -> Color.White.copy(alpha = 0.45f)
                            },
                            RoundedCornerShape(6.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected || focused) {
                        Text(
                            text = "✓",
                            color = if (selected) Color.White else Color(0xFF111827),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
