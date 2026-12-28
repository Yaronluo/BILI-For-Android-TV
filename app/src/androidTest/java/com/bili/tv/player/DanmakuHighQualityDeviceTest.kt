package com.bili.tv.player

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.diagnostics.DiagnosticPlayerListener
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Decode a moving 1080p60 fixture while the real overlay draws dense comments.
 * This verifies coexistence and exports separate metrics; emulator timings are not TV benchmarks.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DanmakuHighQualityDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun highFrameRateDecodeAndDenseOverlayRemainActiveTogether() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val media = File(context.cacheDir, "danmaku-1080p60.mp4")
        instrumentation.context.assets.open(media.name).use { input -> media.outputStream().use(input::copyTo) }
        val enabled = mutableStateOf(false)
        val mounted = mutableStateOf(true)
        val items = (0 until 120).map { i ->
            BiliApiClient.DanmakuItem(i.toLong(), i * 50L, listOf(1, 4, 5, 6)[i % 4], 25,
                0xFFFFFF, "高画质弹幕 ${i % 32}")
        }
        val previous = DiagnosticLogger.readRecent(1000).toSet()
        lateinit var player: ExoPlayer
        var createdPlayer: ExoPlayer? = null
        lateinit var diagnostics: DiagnosticPlayerListener
        var renderInstance = ""
        try {
            compose.runOnUiThread {
                player = ExoPlayer.Builder(context).build()
                createdPlayer = player
                diagnostics = DiagnosticPlayerListener(player, "danmaku-1080p60-test", 116)
                player.addAnalyticsListener(diagnostics)
                player.setMediaItem(MediaItem.fromUri(media.toURI().toString()))
                player.repeatMode = Player.REPEAT_MODE_ONE
                player.prepare()
                player.play()
            }
            compose.setContent {
                if (mounted.value) {
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                    FrameLayout(ctx).apply {
                        addView(PlayerView(ctx).apply { this.player = player; useController = false },
                            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        addView(DanmakuRenderView(ctx),
                            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    }
                }, update = { container ->
                    (container.getChildAt(1) as DanmakuRenderView).bind(player,
                        if (enabled.value) items else emptyList(), 100, 1f, 75, 1f, 1f, 9000, DanmakuFilters())
                })
                }
            }
            compose.waitUntil(15_000) { var ready = false; compose.runOnUiThread { ready = player.isPlaying && player.videoSize.width == 1920 }; ready }
            Thread.sleep(3000)
            compose.runOnUiThread {
                diagnostics.snapshot("hq_overlay_off")
                enabled.value = true
            }
            compose.waitUntil(15_000) {
                val summary = DiagnosticLogger.readRecent(1000).lastOrNull {
                    it !in previous && it.contains(" | danmaku | render_summary") && metric(it, "onScreenMax") > 0 &&
                        metric(it, "cachedBitmapDraws") > 0
                }
                if (summary != null) renderInstance = Regex("renderInstance=([^ ]+)").find(summary)?.groupValues?.get(1).orEmpty()
                summary != null
            }
            compose.runOnUiThread {
                diagnostics.snapshot("hq_overlay_on")
                assertNull(player.playerError)
                assertTrue(player.isPlaying)
                assertEquals(1920, player.videoSize.width)
                assertEquals(1080, player.videoSize.height)
                player.pause()
            }
            compose.waitUntil(5000) { DiagnosticLogger.readRecent(1000).any { it !in previous && it.contains("reason=hq_overlay_on") } }
            val evidence = DiagnosticLogger.readRecent(1000).filter { it !in previous }
            assertTrue(evidence.any { it.contains("video_format") && metric(it, "fps") >= 59 })
            val off = evidence.last { it.contains("reason=hq_overlay_off") }
            val on = evidence.last { it.contains("reason=hq_overlay_on") }
            assertTrue("decoder must continue presenting frames with overlay", metric(on, "renderedFrames") > metric(off, "renderedFrames"))
            assertTrue("overlay instance must emit its measurements", renderInstance.isNotBlank())
        } finally {
            compose.runOnUiThread { mounted.value = false }
            compose.waitForIdle()
            compose.runOnUiThread { createdPlayer?.release() }
            media.delete()
        }
    }

    private fun metric(line: String, key: String) = Regex("(?:^| )$key=([0-9.]+)").find(line)?.groupValues?.get(1)?.toDouble() ?: 0.0
}
