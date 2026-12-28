package com.bili.tv.player

import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bili.tv.ui.components.TvRetryButton
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.tvErrorMessage
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary

/** A separate modal window keeps the player toolbar and Android PlayerView out of focus search. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun PlayerErrorPanel(
    message: String,
    hint: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    primaryText: String = "重新播放",
    showBack: Boolean = true,
    hintIsLocalized: Boolean = false,
) {
    val retryFocus = remember { FocusRequester() }
    val exitFocus = remember { FocusRequester() }
    var retryFocused by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("PlayerErrorPanel:dialog1")
        LaunchedEffect(Unit) {
            requestFocusConfirmed(retryFocus, isFocused = { retryFocused }, attempts = 8, retryDelayMs = 25)
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.68f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp)
                    .background(Color(0xFF151A25), RoundedCornerShape(18.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("播放遇到问题", color = BiliPink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(message, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                if (hint.isNotBlank()) {
                    Text(if (hintIsLocalized) hint else tvErrorMessage(hint),
                        color = BiliTextSecondary, fontSize = 15.sp, lineHeight = 23.sp)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvRetryButton(text = primaryText, onRetry = onRetry, focusRequester = retryFocus,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .diagnosticFocus("PlayerErrorPanel:2").onFocusChanged { retryFocused = it.isFocused }
                            .focusProperties {
                                up = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                                left = FocusRequester.Cancel
                                right = if (showBack) exitFocus else FocusRequester.Cancel
                            })
                    if (showBack) {
                        TvRetryButton(text = "退出视频", onRetry = onBack, focusRequester = exitFocus,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).focusProperties {
                                up = FocusRequester.Cancel
                                down = FocusRequester.Cancel
                                left = retryFocus
                                right = FocusRequester.Cancel
                            })
                    }
                }
            }
        }
    }
}
