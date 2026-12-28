package com.bili.tv.player

import android.view.View
import android.view.ViewGroup
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.ListenerSet
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage

/** Callback fault injection on the application thread; does not pretend to reproduce a vendor/CDN failure. */
internal fun injectPlaybackTestError(error: PlaybackException) {
    val player = playbackTestPlayer()
    player.stop()
    val field = player.javaClass.getDeclaredField("listeners").apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") val listeners = field.get(player) as ListenerSet<Player.Listener>
    // Media3's platform MediaMetrics listener requires a root cause on real errors.
    val delivered = if (error.cause != null) error else PlaybackException("fixture",
        if (error.errorCode == 1002) androidx.media3.exoplayer.source.BehindLiveWindowException()
        else IllegalStateException("fixture"), error.errorCode)
    listeners.sendEvent(Player.EVENT_PLAYER_ERROR) { it.onPlayerError(delivered) }
}

internal fun playbackTestPlayer(): ExoPlayer {
    val root = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first().window.decorView
    fun find(view: View): ExoPlayer? {
        if (view is PlayerView) return view.player as? ExoPlayer
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
        return null
    }
    return requireNotNull(find(root))
}
