package com.bili.tv.player

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** Release before the stopped window destroys its Surface; a released engine is never reused. */
internal class PlaybackLifecycleSession(
    private val lifecycle: Lifecycle,
    private val start: () -> Unit,
    private val release: (background: Boolean) -> Unit,
    private val restart: () -> Unit,
    private val releaseOnPause: Boolean = android.os.Build.VERSION.SDK_INT <= 23,
) : AutoCloseable {
    private var started = false
    private var released = false
    private var restartRequested = false
    private var closed = false
    private val observer = LifecycleEventObserver { _, event ->
        when {
            event == (if (releaseOnPause) Lifecycle.Event.ON_RESUME else Lifecycle.Event.ON_START) -> if (released) {
                if (!restartRequested) { restartRequested = true; restart() }
            } else if (!started) { started = true; start() }
            event == (if (releaseOnPause) Lifecycle.Event.ON_PAUSE else Lifecycle.Event.ON_STOP) -> end(background = true)
            else -> Unit
        }
    }

    init { lifecycle.addObserver(observer) }

    private fun end(background: Boolean) {
        if (!released) { released = true; release(background) }
    }

    /** The surface is going away before the lifecycle event. Save progress and release once. */
    fun releaseForSurfaceLoss() = end(background = true)

    /** The window surface came back after [releaseForSurfaceLoss]. One restart, then the new session takes over. */
    fun restoreAfterSurfaceLoss() {
        if (closed || !released || restartRequested) return
        restartRequested = true
        restart()
    }

    override fun close() {
        if (closed) return
        closed = true
        lifecycle.removeObserver(observer)
        end(background = false)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun isSurfaceDetachTimeout(error: androidx.media3.common.PlaybackException): Boolean {
    if (error.errorCode != androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT) return false
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    return generateSequence<Throwable>(error) { it.cause }.takeWhile { seen.add(it) }.take(16).any {
        it is androidx.media3.exoplayer.ExoTimeoutException &&
            it.timeoutOperation == androidx.media3.exoplayer.ExoTimeoutException.TIMEOUT_OPERATION_DETACH_SURFACE
    }
}
