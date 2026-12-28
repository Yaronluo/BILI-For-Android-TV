package com.bili.tv.player

import android.content.Context
import android.os.SystemClock
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.*
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PlaybackReleaseDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun releaseWithAttachedSurfaceAvoidsTheBlockingDetachPath() {
        val initial = CountDownLatch(1)
        val nullOutputs = AtomicInteger()
        val errors = mutableListOf<PlaybackException>()
        lateinit var player: ExoPlayer
        lateinit var view: PlaybackVideoView
        val renderer = object : BaseRenderer(C.TRACK_TYPE_VIDEO) {
            override fun getName() = "DelayedDetachFixtureRenderer"
            override fun supportsFormat(format: Format) = RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
            override fun isReady() = true
            override fun isEnded() = false
            override fun render(positionUs: Long, elapsedRealtimeUs: Long) = Unit
            override fun handleMessage(messageType: Int, message: Any?) {
                if (messageType == Renderer.MSG_SET_VIDEO_OUTPUT) {
                    if (message == null) { nullOutputs.incrementAndGet(); SystemClock.sleep(400) }
                    else initial.countDown()
                }
            }
        }
        compose.runOnUiThread {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            player = ExoPlayer.Builder(context).setRenderersFactory(RenderersFactory { _, _, _, _, _ -> arrayOf(renderer) })
                .setDetachSurfaceTimeoutMs(100).build()
            player.addListener(object : Player.Listener { override fun onPlayerError(error: PlaybackException) { errors.add(error) } })
            view = PlaybackVideoView(context).apply { useController = false; this.player = player }
        }
        compose.setContent { AndroidView(factory = { view }) }
        assertTrue("No attached video surface", initial.await(5, TimeUnit.SECONDS))
        val before = nullOutputs.get()
        compose.runOnIdle { releasePlaybackPlayer(player, view) }
        assertEquals(before, nullOutputs.get())
        assertTrue(errors.toString(), errors.isEmpty())
        assertNull(view.player)
        var released = false
        compose.runOnIdle {
            releasePlaybackPlayer(player, view)
            released = player.isReleased
        }
        assertTrue(released)
    }

    @Test fun compositionRebindDoesNotClearTheLivePlayer() {
        val initial = CountDownLatch(1)
        val nullOutputs = AtomicInteger()
        val errors = mutableListOf<PlaybackException>()
        lateinit var first: ExoPlayer
        lateinit var second: ExoPlayer
        lateinit var view: PlaybackVideoView
        val shown = mutableStateOf<ExoPlayer?>(null)
        compose.runOnUiThread {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            first = player(context, slowDetachRenderer("first") { message ->
                if (message == null) nullOutputs.incrementAndGet() else initial.countDown()
            })
            second = player(context, slowDetachRenderer("second") {})
            first.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { errors.add(error) }
            })
            view = PlaybackVideoView(context).apply { useController = false }
            shown.value = first
        }
        compose.setContent {
            val current = shown.value ?: return@setContent
            AndroidView(factory = { view }, update = { bindPlaybackPlayer(it, current) })
        }
        assertTrue("No attached video surface", initial.await(5, TimeUnit.SECONDS))
        val before = nullOutputs.get()
        compose.runOnIdle { shown.value = second }
        compose.waitForIdle()
        var stillRunning = false
        compose.runOnIdle { stillRunning = !first.isReleased && view.player === first }
        assertEquals(before, nullOutputs.get())
        assertTrue(stillRunning)
        assertTrue(errors.toString(), errors.isEmpty())
        compose.runOnIdle {
            releasePlaybackPlayer(first, view)
            view.player = second
        }
        compose.waitForIdle()
        assertEquals(before, nullOutputs.get())
        assertSame(second, view.player)
        assertTrue(errors.toString(), errors.isEmpty())
        compose.runOnIdle { releasePlaybackPlayer(second, view) }
    }

    @Test fun detachingTheViewReleasesBeforeTheSurfaceCallback() {
        val initial = CountDownLatch(1)
        val nullOutputs = AtomicInteger()
        val errors = mutableListOf<PlaybackException>()
        lateinit var player: ExoPlayer
        lateinit var view: PlaybackVideoView
        val attached = mutableStateOf(true)
        compose.runOnUiThread {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            player = player(context, slowDetachRenderer("detach") { message ->
                if (message == null) nullOutputs.incrementAndGet() else initial.countDown()
            })
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { errors.add(error) }
            })
            view = PlaybackVideoView(context).apply { useController = false }
        }
        compose.setContent {
            if (attached.value) {
                AndroidView(factory = { view }, update = { bindPlaybackPlayer(it, player) })
            }
        }
        assertTrue("No attached video surface", initial.await(5, TimeUnit.SECONDS))
        val before = nullOutputs.get()
        compose.runOnIdle { attached.value = false }
        compose.waitForIdle()
        assertEquals(before, nullOutputs.get())
        assertTrue(errors.toString(), errors.isEmpty())
        assertNull(view.player)
        var released = false
        compose.runOnIdle { released = player.isReleased }
        assertTrue(released)
    }

    @Test fun windowStopReleasesBeforeSurfaceDestruction() {
        val initial = CountDownLatch(1)
        val nullOutputs = AtomicInteger()
        val errors = mutableListOf<PlaybackException>()
        val events = mutableListOf<String>()
        lateinit var player: ExoPlayer
        lateinit var view: PlaybackVideoView
        compose.runOnUiThread {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            player = player(context, slowDetachRenderer("window-stop") { message ->
                if (message == null) nullOutputs.incrementAndGet() else initial.countDown()
            })
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { errors.add(error) }
            })
            view = PlaybackVideoView(context).apply { useController = false }
            view.bindSurfaceCallbacks(
                onLoss = {
                    events += "loss:${player.isReleased}"
                    releasePlaybackPlayer(player, view)
                },
                onRestored = { events += "restored" },
            )
        }
        compose.setContent {
            AndroidView(factory = { view }, update = { bindPlaybackPlayer(it, player) })
        }
        assertTrue("No attached video surface", initial.await(5, TimeUnit.SECONDS))
        val before = nullOutputs.get()
        compose.runOnIdle { surfaceOf(view).invokeDeclared("surfaceDestroyed") }
        compose.waitForIdle()
        var released = false
        var cleared = false
        compose.runOnIdle {
            released = player.isReleased
            cleared = view.player == null
        }
        assertTrue(events.toString(), "loss:false" in events)
        assertEquals(before, nullOutputs.get())
        assertTrue(errors.toString(), errors.isEmpty())
        assertTrue(cleared)
        assertTrue(released)
    }

    private fun player(context: Context, renderer: Renderer): ExoPlayer =
        ExoPlayer.Builder(context).setRenderersFactory(RenderersFactory { _, _, _, _, _ -> arrayOf(renderer) })
            .setDetachSurfaceTimeoutMs(100).build()

    private fun slowDetachRenderer(name: String, onOutput: (Any?) -> Unit) =
        object : BaseRenderer(C.TRACK_TYPE_VIDEO) {
            override fun getName() = name
            override fun supportsFormat(format: Format) = RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)
            override fun isReady() = true
            override fun isEnded() = false
            override fun render(positionUs: Long, elapsedRealtimeUs: Long) = Unit
            override fun handleMessage(messageType: Int, message: Any?) {
                if (messageType == Renderer.MSG_SET_VIDEO_OUTPUT) {
                    onOutput(message)
                    if (message == null) SystemClock.sleep(400)
                }
            }
        }

    private fun surfaceOf(view: View): SurfaceView = when (view) {
        is SurfaceView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOf { child ->
            runCatching { surfaceOf(view.getChildAt(child)) }.getOrNull()
        }
        else -> error("PlaybackVideoView has no surface")
    }

    private fun SurfaceView.invokeDeclared(name: String) {
        val method = generateSequence<Class<*>>(javaClass) { it.superclass }
            .mapNotNull { cls -> cls.declaredMethods.firstOrNull { it.name == name && it.parameterCount == 0 } }
            .first()
        method.isAccessible = true
        method.invoke(this)
    }
}
