package com.bili.tv.diagnostics

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

private const val MAX_ERROR_BODY_BYTES = 32 * 1024
private const val MAX_HEADER_VALUE_CHARS = 2_048

/**
 * Captures the complete technical exchange for failed requests: host/path, query names, safe
 * request/response headers and a bounded error body. Cookie/Authorization/install identifiers
 * and signed query values are always redacted; successful response bodies are not retained.
 */
internal class DiagnosticNetworkInterceptor(
    private val event: (String, Map<String, Any?>) -> Unit = { name, fields ->
        DiagnosticLogger.event("network", name, fields)
    },
    private val warning: (String, Map<String, Any?>) -> Unit = { name, fields ->
        DiagnosticLogger.warning("network", name, fields)
    },
    private val evidence: (String, String) -> Unit = { kind, text ->
        DiagnosticLogger.evidence(kind, text)
    },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val start = System.nanoTime()
        val requestFields = requestDiagnosticFields(request)
        val fields = request.tag(DiagnosticRequestContext::class.java)?.fields.orEmpty() + requestFields + mapOf(
            "connectTimeoutMs" to chain.connectTimeoutMillis(),
            "readTimeoutMs" to chain.readTimeoutMillis(),
            "writeTimeoutMs" to chain.writeTimeoutMillis(),
        )
        return try {
            chain.proceed(request).also { response ->
                val responseFields = fields + mapOf(
                    "httpStatus" to response.code,
                    "elapsedMs" to (System.nanoTime() - start) / 1_000_000,
                    "responseHeaders" to headersForDiagnostics(response.headers),
                )
                event("response_headers_received", responseFields)
                if (response.code >= 400) captureHttpError(request, response, responseFields, start)
            }
        } catch (error: java.io.IOException) {
            warning("request_failed", fields + mapOf(
                "exception" to error.javaClass.simpleName,
                "stack" to error.stackTraceToString(),
                "elapsedMs" to (System.nanoTime() - start) / 1_000_000,
                "cancelled" to chain.call().isCanceled(),
            ))
            throw error
        }
    }

    private fun captureHttpError(
        request: Request,
        response: Response,
        fields: Map<String, Any?>,
        start: Long,
    ) {
        val body = runCatching { response.peekBody(MAX_ERROR_BODY_BYTES.toLong()).string() }.getOrNull()
        val safeBody = body?.let { DiagnosticPrivacy.text(it) }.orEmpty()
        warning("http_error", fields + mapOf(
            "httpResponseBytes" to (response.header("Content-Length")?.toLongOrNull()
                ?: body?.toByteArray()?.size?.toLong() ?: 0L),
            "httpResponseBody" to safeBody.take(MAX_ERROR_BODY_BYTES),
            "totalMs" to (System.nanoTime() - start) / 1_000_000,
        ))
        val evidence = buildString {
            appendLine("method=${request.method}")
            appendLine("host=${request.url.host}")
            appendLine("port=${request.url.port}")
            appendLine("path=${request.url.encodedPath}")
            appendLine("paramNames=${request.url.queryParameterNames.joinToString(",")}")
            appendLine("httpStatus=${response.code}")
            appendLine("requestHeaders:")
            appendLine(headersForDiagnostics(request.headers))
            appendLine("responseHeaders:")
            appendLine(headersForDiagnostics(response.headers))
            appendLine("responseBody:")
            appendLine(safeBody)
        }
        this.evidence("http-error", evidence)
    }

    private fun requestDiagnosticFields(request: Request): Map<String, Any?> = mapOf(
        "method" to request.method,
        "endpoint" to if (request.url.host == "bilibili.com" || request.url.host.endsWith(".bilibili.com")) {
            request.url.encodedPath
        } else "external",
        "host" to request.url.host,
        "port" to request.url.port,
        "path" to request.url.encodedPath,
        "paramNames" to request.url.queryParameterNames.joinToString(","),
        "requestHeaders" to headersForDiagnostics(request.headers),
        "requestBodyBytes" to request.body?.contentLength(),
        "requestContentType" to request.body?.contentType()?.toString(),
    )

    private fun headersForDiagnostics(headers: Headers): String = headers.names().joinToString("; ") { name ->
        val value = headers.values(name).joinToString(", ")
        "$name=${DiagnosticPrivacy.header(name, value).take(MAX_HEADER_VALUE_CHARS)}"
    }
}
