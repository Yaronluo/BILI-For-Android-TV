package com.bili.tv.player

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect

internal fun shouldKeepPlaybackScreenOn(
    playWhenReady: Boolean,
    hasPlaybackError: Boolean,
): Boolean = playWhenReady && !hasPlaybackError

/**
 * Keeps the screen awake on the Compose root View. The root stays attached while the player
 * engine is recreated, and the request is scoped to the playback composition instead of a
 * shared Activity window flag; leaving the player disposes the effect and releases it.
 */
@Composable
internal fun PlaybackScreenOnEffect(
    rootView: View,
    playWhenReady: Boolean,
    hasPlaybackError: Boolean,
) {
    SideEffect {
        rootView.keepScreenOn = shouldKeepPlaybackScreenOn(playWhenReady, hasPlaybackError)
    }
    DisposableEffect(rootView) {
        onDispose { rootView.keepScreenOn = false }
    }
}
