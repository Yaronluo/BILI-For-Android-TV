package com.bili.tv

import android.app.Activity
import android.app.Application
import android.os.Bundle
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.bili.tv.data.BiliSettingsStore
import com.bili.tv.data.PlaybackSyncRepository
import com.bili.tv.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BiliApplication : Application(), Application.ActivityLifecycleCallbacks, ImageLoaderFactory {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** One process-wide sender so player route replacement cannot create competing report queues. */
    internal val playbackSyncRepository: PlaybackSyncRepository by lazy {
        PlaybackSyncRepository(this, applicationScope)
    }
    private var activeActivities = 0
    private var backgroundTrimJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        DiagnosticLogger.install(this)
        com.bili.tv.telemetry.Telemetry.install(this)
        /* Resource sampling and main-thread watchdog have bounded independent scheduling. */
        com.bili.tv.diagnostics.DiagnosticSystemMonitor.install(this)

        registerActivityLifecycleCallbacks(this)
    }

    override fun onTrimMemory(level: Int) {
        DiagnosticLogger.warning("system", "trim_memory", mapOf("level" to level))
        super.onTrimMemory(level)
    }

    override fun onLowMemory() {
        DiagnosticLogger.warning("system", "low_memory")
        super.onLowMemory()
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .eventListenerFactory { com.bili.tv.diagnostics.DiagnosticImageListener() }
        .crossfade(false)
        // Some TV GPUs throw IllegalStateException while decoding hardware bitmaps. Cover art
        // stays software-decoded; the bounded memory cache and RGB565 preference keep it small.
        .allowHardware(false)
        .allowRgb565(true)
        .respectCacheHeaders(false)
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizePercent(0.18)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("cover_image_cache"))
                .maxSizeBytes(128L * 1024L * 1024L)
                .build()
        }
        .build()

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        logLifecycle(activity, "created", mapOf("restored" to (savedInstanceState != null)))
    }

    override fun onActivityStarted(activity: Activity) {
        activeActivities++
        com.bili.tv.diagnostics.DiagnosticUploads.foreground()
        com.bili.tv.telemetry.Telemetry.foreground()
        com.bili.tv.diagnostics.DiagnosticSystemMonitor.foreground = true
        playbackSyncRepository.flush()
        logLifecycle(activity, "started")
    }

    override fun onActivityResumed(activity: Activity) {
        com.bili.tv.diagnostics.DiagnosticSystemMonitor.activityResumed(activity)
        logLifecycle(activity, "resumed")
    }

    override fun onActivityPaused(activity: Activity) = logLifecycle(activity, "paused")

    override fun onActivityStopped(activity: Activity) {
        logLifecycle(activity, "stopped")
        activeActivities--
        if (activeActivities <= 0) {
            activeActivities = 0
            if (!activity.isChangingConfigurations) com.bili.tv.diagnostics.DiagnosticUploads.background()
            com.bili.tv.telemetry.Telemetry.background()
            com.bili.tv.diagnostics.DiagnosticSystemMonitor.foreground = false
            scheduleBackgroundCacheTrim()
        }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
        logLifecycle(activity, "save_instance_state")
    }

    override fun onActivityDestroyed(activity: Activity) = logLifecycle(activity, "destroyed")

    /**
     * 应用完全进入后台时，按当前 DataStore 中的缓存限制异步执行超限清理。
     * 不阻塞主线程；[backgroundTrimJob] 防止并发重复执行。
     */
    private fun scheduleBackgroundCacheTrim() {
        if (backgroundTrimJob?.isActive == true) return
        val context = applicationContext
        backgroundTrimJob = applicationScope.launch(Dispatchers.IO) {
            runCatching {
                val settingsStore = BiliSettingsStore(context)
                settingsStore.trimCache(settingsStore.readDeviceSettings().cacheLimit)
            }.onFailure { error ->
                DiagnosticLogger.warning(
                    "cache",
                    "background_trim_failed",
                    mapOf("error" to (error.message ?: "unknown")),
                )
            }
        }
    }

    private fun logLifecycle(
        activity: Activity,
        event: String,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        DiagnosticLogger.event(
            category = "activity",
            name = event,
            fields = buildMap {
                put("name", activity.javaClass.simpleName)
                putAll(fields)
            },
        )
    }
}
