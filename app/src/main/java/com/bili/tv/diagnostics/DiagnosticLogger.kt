package com.bili.tv.diagnostics

import androidx.core.content.edit

import android.content.Context
import android.app.ActivityManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.bili.tv.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privacy-safe, local-only diagnostic logging for the TV application.
 *
 * Logs are stored in the app's private files directory. Manual uploads require explicit user
 * confirmation; automatic diagnostic package uploads are not performed.
 * The logger deliberately avoids search text, cookies, request URLs, and account identifiers.
 */
object DiagnosticLogger {
    private const val LOG_TAG = "BiliDiagnostic"
    private const val DIRECTORY_NAME = "diagnostics"
    private const val INCIDENT_FILE_NAME = "incidents-recent.txt"
    private const val MAX_FIELD_LENGTH = 320
    private const val MAX_HEADER_FIELD_LENGTH = 8_192
    private const val MAX_CAUSE_CHAIN_LENGTH = 2_048
    private const val MAX_HTTP_BODY_FIELD_LENGTH = 32_768
    private const val MAX_STACK_LENGTH = 4_000
    private const val MAX_RECENT_INCIDENTS = 5

    private val lock = Any()
    private val accepted = AtomicLong()
    private val written = AtomicLong()
    private val dropped = AtomicLong()
    private val failures = AtomicLong()
    private val longestWaitMs = AtomicLong()
    private val writer = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(512),
        { runnable -> Thread(runnable, "bili-diagnostic-writer").apply { isDaemon = true } })
    private fun enqueue(action: () -> Unit) {
        val at = System.nanoTime()
        try { writer.execute {
            longestWaitMs.set(maxOf(longestWaitMs.get(), (System.nanoTime() - at) / 1_000_000))
            runCatching(action).onFailure { failures.incrementAndGet(); Log.e(LOG_TAG, "Diagnostic writer task failed", it) }
        } } catch (_: java.util.concurrent.RejectedExecutionException) { dropped.incrementAndGet() }
    }
    fun healthFields(): Map<String, Any?> = mapOf("accepted" to accepted.get(), "written" to written.get(),
        "dropped" to dropped.get(), "writeFailures" to failures.get(), "queueDepth" to writer.queue.size,
        "longestWaitMs" to longestWaitMs.get(), "incomplete" to (dropped.get() > 0 || failures.get() > 0))
    fun healthEvent() { event("diagnostics", "writer_health", healthFields()) }
    private val crashHandling = AtomicBoolean(false)
    private val sessionValue = UUID.randomUUID().toString().replace("-", "").take(10)

    @Volatile
    private var initialized = false
    @Volatile private var recordingValue = false
    @Volatile private var latestIncidentText: String? = null

    private lateinit var appContext: Context
    private lateinit var logDirectory: File
    private lateinit var store: DiagnosticStore

    val isRecording: Boolean get() = initialized && recordingValue
    val evidenceCount: Int get() = if (initialized) synchronized(lock) { store.evidenceCount() } else 0
    val crashCount: Int get() = if (initialized) synchronized(lock) { store.crashCount() } else 0

    fun consumeRecoveryNotice(): Boolean {
        if (!initialized) return false
        flush()
        val newest = synchronized(lock) {
            store.reports.listFiles().orEmpty().filter { it.name.startsWith("crash-") || it.name.startsWith("exit-") }
                .maxByOrNull { it.lastModified() }?.name
        } ?: return false
        val prefs = appContext.getSharedPreferences("diagnostic-exits", Context.MODE_PRIVATE)
        if (prefs.getString("noticed", null) == newest) return false
        prefs.edit { putString("noticed", newest) }
        return true
    }

    val sessionId: String
        get() = sessionValue

    fun install(context: Context) {
        synchronized(lock) {
            if (initialized) return
            appContext = context.applicationContext
            logDirectory = File(appContext.filesDir, DIRECTORY_NAME).apply { mkdirs() }
            store = DiagnosticStore(logDirectory, sessionId)
            recordingValue = store.isRecording
            initialized = true
        }

        installCrashHandler()
        enqueue { capturePreviousExit() }
        event(
            category = "app",
            name = "session_start",
            fields = mapOf(
                "version" to BuildConfig.VERSION_NAME,
                "versionCode" to BuildConfig.VERSION_CODE,
                "build" to BuildConfig.DIAGNOSTIC_BUILD_ID, "schema" to 2,
                "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
                "android" to "${Build.VERSION.RELEASE}/${Build.VERSION.SDK_INT}",
                "ime" to defaultInputMethod(),
            ),
        )
    }

    fun event(
        category: String,
        name: String,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        record(level = "I", category = category, name = name, fields = fields)
    }

    fun warning(
        category: String,
        name: String,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        record(level = "W", category = category, name = name, fields = fields)
    }

    fun error(
        category: String,
        name: String,
        throwable: Throwable? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        val errorId = UUID.randomUUID().toString()
        val errorFields = buildMap<String, Any?> {
            putAll(fields)
            put("errorId", errorId)
            throwable?.let {
                put("exception", it.javaClass.name)
                put("message", sanitize(it.message.orEmpty(), MAX_FIELD_LENGTH))
                put("stack", stackSummary(it))
                if (initialized) enqueue {
                    synchronized(lock) {
                        runCatching { store.saveEvidence("error", "errorId=$errorId\n${sanitizeKey(category)}/${sanitizeKey(name)}\n" + fullStack(it)) }
                            .onFailure { failure -> failures.incrementAndGet(); Log.e(LOG_TAG, "Unable to persist error evidence", failure) }
                    }
                }
            }
        }
        record(level = "E", category = category, name = name, fields = errorFields)
    }

    fun readRecent(maxLines: Int = 160): List<String> {
        if (!initialized) return emptyList()
        flush()
        return synchronized(lock) {
            runCatching { store.recent(maxLines.coerceIn(1, 500)) }.getOrDefault(emptyList())
        }
    }

    fun storageBytes(): Long {
        if (!initialized) return 0L
        flush()
        return synchronized(lock) {
            store.storageBytes()
        }
    }

    /** Persist a complete, sanitized technical artifact (for example a failed HTTP exchange). */
    fun evidence(kind: String, text: String) {
        if (!initialized) return
        val safeKind = sanitizeKey(kind)
        val safeText = DiagnosticPrivacy.text(text)
        enqueue {
            synchronized(lock) {
                runCatching { store.saveEvidence(safeKind, safeText) }
                    .onFailure { failure ->
                        failures.incrementAndGet()
                        Log.e(LOG_TAG, "Unable to persist diagnostic evidence", failure)
                    }
            }
        }
    }

    /**
     * Preserve the last user-visible failure even when the user uploads logs later without
     * pressing "start recording". Only bounded, sanitized fields are stored; full URLs and
     * credentials are still excluded.
     */
    fun incident(kind: String, fields: Map<String, Any?>) {
        if (!initialized) return
        val at = System.currentTimeMillis()
        val lines = buildList {
            add("kind=${sanitize(kind, 80)}")
            add("at=${SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(Date(at))}")
            add("session=$sessionId")
            add("reproduction=${sanitize(DiagnosticTrace.reproductionId, 80)}")
            fields.forEach { (key, value) ->
                if (value != null && key != "stack") {
                    add("${sanitizeKey(key)}=${sanitize(value.toString(), MAX_FIELD_LENGTH)}")
                }
            }
        }.joinToString("\n")
        val recent = (listOf(lines) + readIncidentText().orEmpty().split("\n---\n"))
            .filter { it.isNotBlank() }
            .take(MAX_RECENT_INCIDENTS)
            .joinToString("\n---\n")
        latestIncidentText = recent
        enqueue {
            synchronized(lock) {
                runCatching { File(logDirectory, INCIDENT_FILE_NAME).writeText(recent) }
                    .onFailure { failure ->
                        failures.incrementAndGet()
                        Log.e(LOG_TAG, "Unable to persist latest incident", failure)
                    }
            }
        }
    }

    fun reportProblemLabel(): String = diagnosticProblemLabel(readIncidentText())

    private fun recentIncidentSummary(): String =
        readIncidentText()?.lineSequence()
            ?.filter { it.isNotBlank() }
            ?.joinToString("\n") { sanitize(it, MAX_FIELD_LENGTH) }
            ?: "none"

    private fun readIncidentText(): String? = if (!initialized) null else runCatching {
        latestIncidentText ?: File(logDirectory, INCIDENT_FILE_NAME).takeIf { it.isFile }
            ?.readText()?.also { latestIncidentText = it }
    }.getOrNull()

    fun clear() {
        if (!initialized) return
        DiagnosticUploads.stop()
        DiagnosticUploads.forgetFinished()
        runOnWriterAndWait {
            synchronized(lock) {
                try {
                    store.clearAllLogs()
                    latestIncidentText = null
                    val exports = File(appContext.cacheDir, "diagnostic-exports")
                    check(!exports.exists() || exports.deleteRecursively()) { "导出的诊断包缓存未能删除，请重试" }
                    val uploads = File(appContext.cacheDir, "diagnostic-upload-active")
                    check(!uploads.exists() || uploads.deleteRecursively()) { "上传临时包未能删除，请重试" }
                    appContext.getSharedPreferences("diagnostic-receipt", Context.MODE_PRIVATE).edit { clear() }
                    // Preserve the exit timestamp watermark so a deleted old crash is not imported again.
                    appContext.getSharedPreferences("diagnostic-exits", Context.MODE_PRIVATE).edit { remove("noticed") }
                } finally {
                    recordingValue = store.isRecording
                    if (!recordingValue) DiagnosticTrace.reproductionId = "none"
                }
            }
        }
        event("diagnostics", "all_logs_cleared")
        flush()
    }

    fun startRecording() {
        check(initialized)
        writer.submit { synchronized(lock) { store.startRecording(); recordingValue = true } }.get(10, TimeUnit.SECONDS)
        DiagnosticTrace.reproductionId = DiagnosticTrace.id()
        event("diagnostics", "reproduction_start")
    }

    fun stopRecording(): File {
        check(initialized)
        event("diagnostics", "reproduction_end")
        return writer.submit<File> { synchronized(lock) { store.preserveRecording("user").also { recordingValue = false } } }.get(10, TimeUnit.SECONDS)
            .also { DiagnosticTrace.reproductionId = "none" }
    }

    fun exportReport(context: Context, problem: String = "其他问题"): File {
        check(initialized)
        return writer.submit<File> {
            synchronized(lock) {
                val directory = File(context.cacheDir, "diagnostic-exports").apply { mkdirs() }
                // Keep the currently shared package immutable. UI closes sharing before exporting again.
                directory.listFiles().orEmpty().filter { it.lastModified() < System.currentTimeMillis() - 24L * 60 * 60 * 1000 }
                    .forEach { it.delete() }
                directory.listFiles().orEmpty().filter { it.extension == "zip" }
                    .sortedByDescending { it.lastModified() }.drop(2).forEach { it.delete() }
                val id = java.util.UUID.randomUUID().toString()
                val metrics = context.resources.displayMetrics
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
                val summary = """
                    BILI DIAGNOSTIC REPORT v2
                    report=$id
                    build=${BuildConfig.DIAGNOSTIC_BUILD_ID}; variant=${BuildConfig.BUILD_TYPE}
                    writerHealth=${healthFields()}
                    retentionHealth=${store.health()}
                    lastUpload=${lastUploadReceipt()}
                    created=${SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())}
                    session=$sessionId
                    problem=${sanitize(problem, 100)}
                    app=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})
                    device=${sanitize("${Build.MANUFACTURER} ${Build.MODEL}", 100)}
                    android=${Build.VERSION.RELEASE}/${Build.VERSION.SDK_INT}
                    abi=${Build.SUPPORTED_ABIS.joinToString()}
                    display=${metrics.widthPixels}x${metrics.heightPixels}; density=${metrics.densityDpi}
                    memoryAvailable=${memory.availMem}; memoryTotal=${memory.totalMem}; lowMemory=${memory.lowMemory}
                    ime=${defaultInputMethod()}
                    recording=${store.isRecording}
                    retention=regular logs: 7 days / 16 MiB; evidence: newest 8 / 32 MiB
                    scope=all retained application diagnostics; not system-wide logcat
                    privacy=no cookies, tokens, search text or playback URLs intentionally collected
                    logical display metrics do not prove physical panel or video resolution
                """.trimIndent() + "\nincidents:\n" + recentIncidentSummary()
                val exportAt = System.nanoTime()
                store.export(File(directory, "bili-report-$id.zip"), summary).also {
                    event("diagnostics", "export_completed", mapOf("report" to id, "bytes" to it.length(),
                        "elapsedMs" to (System.nanoTime() - exportAt) / 1_000_000, "incomplete" to healthFields()["incomplete"]))
                }
            }
        }.get(30, TimeUnit.SECONDS)
    }

    private fun record(
        level: String,
        category: String,
        name: String,
        fields: Map<String, Any?>,
        synchronous: Boolean = false,
    ) {
        if (!initialized) {
            // Logging must never affect requests made before Application initialization.
            runCatching { Log.println(logPriority(level), LOG_TAG, "$category/$name") }
            return
        }
        // Capture event identity and values now; format/redact on the bounded writer.
        val sequence = accepted.incrementAndGet()
        val timestamp = System.currentTimeMillis()
        val snapshot = (DiagnosticTrace.fields() + fields + mapOf(
            "seq" to sequence, "monoMs" to System.nanoTime() / 1_000_000,
            "thread" to Thread.currentThread().name, "schema" to 2,
        )).mapValues { (_, value) -> value?.toString().orEmpty() }
        val write = {
            val line = formatLine(level, category, name, snapshot, timestamp)
            Log.println(logPriority(level), LOG_TAG, line)
            appendLine(line)
        }
        // Fatal exceptions must persist even if the worker cannot run before process exit.
        if (synchronous) write() else enqueue(write)
    }

    private fun appendLine(line: String) {
        if (!initialized) return
        synchronized(lock) {
            runCatching {
                logDirectory.mkdirs()
                store.append(line)
                recordingValue = store.isRecording
                if (!recordingValue) DiagnosticTrace.reproductionId = "none"
                written.incrementAndGet()
            }.onFailure { error ->
                failures.incrementAndGet()
                Log.e(LOG_TAG, "Unable to persist diagnostics", error)
            }
        }
    }

    private fun formatLine(
        level: String,
        category: String,
        name: String,
        fields: Map<String, String>,
        timestampMs: Long,
    ): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timestampMs))
        val details = fields.entries.joinToString(" ") { (key, value) ->
            val maxLength = when (key) {
                "stack" -> MAX_STACK_LENGTH
                "requestHeaders", "responseHeaders" -> MAX_HEADER_FIELD_LENGTH
                "causeChain" -> MAX_CAUSE_CHAIN_LENGTH
                "httpResponseBody" -> MAX_HTTP_BODY_FIELD_LENGTH
                else -> MAX_FIELD_LENGTH
            }
            "${sanitizeKey(key)}=${cleanText(DiagnosticPrivacy.field(key, value), maxLength)}"
        }
        return buildString {
            append(timestamp)
            append(" | s=")
            append(sessionId)
            append(" | ")
            append(level)
            append(" | ")
            append(sanitizeKey(category))
            append(" | ")
            append(sanitizeKey(name))
            if (details.isNotEmpty()) {
                append(" | ")
                append(details)
            }
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (crashHandling.compareAndSet(false, true)) {
                com.bili.tv.telemetry.Telemetry.crash(throwable)
                record(
                    level = "E",
                    category = "crash",
                    name = "uncaught_exception",
                    fields = mapOf(
                        "thread" to thread.name,
                        "exception" to throwable.javaClass.name,
                        "message" to throwable.message.orEmpty(),
                        "stack" to stackSummary(throwable),
                    ),
                    synchronous = true,
                )
                flush(timeoutMillis = 800L)
                synchronized(lock) {
                    runCatching {
                        store.saveEvidence("crash", "session=$sessionId\nthread=${sanitize(thread.name, 100)}\n" + fullStack(throwable))
                        if (store.isRecording) store.preserveRecording("crash")
                        recordingValue = false
                        val target = File(logDirectory, "reports/crash-context-${System.currentTimeMillis()}.zip")
                        store.export(File(logDirectory, "crash-pending.zip"), "crash session=$sessionId; writerHealth=${healthFields()}", includeEvidence = false)
                            .copyTo(target, overwrite = true)
                        File(logDirectory, "crash-pending.zip").delete()
                        store.pruneEvidence()
                    }
                }
            }
            if (previous != null) previous.uncaughtException(thread, throwable)
            else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
        }
    }

    private fun fullStack(throwable: Throwable): String {
        val stack = java.io.StringWriter().also { target -> PrintWriter(target).use { throwable.printStackTrace(it) } }.toString()
        val safe = DiagnosticPrivacy.text(stack)
        return if (safe.length > 256 * 1024) safe.take(256 * 1024) + "\n[Truncated at 256 KiB characters]" else safe
    }

    private fun capturePreviousExit() {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val prefs = appContext.getSharedPreferences("diagnostic-exits", Context.MODE_PRIVATE)
            val after = prefs.getLong("after", 0)
            val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val exits = manager.getHistoricalProcessExitReasons(null, 0, 8)
            exits.filter { it.timestamp > after && it.reason in listOf(
                android.app.ApplicationExitInfo.REASON_ANR,
                android.app.ApplicationExitInfo.REASON_CRASH,
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY,
            ) }.forEach { exit ->
                val trace = exit.traceInputStream?.use { String(it.readBytesLimited(256 * 1024), Charsets.UTF_8) }.orEmpty()
                synchronized(lock) {
                    store.saveEvidence("exit", DiagnosticPrivacy.text("timestamp=${exit.timestamp}\nreason=${exit.reason}\nstatus=${exit.status}\n${exit.description}\n$trace\n[System trace may be unavailable or bounded to 256 KiB]"))
                }
            }
            exits.maxOfOrNull { it.timestamp }?.let { prefs.edit { putLong("after", it) } }
        }.onFailure { Log.w(LOG_TAG, "Unable to read previous process exit", it) }
    }

    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() < limit) {
            val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun stackSummary(throwable: Throwable): String {
        val text = java.io.StringWriter().also { stringWriter ->
            PrintWriter(stringWriter).use { throwable.printStackTrace(it) }
        }.toString()
        return sanitize(text.replace('\n', ' ').replace('\r', ' '), MAX_STACK_LENGTH)
    }

    private fun defaultInputMethod(): String {
        if (!initialized) return "unknown"
        return runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty().ifBlank { "unknown" }.let { sanitize(it, 160) }
    }

    private val keyPattern = Regex("[^A-Za-z0-9_.-]")
    private val whitespacePattern = Regex("\\s+")
    private fun sanitizeKey(value: String): String = value
        .replace(keyPattern, "_").take(64).ifBlank { "unknown" }

    private fun sanitize(value: String, maxLength: Int): String =
        cleanText(DiagnosticPrivacy.text(value), maxLength)

    private fun cleanText(value: String, maxLength: Int): String = value
        .replace('\n', ' ').replace('\r', ' ').replace('|', '/')
        .replace(whitespacePattern, " ").trim().take(maxLength).ifBlank { "-" }

    private fun flush(timeoutMillis: Long = 1_500L) {
        if (!initialized) return
        runCatching {
            writer.submit {}.get(timeoutMillis, TimeUnit.MILLISECONDS)
        }
    }

    private fun runOnWriterAndWait(action: () -> Unit) {
        writer.submit(action).get(1_500L, TimeUnit.MILLISECONDS)
    }

    fun saveUploadReceipt(id: String) {
        if (initialized) appContext.getSharedPreferences("diagnostic-receipt", Context.MODE_PRIVATE).edit { putString("id", id); putLong("at", System.currentTimeMillis()) }
    }
    fun lastUploadReceipt(): String = if (!initialized) "none" else
        appContext.getSharedPreferences("diagnostic-receipt", Context.MODE_PRIVATE).getString("id", "none").orEmpty()

    private fun logPriority(level: String): Int = when (level) {
        "E" -> Log.ERROR
        "W" -> Log.WARN
        else -> Log.INFO
    }
}
