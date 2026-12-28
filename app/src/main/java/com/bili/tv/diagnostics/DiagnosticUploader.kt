package com.bili.tv.diagnostics

import com.bili.tv.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import okio.buffer

internal object DiagnosticUploader {
    private val uploadClient: OkHttpClient by lazy {
        com.bili.tv.data.BiliHttpClient.client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
    val configured: Boolean get() = BuildConfig.DIAGNOSTIC_UPLOAD_URL.isNotBlank()
    fun upload(file: File, cancellation: DiagnosticUploadCancellation? = null,
               installation: String? = null, onDeferred: (Long) -> Unit = {},
               onProgress: (Long, Long) -> Unit = { _, _ -> }): String = DiagnosticTrace.measure("diagnostics", "upload", mapOf("bytes" to file.length())) {
        cancellation?.check()
        val endpoint = BuildConfig.DIAGNOSTIC_UPLOAD_URL
        check(endpoint.startsWith("https://")) { "在线诊断服务未配置 HTTPS 地址" }
        val client = uploadClient
        val body = file.asRequestBody("application/zip".toMediaType())
        val progressBody = object : okhttp3.RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: okio.BufferedSink) {
                var sent = 0L
                var milestone = -1
                val forwarding = object : okio.ForwardingSink(sink) {
                    override fun write(source: okio.Buffer, byteCount: Long) {
                        cancellation?.check()
                        super.write(source, byteCount); sent += byteCount
                        val percent = if (file.length() == 0L) 100 else (sent * 100 / file.length()).toInt()
                        if (percent / 10 > milestone) {
                            milestone = percent / 10
                            DiagnosticLogger.event("diagnostics", "upload_progress", mapOf("sentBytes" to sent, "percent" to percent))
                            onProgress(sent, file.length())
                        }
                    }
                }
                val buffered = forwarding.buffer()
                body.writeTo(buffered); buffered.flush()
            }
        }
        val builder = Request.Builder().url(endpoint).post(progressBody)
            .header("X-Bili-Channel", com.bili.tv.telemetry.TelemetryDimensions.channel(BuildConfig.BUILD_TYPE))
        installation?.let { builder.header("X-Bili-Install", it) }
        val request = builder.build().withDiagnosticContext()
        val call = client.newCall(request)
        cancellation?.attach(call)
        try { call.execute().use { response ->
            cancellation?.check()
            if (!response.isSuccessful) {
                val retry = response.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 86_400) ?: 600L
                if (response.code in listOf(429, 503, 507)) onDeferred(retry)
                val reason = when (response.code) {
                    429 -> "提交次数或频率达到限制，请在约 ${(retry + 59) / 60} 分钟后再试"
                    507 -> "服务器日志空间不足，请稍后再试"
                    413 -> "诊断包超过服务器大小限制"
                    503 -> "诊断服务暂不可用，请稍后再试"
                    else -> "提交失败（HTTP ${response.code}）"
                }
                error("$reason；诊断包已保留，可扫码下载")
            }
            onDeferred(response.header("Retry-After")?.toLongOrNull()?.coerceIn(60, 86_400) ?: 600L)
            val json = JSONObject(response.body?.string().orEmpty())
            json.getString("id").also {
                check(it.matches(Regex("[a-f0-9-]{36}"))) { "服务返回的报告编号无效" }
                cancellation?.check()
                DiagnosticLogger.saveUploadReceipt(it)
                DiagnosticLogger.event("diagnostics", "upload_receipt", mapOf("report" to it))
            }
        } } finally { cancellation?.detach(call) }
    }
}

/** Cancel a blocking network call too, rather than only cancelling its coroutine. */
internal class DiagnosticUploadCancellation {
    private val stopped = java.util.concurrent.atomic.AtomicBoolean(false)
    private val call = java.util.concurrent.atomic.AtomicReference<okhttp3.Call?>()
    val cancelled get() = stopped.get()
    fun check() { if (cancelled) throw java.io.InterruptedIOException("上传已停止") }
    fun attach(value: okhttp3.Call) { call.set(value); if (cancelled) value.cancel() }
    fun detach(value: okhttp3.Call) { call.compareAndSet(value, null) }
    fun cancel() { stopped.set(true); call.get()?.cancel() }
}
