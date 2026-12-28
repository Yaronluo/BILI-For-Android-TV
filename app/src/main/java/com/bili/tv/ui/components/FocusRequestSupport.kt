package com.bili.tv.ui.components

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.delay

private const val DEFAULT_FOCUS_REQUEST_ATTEMPTS = 12
private const val DEFAULT_FOCUS_REQUEST_DELAY_MS = 16L

/**
 * Requests focus and waits until the focus callback confirms that it actually landed.
 *
 * A successful [FocusRequester.requestFocus] call only means that Compose accepted the request;
 * it does not guarantee that the target node became focused. Lazy content can also attach one or
 * more frames after the request. All TV restore paths should use this bounded helper instead of
 * treating "did not throw" as success.
 */
internal suspend fun requestFocusConfirmed(
    requester: FocusRequester,
    isFocused: () -> Boolean,
    attempts: Int = DEFAULT_FOCUS_REQUEST_ATTEMPTS,
    retryDelayMs: Long = DEFAULT_FOCUS_REQUEST_DELAY_MS,
): Boolean {
    if (isFocused()) return true
    val at = System.nanoTime()
    val target = System.identityHashCode(requester)
    var exception: String? = null
    repeat(attempts.coerceAtLeast(1)) { attempt ->
        runCatching { requester.requestFocus() }.onFailure { exception = it.javaClass.simpleName }
        withFrameNanos { }
        if (isFocused()) {
            com.bili.tv.diagnostics.DiagnosticLogger.event("focus", "request_confirmed", mapOf("requester" to target,
                "actualTarget" to com.bili.tv.diagnostics.DiagnosticTrace.focusTarget,
                "attempts" to attempt + 1, "elapsedMs" to (System.nanoTime() - at) / 1_000_000))
            return true
        }
        if (retryDelayMs > 0L) delay(retryDelayMs)
    }
    val success = isFocused()
    com.bili.tv.diagnostics.DiagnosticLogger.event("focus", "request_end", mapOf("requester" to target,
        "success" to success, "attempts" to attempts, "exception" to exception,
        "reason" to if (success) "confirmed" else if (exception != null) "request_rejected" else "focus_not_confirmed",
        "elapsedMs" to (System.nanoTime() - at) / 1_000_000))
    return success
}
