package com.bili.tv.diagnostics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal object DiagnosticTrace {
    private val local = ThreadLocal<Map<String, Any?>>()
    @Volatile private var page: Map<String, Any?> = emptyMap()
    @Volatile var focusTarget: String = "none"
    @Volatile var reproductionId: String = "none"
    @Volatile var lastInput: String = "none"
    @Volatile private var pageAtNs = 0L
    @Volatile private var firstTarget = false
    fun id(): String = UUID.randomUUID().toString().take(12)
    fun fields(): Map<String, Any?> = (local.get() ?: page) + mapOf("reproduction" to reproductionId, "lastInput" to lastInput)
    fun pageEntered(name: String) {
        val old = page
        if (old.isNotEmpty()) DiagnosticLogger.event("page", "exit", old)
        page = mapOf("page" to name, "pageInstance" to id())
        pageAtNs = System.nanoTime(); firstTarget = false
        focusTarget = "none"
        DiagnosticLogger.event("page", "enter", page)
    }
    fun targetReady(target: String) {
        if (!firstTarget && pageAtNs > 0) {
            firstTarget = true
            DiagnosticLogger.event("page", "first_focus_target", mapOf("target" to target,
                "sinceEnterMs" to (System.nanoTime() - pageAtNs) / 1_000_000, "scope" to "focus_ready_not_all_content_loaded"))
        }
    }
    fun anonymousProfile(value: String): String = if (value.isBlank() || value == "guest") "guest" else
        java.security.MessageDigest.getInstance("SHA-256").digest((DiagnosticLogger.sessionId + ":" + value).toByteArray())
            .take(6).joinToString("") { "%02x".format(it) }

    fun <T> measure(category: String, name: String, details: Map<String, Any?> = emptyMap(), block: () -> T): T {
        val context = fields() + details + mapOf("operation" to name, "operationId" to id())
        val start = System.nanoTime()
        DiagnosticLogger.event(category, "operation_start", context)
        try {
            return block().also { DiagnosticLogger.event(category, "operation_end", context + mapOf(
                "result" to "success", "elapsedMs" to (System.nanoTime() - start) / 1_000_000)) }
        } catch (error: Throwable) {
            DiagnosticLogger.warning(category, "operation_end", context + mapOf("result" to "failed",
                "exception" to error.javaClass.simpleName, "elapsedMs" to (System.nanoTime() - start) / 1_000_000))
            throw error
        }
    }

    suspend fun <T> operation(category: String, name: String, details: Map<String, Any?> = emptyMap(), block: suspend () -> T): T {
        val parent = fields()
        val context = parent + details + mapOf("operation" to name, "operationId" to id(), "parentOperation" to parent["operationId"])
        return withContext(TraceContext(context)) {
            val start = System.nanoTime()
            DiagnosticLogger.event(category, "operation_start", context)
            try {
                block().also { result ->
                    val outcome = diagnosticResultFields(result)
                    DiagnosticLogger.event(category, "operation_end", outcome + mapOf("result" to if (outcome["items"] == 0 || result == null) "empty" else "success",
                        "elapsedMs" to (System.nanoTime() - start) / 1_000_000))
                }
            } catch (error: CancellationException) {
                DiagnosticLogger.event(category, "operation_end", mapOf("result" to "cancelled", "reason" to "coroutine_cancelled",
                    "elapsedMs" to (System.nanoTime() - start) / 1_000_000))
                throw error
            } catch (error: Throwable) {
                DiagnosticLogger.warning(category, "operation_end", mapOf("result" to "failed", "exception" to error.javaClass.simpleName,
                    "elapsedMs" to (System.nanoTime() - start) / 1_000_000))
                throw error
            }
        }
    }

    private class TraceContext(val fields: Map<String, Any?>) : ThreadContextElement<Map<String, Any?>?>,
        AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<TraceContext>
        override fun updateThreadContext(context: CoroutineContext): Map<String, Any?>? = local.get().also { local.set(fields) }
        override fun restoreThreadContext(context: CoroutineContext, oldState: Map<String, Any?>?) { local.set(oldState) }
    }
}
