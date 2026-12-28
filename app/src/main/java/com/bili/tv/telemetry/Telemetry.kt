package com.bili.tv.telemetry

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.bili.tv.BuildConfig
import com.bili.tv.data.FirstRunNoticeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Explicit allowlist, independent of local diagnostics. Never uploads log files or exception messages. */
internal object Telemetry {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var queue: TelemetryQueue? = null
    @Volatile private var allowed = false
    private var foregroundJob: Job? = null
    private var heartbeatJob: Job? = null
    private val heartbeatSchedule = HeartbeatSchedule()
    private var initialized = false
    private val queueLock = Any()
    private val sender = Mutex()
    @Volatile private var evidenceSupported = false
    private var lastUpload = -900_000L
    private var lastErrorUpload = -60_000L
    private val eventsBackoff = TelemetryBackoff()
    private val heartbeatBackoff = TelemetryBackoff()
    @Volatile private var inForeground = false
    private lateinit var noticeStore: FirstRunNoticeStore
    private lateinit var directory: File
    private val client by lazy { OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build() }

    fun install(app: Context) {
        if (initialized) return
        initialized = true
        noticeStore = FirstRunNoticeStore(app.applicationContext)
        directory = File(app.applicationContext.noBackupFilesDir, "telemetry")
    }

    @Synchronized fun foreground() {
        if (!initialized || foregroundJob?.isActive == true) return
        inForeground = true
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                if (noticeStore.isAcknowledged() && heartbeatBackoff.ready(SystemClock.elapsedRealtime()) && heartbeatSchedule.claim(SystemClock.elapsedRealtime())) {
                    runCatching {
                        val store = synchronized(queueLock) {
                            queue ?: TelemetryQueue(directory).also { queue = it }
                        }
                        val body = dimensions().put("schema", 1).put("install", store.install)
                        val request = Request.Builder().url(BuildConfig.TELEMETRY_HEARTBEAT_URL)
                            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
                        try { client.newCall(request).execute().use {
                            heartbeatBackoff.result(it.code, it.header("Retry-After"), SystemClock.elapsedRealtime())
                        } } catch (error: java.io.IOException) {
                            heartbeatBackoff.result(0, null, SystemClock.elapsedRealtime()); throw error
                        }
                    }
                }
                delay(HeartbeatSchedule.INTERVAL_MS)
            }
        }
        foregroundJob = scope.launch {
            while (isActive) {
                if (noticeStore.isAcknowledged()) {
                    allowed = true
                    runCatching {
                        val store = synchronized(queueLock) {
                            queue ?: TelemetryQueue(directory).also { queue = it }
                        }
                        val day = day()
                        store.active(day, event("active", day))
                        flushPlaybackErrors(store)
                        sender.withLock {
                          if (eventsBackoff.ready(SystemClock.elapsedRealtime()) && SystemClock.elapsedRealtime() - lastUpload >= 900_000L) {
                            lastUpload = SystemClock.elapsedRealtime()
                            // At most three small batches per 15 minutes. Retries retain the same event IDs.
                            for (attempt in 0 until 3) {
                                val batch = store.batch(day)
                                if (batch.getJSONArray("events").length() == 0) break
                                val accepted = sendEvents(batch)
                                if (!accepted) break
                                store.acknowledge(batch)
                            }
                          }
                        }
                    }
                }
                delay(60_000L)
            }
        }
    }

    @Synchronized fun background() {
        inForeground = false
        foregroundJob?.cancel(); foregroundJob = null
        heartbeatJob?.cancel(); heartbeatJob = null
    }

    fun noticeRead() { background(); foreground() }

    fun playback(fields: Map<String, Long>) {
        if (!allowed) return
        scope.launch { runCatching {
            val report = event("playback")
            fields.forEach { (key, value) -> report.put(key, value) }
            queue?.add(report)
        } }
    }

    fun playbackError(info: PlaybackErrorInfo, playbackId: String, elapsedMs: Long,
                      state: Int, playWhenReady: Boolean, firstFrame: Boolean,
                      evidence: PlaybackTechnicalEvidence? = null, occurredAt: Long = System.currentTimeMillis()) {
        if (!allowed) return
        scope.launch { runCatching {
            val report = event("playback_error", day(occurredAt))
                .put("occurredAt", occurredAt).put("playbackId", playbackId)
                .put("code", info.code).put("category", info.category).put("exception", info.exception)
                .put("frames", org.json.JSONArray(info.frames)).put("httpStatus", info.httpStatus)
                .put("elapsedMs", elapsedMs.coerceIn(0, 7 * 86_400_000L))
                .put("state", state.coerceIn(0, 4)).put("playWhenReady", playWhenReady).put("firstFrame", firstFrame)
            evidence?.let { report.put("evidence", it.json()) }
            queue?.let { store -> store.add(report); flushPlaybackErrors(store) }
        } }
    }

    private suspend fun flushPlaybackErrors(store: TelemetryQueue) = sender.withLock {
        if (!inForeground || !eventsBackoff.ready(SystemClock.elapsedRealtime()) || SystemClock.elapsedRealtime() - lastErrorUpload < 60_000L) return@withLock
        val batch = store.batch(day(), errorsOnly = true)
        if (batch.getJSONArray("events").length() == 0) return@withLock
        lastErrorUpload = SystemClock.elapsedRealtime()
        val accepted = sendEvents(batch)
        if (accepted) store.acknowledge(batch)
    }

    private fun sendEvents(batch: JSONObject, allowLegacyRetry: Boolean = true): Boolean = try {
        val withEvidence = evidenceSupported
        val request = Request.Builder().url(BuildConfig.TELEMETRY_URL)
            .post(telemetryWireBatch(batch, withEvidence).toString().toRequestBody("application/json".toMediaType())).build()
        var retryLegacy = false
        val accepted =
        client.newCall(request).execute().use { response ->
            eventsBackoff.result(response.code, response.header("Retry-After"), SystemClock.elapsedRealtime())
            val result = if (response.isSuccessful) JSONObject(response.body?.string().orEmpty()) else null
            if (result?.optBoolean("accepted") == true) evidenceSupported = result.optInt("playbackEvidence") >= 2
            retryLegacy = allowLegacyRetry && withEvidence && response.code == 400
            result?.optBoolean("accepted") == true
        }
        if (retryLegacy) { evidenceSupported = false; sendEvents(batch, allowLegacyRetry = false) } else accepted
    } catch (error: java.io.IOException) {
        eventsBackoff.result(0, null, SystemClock.elapsedRealtime()); throw error
    }

    fun uploadIdentity(app: Context): String = synchronized(queueLock) {
        (queue ?: TelemetryQueue(File(app.applicationContext.noBackupFilesDir, "telemetry")).also { queue = it }).install
    }

    /** Crash path persists only a type and SHA-256 fingerprint, delivered on the next foreground. */
    fun crash(error: Throwable) {
        if (!allowed) return
        runCatching {
            var root = error
            repeat(8) { root.cause?.let { cause -> if (cause !== root) root = cause } }
            val type = root.javaClass.name.take(160)
            val frame = root.stackTrace.firstOrNull { it.className.startsWith("com.bili.tv.") }
                ?: root.stackTrace.firstOrNull()
            val signature = type + ":" + frame?.className.orEmpty() + "#" + frame?.methodName.orEmpty()
            val hash = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
            queue?.add(event("crash").put("exception", type).put("fingerprint", hash))
        }
    }

    private fun day(at: Long = System.currentTimeMillis()): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(at))

    private fun event(kind: String, day: String = day()): JSONObject = dimensions()
        .put("id", UUID.randomUUID().toString()).put("day", day).put("kind", kind)

    private fun dimensions(): JSONObject = JSONObject()
        .put("version", BuildConfig.VERSION_NAME.take(80)).put("android", Build.VERSION.SDK_INT)
        .put("brand", safeDevice(Build.BRAND)).put("model", safeDevice(Build.MODEL))
        .put("channel", TelemetryDimensions.channel(BuildConfig.BUILD_TYPE))
        .put("environment", TelemetryDimensions.environment(Build.FINGERPRINT, Build.MODEL, Build.HARDWARE))

    private fun safeDevice(value: String): String = value.filter { it >= ' ' }.take(80).ifBlank { "unknown" }
}
