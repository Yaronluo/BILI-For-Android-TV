package com.bili.tv.ui.components

import com.bili.tv.diagnostics.diagnosticFocus
import kotlinx.coroutines.launch
import android.view.ViewTreeObserver
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bili.tv.data.AppUpdateInfo
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary

sealed interface AppUpdateDialogState {
    data class Available(
        val update: AppUpdateInfo,
        val currentVersion: String,
    ) : AppUpdateDialogState

    data class Message(
        val title: String,
        val message: String,
    ) : AppUpdateDialogState
}

@Composable
fun AppUpdateDialog(
    state: AppUpdateDialogState,
    onDismiss: () -> Unit,
    onInstall: () -> Unit = {},
    installing: Boolean = false,
    downloadProgress: Int = -1,
    installError: String? = null,
) {
    val defaultFocus = remember(state) { FocusRequester() }
    val installFocus = remember(state) { FocusRequester() }
    val initialFocus = when (state) {
        is AppUpdateDialogState.Available -> installFocus
        is AppUpdateDialogState.Message -> defaultFocus
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("AppUpdateDialog:dialog1")
        RequestDialogFocus(
            focusRequester = initialFocus,
            key = state,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.82f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(900.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF171D29))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 30.dp, vertical = 27.dp),
            ) {
                when (state) {
                    is AppUpdateDialogState.Available -> AvailableUpdateContent(
                        state = state,
                        defaultFocus = defaultFocus,
                        installFocus = installFocus,
                        onDismiss = onDismiss,
                        onInstall = onInstall,
                        installing = installing,
                        downloadProgress = downloadProgress,
                        installError = installError,
                    )
                    is AppUpdateDialogState.Message -> MessageContent(
                        state = state,
                        defaultFocus = defaultFocus,
                        onDismiss = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun RequestDialogFocus(
    focusRequester: FocusRequester,
    key: Any,
) {
    val view = LocalView.current

    DisposableEffect(view, focusRequester, key) {
        fun requestVisibleFocus() {
            view.post { runCatching { focusRequester.requestFocus() } }
        }
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) {
                requestVisibleFocus()
            }
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        if (view.hasWindowFocus()) {
            requestVisibleFocus()
        }
        onDispose {
            if (view.viewTreeObserver.isAlive) {
                view.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
            }
        }
    }
}

@Composable
private fun AvailableUpdateContent(
    state: AppUpdateDialogState.Available,
    defaultFocus: FocusRequester,
    installFocus: FocusRequester,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    installing: Boolean,
    downloadProgress: Int,
    installError: String?,
) {
    val update = state.update
    val qrCode = remember(update.downloadUrl) { createQrCode(update.downloadUrl, size = 360) }
    var installHasVisualFocus by remember(state) { mutableStateOf(true) }

    Text(
        text = "发现新版本 ${update.versionName}",
        color = Color.White,
        fontSize = 27.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(5.dp))
    Text(
        text = "当前版本 ${state.currentVersion} · 扫码下载或选择立即更新",
        color = BiliTextSecondary,
        fontSize = 14.sp,
    )
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Image(
            bitmap = qrCode,
            contentDescription = "新版本下载二维码",
            modifier = Modifier
                .size(190.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White)
                .padding(8.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = update.title,
                color = BiliPink,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = update.notes.ifBlank { "该版本已发布，请前往 GitHub 查看完整更新说明。" },
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 14.sp,
                lineHeight = 21.sp,
                maxLines = 7,
                overflow = TextOverflow.Ellipsis,
            )
            if (installing || downloadProgress >= 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (downloadProgress >= 0) "正在下载 APK：$downloadProgress%" else "正在准备安装…",
                    color = BiliTextSecondary,
                    fontSize = 13.sp,
                )
            }
            installError?.let { message ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    color = BiliPink,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    Spacer(Modifier.height(22.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        FocusButton(
            text = "稍后",
            onClick = onDismiss,
            primary = false,
            focusRequester = defaultFocus,
            visualFocused = !installHasVisualFocus,
            modifier = Modifier
                .diagnosticFocus("AppUpdateDialog:2").onFocusChanged {
                    if (it.isFocused) installHasVisualFocus = false
                }
                .focusProperties {
                    left = defaultFocus
                    right = installFocus
                    up = defaultFocus
                    down = defaultFocus
                },
        )
        Spacer(Modifier.width(14.dp))
        FocusButton(
            text = if (installing) "下载中…" else "立即更新",
            onClick = onInstall,
            primary = true,
            focusRequester = installFocus,
            visualFocused = installHasVisualFocus,
            modifier = Modifier
                .diagnosticFocus("AppUpdateDialog:3").onFocusChanged {
                    if (it.isFocused) installHasVisualFocus = true
                }
                .focusProperties {
                    left = defaultFocus
                    right = installFocus
                    up = installFocus
                    down = installFocus
                },
        )
    }
}

@Composable
private fun MessageContent(
    state: AppUpdateDialogState.Message,
    defaultFocus: FocusRequester,
    onDismiss: () -> Unit,
) {
    Text(
        text = state.title,
        color = Color.White,
        fontSize = 25.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(10.dp))
    Text(
        text = state.message,
        color = BiliTextSecondary,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    )
    Spacer(Modifier.height(24.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        FocusButton(
            text = "知道了",
            onClick = onDismiss,
            focusRequester = defaultFocus,
            modifier = Modifier.focusProperties {
                left = defaultFocus
                right = defaultFocus
                up = defaultFocus
                down = defaultFocus
            },
        )
    }
}

internal fun launchAppUpdateInstall(
    context: android.content.Context,
    scope: kotlinx.coroutines.CoroutineScope,
    update: AppUpdateInfo,
    isInstalling: () -> Boolean,
    onStateChanged: (installing: Boolean, progress: Int, error: String?) -> Unit,
) {
    if (isInstalling()) return
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        if (!com.bili.tv.data.openUnknownAppInstallSettings(context)) {
            onStateChanged(false, -1, com.bili.tv.data.UNKNOWN_SOURCES_UNAVAILABLE)
        }
        return
    }
    onStateChanged(true, 0, null)
    scope.launch {
        runCatching {
            com.bili.tv.data.AppUpdateInstaller.downloadAndInstall(context, update) { progress ->
                onStateChanged(true, progress.percent, null)
            }
        }.onSuccess {
            onStateChanged(false, -1, null)
        }.onFailure { error ->
            onStateChanged(false, -1, error.message ?: "下载或安装更新失败")
        }
    }
}
