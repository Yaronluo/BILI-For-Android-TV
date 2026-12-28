package com.bili.tv.player

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

private const val MIB = 1024L * 1024L

internal data class PlaybackBufferBudget(
    val targetBytes: Int,
    val heapLimitBytes: Long,
    val lowRamDevice: Boolean,
)

/** Encoded media samples share the heap with the UI, images and danmaku. */
internal fun playbackBufferBudget(
    heapLimitBytes: Long,
    lowRamDevice: Boolean,
): PlaybackBufferBudget {
    val effectiveHeapLimit = heapLimitBytes.takeIf { it > 0L } ?: 128L * MIB
    val maximumBytes = if (lowRamDevice) 16L * MIB else 64L * MIB
    return PlaybackBufferBudget(
        targetBytes = (effectiveHeapLimit / 8L).coerceIn(4L * MIB, maximumBytes).toInt(),
        heapLimitBytes = effectiveHeapLimit,
        lowRamDevice = lowRamDevice,
    )
}

internal fun detectPlaybackBufferBudget(context: Context): PlaybackBufferBudget {
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val heapLimit = listOf(
        Runtime.getRuntime().maxMemory(),
        (activityManager?.memoryClass?.toLong() ?: 0L) * MIB,
    ).filter { it > 0L }.minOrNull() ?: 0L
    return playbackBufferBudget(heapLimit, activityManager?.isLowRamDevice == true)
}

@OptIn(UnstableApi::class)
internal fun createPlaybackLoadControl(budget: PlaybackBufferBudget): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setBufferDurationsMs(20_000, 60_000, 1_500, 5_000)
        .setTargetBufferBytes(budget.targetBytes)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
