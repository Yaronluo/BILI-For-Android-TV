package com.bili.tv.player

import android.content.Context
import android.view.SurfaceView
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.VideoCodec
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real codecs and attached surfaces. Platform failures are injected at the adapter boundary. */
class PlaybackCodecRecoveryDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun source(quality: Int = 80) = BiliApiClient.PlaybackSource(
        "https://fixture.example/video", videoCodec = VideoCodec.AVC,
        quality = BiliApiClient.PlaybackQuality(quality, "fixture"), availableQualities = emptyList())

    @Test fun nativeDecoderFailureIsScopedToTheCurrentFormatAndManualRetryClearsIt() {
        val failures = PlaybackDecoderFailures()
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos("video/avc", false, false)
        assertTrue(all.isNotEmpty())
        val first = all.first()
        val cause = MediaCodecDecoderException(IllegalStateException("fixture"), first)
        assertTrue(failures.record(source(), PlaybackException("fixture", cause, 4003), false, null))
        assertFalse(failures.selector(source()).getDecoderInfos("video/avc", false, false).any { it.name == first.name })
        assertTrue(failures.selector(source(64)).getDecoderInfos("video/avc", false, false).any { it.name == first.name })
        assertTrue(PlaybackDecoderFailures().selector(source()).getDecoderInfos("video/avc", false, false).any { it.name == first.name })
        failures.clear()
        assertTrue(failures.selector(source()).getDecoderInfos("video/avc", false, false).any { it.name == first.name })
    }

    @Test fun initializationFailureRemembersTheCodecBeforeAnyInitializedCallback() {
        val failures = PlaybackDecoderFailures()
        val first = MediaCodecSelector.DEFAULT.getDecoderInfos("video/avc", false, false).first()
        val format = androidx.media3.common.Format.Builder().setSampleMimeType("video/avc").build()
        val cause = androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException(
            format, IllegalArgumentException("fixture"), false, first)
        assertTrue(failures.record(source(), PlaybackException("fixture", cause, 4001), false, null))
        assertFalse(failures.selector(source()).getDecoderInfos("video/avc", false, false).any { it.name == first.name })
    }

    @Test fun failedSurfaceSwitchRecreatesCodecThenAvoidsTheFailedOperation() = surfaceFailure(false)
    @Test fun illegalArgumentDuringSurfaceSwitchUsesTheSameBoundedRecovery() = surfaceFailure(true)

    @Test fun audioRecoverySinkRequiresDecodedPcmAndStaysScopedToTarget() = compose.runOnUiThread {
        val failures = PlaybackDecoderFailures()
        failures.useCompatibleAudioOutput()
        val factory = object : PlaybackRenderersFactory(context, failures, source()) {
            fun sink() = requireNotNull(buildAudioSink(context, true, true))
        }
        val sink = factory.sink()
        try {
            val encoded = androidx.media3.common.Format.Builder().setSampleMimeType("audio/eac3")
                .setSampleRate(48_000).setChannelCount(6).build()
            val pcm = androidx.media3.common.Format.Builder().setSampleMimeType("audio/raw")
                .setPcmEncoding(androidx.media3.common.C.ENCODING_PCM_16BIT).setSampleRate(48_000).setChannelCount(2).build()
            assertFalse(sink.supportsFormat(encoded))
            assertEquals(androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(encoded))
            assertEquals(androidx.media3.exoplayer.audio.AudioOffloadSupport.DEFAULT_UNSUPPORTED, sink.getFormatOffloadSupport(encoded))
            assertTrue(sink.supportsFormat(pcm))
            assertFalse(PlaybackDecoderFailures().compatibleAudioOutput)
            failures.clear()
            assertFalse(failures.compatibleAudioOutput)
        } finally { sink.reset(); sink.release() }
    }

    private fun surfaceFailure(illegalArgument: Boolean) {
        val failures = PlaybackDecoderFailures()
        val armed = AtomicBoolean(false)
        val injected = AtomicInteger()
        val initializations = AtomicInteger()
        val failedInitializations = AtomicInteger()
        val frames = AtomicInteger()
        val errors = CopyOnWriteArrayList<PlaybackException>()
        var surfaceRecoveryPlayer: ExoPlayer? = null
        val factory = object : PlaybackRenderersFactory(context, failures, source(), {
            surfaceRecoveryPlayer?.let(::restartPlaybackAfterSurfaceChange)
        }) {
            override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory {
                val real = super.getCodecAdapterFactory()
                return MediaCodecAdapter.Factory { configuration ->
                    if (configuration.codecInfo.name == "fixture.fail-init") {
                        failedInitializations.incrementAndGet()
                        throw java.io.IOException("fixture codec creation failure")
                    }
                    val adapter = real.createAdapter(configuration)
                    if (!configuration.mediaFormat.getString("mime").orEmpty().startsWith("video/")) adapter
                    else Proxy.newProxyInstance(MediaCodecAdapter::class.java.classLoader,
                        arrayOf(MediaCodecAdapter::class.java)) { _, method, args ->
                        if (method.name == "setOutputSurface" && armed.compareAndSet(true, false)) {
                            injected.incrementAndGet()
                            if (illegalArgument) throw IllegalArgumentException("fixture surface failure")
                            else throw IllegalStateException("fixture surface failure")
                        }
                        try { method.invoke(adapter, *(args ?: emptyArray())) }
                        catch (error: InvocationTargetException) { throw error.targetException }
                    } as MediaCodecAdapter
                }
            }
        }
        factory.setMediaCodecSelector { mime, secure, tunneling ->
            val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (!mime.startsWith("video/") || all.isEmpty()) all else listOf(
                MediaCodecInfo.newInstance("fixture.fail-init", mime, mime, all.first().capabilities,
                    false, true, false, false, false)) + all
        }
        lateinit var player: ExoPlayer
        lateinit var first: PlayerView
        lateinit var second: PlayerView
        var created = false
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("duration-tail.mp4").use { it.readBytes() }
        try {
            compose.runOnUiThread {
                player = ExoPlayer.Builder(context, factory).build().apply {
                    surfaceRecoveryPlayer = this
                    addListener(object : Player.Listener { override fun onPlayerError(error: PlaybackException) { errors.add(error) } })
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                            initializedTimestampMs: Long, initializationDurationMs: Long) { initializations.incrementAndGet() }
                        override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) { frames.incrementAndGet() }
                    })
                    setMediaSource(ProgressiveMediaSource.Factory(DataSource.Factory { ByteArrayDataSource(bytes) })
                        .createMediaSource(MediaItem.fromUri("https://fixture.example/video.mp4")))
                    repeatMode = Player.REPEAT_MODE_ONE
                }
                first = PlayerView(context).apply { useController = false; this.player = player }
                second = PlayerView(context).apply { useController = false }
                created = true
            }
            compose.setContent { Row {
                AndroidView(factory = { first }, modifier = Modifier.size(320.dp, 180.dp))
                AndroidView(factory = { second }, modifier = Modifier.size(320.dp, 180.dp))
            } }
            compose.runOnIdle { player.prepare(); player.play() }
            compose.waitUntil(15_000) { frames.get() >= 1 }
            assertTrue("Initialization failure did not exercise decoder fallback", failedInitializations.get() > 0)
            val before = initializations.get()
            var pausedPosition = 0L
            compose.runOnIdle {
                player.pause()
                pausedPosition = player.currentPosition
                armed.set(true)
                player.setVideoSurfaceView(second.videoSurfaceView as SurfaceView)
            }
            compose.waitUntil(15_000) { initializations.get() > before && frames.get() >= 2 }
            assertEquals(1, injected.get())
            assertTrue(failures.recreateSurfaceCodec)
            compose.runOnIdle {
                assertFalse(player.playWhenReady)
                assertTrue(kotlin.math.abs(player.currentPosition - pausedPosition) < 500)
            }
            val switched = initializations.get()
            compose.runOnIdle { player.setVideoSurfaceView(first.videoSurfaceView as SurfaceView); player.play() }
            compose.waitUntil(15_000) { initializations.get() > switched && frames.get() >= 3 }
            assertEquals(1, injected.get())
            assertTrue(errors.toString(), errors.isEmpty())
        } finally {
            compose.runOnUiThread {
                if (created) {
                    player.stop()
                    restartPlaybackAfterSurfaceChange(player)
                    assertEquals(Player.STATE_IDLE, player.playbackState)
                    releasePlaybackPlayer(player, first)
                    restartPlaybackAfterSurfaceChange(player)
                }
            }
        }
    }
}
