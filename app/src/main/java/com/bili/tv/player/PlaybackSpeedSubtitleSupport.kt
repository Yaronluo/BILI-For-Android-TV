package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliApiClient.SubtitleCue
import java.util.Locale

/**
 * B 站官方常规倍速档位（与网页/客户端一致）：严格 0.5x/0.75x/1.0x/1.25x/1.5x/2.0x，
 * 不包含 1.75x / 3.0x 等非常规档位。
 */
internal val OFFICIAL_PLAYBACK_SPEEDS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/** Official-style speed label with at least one decimal: 0.5x / 0.75x / 1.0x / 1.25x / 2.0x. */
internal fun officialPlaybackSpeedLabel(speed: Float): String {
    val text = String.format(Locale.ROOT, "%.2f", speed).trimEnd('0')
    val withOneDecimal = if (text.endsWith('.')) "${text}0" else text
    return "${withOneDecimal}x"
}

/**
 * 字幕自动开启的首条官方轨道选择：仅当用户已在设置页明确开启“字幕默认状态”
 * （[defaultEnabled]）时才返回官方首条轨道；程序默认关闭时即使存在官方轨道也返回 null——
 * 绝不自动开启，只保留轨道列表供本次播放手动开启。正文是否成功加载由调用方另行判断。
 */
internal fun subtitleAutoEnableTrack(
    tracks: List<BiliApiClient.SubtitleTrack>,
    defaultEnabled: Boolean,
): BiliApiClient.SubtitleTrack? = if (defaultEnabled) tracks.firstOrNull() else null

/**
 * The active subtitle cue at [positionMs]. Cues must be sorted by start time (as produced by
 * [BiliApiClient.parseSubtitleCues]); the rightmost start not after the position is located with
 * a binary search O(log n), then earlier starts that are still playing (their end is after the
 * position) defer to the EARLIEST active start — the official player keeps the older cue visible.
 * The interval is half-open [fromMs, toMs): exactly at toMs the cue is no longer shown.
 */
internal fun activeSubtitleCue(cues: List<SubtitleCue>, positionMs: Long): SubtitleCue? {
    if (cues.isEmpty()) return null
    var low = 0
    var high = cues.size - 1
    var candidate = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (cues[mid].fromMs <= positionMs) {
            candidate = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    if (candidate < 0) return null
    var best = candidate
    var index = candidate - 1
    while (index >= 0 && cues[index].toMs > positionMs) {
        best = index
        index--
    }
    val cue = cues[best]
    return cue.takeIf { positionMs < it.toMs }
}

/** Retry only variants of the initially selected language; never silently change language. */
internal fun subtitleSameLanguageTracks(
    tracks: List<BiliApiClient.SubtitleTrack>,
    initial: BiliApiClient.SubtitleTrack,
): List<BiliApiClient.SubtitleTrack> {
    fun language(track: BiliApiClient.SubtitleTrack): String =
        track.lan.lowercase(Locale.ROOT).removePrefix("ai-").substringBefore('-')
    val language = language(initial)
    return listOf(initial) + tracks.filter {
        it.id != initial.id && language.isNotBlank() && language(it) == language
    }
}
