package com.bili.tv.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.playbackMediaCdnTier
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class PreferredPlaybackUrls(val primary: String?, val backups: List<String>)

/** Keep certificate checks intact and explain persistent transport failures without raw messages. */
internal fun playbackNetworkFailureHint(error: Throwable): String {
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    val causes = generateSequence(error) { it.cause }.takeWhile { seen.add(it) }.take(16).toList()
    val http = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
    return when {
        http == 403 -> "播放线路拒绝了请求（HTTP 403），请重试获取地址，或检查账号权限。"
        http == 503 -> "播放服务暂时不可用（HTTP 503），请稍后重试。"
        http == 504 -> "播放线路响应超时（HTTP 504），请稍后重试或更换网络。"
        http == 567 -> "播放线路返回异常响应（HTTP 567），请稍后重试或更换网络。"
        causes.any { it is java.security.cert.CertificateException || it is javax.net.ssl.SSLPeerUnverifiedException } ->
            "无法验证播放线路的安全证书，请检查设备日期和时间，或稍后重试。"
        causes.any { it is javax.net.ssl.SSLException } ->
            "播放线路的安全连接失败，请检查网络，或稍后重试。"
        causes.any { it is java.net.UnknownHostException || it.javaClass.name == "android.system.GaiException" } ->
            "无法解析播放线路，请检查设备网络和 DNS 后重试。"
        causes.any {
            it is java.net.SocketTimeoutException || it is java.util.concurrent.TimeoutException ||
                it is java.net.ConnectException || it.javaClass.name == "android.system.ErrnoException"
        } -> "播放线路连接失败或超时，请检查设备网络后重试。"
        causes.any { it is java.net.SocketException } ->
            "播放线路连接中断，请检查网络后重试或更换网络。"
        else -> "自动恢复未成功，请按重试重新获取播放地址。"
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun shouldTryCompatibilityPlayback(
    error: Throwable,
    source: BiliApiClient.PlaybackSource,
): Boolean {
    if (source.audioUrl == null) return false
    if (isCompatibilityPlaybackHttpStatus(playbackHttpStatus(error))) return true
    // A truncated or undecodable DASH segment is the same exhausted route as an HTTP rejection.
    return isTruncatedOrMalformedPlayback(error)
}

/**
 * A container the extractor cannot read, or a media body cut off mid-response.
 * DNS, certificate and connect timeouts are the device's network, not a bad segment.
 */
internal fun isTruncatedOrMalformedPlayback(error: Throwable): Boolean {
    val causes = playbackCauses(error)
    if (causes.any { it.isTransportFailure() }) return false
    val code = causes.filterIsInstance<PlaybackException>().firstOrNull()?.errorCode
    if (code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
        code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
        code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
    ) return true
    return causes.any {
        it.isNamed("EOFException") || it.isNamed("ProtocolException") ||
            it.isNamed("StreamResetException") || it.isNamed("ParserException")
    }
}

private fun playbackCauses(error: Throwable): List<Throwable> {
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    return generateSequence(error) { it.cause }.takeWhile { seen.add(it) }.take(16).toList()
}

private fun Throwable.isNamed(suffix: String): Boolean {
    val name = javaClass.name
    return name == suffix || name.endsWith(".$suffix") || name.endsWith("$$suffix")
}

private fun Throwable.isTransportFailure(): Boolean =
    this is java.net.UnknownHostException ||
        javaClass.name == "android.system.GaiException" ||
        this is java.security.cert.CertificateException ||
        this is javax.net.ssl.SSLException ||
        this is java.net.SocketTimeoutException ||
        this is java.util.concurrent.TimeoutException ||
        this is java.net.ConnectException

internal fun isCompatibilityPlaybackHttpStatus(status: Int?): Boolean =
    status == 403 || status == 503 || status == 504 || status == 567

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun compatibilityPlaybackFailureHint(error: Throwable): String {
    val status = playbackHttpStatus(error)
    if (status == null && isTruncatedOrMalformedPlayback(error)) {
        return "视频数据不完整，备用线路和兼容播放也都失败。请稍后重试或更换网络。"
    }
    return when (status) {
        403 -> "备用线路和兼容播放都被拒绝（HTTP 403）。请确认账号可正常播放，或更换网络后重试。"
        567 -> "备用线路和兼容播放都返回异常（HTTP 567）。可能是线路限流、运营商/代理拦截或地区限制，请更换网络后重试。"
        503, 504 -> "备用线路和兼容播放都暂时不可用（HTTP $status），请稍后重试。"
        else -> "备用线路和兼容播放均未成功，请稍后重试或更换网络。"
    }
}

private fun playbackUrlHost(url: String): String? = url.toHttpUrlOrNull()?.host

private fun BiliApiClient.PlaybackSource.withVideoRoute(nextUrl: String): BiliApiClient.PlaybackSource {
    val route = videoRoutes.firstOrNull { it.url == nextUrl }
    return copy(url = nextUrl, videoMimeType = route?.mimeType ?: videoMimeType,
        quality = route?.quality ?: quality)
}

/** Try a different transport first when a live playlist keeps advancing past the player. */
internal fun BiliApiClient.PlaybackSource.alternateLiveWindowRoute(
    failedUrls: Set<String>,
): BiliApiClient.PlaybackSource? {
    val currentHost = playbackUrlHost(url)
    val available = videoRoutes.filter { it.url in videoBackupUrls && it.url !in failedUrls }
    val alternate = available.firstOrNull { it.mimeType != videoMimeType }
        ?: available.firstOrNull { playbackUrlHost(it.url) != currentHost }
        ?: return null
    return withVideoRoute(alternate.url).copy(
        videoBackupUrls = videoBackupUrls.filterNot { it == alternate.url || it in failedUrls },
    )
}

/** A second compatible attempt must reach a different host from the stalled one. */
internal fun BiliApiClient.PlaybackSource.compatibilityRouteAwayFrom(
    stalledUrl: String,
    failedUrls: Set<String>,
): BiliApiClient.PlaybackSource? {
    val stalledHost = playbackUrlHost(stalledUrl) ?: return null
    val routes = (listOf(url) + videoBackupUrls).filter { candidate ->
        candidate !in failedUrls && playbackUrlHost(candidate)?.let { it != stalledHost } == true
    }
    val alternate = routes.firstOrNull() ?: return null
    return withVideoRoute(alternate).copy(videoBackupUrls = routes.drop(1))
}

/** A failed request is not evidence that every URL on that CDN host is broken. */
internal fun preferHealthyPlaybackUrls(
    primary: String?,
    backups: List<String>,
    failedUrls: Set<String>,
): PreferredPlaybackUrls {
    val candidates = (listOfNotNull(primary) + backups).filter(String::isNotBlank).distinct()
    val healthy = candidates.filterNot { it in failedUrls }
    val preferred = healthy.ifEmpty { candidates }
    return PreferredPlaybackUrls(preferred.firstOrNull(), preferred.drop(1))
}

internal fun BiliApiClient.PlaybackSource.avoidingFailedPlaybackUrls(
    failedUrls: Set<String>,
): BiliApiClient.PlaybackSource {
    if (failedUrls.isEmpty()) return this
    val video = preferHealthyPlaybackUrls(url, videoBackupUrls, failedUrls)
    val audio = preferHealthyPlaybackUrls(audioUrl, audioBackupUrls, failedUrls)
    return withVideoRoute(video.primary ?: url).copy(videoBackupUrls = video.backups,
        audioUrl = audio.primary, audioBackupUrls = audio.backups)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playbackFailureUrls(
    error: PlaybackException,
    source: BiliApiClient.PlaybackSource,
    resolveTrackPrimaryUrl: ((String) -> String?)? = null,
): Set<String> {
    var cause: Throwable? = error
    var remaining = 16
    while (remaining > 0) {
        val current = cause ?: break
        remaining--
        if (current is HttpDataSource.HttpDataSourceException) {
            val request = current.dataSpec.uri.toString()
            resolveTrackPrimaryUrl?.invoke(request)?.let { primary ->
                return setOf(primary, request)
            }
            return when {
                request == source.url || request in source.videoBackupUrls ->
                    setOf(source.url, request)
                source.audioUrl != null &&
                    (request == source.audioUrl || request in source.audioBackupUrls) ->
                    setOf(source.audioUrl, request)
                // A multiplexed HLS source can fail while loading a segment, not the manifest.
                source.audioUrl == null -> setOf(source.url)
                // Never guess which of two independent tracks failed. Refresh instead.
                else -> emptySet()
            }
        }
        cause = current.cause?.takeIf { it !== current }
    }
    // Invalid NAL and a truncated container often have no HTTP request URI. The video
    // representation is the one the extractor rejected, so its backup can be tried.
    if (isTruncatedOrMalformedPlayback(error) && source.url.isNotBlank()) return setOf(source.url)
    return emptySet()
}

/** Switch only failed tracks, and never return a source still containing a known failed track. */
internal fun BiliApiClient.PlaybackSource.backupAfterFailure(
    failedNow: Set<String>,
    previouslyFailed: Set<String>,
    preferDifferentHost: Boolean = false,
): BiliApiClient.PlaybackSource? {
    if (failedNow.isEmpty()) return null
    val blocked = previouslyFailed + failedNow
    val blockedHosts = blocked.mapNotNull(::playbackUrlHost).toSet()
    fun next(current: String?, backups: List<String>): String? = when {
        current == null -> null
        current !in failedNow -> current
        else -> {
            val usable = backups
                .filter { it.isNotBlank() && it !in blocked }
                .sortedBy(::playbackMediaCdnTier)
            // A 403/567 or stall often belongs to the CDN host, not to one signed URL. Prefer a
            // healthier CDN tier and a different host when one exists, while keeping same-host
            // backups as a fallback and never hard-excluding a host from an explicit fresh attempt.
            if (preferDifferentHost) {
                usable.firstOrNull { backup ->
                    playbackUrlHost(backup)?.let { it !in blockedHosts } == true
                } ?: usable.firstOrNull()
            } else {
                usable.firstOrNull()
            }
        }
    }
    val nextVideo = next(url, videoBackupUrls) ?: return null
    val nextAudio = next(audioUrl, audioBackupUrls)
    if (audioUrl != null && nextAudio == null) return null
    if (nextVideo == url && nextAudio == audioUrl) return null
    return withVideoRoute(nextVideo).copy(
        audioUrl = nextAudio,
        videoBackupUrls = if (nextVideo == url) videoBackupUrls
            else videoBackupUrls.filterNot { it == nextVideo || it in blocked },
        audioBackupUrls = if (nextAudio == audioUrl) audioBackupUrls
            else audioBackupUrls.filterNot { it == nextAudio || it in blocked },
    )
}
