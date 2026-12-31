package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.diagnostics.DiagnosticDownloadServer
import com.bili.tv.diagnostics.DiagnosticUploader
import com.bili.tv.diagnostics.DiagnosticUploads
import com.bili.tv.diagnostics.diagnosticFocus
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.rememberRequestCoverFrame
import com.bili.tv.ui.components.createQrCode
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.io.File

private data class DiagnosticSnapshot(
    val lines: List<String> = emptyList(),
    val storageBytes: Long = 0L,
)

@Composable
internal fun DiagnosticLogContent(upFocusRequester: FocusRequester? = null) {
    val scope = rememberCoroutineScope()
    var refreshKey by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf(DiagnosticSnapshot()) }
    var localBusy by remember { mutableStateOf(false) }
    val upload by DiagnosticUploads.state.collectAsState()
    val busy = localBusy || upload.active
    var status by remember { mutableStateOf("正在读取…") }
    var lastReceipt by remember { mutableStateOf(DiagnosticLogger.lastUploadReceipt()) }
    LaunchedEffect(upload) {
        if (upload.task.isNotBlank()) {
            status = upload.message
            if (!upload.active) {
                lastReceipt = DiagnosticLogger.lastUploadReceipt()
                refreshKey++
            }
        }
    }
    var qrReport by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var server by remember { mutableStateOf<DiagnosticDownloadServer?>(null) }
    var archive by remember { mutableStateOf<File?>(null) }
    var recording by remember { mutableStateOf(DiagnosticLogger.isRecording) }
    var evidenceCount by remember { mutableIntStateOf(DiagnosticLogger.evidenceCount) }
    var crashCount by remember { mutableIntStateOf(DiagnosticLogger.crashCount) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    val downloadFocus = remember { FocusRequester() }
    var downloadFocused by remember { mutableStateOf(false) }
    var restoreDownloadFocus by remember { mutableStateOf(false) }
    val clearFocus = remember { FocusRequester() }
    val uploadFocus = remember { FocusRequester() }
    var uploadFocused by remember { mutableStateOf(false) }
    var restoreUploadFocus by remember { mutableStateOf(false) }
    var clearFocused by remember { mutableStateOf(false) }
    var restoreClearFocus by remember { mutableStateOf(false) }
    val parentWindow = LocalWindowInfo.current
    val inputModeManager = LocalInputModeManager.current
    val compactUi = LocalCompactUi.current
    LaunchedEffect(parentWindow.isWindowFocused, restoreUploadFocus) {
        if (parentWindow.isWindowFocused && restoreUploadFocus) {
            if (inputModeManager.inputMode != InputMode.Touch) {
                requestFocusConfirmed(uploadFocus, { uploadFocused })
            }
            restoreUploadFocus = false
        }
    }
    LaunchedEffect(parentWindow.isWindowFocused, restoreDownloadFocus) {
        if (parentWindow.isWindowFocused && restoreDownloadFocus) {
            if (inputModeManager.inputMode != InputMode.Touch) {
                requestFocusConfirmed(downloadFocus, { downloadFocused }, attempts = 8)
            }
            restoreDownloadFocus = false
        }
    }
    LaunchedEffect(parentWindow.isWindowFocused, restoreClearFocus) {
        if (parentWindow.isWindowFocused && restoreClearFocus) {
            if (inputModeManager.inputMode != InputMode.Touch) {
                requestFocusConfirmed(clearFocus, { clearFocused })
            }
            restoreClearFocus = false
        }
    }
    fun closeDownload() { server?.close(); server = null; qrReport = null }
    fun task(action: suspend () -> String) {
        if (localBusy || DiagnosticUploads.state.value.active) return
        localBusy = true
        status = "正在处理…"
        scope.launch {
            try { status = action() }
            catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                DiagnosticLogger.error("diagnostics", "action_failed", error)
                status = if (error is java.io.InterruptedIOException)
                    "上传超时，未能确认接收结果；记录已保留，可重试或扫码下载"
                else "操作失败：${error.cause?.message ?: error.message ?: "请重试"}"
            } finally {
                recording = DiagnosticLogger.isRecording
                evidenceCount = DiagnosticLogger.evidenceCount
                crashCount = DiagnosticLogger.crashCount
                refreshKey++
                lastReceipt = DiagnosticLogger.lastUploadReceipt()
                localBusy = false
            }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) closeDownload() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); closeDownload() }
    }
    LaunchedEffect(server) {
        val current = server ?: return@LaunchedEffect
        while (current.running) delay(1000)
        closeDownload()
        status = "下载链接已过期，请重新生成"
    }

    LaunchedEffect(refreshKey) {
        snapshot = withContext(Dispatchers.IO) {
            DiagnosticSnapshot(
                lines = DiagnosticLogger.readRecent(maxLines = 160),
                storageBytes = DiagnosticLogger.storageBytes(),
            )
        }
        evidenceCount = DiagnosticLogger.evidenceCount
        crashCount = DiagnosticLogger.crashCount
        recording = DiagnosticLogger.isRecording
        if (status == "正在读取…") status = "记录已更新"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth(if (compactUi) 1f else 0.88f)
            .fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            DiagnosticSummaryCard(
                storageBytes = snapshot.storageBytes,
                status = status,
            )
            if (lastReceipt != "none") Text("上次提交编号：$lastReceipt", color = BiliTextSecondary, fontSize = 14.sp)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (recording) "● 正在记录 · 复现完成后回来结束记录" else "可直接上传现有日志；需要复现问题时，先开始记录",
                    color = if (recording) BiliPink else BiliTextSecondary, fontSize = 14.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DiagnosticActionButton(
                        text = if (upload.active) "正在上传…" else "上传日志",
                        detail = if (upload.active) "应用内切换页面会继续上传" else "确认后发送给开发者", primary = true,
                        modifier = Modifier.weight(1f), focusRequester = uploadFocus,
                        upFocusRequester = upFocusRequester,
                        onFocusStateChanged = { uploadFocused = it },
                        onClick = {
                            if (!busy) {
                                if (DiagnosticUploader.configured) confirmation = "upload"
                                else status = "此版本未配置上传服务，请使用手机扫码下载"
                            }
                        },
                    )
                    DiagnosticActionButton(
                        text = "手机扫码下载", detail = "同一局域网下载完整日志",
                        modifier = Modifier.weight(1f), focusRequester = downloadFocus,
                        onFocusStateChanged = { downloadFocused = it },
                        onClick = {
                            task {
                                closeDownload()
                                val file = withContext(Dispatchers.IO) {
                                    DiagnosticLogger.exportReport(context, DiagnosticLogger.reportProblemLabel())
                                }
                                archive = file
                                check(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { "请返回应用后重新生成下载链接" }
                                val download = DiagnosticDownloadServer(file)
                                if (download.urls.isEmpty()) { download.close(); error("没有可用局域网 IPv4 地址，请检查网络或使用上传日志") }
                                server = download
                                qrReport = download.urls.first()
                                "完整诊断包已生成（${formatDiagnosticBytes(file.length())}）"
                            }
                        },
                    )
                    DiagnosticActionButton(
                        text = if (recording) "结束记录" else "开始记录问题",
                        detail = if (recording) "复现完成后结束并保存" else "先记录，再返回应用复现",
                        modifier = Modifier.weight(1f), primary = recording,
                        onClick = {
                            task {
                                withContext(Dispatchers.IO) {
                                    if (DiagnosticLogger.isRecording) {
                                        DiagnosticLogger.stopRecording()
                                        archive = DiagnosticLogger.exportReport(context, DiagnosticLogger.reportProblemLabel())
                                    } else DiagnosticLogger.startRecording()
                                }
                                if (DiagnosticLogger.isRecording) "返回应用复现问题，完成后回来结束记录" else "记录已保存，可上传日志或手机扫码下载"
                            }
                        },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (upload.active) FocusButton("停止上传", { DiagnosticUploads.stop() }, primary = false)
                    FocusButton("刷新记录", { if (!busy) { status = "正在读取…"; refreshKey++ } }, primary = false)
                    FocusButton("清理记录", { if (!busy) confirmation = "clear" }, primary = false,
                        focusRequester = clearFocus, onFocusStateChanged = { clearFocused = it })
                }
                Text("已保存 $evidenceCount 份问题记录，含 $crashCount 份异常退出记录 · 导出包含全部保留日志",
                    color = BiliTextSecondary, fontSize = 12.sp)
            }
        }
        item {
            Text("最近记录", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
        }
        if (snapshot.lines.isEmpty()) {
            item { Text("暂无记录，复现问题后回到这里查看。", color = BiliTextSecondary, fontSize = 14.sp) }
        } else {
            itemsIndexed(snapshot.lines.takeLast(8).asReversed(), key = { index, line -> "$index-$line" }) { index, line ->
                DiagnosticLogLine(index = index + 1, line = line)
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }

    qrReport?.let { report ->
        DiagnosticQrDialog(report = report, alternatives = server?.urls.orEmpty(), onDismiss = {
            closeDownload()
            restoreDownloadFocus = true
        })
    }
    confirmation?.let { action ->
        DiagnosticConfirmDialog(
            title = if (action == "upload") "提交诊断报告" else "清理全部记录",
            message = if (action == "upload") {
                val label = DiagnosticLogger.reportProblemLabel()
                val incident = if (label == "问题反馈") "暂无"
                    else label.removePrefix("问题反馈 · 最近：").ifBlank { "暂无" }
                "将上传当前保留的应用日志、异常堆栈、设备和播放环境，最近一次异常：$incident。不主动收集 Cookie、Token、搜索词或播放地址。切换应用内页面会继续，离开软件会停止。仅在你确认后上传，不会自动提交。"
            } else "将删除全部普通日志、故障和崩溃记录、问题复现记录及应用内的诊断包缓存。正在进行的问题记录也会停止并删除，此操作无法撤销。",
            onCancel = {
                confirmation = null
                restoreClearFocus = action == "clear"
                restoreUploadFocus = action == "upload"
            },
            onConfirm = {
                confirmation = null
                restoreClearFocus = action == "clear"
                restoreUploadFocus = action == "upload"
                if (action == "upload") {
                    closeDownload()
                    if (!DiagnosticUploads.start(context)) status = "未开始上传，请确认应用仍在前台且没有其他上传任务"
                } else {
                    task {
                        closeDownload()
                        archive = null
                        withContext(Dispatchers.IO) { DiagnosticLogger.clear() }
                        "全部诊断记录已清理"
                    }
                }
            },
        )
    }
}

@Composable
private fun DiagnosticActionButton(
    text: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    onFocusStateChanged: (Boolean) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .height(76.dp)
            .then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester))
            .then(
                if (upFocusRequester == null) Modifier
                else Modifier.focusProperties { up = upFocusRequester },
            )
            .clip(shape)
            .background(if (focused) (if (primary) BiliPink else Color(0xFF354158)) else
                (if (primary) BiliPink.copy(alpha = 0.10f) else BiliSurface.copy(alpha = 0.8f)))
            .border(if (focused) 2.dp else 1.dp,
                if (focused) Color.White else if (primary) BiliPink.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f), shape)
            .diagnosticFocus("DiagnosticAction")
            .onFocusChanged { focused = it.isFocused; onFocusStateChanged(it.isFocused) }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(5.dp))
        Text(detail, color = if (focused) Color.White.copy(alpha = 0.85f) else BiliTextSecondary,
            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DiagnosticSummaryCard(
    storageBytes: Long,
    status: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(BiliSurface.copy(alpha = 0.82f))
            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(15.dp))
            .padding(horizontal = 22.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "问题反馈与诊断",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = status,
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = formatDiagnosticBytes(storageBytes),
                color = BiliPink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "日志自动记录",
                color = BiliTextSecondary,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun DiagnosticLogLine(index: Int, line: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = index.toString().padStart(3, '0'),
            color = BiliPink,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(42.dp),
        )
        Text(
            text = line,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DiagnosticQrDialog(
    report: String,
    alternatives: List<String>,
    onDismiss: () -> Unit,
) {
    val closeFocus = remember { FocusRequester() }
    var closeFocused by remember { mutableStateOf(false) }
    val qrCode: ImageBitmap? = remember(report) {
        runCatching { createQrCode(report, size = 430) }.getOrNull()
    }

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        com.bili.tv.diagnostics.DiagnosticDialogWindow("DiagnosticLogContent:dialog1")
        val dialogView = LocalView.current
        val inputModeManager = LocalInputModeManager.current
        var windowFocused by remember(dialogView) { mutableStateOf(dialogView.hasWindowFocus()) }
        DisposableEffect(dialogView) {
            val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { windowFocused = it }
            dialogView.viewTreeObserver.addOnWindowFocusChangeListener(listener)
            windowFocused = dialogView.hasWindowFocus()
            onDispose {
                if (dialogView.viewTreeObserver.isAlive) {
                    dialogView.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
                }
            }
        }
        LaunchedEffect(dialogView, windowFocused) {
            if (windowFocused && inputModeManager.inputMode != InputMode.Touch) {
                requestFocusConfirmed(closeFocus, { closeFocused }, attempts = 8)
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val stacked = maxWidth < 760.dp
            val qrSize = if (stacked) (maxWidth - 72.dp).coerceIn(180.dp, 320.dp) else 430.dp
            val cardModifier = Modifier
                .fillMaxWidth()
                .widthIn(max = if (stacked) 460.dp else 820.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF171D29))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                .padding(if (stacked) 20.dp else 28.dp)
            if (stacked) {
                Column(
                    modifier = cardModifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(qrSize)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (qrCode != null) {
                            Image(
                                bitmap = qrCode,
                                contentDescription = "诊断日志二维码",
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text("二维码生成失败", color = Color(0xFF111827), fontSize = 17.sp)
                        }
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "下载完整诊断包",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "手机与电视连接同一局域网，扫码下载 ZIP 后发给开发者。链接 10 分钟有效；关闭此窗口或应用进入后台后立即失效。若网络隔离或扫码失败，可关闭窗口后选择上传日志。",
                            color = BiliTextSecondary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                        Spacer(Modifier.height(16.dp))
                        if (alternatives.size > 1) Text("其他网卡地址：\n" + alternatives.drop(1).joinToString("\n"), color = BiliTextSecondary, fontSize = 10.sp)
                        FocusButton(
                            text = "关闭",
                            onClick = onDismiss,
                            focusRequester = closeFocus,
                            onFocusStateChanged = { closeFocused = it },
                        )
                    }
                }
            } else {
                Row(
                    modifier = cardModifier,
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(qrSize)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (qrCode != null) {
                            Image(
                                bitmap = qrCode,
                                contentDescription = "诊断日志二维码",
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text("二维码生成失败", color = Color(0xFF111827), fontSize = 17.sp)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "下载完整诊断包",
                            color = Color.White,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "手机与电视连接同一局域网，扫码下载 ZIP 后发给开发者。链接 10 分钟有效；关闭此窗口或应用进入后台后立即失效。若网络隔离或扫码失败，可关闭窗口后选择上传日志。",
                            color = BiliTextSecondary,
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                        )
                        Spacer(Modifier.height(24.dp))
                        if (alternatives.size > 1) Text("其他网卡地址：\n" + alternatives.drop(1).joinToString("\n"), color = BiliTextSecondary, fontSize = 10.sp)
                        FocusButton(
                            text = "关闭",
                            onClick = onDismiss,
                            focusRequester = closeFocus,
                            onFocusStateChanged = { closeFocused = it },
                        )
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun DiagnosticConfirmDialog(title: String, message: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        // Keep focus state in the dialog's composition, which owns its window and frame clock.
        val cancelFocus = remember { FocusRequester() }
        val confirmFocus = remember { FocusRequester() }
        var cancelFocused by remember { mutableStateOf(false) }
        var confirmFocused by remember { mutableStateOf(false) }
        var selectCancel by remember { mutableStateOf(true) }
        com.bili.tv.diagnostics.DiagnosticDialogWindow("DiagnosticLogContent:dialog2")
        val requestDialogFrame = rememberRequestCoverFrame()
        // This compact dialog can inherit the activity's LocalWindowInfo. Observe the actual
        // dialog host window so its initial request does not run before that window owns focus.
        val dialogView = LocalView.current
        val inputModeManager = LocalInputModeManager.current
        var windowFocused by remember(dialogView) { mutableStateOf(dialogView.hasWindowFocus()) }
        DisposableEffect(dialogView) {
            val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { windowFocused = it }
            dialogView.viewTreeObserver.addOnWindowFocusChangeListener(listener)
            windowFocused = dialogView.hasWindowFocus()
            onDispose {
                if (dialogView.viewTreeObserver.isAlive) {
                    dialogView.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
                }
            }
        }
        // This TV can keep a dialog's hardware display list after focus/semantics changed.
        // The small confirmation surface uses a software layer; the activity stays accelerated.
        DisposableEffect(dialogView) {
            val previousLayerType = dialogView.layerType
            dialogView.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            onDispose { dialogView.setLayerType(previousLayerType, null) }
        }
        LaunchedEffect(dialogView, windowFocused) {
            if (windowFocused) {
                inputModeManager.requestInputMode(InputMode.Keyboard)
                dialogView.requestFocus()
                val restoreCancel = selectCancel
                requestFocusConfirmed(if (restoreCancel) cancelFocus else confirmFocus, {
                    // A direction press takes priority over an in-flight restoration retry.
                    selectCancel != restoreCancel || if (restoreCancel) cancelFocused else confirmFocused
                })
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 540.dp)
                .onPreviewKeyEvent { event ->
                    val target = when (event.key) {
                        Key.DirectionLeft -> cancelFocus
                        Key.DirectionRight -> confirmFocus
                        else -> null
                    }
                    if (target == null) false else {
                        if (event.type == KeyEventType.KeyDown) {
                            inputModeManager.requestInputMode(InputMode.Keyboard)
                            selectCancel = target === cancelFocus
                            target.requestFocus()
                            requestDialogFrame()
                        }
                        true // One direction press selects its real target, without a second focus search.
                    }
                }
                .background(BiliSurface, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(title, color = Color.White, fontSize = 22.sp)
            Text(message, color = BiliTextSecondary, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // Observe both real-focus states here so the TV redraws both buttons together.
                FocusButton("取消", onCancel, focusRequester = cancelFocus, primary = false,
                    visualFocused = cancelFocused,
                    onFocusStateChanged = {
                        cancelFocused = it
                        if (it) selectCancel = true
                        requestDialogFrame()
                    })
                FocusButton("确认", onConfirm, focusRequester = confirmFocus,
                    visualFocused = confirmFocused,
                    onFocusStateChanged = {
                        confirmFocused = it
                        if (it) selectCancel = false
                        requestDialogFrame()
                    })
            }
        }
    }
}

private fun formatDiagnosticBytes(bytes: Long): String =
    com.bili.tv.ui.components.formatByteSize(bytes, includeSubMb = true)
