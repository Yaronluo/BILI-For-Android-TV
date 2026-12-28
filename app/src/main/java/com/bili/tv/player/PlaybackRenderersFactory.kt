package com.bili.tv.player

import android.content.Context
import android.os.Handler
import android.view.Surface
import androidx.media3.common.PlaybackException
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.bili.tv.data.BiliApiClient

/** Only this playback target remembers failures; lowering quality can use the same codec again. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlaybackDecoderFailures {
    private val failed = mutableMapOf<String, MutableSet<String>>()
    @Volatile var recreateSurfaceCodec = false
        private set
    @Volatile var compatibleAudioOutput = false
        private set

    private fun key(source: BiliApiClient.PlaybackSource, audio: Boolean): String =
        if (audio) "audio:${source.audioUrl.orEmpty()}:${source.audioMimeType.orEmpty()}"
        else "video:${source.quality.id}:${source.videoCodec}"

    @Synchronized fun record(
        source: BiliApiClient.PlaybackSource,
        error: PlaybackException,
        audio: Boolean,
        initializedDecoder: String?,
    ): Boolean {
        val names = linkedSetOf<String>()
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        fun visit(cause: Throwable?, depth: Int) {
            if (cause == null || depth >= 16 || !seen.add(cause)) return
            when (cause) {
                is MediaCodecDecoderException -> cause.codecInfo?.name?.let(names::add)
                is DecoderInitializationException -> {
                    cause.codecInfo?.name?.let(names::add)
                    visit(cause.fallbackDecoderInitializationException, depth + 1)
                }
            }
            visit(cause.cause, depth + 1)
        }
        visit(error, 0)
        // Initialization may fail before the analytics callback, hence wrapper names take priority.
        if (names.isEmpty()) initializedDecoder?.let(names::add)
        if (names.isEmpty()) return false
        return failed.getOrPut(key(source, audio)) { linkedSetOf() }.addAll(names)
    }

    @Synchronized fun selector(source: BiliApiClient.PlaybackSource): MediaCodecSelector {
        val video = failed[key(source, false)].orEmpty().toSet()
        val audio = failed[key(source, true)].orEmpty().toSet()
        return MediaCodecSelector { mime, secure, tunneling ->
            val blocked = if (mime.startsWith("audio/")) audio else video
            val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            val remaining = all.filterNot { it.name in blocked }
            // A compatible audio track may require the only decoder installed on the device.
            // The separate, one-shot audio budget still bounds this reinitialization.
            if (mime.startsWith("audio/") && remaining.isEmpty()) all else remaining
        }
    }

    fun hasAlternativeVideo(source: BiliApiClient.PlaybackSource, mime: String?): Boolean {
        if (mime == null || !mime.startsWith("video/")) return false
        return runCatching { selector(source).getDecoderInfos(mime, false, false).isNotEmpty() }.getOrDefault(false)
    }

    fun surfaceFailed() { recreateSurfaceCodec = true }
    fun useCompatibleAudioOutput() { compatibleAudioOutput = true }
    @Synchronized fun clear() { failed.clear(); recreateSurfaceCodec = false; compatibleAudioOutput = false }
}

/** Uses the normal Media3 audio pipeline and a video renderer with bounded surface recovery. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal open class PlaybackRenderersFactory(
    context: Context,
    private val failures: PlaybackDecoderFailures,
    source: BiliApiClient.PlaybackSource,
    private val onSurfaceRecreated: () -> Unit = {},
) : DefaultRenderersFactory(context) {
    init {
        setEnableDecoderFallback(true)
        setMediaCodecSelector(failures.selector(source))
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? {
        if (!failures.compatibleAudioOutput) return super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
        // AAC source selection alone does not prevent encoded passthrough/offload. After an
        // AudioTrack failure, require decoder -> integer PCM while retaining normal routing.
        val sink = DefaultAudioSink.Builder(context).setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(false)
            .setAudioOffloadSupportProvider { _, _ -> androidx.media3.exoplayer.audio.AudioOffloadSupport.DEFAULT_UNSUPPORTED }
            .build()
        return object : ForwardingAudioSink(sink) {
            override fun getFormatSupport(format: Format): Int =
                if (format.sampleMimeType == MimeTypes.AUDIO_RAW) super.getFormatSupport(format)
                else AudioSink.SINK_FORMAT_UNSUPPORTED

            override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED
        }
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: java.util.ArrayList<Renderer>,
    ) {
        out.add(object : MediaCodecVideoRenderer(context, getCodecAdapterFactory(), mediaCodecSelector,
            allowedVideoJoiningTimeMs, enableDecoderFallback, eventHandler, eventListener, 50) {
            private var lastOutput: Any? = null
            override fun handleMessage(messageType: Int, message: Any?) {
                val outputChanged = messageType == Renderer.MSG_SET_VIDEO_OUTPUT && lastOutput !== message
                if (messageType == Renderer.MSG_SET_VIDEO_OUTPUT) lastOutput = message
                super.handleMessage(messageType, message)
                if (outputChanged && message is Surface && message.isValid && failures.recreateSurfaceCodec) {
                    // Decoder recreation discards queued frames. Reprepare the retained source on
                    // the application thread so a paused surface also receives its current frame.
                    eventHandler.post { onSurfaceRecreated() }
                }
            }

            override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean =
                failures.recreateSurfaceCodec || super.codecNeedsSetOutputSurfaceWorkaround(name)

            override fun setOutputSurfaceV23(codec: MediaCodecAdapter, surface: Surface) {
                try {
                    super.setOutputSurfaceV23(codec, surface)
                } catch (error: RuntimeException) {
                    if ((error !is IllegalStateException && error !is IllegalArgumentException) ||
                        !surface.isValid || failures.recreateSurfaceCodec) throw error
                    // setOutput already stored the new surface. Reinitialize against it, and never
                    // call the failed platform operation again for this target (including refresh).
                    failures.surfaceFailed()
                    com.bili.tv.diagnostics.DiagnosticLogger.warning("player", "surface_codec_recreated")
                    releaseCodec()
                    maybeInitCodecOrBypass()
                }
            }
        })
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun restartPlaybackAfterSurfaceChange(player: ExoPlayer) {
    if (player.isReleased) return
    if (player.playbackState != androidx.media3.common.Player.STATE_READY &&
        player.playbackState != androidx.media3.common.Player.STATE_BUFFERING) return
    val position = player.currentPosition.coerceAtLeast(0L)
    val shouldPlay = player.playWhenReady
    player.stop()
    player.seekTo(position)
    player.prepare()
    player.playWhenReady = shouldPlay
}
