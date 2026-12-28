package com.bili.tv.diagnostics

import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy

internal data class DiagnosticRequestContext(val fields: Map<String, Any?>) {
    companion object {
        fun capture(request: Request): DiagnosticRequestContext = DiagnosticRequestContext(DiagnosticTrace.fields() + mapOf(
            "requestId" to DiagnosticTrace.id(), "method" to request.method,
            "endpoint" to if (request.url.host == "bilibili.com" || request.url.host.endsWith(".bilibili.com")) request.url.encodedPath else "external",
        ))
    }
}

internal fun Request.withDiagnosticContext(): Request = newBuilder()
    .tag(DiagnosticRequestContext::class.java, tag(DiagnosticRequestContext::class.java) ?: DiagnosticRequestContext.capture(this)).build()

/** Captures phase durations, not addresses, cookies, bodies or signed URLs. */
internal class DiagnosticNetworkListener(private val context: DiagnosticRequestContext,
    private val emit: (String, Map<String, Any?>) -> Unit = { name, fields -> DiagnosticLogger.event("network", name, fields) }) : EventListener() {
    private val started = System.nanoTime()
    private val starts = mutableMapOf<String, Long>()
    private val durations = mutableMapOf<String, Long>()
    private var phase = "queued"
    private var connectionAttempts = 0
    private var responseBytes = 0L
    private var status = 0
    private var contentType: String? = null
    private var server: String? = null
    private fun begin(name: String) { phase = name; starts[name] = System.nanoTime() }
    private fun end(name: String) { starts.remove(name)?.let { durations[name] = (durations[name] ?: 0) + (System.nanoTime() - it) / 1_000_000 } }
    override fun callStart(call: Call) { emit("request_start", context.fields + mapOf("callTimeoutMs" to call.timeout().timeoutNanos() / 1_000_000)) }
    override fun dnsStart(call: Call, domainName: String) = begin("dns")
    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) = end("dns")
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) { connectionAttempts++; begin("connect") }
    override fun secureConnectStart(call: Call) = begin("tls")
    override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) = end("tls")
    override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) = end("connect")
    override fun connectFailed(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException) {
        end("connect"); end("tls")
        DiagnosticLogger.warning("network", "connection_attempt_failed", context.fields + mapOf("attempt" to connectionAttempts, "exception" to ioe.javaClass.simpleName))
    }
    override fun requestHeadersStart(call: Call) = begin("send")
    override fun requestHeadersEnd(call: Call, request: Request) { end("send"); begin("waitHeaders") }
    override fun requestBodyStart(call: Call) = begin("sendBody")
    override fun requestBodyEnd(call: Call, byteCount: Long) { end("sendBody"); begin("waitHeaders") }
    override fun responseHeadersStart(call: Call) = end("waitHeaders")
    override fun responseHeadersEnd(call: Call, response: Response) {
        status = response.code
        contentType = response.header("Content-Type")
        server = response.header("Server")
        begin("body")
    }
    override fun responseBodyEnd(call: Call, byteCount: Long) { responseBytes += byteCount; end("body") }
    override fun callEnd(call: Call) = finish(call, "success", null)
    override fun callFailed(call: Call, ioe: IOException) = finish(call, if (call.isCanceled()) "cancelled" else "failed", ioe)
    private fun finish(call: Call, result: String, error: IOException?) {
        val failedPhase = phase
        starts.keys.toList().forEach(::end)
        emit("request_end", context.fields + durations.mapKeys { "${it.key}Ms" } + buildMap {
            put("result", result)
            put("httpStatus", status)
            put("bytes", responseBytes)
            put("totalMs", (System.nanoTime() - started) / 1_000_000)
            put("connectAttempts", connectionAttempts)
            put("failurePhase", if (error == null) "none" else failedPhase)
            put("exception", error?.javaClass?.simpleName)
            put("cancelled", call.isCanceled())
            // CDN family plus response content type/edge software are technical labels only.
            // Do not log the host, path, query, headers or body of the request.
            put("cdn", diagnosticCdnFamily(call.request().url.host))
            contentType?.let { put("contentType", it.take(80)) }
            server?.let { put("server", it.take(40)) }
        })
    }
    companion object {
        val factory = Factory { call -> DiagnosticNetworkListener(call.request().tag(DiagnosticRequestContext::class.java) ?: DiagnosticRequestContext.capture(call.request())) }
    }
}
