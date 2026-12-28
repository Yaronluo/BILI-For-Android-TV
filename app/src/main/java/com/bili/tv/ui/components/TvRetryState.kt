package com.bili.tv.ui.components

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester

/** Restore an explicit retry-to-sidebar departure before the usual content target. */
internal class TvErrorFocusRegistry {
    private data class Target(val fullPage: Boolean, val isFocused: () -> Boolean)
    private val targets = linkedMapOf<FocusRequester, Target>()
    private var sidebarReturnTarget: FocusRequester? = null
    fun register(requester: FocusRequester, fullPage: Boolean, isFocused: () -> Boolean) {
        targets[requester] = Target(fullPage, isFocused)
    }
    fun leavingForSidebar(requester: FocusRequester) { sidebarReturnTarget = requester }
    fun unregister(requester: FocusRequester) {
        targets.remove(requester)
        if (sidebarReturnTarget == requester) sidebarReturnTarget = null
    }
    fun requestFocus(): Boolean {
        val preferred = sidebarReturnTarget
        sidebarReturnTarget = null
        val candidates = listOfNotNull(preferred) + targets.entries.toList().asReversed()
            .filter { it.value.fullPage }.map { it.key }
        return candidates.distinct().any { requester ->
            val target = targets[requester] ?: return@any false
            runCatching { requester.requestFocus(); target.isFocused() }.getOrDefault(false)
        }
    }
}

internal val LocalTvErrorFocusRegistry = staticCompositionLocalOf<TvErrorFocusRegistry?> { null }

/** Keeps the same focusable node while retrying; repeated OK presses do not start another call. */
@Composable
fun TvRetryButton(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    text: String = "重试",
    focusRequester: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .heightIn(min = 44.dp)
            .background(if (focused) BiliPink else Color(0xFF202634), RoundedCornerShape(10.dp))
            .border(1.5.dp, if (focused) Color.White else Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
            .diagnosticFocus("TvRetryState:2").onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button) { if (!loading) onRetry() }
            .padding(horizontal = 22.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (loading) "正在重试…" else text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** Error UI occupies the failed content's place, rather than a floating corner of the screen. */
@Composable
fun TvErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    title: String = "内容加载失败",
    compact: Boolean = false,
    focusRequester: FocusRequester? = null,
    requestInitialFocus: Boolean = !compact,
    retryModifier: Modifier = Modifier,
) {
    val requester = focusRequester ?: remember { FocusRequester() }
    val registry = LocalTvErrorFocusRegistry.current
    val navigationRequester = LocalNavigationFocusRequester.current
    var retryFocused by remember { mutableStateOf(false) }
    DisposableEffect(registry, requester, compact) {
        registry?.register(requester, fullPage = !compact) { retryFocused }
        onDispose { registry?.unregister(requester) }
    }
    val registeredRetryModifier = retryModifier
        .diagnosticFocus("TvRetryState:3").onFocusChanged { retryFocused = it.isFocused }
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft &&
                navigationRequester != null && registry != null) {
                registry.leavingForSidebar(requester)
            }
            false
        }
        .focusProperties { if (navigationRequester != null) left = navigationRequester }
    com.bili.tv.diagnostics.DiagnosticVisibleState("TvErrorState", if (loading) "retrying" else "error")
    val displayMessage = tvErrorMessage(message)
    LaunchedEffect(requestInitialFocus) {
        if (requestInitialFocus) {
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }
    Box(modifier = modifier.fillMaxWidth().padding(vertical = if (compact) 8.dp else 24.dp), contentAlignment = Alignment.Center) {
        if (compact) {
            Row(
                modifier = Modifier.widthIn(max = 720.dp)
                    .background(Color(0xFF191F2B), RoundedCornerShape(12.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(displayMessage, color = BiliTextSecondary, fontSize = 14.sp, maxLines = 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                TvRetryButton(onRetry, loading = loading, focusRequester = requester, modifier = registeredRetryModifier)
            }
        } else {
            Column(modifier = Modifier.widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(displayMessage, color = BiliTextSecondary, fontSize = 15.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                TvRetryButton(onRetry, loading = loading, focusRequester = requester,
                    modifier = registeredRetryModifier)
            }
        }
    }
}

@Composable
fun TvLoadMoreState(itemCount: Int, loading: Boolean, hasMore: Boolean, errorMessage: String?,
    onLoadMore: () -> Unit, autoLoad: Boolean = true, showStatus: Boolean = true) {
    LaunchedEffect(itemCount, loading, hasMore, errorMessage, autoLoad) {
        if (autoLoad && hasMore && !loading && errorMessage == null) onLoadMore()
    }
    if (errorMessage != null) {
        TvErrorState(message = "下一页加载失败：${tvErrorMessage(errorMessage)}", onRetry = onLoadMore, loading = loading, compact = true)
    } else if (showStatus) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
            Text(when { loading -> "正在加载更多…"; hasMore -> "继续向下加载"; else -> "已经到底了" },
                color = BiliTextSecondary, fontSize = 13.sp)
        }
    }
}

/** Pagination failure is intentionally not a blocker: the user must be able to retry that page. */
internal fun canRequestNextPage(loading: Boolean, hasMore: Boolean, initialError: String?): Boolean =
    !loading && hasMore && initialError == null
