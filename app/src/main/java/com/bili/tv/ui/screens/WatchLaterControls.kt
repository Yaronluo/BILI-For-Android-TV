package com.bili.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary

internal fun watchLaterRemovalVideo(resource: FavoriteResource) = VideoItem(
    id = resource.key, title = resource.title, subtitle = "", description = "", duration = "",
    category = "视频", views = "", accentStart = 0L, accentEnd = 0L, videoUrl = "", aid = resource.key.toLong(),
)

internal fun resourceFocusTarget(prefix: String, resources: List<FavoriteResource>, key: String): AccountVideoFocusTarget? {
    resources.chunked(4).forEach { row ->
        val index = row.indexOfFirst { it.key == key }
        if (index >= 0) return AccountVideoFocusTarget("$prefix-row-${row.first().key}", index, row.size)
    }
    return null
}

@Composable
internal fun Modifier.watchLaterCardActions(onOpen: () -> Unit, onRemove: () -> Unit): Modifier {
    var longPressHandled by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { event ->
        if (event.key !in setOf(Key.DirectionCenter, Key.Enter, Key.Spacebar)) return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (!longPressHandled && (event.nativeKeyEvent.isLongPress || event.nativeKeyEvent.repeatCount > 0)) {
                    longPressHandled = true
                    onRemove()
                }
                true
            }
            KeyEventType.KeyUp -> {
                if (!longPressHandled) onOpen()
                longPressHandled = false
                true
            }
            else -> false
        }
    }
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun WatchLaterRemoveDialog(title: String, loading: Boolean, error: String?, onDismiss: () -> Unit, onRemove: () -> Unit) {
    val cancel = remember { FocusRequester() }
    val remove = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    var freshPress by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (!loading) onDismiss() }) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("WatchLaterRemoveDialog")
        Column(Modifier.widthIn(max = 560.dp).background(BiliSurface, RoundedCornerShape(20.dp))
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                    runCatching { cancel.requestFocus() }; return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight) {
                    runCatching { remove.requestFocus() }; return@onPreviewKeyEvent true
                }
                if (event.key !in setOf(Key.DirectionCenter, Key.Enter, Key.Spacebar)) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    freshPress = event.nativeKeyEvent.repeatCount == 0 && !event.nativeKeyEvent.isLongPress
                    !freshPress
                } else if (event.type == KeyEventType.KeyUp) {
                    val consume = !freshPress
                    freshPress = false
                    consume
                } else false
            }.padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("移出稍后再看？", color = Color.White)
            Text(title, maxLines = 2, color = Color.White)
            Text("将同步从 B 站账号的稍后再看列表移除。", color = BiliTextSecondary)
            if (error != null) Text(error, color = Color(0xFFFF8FA3))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FocusButton("取消", onClick = { if (!loading) onDismiss() }, modifier = Modifier.focusRequester(cancel))
                FocusButton(if (loading) "处理中…" else "移除", onClick = { if (!loading) onRemove() }, modifier = Modifier.focusRequester(remove))
            }
        }
        LaunchedEffect(Unit) {
            inputMode.requestInputMode(InputMode.Keyboard)
            withFrameNanos { }
            runCatching { cancel.requestFocus() }
        }
    }
}
