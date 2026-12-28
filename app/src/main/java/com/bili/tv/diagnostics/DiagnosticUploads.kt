package com.bili.tv.diagnostics

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File

/** Process-owned upload, independent of Compose pages. No service or automatic resume. */
internal object DiagnosticUploads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val session = DiagnosticUploadSession()
    val state = session.state
    @Volatile private var foreground = false
    private var job: Job? = null
    private var cancellation: DiagnosticUploadCancellation? = null

    @Synchronized fun foreground() { foreground = true }

    @Synchronized fun background() {
        foreground = false
        stop()
    }

    @Synchronized fun stop() {
        session.stop()
        cancellation?.cancel()
        job?.cancel()
        cancellation = null
        job = null
    }

    fun forgetFinished() { session.resetFinished() }

    @Synchronized fun start(
        context: Context,
        problem: String = DiagnosticLogger.reportProblemLabel(),
    ): Boolean {
        if (!foreground || !DiagnosticUploader.configured) return false
        val task = session.begin() ?: return false
        val app = context.applicationContext
        val control = DiagnosticUploadCancellation()
        cancellation = control
        job = scope.launch(start = CoroutineStart.LAZY) {
            // A private immutable copy survives other exports and is removed when this task ends.
            val file = File(app.cacheDir, "diagnostic-upload-active/$task.zip")
            try {
                val waitSeconds = UploadAdmission.remainingSeconds(app)
                if (waitSeconds > 0) {
                    DiagnosticLogger.event("diagnostics", "upload_deferred", mapOf("retryAfterSeconds" to waitSeconds))
                    session.defer(task, waitSeconds, DiagnosticLogger.lastUploadReceipt().takeUnless { it == "none" || it.isBlank() })
                    return@launch
                }
                val exported = DiagnosticLogger.exportReport(app, problem)
                ensureActive()
                control.check()
                check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
                exported.copyTo(file)
                ensureActive()
                control.check()
                session.update(task, "正在上传 · 0%（可在应用内切换页面）")
                val id = DiagnosticUploader.upload(file, cancellation = control,
                    installation = com.bili.tv.telemetry.Telemetry.uploadIdentity(app),
                    onDeferred = { seconds -> UploadAdmission.defer(app, seconds) }) { sent, total ->
                    session.update(task, if (sent >= total) "日志已发送，等待服务器确认…"
                        else "正在上传 · ${sent * 100 / total.coerceAtLeast(1)}%（可在应用内切换页面）")
                }
                session.update(
                    task,
                    "提交成功，报告编号：$id",
                    finished = true,
                    receipt = id,
                )
            } catch (error: Exception) {
                if (!control.cancelled) {
                    DiagnosticLogger.error("diagnostics", "upload_failed", error)
                    session.update(task, if (error is java.io.InterruptedIOException)
                        "上传超时，未能确认接收结果；日志仍保留，可手动重试"
                    else "上传失败：${error.message ?: "请重试"}", finished = true)
                }
            } finally {
                file.delete()
                synchronized(this@DiagnosticUploads) {
                    if (cancellation === control) { cancellation = null; job = null }
                }
            }
        }
        job!!.start()
        return true
    }
}
