package com.bili.tv.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.ui.theme.BiliTextSecondary

/** B 站封面左下角的统计样式；直播仅显示眼睛图标和累计观看人数。 */
@Composable
fun VideoOverlayStats(
    views: String,
    danmaku: String,
    modifier: Modifier = Modifier,
    textSize: TextUnit = 10.sp,
    isLive: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        VideoStat(
            modifier = Modifier.weight(1f, fill = false),
            icon = { if (isLive) OfficialViewerCountIcon() else OfficialPlayCountIcon() },
            value = views.cleanVideoCount(),
            textSize = textSize,
        )
        if (!isLive && danmaku.isNotBlank()) {
            VideoStat(
                modifier = Modifier.weight(1f, fill = false),
                icon = { OfficialDanmakuCountIcon() },
                value = danmaku.cleanVideoCount(),
                textSize = textSize,
            )
        }
    }
}

/** 直播封面使用的观看人数眼睛图标。 */
@Composable
private fun OfficialViewerCountIcon() {
    Canvas(modifier = Modifier.width(17.dp).height(12.dp)) {
        val strokeWidth = 1.25.dp.toPx()
        val eye = Path().apply {
            moveTo(1.dp.toPx(), size.height * 0.5f)
            quadraticTo(size.width * 0.5f, -0.5.dp.toPx(), size.width - 1.dp.toPx(), size.height * 0.5f)
            quadraticTo(size.width * 0.5f, size.height + 0.5.dp.toPx(), 1.dp.toPx(), size.height * 0.5f)
            close()
        }
        drawPath(
            path = eye,
            color = Color.White,
            style = Stroke(width = strokeWidth, join = androidx.compose.ui.graphics.StrokeJoin.Round),
        )
        drawCircle(
            color = Color.White,
            radius = 2.dp.toPx(),
            center = Offset(size.width * 0.5f, size.height * 0.5f),
        )
    }
}

@Composable
private fun VideoStat(
    icon: @Composable () -> Unit,
    value: String,
    textSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon()
        Text(
            text = value,
            color = Color.White,
            fontSize = textSize,
            lineHeight = textSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** 官方风格的“视频播放”线框图标。 */
@Composable
private fun OfficialPlayCountIcon() {
    Canvas(modifier = Modifier.width(16.dp).height(12.dp)) {
        val strokeWidth = 1.25.dp.toPx()
        val inset = strokeWidth / 2f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(inset, inset),
            size = Size(size.width - strokeWidth, size.height - strokeWidth),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(width = strokeWidth),
        )
        val centerX = size.width * 0.48f
        val centerY = size.height * 0.5f
        val triangle = Path().apply {
            moveTo(centerX - 1.8.dp.toPx(), centerY - 2.5.dp.toPx())
            lineTo(centerX + 2.5.dp.toPx(), centerY)
            lineTo(centerX - 1.8.dp.toPx(), centerY + 2.5.dp.toPx())
            close()
        }
        drawPath(path = triangle, color = Color.White)
    }
}

/** 官方风格的“弹幕”线框图标。 */
@Composable
private fun OfficialDanmakuCountIcon() {
    Canvas(modifier = Modifier.width(16.dp).height(12.dp)) {
        val strokeWidth = 1.25.dp.toPx()
        val inset = strokeWidth / 2f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(inset, inset),
            size = Size(size.width - strokeWidth, size.height - strokeWidth),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(width = strokeWidth),
        )
        val lineStroke = 1.1.dp.toPx()
        drawLine(
            color = Color.White,
            start = Offset(size.width * 0.26f, size.height * 0.40f),
            end = Offset(size.width * 0.48f, size.height * 0.40f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White,
            start = Offset(size.width * 0.57f, size.height * 0.40f),
            end = Offset(size.width * 0.75f, size.height * 0.40f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White,
            start = Offset(size.width * 0.30f, size.height * 0.66f),
            end = Offset(size.width * 0.70f, size.height * 0.66f),
            strokeWidth = lineStroke,
            cap = StrokeCap.Round,
        )
    }
}

/** 视频作者前的统一 UP 标识，首页、搜索和动态共用。 */
@Composable
fun UpBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(17.dp)
            .height(12.dp)
            .border(
                width = 1.dp,
                color = BiliTextSecondary.copy(alpha = 0.72f),
                shape = RoundedCornerShape(3.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "UP",
            modifier = Modifier.padding(bottom = 0.5.dp),
            color = BiliTextSecondary,
            fontSize = 7.sp,
            lineHeight = 7.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun String.cleanVideoCount(): String =
    removeSuffix("播放")
        .removeSuffix("弹幕")
        .trim()
        .ifBlank { "0" }
