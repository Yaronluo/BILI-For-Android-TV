package com.bili.tv.player

import android.content.Context
import android.util.AttributeSet
import android.util.Xml
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.bili.tv.R
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.VideoCodec
import org.xmlpull.v1.XmlPullParser

/** A target-wide budget: READY and automatic URL refresh must not refill it. */
internal class LiveWindowRecoveryBudget {
    private var attempts = 0
    fun next(hasAlternateRoute: Boolean = false): LiveWindowRecoveryAction {
        val action = when (attempts) {
            0 -> LiveWindowRecoveryAction.CATCH_UP
            1 -> LiveWindowRecoveryAction.REFRESH
            2 -> if (hasAlternateRoute) LiveWindowRecoveryAction.SWITCH_BACKUP else LiveWindowRecoveryAction.STOP
            else -> LiveWindowRecoveryAction.STOP
        }
        if (attempts < 3) attempts++
        return action
    }
    fun reset() { attempts = 0 }
}

internal enum class LiveWindowRecoveryAction { CATCH_UP, REFRESH, SWITCH_BACKUP, STOP }

/** Persists across engine and source replacements until playback stabilizes or the user retries. */
internal class OnDemandRecoveryBudget {
    var dashHttpFailure: Int? = null
        private set
    var malformedMedia: Boolean = false
        private set
    private var expiredRefreshUsed = false
    private var compatibilityRerouteUsed = false

    fun recordDashFailure(status: Int?) {
        if (isCompatibilityPlaybackHttpStatus(status)) dashHttpFailure = status
    }

    fun recordMalformedMedia() { malformedMedia = true }

    fun claimExpiredRefresh(): Boolean {
        if (expiredRefreshUsed) return false
        expiredRefreshUsed = true
        return true
    }

    fun claimCompatibilityReroute(): Boolean {
        if (compatibilityRerouteUsed) return false
        compatibilityRerouteUsed = true
        return true
    }

    fun reset() {
        dashHttpFailure = null
        malformedMedia = false
        expiredRefreshUsed = false
        compatibilityRerouteUsed = false
    }
}

internal data class DecoderRecoveryRequest(
    val quality: BiliApiClient.PlaybackQuality,
    val codec: VideoCodec,
    val allowSameFormat: Boolean = false,
)

internal fun decoderRecoveryChangesFormat(current: BiliApiClient.PlaybackSource, next: BiliApiClient.PlaybackSource): Boolean =
    next.quality.id < current.quality.id || next.videoCodec == VideoCodec.AVC && current.videoCodec != VideoCodec.AVC

/** Try AVC once at the current quality, then one lower AVC source. Never loop over all qualities. */
internal class DecoderRecoveryBudget {
    val failures = PlaybackDecoderFailures()
    private var attempts = 0
    private var audioAttempted = false
    private var alternativeAttempted = false
    private var runtimeAttempted = false
    fun claimAudio(): Boolean = if (audioAttempted) false else { audioAttempted = true; true }
    fun claimRuntime(): Boolean = if (runtimeAttempted) false else { runtimeAttempted = true; true }
    fun reset() {
        attempts = 0; audioAttempted = false; alternativeAttempted = false; runtimeAttempted = false
        failures.clear()
    }
    fun next(source: BiliApiClient.PlaybackSource, failedDecoderKnown: Boolean = false): DecoderRecoveryRequest? {
        if (failedDecoderKnown && !alternativeAttempted) {
            alternativeAttempted = true
            return DecoderRecoveryRequest(source.quality, source.videoCodec, allowSameFormat = true)
        }
        if (attempts >= 2) return null
        // Live streams are already AVC, even though the multiplexed source has no codec tag.
        val quality = if (attempts == 0 && source.videoCodec !in listOf(VideoCodec.AVC, VideoCodec.AUTO)) source.quality
            else decoderFallbackQuality(source.availableQualities, source.quality.id) ?: return null
        attempts++
        return DecoderRecoveryRequest(quality, VideoCodec.AVC)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun rendererFailureKind(error: androidx.media3.common.PlaybackException): PlaybackFailureKind? =
    (error as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }?.let {
        when {
            it.rendererFormat?.sampleMimeType?.startsWith("audio/") == true ||
                it.rendererName?.contains("Audio", ignoreCase = true) == true -> PlaybackFailureKind.AUDIO_DECODER
            it.rendererFormat?.sampleMimeType?.startsWith("video/") == true ||
                it.rendererName?.contains("Video", ignoreCase = true) == true -> PlaybackFailureKind.VIDEO_DECODER
            else -> null
        }
    }

/**
 * Release renderers before clearing the View, avoiding an extra blocking surface-detach message.
 * A second call is a no-op: the view may detach after the lifecycle session has already released.
 */
@OptIn(UnstableApi::class)
internal fun releasePlaybackPlayer(player: ExoPlayer, view: PlayerView) {
    try {
        if (!player.isReleased) player.release()
    } finally {
        if (view.player === player) view.player = null
    }
}

/**
 * Bind [player] only when the view is empty or already showing it.
 * [PlayerView.setPlayer] clears the previous player's surface immediately. On API 23 that wait
 * runs on the choreographer frame, before the old engine's effect releases it, and times out.
 * The lifecycle effect releases the old engine first and then assigns the new one directly.
 */
@OptIn(UnstableApi::class)
internal fun bindPlaybackPlayer(view: PlayerView, player: ExoPlayer) {
    val current = view.player
    if (current == null || current === player) view.player = player
}

/**
 * Player view whose surface releases the engine before the platform destroys that surface.
 *
 * [PlayerView] builds its own surface, which this view declines (`surface_type=none`) and replaces
 * with [PlaybackSurface]. That surface releases the engine before window visibility, detachment,
 * or the API 30+ window-stop callback can destroy it. Clearing a live player from the composition
 * frame is ignored: on API 23 that wait runs before the lifecycle effect releases the old engine.
 */
@OptIn(UnstableApi::class)
internal class PlaybackVideoView private constructor(
    context: Context,
    source: PlaybackViewAttributes,
) : PlayerView(context, source.attrs) {
    constructor(context: Context) : this(context, PlaybackViewAttributes.open(context))

    private var surfaceLoss: (() -> Unit)? = null
    private var surfaceRestore: (() -> Unit)? = null
    private val playbackSurface = PlaybackSurface(context, object : PlaybackSurface.Callbacks {
        override fun onSurfaceLoss() {
            val hooked = surfaceLoss
            if (hooked != null) hooked() else releaseUnhookedPlayer()
        }

        override fun onSurfaceRestored() {
            surfaceRestore?.invoke()
        }
    })

    init {
        source.parser.close()
        check(videoSurfaceView == null) { "PlayerView created its own surface; surface_type=none was not applied" }
        val frame = findViewById<ViewGroup>(androidx.media3.ui.R.id.exo_content_frame)
        frame.addView(
            playbackSurface,
            0,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /** Session hooks. A missing hook still releases whatever player is currently attached. */
    fun bindSurfaceCallbacks(onLoss: (() -> Unit)?, onRestored: (() -> Unit)?) {
        surfaceLoss = onLoss
        surfaceRestore = onRestored
    }

    override fun setPlayer(player: Player?) {
        val previous = this.player
        if (previous !== player && previous is ExoPlayer && !previous.isReleased) return
        super.setPlayer(player)
        if (player is ExoPlayer && !player.isReleased && player.isCommandAvailable(Player.COMMAND_SET_VIDEO_SURFACE)) {
            player.setVideoSurfaceView(playbackSurface)
        }
    }

    private fun releaseUnhookedPlayer() {
        val current = player
        if (current is ExoPlayer) releasePlaybackPlayer(current, this)
    }
}

private class PlaybackViewAttributes(val parser: android.content.res.XmlResourceParser, val attrs: AttributeSet) {
    companion object {
        fun open(context: Context): PlaybackViewAttributes {
            val parser = context.resources.getXml(R.xml.playback_video_view)
            var event = parser.eventType
            while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) event = parser.next()
            check(event == XmlPullParser.START_TAG) { "playback_video_view.xml has no root tag" }
            return PlaybackViewAttributes(parser, Xml.asAttributeSet(parser))
        }
    }
}

