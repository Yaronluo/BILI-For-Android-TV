package com.bili.tv.ui.components

import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * 全应用统一壁钟：只显示 HH:mm 文字，不绘制背景、边框或时钟图标。
 *
 * 自带对齐分钟刷新：在下一个整分钟边界（+50ms）更新一次，避免时钟与系统分钟错位。
 *
 * 纯展示组件：没有 focusable/clickable/onPreviewKeyEvent，因此不可聚焦、不拦截任何按键，
 * 永远不参与焦点与按键路由。路由容器/BiliApp 在非 Player 路由右上角常驻显示，播放器控制栏
 * 复用同一组件并沿用自身显示时机（controlsVisible && activePanel == null）。
 */
@Composable
fun TimeCapsule(modifier: Modifier = Modifier) {
    var currentTime by remember { mutableStateOf(formatWallClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L + 50L)
            currentTime = formatWallClock()
        }
    }

    Text(
        text = currentTime,
        modifier = modifier,
        color = Color.White.copy(alpha = 0.9f),
        fontSize = 19.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

private fun formatWallClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
