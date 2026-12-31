package com.bili.tv.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.bili.tv.data.BiliApiClient

internal const val SEEK_RESET_THRESHOLD_MS = 750L
internal const val SKIP_NOTICE_LEAD_MS = 5_000L

// Preview scrubbing: a short press previews +/-10s immediately; the hold curve begins only at
// the FIRST repeat KeyDown and then moves the preview target continuously at ~30x/60x/120x
// elapsed-time tiers. Exactly one seek of the last rendered target is committed on release or
// inactivity (never extrapolated through dwell/stall), and the inactivity window sits well above
// the normal initial long-press repeat delay so ordinary holds are never cut short.
internal const val PREVIEW_SHORT_PRESS_MS = 10_000L
internal const val PREVIEW_TIER1_SPEED = 30L
internal const val PREVIEW_TIER2_SPEED = 60L
internal const val PREVIEW_TIER3_SPEED = 120L
internal const val PREVIEW_TIER1_UNTIL_MS = 1_000L
internal const val PREVIEW_TIER2_UNTIL_MS = 3_000L
internal const val PREVIEW_INACTIVITY_FALLBACK_MS = 2_500L

// Focused progress-bar (controls visible) preview: a short press previews +/-5s and the hold
// curve runs at 10x/20x/40x — clearly slower than the hidden-controls 30x/60x/120x curve so
// relative scrubbing next to the visible toolbar stays controllable.
internal const val BAR_SEEK_STEP_MS = 5_000L

// Fine positioning mode (progress bar focused + OK): a short press moves +/-1s and the hold
// curve runs at a very slow 2x/4x/8x so the user can land on an exact target.
internal const val FINE_SEEK_STEP_MS = 1_000L

// Lightweight play/pause feedback shown when OK toggles playback while controls are hidden: a
// centered play triangle / pause bars icon plus a thin bottom progress strip (current/total +
// thin bar) and a concise "↑/↓ 打开控制栏" hint — no toolbar buttons and no focus. Pause
// feedback holds PLAYBACK_FEEDBACK_PAUSED_HOLD_MS before fading out while the video stays
// paused; resume feedback fades after the shorter PLAYBACK_FEEDBACK_PLAYING_HOLD_MS. A repeated
// OK restarts the matching timer and cancels any stale hide.
internal const val PLAYBACK_FEEDBACK_PAUSED_HOLD_MS = 1_500L
internal const val PLAYBACK_FEEDBACK_PLAYING_HOLD_MS = 800L

/** Hold time before the lightweight feedback fades, by the playback state just toggled to. */
internal fun playbackFeedbackHoldMs(paused: Boolean): Long =
    if (paused) PLAYBACK_FEEDBACK_PAUSED_HOLD_MS else PLAYBACK_FEEDBACK_PLAYING_HOLD_MS

/**
 * Tiered held-distance curve, in video milliseconds per [elapsedMs] of hold: [tier1Speed]x for
 * the first second, [tier2Speed]x up to three seconds, then [tier3Speed]x. The caller adds the
 * short-press base on top of this curve.
 */
private fun tieredHoldDistanceMs(
    elapsedMs: Long,
    tier1Speed: Long,
    tier2Speed: Long,
    tier3Speed: Long,
): Long = when {
    elapsedMs <= 0L -> 0L
    elapsedMs <= PREVIEW_TIER1_UNTIL_MS -> elapsedMs * tier1Speed
    elapsedMs <= PREVIEW_TIER2_UNTIL_MS ->
        PREVIEW_TIER1_UNTIL_MS * tier1Speed +
            (elapsedMs - PREVIEW_TIER1_UNTIL_MS) * tier2Speed
    else ->
        PREVIEW_TIER1_UNTIL_MS * tier1Speed +
            (PREVIEW_TIER2_UNTIL_MS - PREVIEW_TIER1_UNTIL_MS) * tier2Speed +
            (elapsedMs - PREVIEW_TIER2_UNTIL_MS) * tier3Speed
}

/**
 * Pure held-distance curve for the hidden-controls preview, in video milliseconds per
 * [elapsedMs] of hold: 30x for the first second, 60x up to three seconds, then 120x. The caller
 * adds the 10s short-press base on top of this curve.
 */
internal fun previewHoldDistanceMs(elapsedMs: Long): Long =
    tieredHoldDistanceMs(elapsedMs, PREVIEW_TIER1_SPEED, PREVIEW_TIER2_SPEED, PREVIEW_TIER3_SPEED)

/**
 * Held-distance curve for the focused progress-bar (controls visible) preview: 10x/20x/40x —
 * three times slower than the hidden-controls curve, so the 5s short-press step stays precise.
 */
internal fun previewHoldDistanceMsSlow(elapsedMs: Long): Long =
    tieredHoldDistanceMs(elapsedMs, 10L, 20L, 40L)

/**
 * Held-distance curve for fine positioning: 2x/4x/8x, far slower than the bar curve, so holding
 * Left/Right nudges the 1s step only a little and the target can be placed exactly.
 */
internal fun previewHoldDistanceMsFine(elapsedMs: Long): Long =
    tieredHoldDistanceMs(elapsedMs, 2L, 4L, 8L)

/**
 * Shared preview-scrubbing controller for the hidden-controls direct Left/Right path, the
 * focused progress-bar path and fine positioning. The initial KeyDown renders a fixed
 * +/-[shortPressStepMs] preview; the FIRST actual repeat KeyDown explicitly activates the hold
 * curve via [activateHold], which anchors the elapsed hold time at that moment — never at the
 * initial KeyDown — so a normal short press that never repeats commits exactly
 * +/-[shortPressStepMs] regardless of ordinary key dwell before KeyUp. Once activated the
 * controller is purely time-based so held repeats move the preview target continuously even when
 * repeat events arrive irregularly, and no [androidx.media3.common.Player] seek happens during
 * the preview: the caller commits exactly one seek of the LAST RENDERED target via
 * [commitLastTarget] (never extrapolated through a stalled interval or KeyUp dwell).
 * [shouldAutoCommit] provides the safe inactivity fallback. The hold curve is injectable via
 * [holdDistanceMs] — the hidden path keeps the fast [previewHoldDistanceMs], the visible
 * progress bar uses the slower [previewHoldDistanceMsSlow] and fine positioning the very slow
 * [previewHoldDistanceMsFine].
 */
internal class PreviewSeekController(
    private val shortPressStepMs: Long = PREVIEW_SHORT_PRESS_MS,
    private val inactivityFallbackMs: Long = PREVIEW_INACTIVITY_FALLBACK_MS,
    private val holdDistanceMs: (Long) -> Long = ::previewHoldDistanceMs,
) {
    private var direction = 0
    private var startPositionMs = 0L
    private var holdStartEventTimeMs = Long.MIN_VALUE
    private var lastActivityEventTimeMs = Long.MIN_VALUE
    private var lastRenderedTargetMs = 0L

    val isActive: Boolean get() = direction != 0

    fun start(direction: Int, positionMs: Long, eventTimeMs: Long) {
        require(direction == -1 || direction == 1)
        this.direction = direction
        startPositionMs = positionMs.coerceAtLeast(0L)
        lastActivityEventTimeMs = eventTimeMs
        holdStartEventTimeMs = Long.MIN_VALUE
        lastRenderedTargetMs = 0L
    }

    /**
     * Explicit hold activation from the FIRST actual repeat KeyDown: anchors the tiered hold
     * curve at [eventTimeMs]. Later repeat events keep the same anchor (the curve stays purely
     * time-based from the first repeat) and only record activity for the inactivity fallback.
     */
    fun activateHold(eventTimeMs: Long) {
        if (!isActive) return
        if (holdStartEventTimeMs == Long.MIN_VALUE) {
            holdStartEventTimeMs = eventTimeMs
        }
        lastActivityEventTimeMs = eventTimeMs
    }

    /**
     * Preview target for the current press state at [eventTimeMs]: the fixed short-press base is
     * applied immediately; once [activateHold] fired, elapsed holding time since the hold anchor
     * adds the tiered distance, all clamped to [0, durationMs]. The rendered value is remembered
     * so [commitLastTarget] can commit exactly what the UI displayed. Also records the activity
     * timestamp for the inactivity fallback.
     */
    fun previewTargetMs(eventTimeMs: Long, durationMs: Long): Long {
        if (!isActive) return startPositionMs
        lastActivityEventTimeMs = eventTimeMs
        val distance = if (holdStartEventTimeMs != Long.MIN_VALUE) {
            val elapsed = (eventTimeMs - holdStartEventTimeMs).coerceAtLeast(0L)
            shortPressStepMs + holdDistanceMs(elapsed)
        } else {
            shortPressStepMs
        }
        lastRenderedTargetMs =
            (startPositionMs + direction * distance).coerceIn(0L, durationMs.coerceAtLeast(0L))
        return lastRenderedTargetMs
    }

    /**
     * Commits exactly the last rendered (displayed) preview target and resets the preview
     * (exactly one seek). Never recomputes/extrapolates, so a lost KeyUp or a stalled preview
     * cannot jump past what the UI showed.
     */
    fun commitLastTarget(): Long {
        val target = lastRenderedTargetMs
        reset()
        return target
    }

    /** Cancels the preview without committing. */
    fun reset() {
        direction = 0
        startPositionMs = 0L
        holdStartEventTimeMs = Long.MIN_VALUE
        lastActivityEventTimeMs = Long.MIN_VALUE
        lastRenderedTargetMs = 0L
    }

    /**
     * True once the preview has seen no activity for the fallback window. The window is far above
     * the normal initial long-press repeat delay, so a regular hold with its first repeat after
     * ~500ms is never mistaken for a stalled preview.
     */
    fun shouldAutoCommit(eventTimeMs: Long): Boolean =
        isActive && eventTimeMs - lastActivityEventTimeMs >= inactivityFallbackMs
}

internal class DoublePressDetector(
    private val windowMs: Long,
) {
    private var lastPressTimeMs = Long.MIN_VALUE

    internal fun registerPress(eventTimeMs: Long): Boolean {
        val elapsed = eventTimeMs - lastPressTimeMs
        val matched = elapsed in 0..windowMs
        lastPressTimeMs = if (matched) Long.MIN_VALUE else eventTimeMs
        return matched
    }

    internal fun reset() {
        lastPressTimeMs = Long.MIN_VALUE
    }
}

internal fun skipTriggerPositionMs(segment: BiliApiClient.PlaybackSkipSegment): Long =
    if (segment.startMs < SKIP_NOTICE_LEAD_MS && segment.endMs > SKIP_NOTICE_LEAD_MS) {
        SKIP_NOTICE_LEAD_MS
    } else {
        segment.startMs
    }

internal fun skipNoticeMessageAt(
    positionMs: Long,
    enabled: Boolean,
    segments: List<BiliApiClient.PlaybackSkipSegment>,
): String? {
    if (!enabled) return null
    val segment = segments.firstOrNull { item ->
        val triggerMs = skipTriggerPositionMs(item)
        val noticeStartMs = (triggerMs - SKIP_NOTICE_LEAD_MS).coerceAtLeast(0L)
        positionMs >= noticeStartMs && positionMs < triggerMs
    } ?: return null
    return when (segment.type) {
        BiliApiClient.PlaybackSkipType.OPENING -> "还有5s跳过片头"
        BiliApiClient.PlaybackSkipType.ENDING -> "还有5s跳过片尾"
    }
}

internal fun skipSegmentAt(
    positionMs: Long,
    enabled: Boolean,
    segments: List<BiliApiClient.PlaybackSkipSegment>,
): BiliApiClient.PlaybackSkipSegment? = if (enabled) {
    segments.firstOrNull { item ->
        positionMs >= skipTriggerPositionMs(item) && positionMs < item.endMs
    }
} else {
    null
}

internal fun Int.diagnosticPlayerState(): String = when (this) {
    Player.STATE_IDLE -> "idle"
    Player.STATE_BUFFERING -> "buffering"
    Player.STATE_READY -> "ready"
    Player.STATE_ENDED -> "ended"
    else -> "unknown_$this"
}

internal fun decoderFallbackQuality(
    qualities: List<BiliApiClient.PlaybackQuality>,
    currentQualityId: Int,
): BiliApiClient.PlaybackQuality? {
    val nextId = BiliApiClient.nextLowerPlaybackQualityId(
        currentQualityId = currentQualityId,
        availableQualityIds = qualities.map(BiliApiClient.PlaybackQuality::id),
    ) ?: return null
    return qualities.firstOrNull { it.id == nextId }
}

private data class VideoDecoderCapability(
    val mimeType: String,
    val videoCapabilities: MediaCodecInfo.VideoCapabilities,
)

/**
 * Snapshot of the TV's decoder and display capabilities used before creating ExoPlayer. Missing
 * vendor capability metadata is treated as unknown (fail open); an actual Media3 decoder error
 * still reaches the explicit quality ladder below.
 */
internal class PlaybackDeviceCapabilities private constructor(
    private val decoders: List<VideoDecoderCapability>,
    private val hdrTypes: Set<Int>?,
) {
    fun supports(representation: BiliApiClient.PlaybackRepresentation): Boolean {
        if (!supportsDynamicRange(representation.dynamicRange)) return false
        val mimeType = representation.videoCodec.mimeType() ?: return true
        val matchingDecoders = decoders.filter { it.mimeType == mimeType }
        if (matchingDecoders.isEmpty()) return true
        if (representation.width <= 0 || representation.height <= 0) return true

        return matchingDecoders.any { decoder ->
            runCatching {
                if (representation.frameRate > 0f) {
                    decoder.videoCapabilities.areSizeAndRateSupported(
                        representation.width,
                        representation.height,
                        representation.frameRate.toDouble(),
                    ) || decoder.videoCapabilities.areSizeAndRateSupported(
                        representation.height,
                        representation.width,
                        representation.frameRate.toDouble(),
                    )
                } else {
                    decoder.videoCapabilities.isSizeSupported(
                        representation.width,
                        representation.height,
                    ) || decoder.videoCapabilities.isSizeSupported(
                        representation.height,
                        representation.width,
                    )
                }
            }.getOrDefault(false)
        }
    }

    @android.annotation.SuppressLint("InlinedApi") // hdrTypes is populated only on API 24+ in detect().
    private fun supportsDynamicRange(range: BiliApiClient.PlaybackDynamicRange): Boolean {
        val supportedTypes = hdrTypes ?: return true
        return when (range) {
            BiliApiClient.PlaybackDynamicRange.SDR -> true
            BiliApiClient.PlaybackDynamicRange.HDR -> supportedTypes.any { type ->
                type != android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION
            }
            BiliApiClient.PlaybackDynamicRange.DOLBY_VISION ->
                android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in supportedTypes
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun detect(context: Context): PlaybackDeviceCapabilities {
            val decoders = runCatching {
                MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                    .asSequence()
                    .filterNot(MediaCodecInfo::isEncoder)
                    .flatMap { info ->
                        info.supportedTypes.asSequence().mapNotNull { type ->
                            val mimeType = type.lowercase()
                            if (mimeType !in SUPPORTED_VIDEO_MIME_TYPES) return@mapNotNull null
                            val videoCapabilities = runCatching {
                                info.getCapabilitiesForType(type).videoCapabilities
                            }.getOrNull() ?: return@mapNotNull null
                            VideoDecoderCapability(mimeType, videoCapabilities)
                        }
                    }
                    .toList()
            }.getOrDefault(emptyList())
            val hdrTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    val displayManager = context.getSystemService(DisplayManager::class.java)
                    displayManager?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
                        ?.hdrCapabilities
                        ?.supportedHdrTypes
                        ?.toSet()
                }.getOrNull()
            } else {
                null
            }
            return PlaybackDeviceCapabilities(decoders = decoders, hdrTypes = hdrTypes)
        }
    }
}

private val SUPPORTED_VIDEO_MIME_TYPES = setOf("video/avc", "video/hevc", "video/av01")

private fun com.bili.tv.data.VideoCodec.mimeType(): String? = when (this) {
    com.bili.tv.data.VideoCodec.AUTO -> null
    com.bili.tv.data.VideoCodec.AVC -> "video/avc"
    com.bili.tv.data.VideoCodec.HEVC -> "video/hevc"
    com.bili.tv.data.VideoCodec.AV1 -> "video/av01"
}

internal fun classifyPlaybackFailure(error: PlaybackException): PlaybackFailureKind {
    rendererFailureKind(error)?.let { return it }
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    val causes = generateSequence<Throwable>(error) { it.cause }.takeWhile { seen.add(it) }.take(9).toList()
    val causeText = causes.asSequence()
        .joinToString(separator = "\n") { throwable ->
            throwable::class.java.name + " " + throwable.stackTrace.take(12).joinToString { it.className }
        }
    return when {
        causeText.contains("MediaCodecAudioRenderer", ignoreCase = true) ||
            causeText.contains("AudioRenderer", ignoreCase = true) -> PlaybackFailureKind.AUDIO_DECODER

        causeText.contains("MediaCodecVideoRenderer", ignoreCase = true) ||
            causeText.contains("VideoRenderer", ignoreCase = true) -> PlaybackFailureKind.VIDEO_DECODER

        error.errorCodeName.startsWith("ERROR_CODE_IO_", ignoreCase = true) ||
            causeText.contains("HttpDataSource", ignoreCase = true) ||
            causeText.contains("SocketTimeoutException", ignoreCase = true) ||
            causeText.contains("UnknownHostException", ignoreCase = true) ||
            causeText.contains("ConnectException", ignoreCase = true) -> PlaybackFailureKind.NETWORK

        error.errorCode in 3000..3999 -> PlaybackFailureKind.SOURCE
        error.errorCode in 5000..5999 -> PlaybackFailureKind.AUDIO_DECODER
        error.errorCodeName.contains("DECOD", ignoreCase = true) -> PlaybackFailureKind.VIDEO_DECODER
        else -> PlaybackFailureKind.OTHER
    }
}

internal enum class PlaybackFailureKind {
    AUDIO_DECODER,
    VIDEO_DECODER,
    NETWORK,
    SOURCE,
    OTHER,
}

internal data class PlaybackFailureMessage(
    val title: String,
    val hint: String,
)

internal fun playbackFailureMessage(
    kind: PlaybackFailureKind,
    errorCodeName: String,
): PlaybackFailureMessage = when (kind) {
    PlaybackFailureKind.AUDIO_DECODER -> PlaybackFailureMessage(
        title = "电视音频解码器异常",
        hint = "请退出播放器后重试；若仍无法播放，请重启电视。",
    )

    PlaybackFailureKind.VIDEO_DECODER -> PlaybackFailureMessage(
        title = "电视无法解码当前视频",
        hint = "已尝试兼容模式和较低清晰度，请稍后重试。",
    )

    PlaybackFailureKind.NETWORK -> PlaybackFailureMessage(
        title = "视频加载失败",
        hint = "线路恢复未成功，请重试或稍后再播放。",
    )

    PlaybackFailureKind.SOURCE -> PlaybackFailureMessage(
        title = "当前媒体无法解析",
        hint = "已尝试重新获取片源，请重试或选择其他视频。",
    )

    PlaybackFailureKind.OTHER -> PlaybackFailureMessage(
        title = "播放失败：$errorCodeName",
        hint = "请重新播放；若问题持续出现，可退出视频后重试。",
    )
}

/**
 * Returns true only when Android explicitly reports no active internet-capable network.
 * Intentionally avoids NET_CAPABILITY_VALIDATED because TVs behind domestic networks often lack
 * captive-portal validation while still having full Bilibili connectivity. Fails open on errors.
 */
internal fun isDeviceDefinitelyOffline(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        ?: return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val active = cm.activeNetwork ?: return true
        val capabilities = cm.getNetworkCapabilities(active) ?: return true
        !capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } else {
        @Suppress("DEPRECATION")
        cm.activeNetworkInfo?.isConnected != true
    }
}.getOrDefault(false)
