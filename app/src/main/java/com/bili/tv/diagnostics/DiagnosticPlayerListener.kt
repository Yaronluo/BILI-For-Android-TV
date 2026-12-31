package com.bili.tv.diagnostics

import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class DiagnosticPlayerListener(private val player: Player, private val video: String, private val requestedQuality: Int,
    private val recoveryEvidence: com.bili.tv.telemetry.PlaybackRecoveryEvidence = com.bili.tv.telemetry.PlaybackRecoveryEvidence(),
    private val live: Boolean = false,
    private val sharedQuality: com.bili.tv.telemetry.PlaybackQuality? = null,
    private val isNetworkOffline: () -> Boolean = { false }) : AnalyticsListener {
    val playbackId = java.util.UUID.randomUUID().toString()
    private val origin = DiagnosticTrace.fields()
    private val started = SystemClock.elapsedRealtime()
    private data class CapturedPlaybackError(
        val info: com.bili.tv.telemetry.PlaybackErrorInfo,
        val playbackId: String,
        val elapsedMs: Long,
        val state: Int,
        val playWhenReady: Boolean,
        val firstFrame: Boolean,
        val evidence: com.bili.tv.telemetry.PlaybackTechnicalEvidence,
        val occurredAt: Long,
    )
    private val quality = (sharedQuality ?: com.bili.tv.telemetry.PlaybackQuality(started)).also {
        if (sharedQuality != null) it.resumeEngine(started)
    }
    private fun updateQuality() = quality.state(SystemClock.elapsedRealtime(), player.isPlaying,
        player.playbackState == Player.STATE_BUFFERING && player.playWhenReady,
        player.playWhenReady && player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            (player.playbackState == Player.STATE_BUFFERING || player.playbackState == Player.STATE_READY))
    private var previousState = player.playbackState
    private var videoMime: String? = null
    private var audioMime: String? = null
    private val handler = android.os.Handler(player.applicationLooper)
    private val expireEvidence = Runnable { recoveryEvidence.expire(SystemClock.elapsedRealtime()) }
    private val confirmResumed = Runnable { if (player.isPlaying) recoveryEvidence.resumed() }
    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
        updateQuality()
        handler.removeCallbacks(confirmResumed)
        if (isPlaying) handler.postDelayed(confirmResumed, 1_000)
    }
    override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) { updateQuality() }
    private fun captureError(error: Throwable, code: Int, now: Long): CapturedPlaybackError {
        val httpStatus = com.bili.tv.player.playbackHttpStatus(error) ?: 0
        val info = com.bili.tv.telemetry.PlaybackErrorInfo.from(code, error, httpStatus)
        val state = player.playbackState
        val ready = player.playWhenReady
        val hadFrame = firstFrame
        val occurredAt = System.currentTimeMillis()
        var timeout = 0
        var root: Throwable? = error
        repeat(9) {
            val next = root
            if (next is androidx.media3.exoplayer.ExoTimeoutException) timeout = next.timeoutOperation.coerceIn(0, 4)
            root = next?.cause?.takeIf { it !== next }
        }
        val exo = error as? androidx.media3.exoplayer.ExoPlaybackException
        val rendererMime = exo?.rendererFormat?.sampleMimeType
        val renderer = when {
            rendererMime?.startsWith("audio/") == true || exo?.rendererName?.contains("audio", ignoreCase = true) == true -> "audio"
            rendererMime?.startsWith("video/") == true || exo?.rendererName?.contains("video", ignoreCase = true) == true -> "video"
            else -> "unknown"
        }
        val evidence = com.bili.tv.telemetry.PlaybackTechnicalEvidence(
            com.bili.tv.BuildConfig.DIAGNOSTIC_BUILD_ID,
            previousState, renderer, com.bili.tv.telemetry.PlaybackTechnicalEvidence.mime(videoMime),
            com.bili.tv.telemetry.PlaybackTechnicalEvidence.mime(audioMime), timeout, live,
            recovery = "unconfirmed",
        )
        return CapturedPlaybackError(info, playbackId, now - started, state, ready, hadFrame, evidence, occurredAt)
    }
    private fun submitCaptured(captured: CapturedPlaybackError, commitAt: Long) {
        if (com.bili.tv.telemetry.shouldSuppressOfflinePlaybackError(captured.info, isNetworkOffline())) {
            emit("offline_terminal_failure_suppressed", mapOf("errorCode" to captured.info.code))
            return
        }
        quality.failure()
        if (!recoveryEvidence.claimError(captured.info.code, captured.info.exception, commitAt, captured.info.httpStatus)) return
        com.bili.tv.telemetry.Telemetry.playbackError(
            captured.info, captured.playbackId, captured.elapsedMs,
            captured.state, captured.playWhenReady, captured.firstFrame,
            captured.evidence, captured.occurredAt,
        )
        emit("terminal_playback_failure", mapOf("errorCode" to captured.info.code, "httpStatus" to captured.info.httpStatus))
    }
    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: androidx.media3.common.PlaybackException) {
        handler.removeCallbacks(confirmResumed)
        updateQuality()
        val now = SystemClock.elapsedRealtime()
        val captured = captureError(error, error.errorCode, now)
        recoveryEvidence.stage(now) { commitAt -> submitCaptured(captured, commitAt) }
        handler.removeCallbacks(expireEvidence)
        handler.postDelayed(expireEvidence, com.bili.tv.telemetry.PlaybackRecoveryEvidence.CANDIDATE_WINDOW_MS)
    }
    /** Record a user-visible terminal playback failure after automatic recovery gives up. */
    fun reportTerminalFailure(
        error: Throwable? = null,
        fallbackCode: Int = androidx.media3.common.PlaybackException.ERROR_CODE_UNSPECIFIED,
    ) {
        handler.removeCallbacks(confirmResumed)
        handler.removeCallbacks(expireEvidence)
        val now = SystemClock.elapsedRealtime()
        if (recoveryEvidence.commitTerminalFailure(now)) return
        val fallback = error
        if (fallback == null) {
            quality.failure()
            return
        }
        val code = (fallback as? androidx.media3.common.PlaybackException)?.errorCode ?: fallbackCode
        submitCaptured(captureError(fallback, code, now), now)
    }
    private var bufferAt = 0L
    private var bufferCount = 0
    private var bufferTotalMs = 0L
    private var bufferMaxMs = 0L
    private var firstFrame = false
    private var counters: DecoderCounters? = null
    private var seekAt = 0L
    private fun emit(name: String, fields: Map<String, Any?> = emptyMap()) = DiagnosticLogger.event("player", name,
        origin + fields + mapOf("playbackInstance" to playbackId, "engineId" to System.identityHashCode(player), "videoId" to video))
    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        if (state != Player.STATE_IDLE) previousState = state
        if (state == Player.STATE_READY && player.playerError == null) recoveryEvidence.resumed()
        updateQuality()
        val now = SystemClock.elapsedRealtime()
        if (state == Player.STATE_BUFFERING && bufferAt == 0L) { bufferAt = now; bufferCount++; emit("buffer_start", mapOf("episode" to bufferCount)) }
        if (state != Player.STATE_BUFFERING && bufferAt != 0L) {
            val duration = now - bufferAt; bufferAt = 0; bufferTotalMs += duration; bufferMaxMs = maxOf(bufferMaxMs, duration)
            emit("buffer_end", mapOf("durationMs" to duration, "episodes" to bufferCount,
                "totalMs" to bufferTotalMs, "maxMs" to bufferMaxMs, "endState" to state))
        }
        if (state == Player.STATE_READY && seekAt != 0L) {
            emit("seek_ready", mapOf("elapsedMs" to now - seekAt, "actualPositionMs" to player.currentPosition)); seekAt = 0
        }
    }
    override fun onPositionDiscontinuity(eventTime: AnalyticsListener.EventTime, oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) seekAt = SystemClock.elapsedRealtime()
        emit("position_discontinuity", mapOf("fromMs" to oldPosition.positionMs, "toMs" to newPosition.positionMs, "reason" to reason))
    }
    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        quality.firstFrame(SystemClock.elapsedRealtime())
        emit("first_frame", mapOf("sincePrepareMs" to SystemClock.elapsedRealtime() - started, "firstForEngine" to !firstFrame,
            "positionMs" to player.currentPosition)); firstFrame = true
    }
    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) =
        emit("video_frames_dropped", mapOf("dropped" to droppedFrames, "windowMs" to elapsedMs))
    override fun onVideoEnabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) { counters = decoderCounters }
    override fun onVideoDisabled(eventTime: AnalyticsListener.EventTime, decoderCounters: DecoderCounters) { counters = decoderCounters; snapshot("decoder_disabled") }
    override fun onVideoFrameProcessingOffset(eventTime: AnalyticsListener.EventTime, totalProcessingOffsetUs: Long, frameCount: Int) {
        if (DiagnosticLogger.isRecording) emit("frame_processing_offset", mapOf("frames" to frameCount,
            "averageUs" to if (frameCount > 0) totalProcessingOffsetUs / frameCount else 0))
    }
    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) =
        emit("audio_underrun", mapOf("bufferBytes" to bufferSize, "bufferMs" to bufferSizeMs, "sinceFeedMs" to elapsedSinceLastFeedMs))
    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) = emit("audio_sink_error", mapOf("exception" to audioSinkError.javaClass.simpleName))
    override fun onAudioAttributesChanged(eventTime: AnalyticsListener.EventTime, audioAttributes: androidx.media3.common.AudioAttributes) =
        emit("audio_attributes", mapOf("usage" to audioAttributes.usage, "contentType" to audioAttributes.contentType))
    override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) =
        emit("audio_output_config", mapOf("encoding" to audioTrackConfig.encoding, "sampleRate" to audioTrackConfig.sampleRate,
            "channelConfig" to audioTrackConfig.channelConfig, "tunneling" to audioTrackConfig.tunneling,
            "offload" to audioTrackConfig.offload, "bufferBytes" to audioTrackConfig.bufferSize))
    override fun onPlaybackSuppressionReasonChanged(eventTime: AnalyticsListener.EventTime, playbackSuppressionReason: Int) {
        updateQuality()
        emit("playback_suppressed", mapOf("reason" to playbackSuppressionReason))
    }
    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        videoMime = format.sampleMimeType
        emit("video_format", mapOf("requestedQuality" to requestedQuality, "mime" to format.sampleMimeType,
            "width" to format.width, "height" to format.height, "fps" to format.frameRate, "bitrate" to format.bitrate,
            "colorSpace" to format.colorInfo?.colorSpace, "colorTransfer" to format.colorInfo?.colorTransfer,
            "colorRange" to format.colorInfo?.colorRange, "hdrStaticMetadata" to (format.colorInfo?.hdrStaticInfo != null),
            "reuseResult" to decoderReuseEvaluation?.result, "discardReasons" to decoderReuseEvaluation?.discardReasons))
    }
    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        audioMime = format.sampleMimeType
        emit("audio_format", mapOf("mime" to format.sampleMimeType, "channels" to format.channelCount, "sampleRate" to format.sampleRate))
    }
    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) =
        emit("video_decoder", mapOf("decoder" to decoderName, "initializationMs" to initializationDurationMs,
            "softwareNameHint" to (decoderName.startsWith("OMX.google.") || decoderName.startsWith("c2.android."))))
    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) = emit("video_decoder_released", mapOf("decoder" to decoderName))
    override fun onSurfaceSizeChanged(eventTime: AnalyticsListener.EventTime, width: Int, height: Int) = emit("surface_size", mapOf("width" to width, "height" to height))
    override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) = emit("video_size", mapOf("width" to videoSize.width,
        "height" to videoSize.height, "pixelRatio" to videoSize.pixelWidthHeightRatio))
    private fun load(name: String, info: LoadEventInfo, data: MediaLoadData, extra: Map<String, Any?> = emptyMap()) {
        emit(name, extra + mapOf("loadId" to info.loadTaskId, "dataType" to data.dataType, "trackType" to data.trackType,
            "bytes" to info.bytesLoaded, "durationMs" to info.loadDurationMs,
            "bytesPerSecond" to if (info.loadDurationMs > 0) info.bytesLoaded * 1000 / info.loadDurationMs else 0,
            "mediaStartMs" to data.mediaStartTimeMs, "mediaEndMs" to data.mediaEndTimeMs))
    }
    override fun onLoadStarted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) = load("media_load_start", loadEventInfo, mediaLoadData)
    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) = load("media_load_end", loadEventInfo, mediaLoadData)
    override fun onLoadCanceled(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) = load("media_load_cancelled", loadEventInfo, mediaLoadData)
    override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, error: java.io.IOException, wasCanceled: Boolean) =
        load("media_load_error", loadEventInfo, mediaLoadData, mapOf("exception" to error.javaClass.simpleName, "cancelled" to wasCanceled))
    fun snapshot(reason: String = "periodic") {
        val now = SystemClock.elapsedRealtime()
        recoveryEvidence.expire(now)
        if (reason == "release" || reason == "background_release") {
            handler.removeCallbacks(confirmResumed)
            handler.removeCallbacks(expireEvidence)
        }
        if (reason == "background_release") {
            quality.finishIfActive(now)?.let { com.bili.tv.telemetry.Telemetry.playback(it) }
        } else if (reason == "release") {
            if (sharedQuality != null) {
                quality.pauseForEngineReplacement(now)
            } else {
                quality.finish(now)?.let { com.bili.tv.telemetry.Telemetry.playback(it) }
            }
        }
        counters?.ensureUpdated()
        emit("performance_snapshot", mapOf("reason" to reason, "renderedFrames" to counters?.renderedOutputBufferCount,
            "droppedFrames" to counters?.droppedBufferCount, "skippedFrames" to counters?.skippedOutputBufferCount,
            "consecutiveDroppedMax" to counters?.maxConsecutiveDroppedBufferCount, "firstFrameSeen" to firstFrame,
            "bufferEpisodes" to bufferCount, "bufferTotalMs" to bufferTotalMs, "bufferMaxMs" to bufferMaxMs,
            "currentBufferMs" to if (bufferAt == 0L) 0 else SystemClock.elapsedRealtime() - bufferAt,
            "positionMs" to player.currentPosition, "bufferedMs" to player.totalBufferedDuration))
    }
}
