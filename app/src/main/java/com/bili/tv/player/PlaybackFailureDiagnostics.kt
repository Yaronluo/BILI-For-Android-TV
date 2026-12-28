package com.bili.tv.player

import androidx.media3.datasource.HttpDataSource
import com.bili.tv.data.BiliApiClient
import com.bili.tv.diagnostics.diagnosticCdnFamily
import com.bili.tv.diagnostics.DiagnosticPrivacy
import java.security.MessageDigest
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val MAX_HTTP_FIELD_CHARS = 80
private const val MAX_HTTP_PREVIEW_CHARS = 160

/** A CDN-family label such as `mcdn`, `upos` or `edge`; never a host, path or signed URL. */
internal fun playbackCdnFamily(rawUrl: String?): String {
    val host = rawUrl?.toHttpUrlOrNull()?.host ?: return "none"
    return diagnosticCdnFamily(host)
}

/**
 * A stable, non-reversible identifier for one CDN route (host, port and path only).
 * Signed query parameters are deliberately excluded so two refreshed URLs for the same
 * rejected route still compare equal without retaining the playback address.
 */
internal fun playbackRouteFingerprint(rawUrl: String?): String {
    val url = rawUrl?.toHttpUrlOrNull() ?: return "none"
    val material = "${url.host}:${url.port}${url.encodedPath}"
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(material.toByteArray(Charsets.UTF_8))
    return digest.take(8).joinToString("") { "%02x".format(it) }
}

/** Seconds left on a signed media URL; null when the route has no deadline query parameter. */
internal fun playbackDeadlineRemainingSec(rawUrl: String?, nowEpochMs: Long): Long? {
    val deadline = rawUrl?.toHttpUrlOrNull()?.queryParameter("deadline")?.toLongOrNull()
        ?.takeIf { it > 0 } ?: return null
    return (deadline - nowEpochMs / 1000L).coerceAtLeast(0L)
}

/**
 * Classify an error response without retaining its body. HTML commonly means an edge WAF/captive
 * portal, XML commonly means object-storage access denial, and JSON is an API-style rejection.
 */
internal fun playbackHttpResponseKind(contentType: String?, body: ByteArray?): String {
    val type = contentType.orEmpty().lowercase(Locale.ROOT)
    if (type.contains("html")) return "html"
    if (type.contains("xml")) return "xml"
    if (type.contains("json")) return "json"
    if (body == null || body.isEmpty()) return "empty"
    val prefix = String(body, 0, minOf(body.size, 64), Charsets.UTF_8)
        .trimStart()
        .lowercase(Locale.ROOT)
    return when {
        prefix.startsWith("<!doctype") || prefix.startsWith("<html") -> "html"
        prefix.startsWith("<?xml") || prefix.startsWith("<error") -> "xml"
        prefix.startsWith("{") || prefix.startsWith("[") -> "json"
        else -> "other"
    }
}

internal fun playbackHttpDiagnosticFields(
    status: Int,
    headers: Map<String, List<String>>,
    body: ByteArray?,
): Map<String, Any?> {
    val contentType = headers.entries
        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
        ?.value?.firstOrNull()?.takeIf { it.isNotBlank() }
    val server = headers.entries
        .firstOrNull { it.key.equals("Server", ignoreCase = true) }
        ?.value?.firstOrNull()?.takeIf { it.isNotBlank() }
    return buildMap {
        if (status in 100..599) put("httpStatus", status)
        put("httpResponseKind", playbackHttpResponseKind(contentType, body))
        put("httpResponseBytes", body?.size ?: 0)
        contentType?.let { put("httpContentType", it.take(MAX_HTTP_FIELD_CHARS)) }
        server?.let { put("httpServer", it.take(40)) }
        if (status >= 400) playbackHttpResponsePreview(body)?.let {
            put("httpResponsePreview", it)
        }
    }
}

/** Keep only a bounded, tag-free error-page hint; credentials and URLs are redacted. */
internal fun playbackHttpResponsePreview(body: ByteArray?): String? {
    if (body == null || body.isEmpty()) return null
    val raw = String(body, 0, minOf(body.size, 512), Charsets.UTF_8)
    val text = raw
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (text.isEmpty()) return null
    return DiagnosticPrivacy.text(text).take(MAX_HTTP_PREVIEW_CHARS)
        .takeIf { it.isNotBlank() }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playbackHttpStatus(error: Throwable): Int? = playbackHttpException(error)?.responseCode

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun isExpiredPlaybackHttp403(error: Throwable, nowEpochMs: Long): Boolean {
    val response = playbackHttpException(error) ?: return false
    return response.responseCode == 403 &&
        playbackDeadlineRemainingSec(response.dataSpec.uri.toString(), nowEpochMs) == 0L
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun playbackHttpException(error: Throwable): HttpDataSource.InvalidResponseCodeException? =
    generateSequence(error) { it.cause }
        .take(16)
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()

internal fun playbackSourceDiagnosticFields(
    source: BiliApiClient.PlaybackSource,
    nowEpochMs: Long,
): Map<String, Any?> = buildMap {
    put("videoCdn", playbackCdnFamily(source.url))
    put("videoRoute", playbackRouteFingerprint(source.url))
    put("videoBackupCount", source.videoBackupUrls.size)
    playbackDeadlineRemainingSec(source.url, nowEpochMs)?.let { put("videoDeadlineSec", it) }
    source.audioUrl?.let { audioUrl ->
        put("audioCdn", playbackCdnFamily(audioUrl))
        put("audioRoute", playbackRouteFingerprint(audioUrl))
        put("audioBackupCount", source.audioBackupUrls.size)
        playbackDeadlineRemainingSec(audioUrl, nowEpochMs)?.let { put("audioDeadlineSec", it) }
    }
    put("compatibilitySource", source.compatibilityFallback)
    put("accountLoggedIn", source.accountLoggedIn)
    put("realVip", source.realVip)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playbackFailureDiagnosticFields(
    error: Throwable,
    source: BiliApiClient.PlaybackSource,
    sourceAgeMs: Long,
    nowEpochMs: Long,
): Map<String, Any?> = buildMap {
    putAll(playbackSourceDiagnosticFields(source, nowEpochMs))
    if (sourceAgeMs >= 0L) put("sourceAgeMs", sourceAgeMs)
    val http = playbackHttpException(error)
    if (http != null) {
        put("failedCdn", playbackCdnFamily(http.dataSpec.uri.toString()))
        put("failedRoute", playbackRouteFingerprint(http.dataSpec.uri.toString()))
        putAll(playbackHttpDiagnosticFields(http.responseCode, http.headerFields, http.responseBody))
    }
}
