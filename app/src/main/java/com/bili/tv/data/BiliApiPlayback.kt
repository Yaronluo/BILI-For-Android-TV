package com.bili.tv.data

import com.bili.tv.model.VideoItem
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import com.bili.tv.data.BiliApiClient.PlaybackDynamicRange
import com.bili.tv.data.BiliApiClient.PlaybackQuality
import com.bili.tv.data.BiliApiClient.PlaybackRepresentation
import com.bili.tv.data.BiliApiClient.PlaybackSkipSegment
import com.bili.tv.data.BiliApiClient.PlaybackSkipType


/**
 * Builds the part playlist from the view payload's "pages" array. The [base] entry is the
 * already-parsed archive detail; when the payload carries no usable pages the single-part
 * playlist is the detail entry itself. Shared by [resolveArchive] and [playerPlaylist] so
 * both consumers see byte-identical part entries from one fetch.
 */
internal fun BiliApiClient.archivePlaylist(data: JSONObject, base: VideoItem, bvid: String): List<VideoItem> {
    val pages = data.optJSONArray("pages")?.objects().orEmpty()
    return pages.mapIndexedNotNull { index, page ->
        val cid = page.optLong("cid")
        if (cid <= 0) return@mapIndexedNotNull null
        val part = cleanText(page.optString("part"))
        val pageNumber = page.optInt("page", index + 1)
        val durationSeconds = page.optLong("duration").coerceAtLeast(0)
        base.copy(
            id = "$bvid-p$pageNumber",
            title = if (pages.size > 1 && part.isNotBlank()) "${base.title} · $part" else base.title,
            archiveTitle = base.title,
            partTitle = if (pages.size > 1) part else "",
            partNumber = if (pages.size > 1) pageNumber else 0,
            duration = if (durationSeconds > 0) formatDuration(durationSeconds) else base.duration,
            cid = cid,
            durationSeconds = durationSeconds,
        )
    }.ifEmpty { listOf(base) }
}

internal fun BiliApiClient.audioTrackPriority(
    item: JSONObject,
    mode: AudioTrackMode,
    videoQualityId: Int,
): Int {
    val codec = item.optString("codecs").lowercase(Locale.ROOT)
    val mimeType = item.optString("mimeType", item.optString("mime_type")).lowercase(Locale.ROOT)
    val isAac = codec.startsWith("mp4a") || mimeType.contains("mp4a") || mimeType == "audio/mp4"
    val isFlac = codec.contains("flac") || mimeType.contains("flac")
    val isDolby = codec.contains("ec-3") || codec.contains("eac3") || mimeType.contains("eac3")
    return when (mode) {
        AudioTrackMode.COMPATIBLE -> when {
            isAac -> 0
            isFlac -> 1
            isDolby -> 2
            else -> 3
        }

        AudioTrackMode.AUTO -> when {
            videoQualityId == 126 && isDolby -> 0
            isAac -> 1
            isFlac -> 2
            isDolby -> 3
            else -> 4
        }

        AudioTrackMode.HIGH_QUALITY -> when {
            isFlac -> 0
            isAac -> 1
            isDolby -> 2
            else -> 3
        }
    }
}

internal fun VideoItem.isReportablePlaybackTarget(): Boolean =
    aid > 0L || bvid.isNotBlank() || epId > 0L || seasonId > 0L

internal fun BiliApiClient.mediaObjects(value: Any?): List<JSONObject> = when (value) {
    is JSONArray -> value.objects()
    is JSONObject -> listOf(value)
    else -> emptyList()
}

/**
 * Ranks playback media URLs so official commercial UPOS CDNs are tried before third-party/other
 * CDNs and PCDN/MCDN edge nodes (such as `*.mcdn.bilivideo.*`, `*.edge.mountaintoys.cn`,
 * `*.szbdyd.com`, or `os=mcdn`). Deprioritized URLs stay at the tail as last-resort fallbacks.
 */
internal fun playbackMediaCdnTier(rawUrl: String): Int {
    val parsed = rawUrl.toHttpUrlOrNull() ?: return 3
    val host = parsed.host.lowercase(Locale.ROOT)
    val osParam = parsed.queryParameter("os")?.lowercase(Locale.ROOT)
    val isBiliVideoHost = host.endsWith(".bilivideo.com") || host.endsWith(".bilivideo.cn")
    val isPcdnOrMcdn = osParam == "mcdn" ||
        host.contains("mcdn") ||
        host == "mountaintoys.cn" || host.endsWith(".mountaintoys.cn") ||
        host == "szbdyd.com" || host.endsWith(".szbdyd.com") ||
        (isBiliVideoHost && parsed.port !in listOf(80, 443))
    return when {
        isPcdnOrMcdn -> 2
        isBiliVideoHost -> 0
        else -> 1
    }
}

internal fun prioritizePlaybackUrls(urls: List<String>): List<String> =
    urls.filter(String::isNotBlank)
        .distinct()
        .sortedBy(::playbackMediaCdnTier)

internal fun BiliApiClient.mediaUrls(media: JSONObject): List<String> = prioritizePlaybackUrls(
    buildList {
        media.optString("baseUrl", media.optString("base_url", media.optString("url")))
            .takeIf(String::isNotBlank)
            ?.let(::add)
        val backups = media.optJSONArray("backupUrl") ?: media.optJSONArray("backup_url")
        if (backups != null) {
            for (index in 0 until backups.length()) {
                backups.optString(index).takeIf(String::isNotBlank)?.let(::add)
            }
        }
    },
)

internal fun BiliApiClient.trackSignature(item: JSONObject): String =
    "dash:${item.optInt("id")}:${item.optString("codecs").trim().lowercase(Locale.ROOT)}"

internal fun BiliApiClient.parseRepresentationFrameRate(item: JSONObject): Float {
    val raw = item.optString("frameRate", item.optString("frame_rate")).trim()
    if (raw.isBlank()) return item.optDouble("frame_rate", 0.0).toFloat().coerceAtLeast(0f)
    val parts = raw.split('/', limit = 2)
    return if (parts.size == 2) {
        val numerator = parts[0].toFloatOrNull() ?: return 0f
        val denominator = parts[1].toFloatOrNull() ?: return 0f
        if (denominator > 0f) (numerator / denominator).coerceAtLeast(0f) else 0f
    } else {
        raw.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
    }
}

internal fun BiliApiClient.playbackQualities(
    payload: JSONObject,
    representations: List<JSONObject>,
    actualQualityId: Int,
): List<PlaybackQuality> {
    val formats = payload.optJSONArray("support_formats")?.objects().orEmpty()
    val formatById = formats.associateBy { it.optInt("quality") }
    val acceptedIds = payload.optJSONArray("accept_quality")
    val acceptedDescriptions = payload.optJSONArray("accept_description")
    val descriptions = buildMap {
        if (acceptedIds != null) {
            for (index in 0 until acceptedIds.length()) {
                val id = acceptedIds.optInt(index)
                val label = acceptedDescriptions?.optString(index).orEmpty()
                if (id > 0 && label.isNotBlank()) put(id, label)
            }
        }
    }
    val ids = buildSet {
        descriptions.keys.filterTo(this) { it > 0 }
        formats.mapTo(this) { it.optInt("quality") }
        representations.mapTo(this) { it.optInt("id") }
        if (actualQualityId > 0) add(actualQualityId)
    }
    return ids.filter { it > 0 }
        .map { id ->
            val format = formatById[id]
            val label = format?.optString("new_description")
                ?.takeIf(String::isNotBlank)
                ?: format?.optString("description")?.takeIf(String::isNotBlank)
                ?: descriptions[id]
                ?: playbackQualityLabel(id)
            val detail = listOfNotNull(
                format?.optString("display_desc")?.takeIf { it.isNotBlank() && it !in label },
                format?.optString("superscript")?.takeIf(String::isNotBlank),
            ).distinct().joinToString(" · ")
            PlaybackQuality(id = id, label = label, detail = detail)
        }
        .sortedByDescending { it.id }
}

internal fun BiliApiClient.playbackQualityLabel(id: Int): String = when (id) {
    127 -> "8K 超高清"
    126 -> "杜比视界"
    125 -> "HDR 真彩"
    120 -> "4K 超清"
    116 -> "1080P 60帧"
    112 -> "1080P 高码率"
    80 -> "1080P 高清"
    74 -> "720P 60帧"
    64 -> "720P 高清"
    32 -> "480P 清晰"
    16 -> "360P 流畅"
    6 -> "240P 极速"
    else -> "画质 $id"
}

internal fun BiliApiClient.playbackRepresentation(item: JSONObject): PlaybackRepresentation {
    val codecString = item.optString("codecs").trim()
    val qualityId = item.optInt("id")
    val dynamicRange = when {
        qualityId == 126 || codecString.startsWith("dvh", ignoreCase = true) ||
            codecString.startsWith("dvhe", ignoreCase = true) ->
            PlaybackDynamicRange.DOLBY_VISION
        qualityId == 125 -> PlaybackDynamicRange.HDR
        else -> PlaybackDynamicRange.SDR
    }
    return PlaybackRepresentation(
        videoCodec = representationVideoCodec(item),
        width = item.optInt("width").coerceAtLeast(0),
        height = item.optInt("height").coerceAtLeast(0),
        frameRate = parseRepresentationFrameRate(item),
        dynamicRange = dynamicRange,
    )
}

internal fun BiliApiClient.playbackSkipSegments(payload: JSONObject): List<PlaybackSkipSegment> =
    payload.optJSONArray("clip_info_list")
        ?.objects()
        .orEmpty()
        .mapNotNull { clip ->
            val type = when (clip.optString("clipType", clip.optString("clip_type"))) {
                "CLIP_TYPE_OP" -> PlaybackSkipType.OPENING
                "CLIP_TYPE_ED" -> PlaybackSkipType.ENDING
                else -> return@mapNotNull null
            }
            val startMs = (clip.optDouble("start", -1.0) * 1_000.0).toLong()
            val endMs = (clip.optDouble("end", -1.0) * 1_000.0).toLong()
            if (startMs < 0L || endMs <= startMs) return@mapNotNull null
            PlaybackSkipSegment(
                startMs = startMs,
                endMs = endMs,
                type = type,
            )
        }
        .sortedBy(PlaybackSkipSegment::startMs)

internal fun BiliApiClient.representationKey(item: JSONObject): String = buildString {
    append(item.optInt("id"))
    append(':')
    append(item.optString("codecs"))
    append(':')
    append(item.optLong("bandwidth"))
}

internal fun BiliApiClient.representationVideoCodec(item: JSONObject): VideoCodec {
    val codec = item.optString("codecs").lowercase(Locale.ROOT)
    return when {
        codec.startsWith("avc") -> VideoCodec.AVC
        codec.startsWith("hev") || codec.startsWith("hvc") ||
            codec.startsWith("dvh") || codec.startsWith("dvhe") -> VideoCodec.HEVC
        codec.startsWith("av01") -> VideoCodec.AV1
        else -> VideoCodec.AUTO
    }
}

internal fun BiliApiClient.selectVideoRepresentation(
    representations: List<JSONObject>,
    requestedQuality: Int,
    advertisedQuality: Int,
    requestedCodec: VideoCodec,
    representationSupported: ((PlaybackRepresentation) -> Boolean)?,
): JSONObject? {
    if (representations.isEmpty()) return null
    val selectedQuality = selectPlaybackQualityId(
        availableQualityIds = representations.map { it.optInt("id") },
        requestedQuality = requestedQuality,
        advertisedQuality = advertisedQuality,
    ) ?: return null
    val preferred = representations
        .filter { it.optInt("id") == selectedQuality }
        .minByOrNull { videoCodecPriority(it, selectedQuality, requestedCodec) }
        ?: return null
    if (representationSupported == null) return preferred

    fun supportedRepresentation(item: JSONObject): Boolean =
        representationSupported(playbackRepresentation(item))

    val supportedAtRequestedQuality = representations
        .filter { it.optInt("id") == selectedQuality }
        .filter(::supportedRepresentation)
        .minByOrNull { videoCodecPriority(it, selectedQuality, requestedCodec) }
    if (supportedAtRequestedQuality != null) return supportedAtRequestedQuality

    var fallbackQuality = selectedQuality
    val triedQualityIds = mutableSetOf(selectedQuality)
    while (true) {
        fallbackQuality = nextLowerPlaybackQualityId(
            currentQualityId = fallbackQuality,
            availableQualityIds = representations.map { it.optInt("id") },
        ) ?: break
        if (!triedQualityIds.add(fallbackQuality)) break
        val supportedFallback = representations
            .filter { it.optInt("id") == fallbackQuality }
            .filter(::supportedRepresentation)
            .minByOrNull { videoCodecPriority(it, fallbackQuality, requestedCodec) }
        if (supportedFallback != null) return supportedFallback
    }

    // If the vendor reports incomplete codec capabilities, keep the old candidate and let
    // Media3 be the final decoder oracle; the runtime decoder-error fallback remains active.
    return preferred
}

internal fun BiliApiClient.videoCodecPriority(
    representation: JSONObject,
    quality: Int,
    requestedCodec: VideoCodec,
): Int {
    val codec = representation.optString("codecs").lowercase(Locale.ROOT)
    val automaticPriority = when (quality) {
        126 -> when {
            codec.startsWith("dvh") || codec.startsWith("dvhe") -> 0
            codec.startsWith("hev") || codec.startsWith("hvc") -> 1
            else -> 2
        }

        125 -> when {
            codec.startsWith("hev") || codec.startsWith("hvc") -> 0
            codec.startsWith("av01") -> 1
            else -> 2
        }

        else -> when {
            codec.startsWith("avc") -> 0
            codec.startsWith("hev") || codec.startsWith("hvc") -> 1
            codec.startsWith("av01") -> 2
            else -> 3
        }
    }
    if (requestedCodec == VideoCodec.AUTO) return automaticPriority
    val matchesPreference = when (requestedCodec) {
        VideoCodec.AUTO -> true
        VideoCodec.AVC -> codec.startsWith("avc")
        VideoCodec.HEVC -> codec.startsWith("hev") || codec.startsWith("hvc") ||
            codec.startsWith("dvh") || codec.startsWith("dvhe")
        VideoCodec.AV1 -> codec.startsWith("av01")
    }
    return if (matchesPreference) automaticPriority else 100 + automaticPriority
}
