package com.bili.tv.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

internal data class DiagnosticUploadState(
    val task: String = "",
    val active: Boolean = false,
    val message: String = "",
    val receipt: String? = null,
)

/** A page may disappear; only the app lifecycle or the user stops this session. */
internal class DiagnosticUploadSession {
    private val value = MutableStateFlow(DiagnosticUploadState())
    val state = value.asStateFlow()

    @Synchronized fun begin(): String? {
        if (value.value.active) return null
        val task = UUID.randomUUID().toString()
        value.value = DiagnosticUploadState(task, true, "正在生成诊断包…")
        return task
    }

    @Synchronized fun update(task: String, message: String, finished: Boolean = false, receipt: String? = null) {
        if (value.value.task != task || !value.value.active) return
        value.value = DiagnosticUploadState(task, !finished, message, receipt)
    }

    fun defer(task: String, seconds: Long, receipt: String?) {
        val previous = if (receipt == null) "" else "上次已提交成功，报告编号：$receipt。"
        update(task, "${previous}提交间隔限制，请在约 ${(seconds + 59) / 60} 分钟后再提交；日志仍保留，可扫码下载",
            finished = true, receipt = receipt)
    }

    @Synchronized fun stop() {
        if (!value.value.active) return
        value.value = value.value.copy(active = false,
            message = "上传已停止，日志仍保留；已发送的部分服务器可能已收到")
    }

    @Synchronized fun resetFinished() { if (!value.value.active) value.value = DiagnosticUploadState() }
}
