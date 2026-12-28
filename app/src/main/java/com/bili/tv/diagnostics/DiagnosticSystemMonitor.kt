package com.bili.tv.diagnostics

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object DiagnosticSystemMonitor {
    @Volatile var foreground = false
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var heartbeat = SystemClock.elapsedRealtime()
    private var stalled = false
    private val heartbeatPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastSample = 0L
    private var cpuAt = Process.getElapsedCpuTime()
    private var cpuTimeAt = SystemClock.elapsedRealtime()
    private var lastNetwork = ""
    private val started = SystemClock.elapsedRealtime()
    private val installed = java.util.concurrent.atomic.AtomicBoolean(false)
    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val app = context.applicationContext
        Executors.newSingleThreadScheduledExecutor { Thread(it, "diagnostic-system").apply { isDaemon = true } }
            .scheduleWithFixedDelay({ runCatching {
                val now = SystemClock.elapsedRealtime()
                if (!foreground) { heartbeat = now; stalled = false; return@runCatching }
                val delay = now - heartbeat
                if (delay > 2_000 && !stalled) {
                    stalled = true
                    DiagnosticLogger.warning("system", "main_thread_stall_suspected", mapOf("unresponsiveMs" to delay,
                        "stack" to Looper.getMainLooper().thread.stackTrace.take(24).joinToString(" <- ")))
                    sample(app, now)
                } else if (stalled && delay < 1_500) {
                    stalled = false
                    DiagnosticLogger.event("system", "main_thread_recovered")
                }
                // At most one heartbeat runnable outstanding during a stall.
                if (heartbeatPending.compareAndSet(false, true)) main.post {
                    heartbeat = SystemClock.elapsedRealtime(); heartbeatPending.set(false)
                }
                if (now - lastSample >= if (DiagnosticLogger.isRecording) 5_000 else 30_000) sample(app, now)
            }.onFailure { DiagnosticLogger.warning("system", "monitor_unavailable", mapOf("exception" to it.javaClass.simpleName)) } }, 1, 1, TimeUnit.SECONDS)
    }

    // Record physical free bytes; allocatable bytes includes reclaimable cache and is a different
    // metric. This monitor does not allocate storage or decide whether a download can fit.
    @android.annotation.SuppressLint("UsableSpace")
    private fun sample(context: Context, now: Long) {
        lastSample = now
        val memory = ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        val runtime = Runtime.getRuntime()
        val cpu = Process.getElapsedCpuTime()
        val cpuPercent = 100.0 * (cpu - cpuAt) / (now - cpuTimeAt).coerceAtLeast(1)
        cpuAt = cpu; cpuTimeAt = now
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val runtimeStats = runCatching { Debug.getRuntimeStats() }.getOrDefault(emptyMap())
        DiagnosticLogger.event("system", "resource_snapshot", mapOf(
            "heapUsedBytes" to runtime.totalMemory() - runtime.freeMemory(), "heapMaxBytes" to runtime.maxMemory(),
            "nativeHeapBytes" to Debug.getNativeHeapAllocatedSize(), "pssKiB" to Debug.getPss(),
            "memoryAvailable" to memory.availMem, "lowMemory" to memory.lowMemory,
            "storageFreeBytes" to context.filesDir.usableSpace, "processCpuPercentOneCore" to cpuPercent,
            "thermalStatus" to if (Build.VERSION.SDK_INT >= 29) power.currentThermalStatus.toString() else "unavailable_api",
            "powerSave" to power.isPowerSaveMode, "foreground" to foreground,
            "gcCount" to runtimeStats["art.gc.gc-count"], "gcTimeMs" to runtimeStats["art.gc.gc-time"],
            "blockingGcCount" to runtimeStats["art.gc.blocking-gc-count"], "runtimeStatsAvailable" to runtimeStats.isNotEmpty(),
        ))
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        val network = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            else -> "other"
        } + ";validated=${caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)};vpn=${caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)}"
        if (network != lastNetwork) {
            lastNetwork = network
            DiagnosticLogger.event("network", "connectivity_changed", mapOf("network" to network))
        }
        DiagnosticLogger.healthEvent()
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        DiagnosticLogger.event("audio", "output_snapshot", mapOf("outputs" to audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            .joinToString(";") { "type=${it.type},channels=${it.channelCounts.joinToString(",")},encodings=${it.encodings.joinToString(",")}" },
            "musicVolume" to audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC),
            "musicMuted" to audio.isStreamMute(android.media.AudioManager.STREAM_MUSIC)))
    }

    fun activityResumed(activity: Activity) {
        heartbeat = SystemClock.elapsedRealtime()
        val display = @Suppress("DEPRECATION") activity.windowManager.defaultDisplay
        val metrics = activity.resources.displayMetrics
        DiagnosticLogger.event("display", "configuration", mapOf("uiWidth" to metrics.widthPixels, "uiHeight" to metrics.heightPixels,
            "densityDpi" to metrics.densityDpi, "refreshHz" to display.refreshRate,
            "modeWidth" to display.mode.physicalWidth, "modeHeight" to display.mode.physicalHeight,
            "hdrCapabilities" to when {
                Build.VERSION.SDK_INT >= 34 -> display.mode.supportedHdrTypes.joinToString(",")
                Build.VERSION.SDK_INT >= 24 -> {
                    @Suppress("DEPRECATION")
                    display.hdrCapabilities.supportedHdrTypes.joinToString(",")
                }
                else -> "unavailable_api"
            },
            "sinceProcessStartMs" to SystemClock.elapsedRealtime() - started,
        ))
    }

    fun monitorFrames(activity: Activity): () -> Unit {
        if (Build.VERSION.SDK_INT < 24) {
            DiagnosticLogger.event("page", "frame_metrics_unavailable", mapOf("reason" to "api_below_24"))
            return {}
        }
        val thread = HandlerThread("diagnostic-frames").apply { start() }
        val total = DiagnosticMetricWindow()
        var droppedReports = 0L
        var windowAt = SystemClock.elapsedRealtime()
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, frame, dropped ->
            total.add(frame.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0)
            droppedReports += dropped
            val now = SystemClock.elapsedRealtime()
            if (now - windowAt >= if (DiagnosticLogger.isRecording) 5_000 else 30_000) {
                DiagnosticLogger.event("page", "window_frame_summary", total.fields("totalMs") + mapOf(
                    "windowMs" to now - windowAt, "droppedMetricReports" to droppedReports,
                    "scope" to "window_ui_not_video_surface",
                ))
                total.reset(); droppedReports = 0; windowAt = now
            }
        }
        activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        return { activity.window.removeOnFrameMetricsAvailableListener(listener); thread.quitSafely() }
    }
}
