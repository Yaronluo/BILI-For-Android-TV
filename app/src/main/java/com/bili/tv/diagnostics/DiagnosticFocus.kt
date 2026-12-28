package com.bili.tv.diagnostics

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow

/** Uses a structural call site and per-mounted-target identity; never UI labels or input text. */
internal fun Modifier.diagnosticFocus(site: String): Modifier = composed {
    val target = remember { "$site#${DiagnosticTrace.id()}" }
    val bounds = remember { floatArrayOf(0f, 0f, 0f, 0f, 0f) }
    DisposableEffect(target) {
        onDispose {
            if (DiagnosticTrace.focusTarget == target) {
                DiagnosticLogger.event("focus", "target_unmounted", mapOf("target" to target))
                DiagnosticTrace.focusTarget = "none"
            }
        }
    }
    this.onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInWindow()
        bounds[0] = rect.left; bounds[1] = rect.top; bounds[2] = rect.width; bounds[3] = rect.height
        bounds[4] = 1f
    }.onFocusChanged { state ->
        if (state.isFocused && DiagnosticTrace.focusTarget != target) {
            val previous = DiagnosticTrace.focusTarget
            DiagnosticTrace.focusTarget = target
            DiagnosticTrace.targetReady(target)
            DiagnosticLogger.event("focus", "target_changed", mapOf("from" to previous, "to" to target,
                "bounds" to bounds.sliceArray(0..3).joinToString(","), "geometryAvailable" to (bounds[4] == 1f),
                "visible" to if (bounds[4] == 0f) null else (bounds[2] > 0 && bounds[3] > 0)))
        } else if (!state.isFocused && DiagnosticTrace.focusTarget == target) {
            DiagnosticLogger.event("focus", "target_lost", mapOf("target" to target))
            DiagnosticTrace.focusTarget = "none"
        }
    }.onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        if (DiagnosticLogger.isRecording && native.keyCode in 19..23) {
            DiagnosticLogger.event("input", "target_key_received", mapOf("target" to target,
                "key" to native.keyCode, "action" to native.action, "repeat" to native.repeatCount))
        }
        false
    }
}

internal fun Modifier.diagnosticPreviewKey(handler: (KeyEvent) -> Boolean): Modifier =
    onPreviewKeyEvent { event -> diagnoseKey(handler.javaClass.name, "preview", event, handler) }

internal val DIAGNOSTIC_TV_KEY_CODES = setOf(4, 19, 20, 21, 22, 23, 66, 85, 126, 127)

private fun diagnoseKey(site: String, phase: String, event: KeyEvent, handler: (KeyEvent) -> Boolean): Boolean {
    val native = event.nativeKeyEvent
    if (!DiagnosticLogger.isRecording || native.keyCode !in DIAGNOSTIC_TV_KEY_CODES) return handler(event)
    val before = DiagnosticTrace.focusTarget
    val at = System.nanoTime()
    return handler(event).also { consumed -> DiagnosticLogger.event("input", "handler_end", mapOf("handler" to site,
        "phase" to phase, "key" to native.keyCode, "action" to native.action, "repeat" to native.repeatCount,
        "from" to before, "to" to DiagnosticTrace.focusTarget, "consumed" to consumed,
        "elapsedMs" to (System.nanoTime() - at) / 1_000_000)) }
}
