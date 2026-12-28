package com.bili.tv.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import com.bili.tv.diagnostics.withDiagnosticContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response as OkHttpResponse

internal object BiliHttpClient {
    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(com.bili.tv.diagnostics.DiagnosticNetworkInterceptor())
        .eventListenerFactory(com.bili.tv.diagnostics.DiagnosticNetworkListener.factory)
        .dns(TimeoutDns())
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .writeTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun getCancellable(url: String, headers: Map<String, String>, callTimeoutMillis: Long = 0L): Response =
        requestCancellable(Request.Builder().url(url).get().apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.build(), callTimeoutMillis)

    suspend fun requestCancellable(request: Request, callTimeoutMillis: Long = 0L): Response =
        executeCancellable(request, callTimeoutMillis) { response ->
            Response(response.code, response.readBody(), response.responseCookies())
        }

    suspend fun getBytesCancellable(url: String, headers: Map<String, String>): BinaryResponse =
        executeCancellable(Request.Builder().url(url).get().apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.build(), 18_000L) { response ->
            BinaryResponse(response.code, response.readBodyBytes(), response.responseCookies(), response.header("Content-Type"))
        }

    private suspend fun <T> executeCancellable(request: Request, timeoutMs: Long,
        decode: (OkHttpResponse) -> T): T = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request.withDiagnosticContext())
        if (timeoutMs > 0) call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: OkHttpResponse) {
                // Decode on OkHttp's worker, and close the body even if cancellation won the race.
                val start = System.nanoTime()
                val result = runCatching { response.use(decode) }
                com.bili.tv.diagnostics.DiagnosticLogger.event("network", "body_decode_end",
                    (call.request().tag(com.bili.tv.diagnostics.DiagnosticRequestContext::class.java)?.fields ?: emptyMap()) + mapOf(
                        "elapsedMs" to (System.nanoTime() - start) / 1_000_000, "result" to if (result.isSuccess) "success" else "failed"))
                continuation.resumeWith(result)
            }
        })
    }

    fun get(
        url: String,
        headers: Map<String, String>,
        callTimeoutMillis: Long = 0L,
    ): Response {
        val request = Request.Builder()
            .url(url)
            .get()
            .apply {
                headers.forEach { (name, value) -> header(name, value) }
            }
            .build()

        val call = client.newCall(request.withDiagnosticContext())
        if (callTimeoutMillis > 0L) {
            call.timeout().timeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        }
        return call.execute().use { response ->
            Response(
                status = response.code,
                body = response.readBody(),
                cookies = response.responseCookies(),
            )
        }
    }

    suspend fun evictAllConnections(
        evict: () -> Unit = { client.connectionPool.evictAll() },
    ) = withContext(Dispatchers.IO) {
        evict()
    }

    data class Response(
        val status: Int,
        val body: String,
        val cookies: String,
    )

    data class BinaryResponse(
        val status: Int,
        val body: ByteArray,
        val cookies: String,
        val contentType: String? = null,
    )

    private fun OkHttpResponse.responseCookies(): String = headers.values("Set-Cookie")
        .map { it.substringBefore(';') }
        .filter { it.contains('=') }
        .distinctBy { it.substringBefore('=') }
        .joinToString("; ")

    private fun OkHttpResponse.readBody(): String {
        val responseBody = body ?: return ""
        val encoding = header("Content-Encoding").orEmpty()
        if (!encoding.contains("deflate", ignoreCase = true)) return responseBody.string()

        val charset = responseBody.contentType()?.charset(StandardCharsets.UTF_8)
            ?: StandardCharsets.UTF_8
        val compressed = responseBody.bytes()
        val decoded = inflate(compressed, nowrap = true)
            ?: inflate(compressed, nowrap = false)
            ?: throw IOException("Unable to decode deflate response body")
        return decoded.toString(charset)
    }

    private fun OkHttpResponse.readBodyBytes(): ByteArray {
        val responseBody = body ?: return byteArrayOf()
        val bytes = responseBody.bytes()
        val encoding = header("Content-Encoding").orEmpty()
        if (!encoding.contains("deflate", ignoreCase = true)) return bytes
        return inflate(bytes, nowrap = true)
            ?: inflate(bytes, nowrap = false)
            ?: throw IOException("Unable to decode deflate response body")
    }

    private fun inflate(bytes: ByteArray, nowrap: Boolean): ByteArray? = runCatching {
        val inflater = Inflater(nowrap)
        try {
            InflaterInputStream(ByteArrayInputStream(bytes), inflater).use { it.readBytes() }
        } finally {
            inflater.end()
        }
    }.getOrNull()
}
