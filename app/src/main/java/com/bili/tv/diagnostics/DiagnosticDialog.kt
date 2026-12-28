package com.bili.tv.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.KeyEvent

@Composable
internal fun DiagnosticDialogWindow(site: String) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    DisposableEffect(window) {
        val original = window?.callback
        val origin = DiagnosticTrace.fields() + mapOf("dialog" to site, "dialogInstance" to DiagnosticTrace.id())
        DiagnosticLogger.event("page", "dialog_opened", origin + mapOf("windowAvailable" to (window != null)))
        val callback = if (original == null) null else object : android.view.Window.Callback by original {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode !in DIAGNOSTIC_TV_KEY_CODES) return original.dispatchKeyEvent(event)
                if (event.action == KeyEvent.ACTION_DOWN) DiagnosticTrace.lastInput = "${event.downTime}-${event.keyCode}-${event.repeatCount}"
                val before = DiagnosticTrace.focusTarget
                val at = System.nanoTime()
                return original.dispatchKeyEvent(event).also { consumed ->
                    if (DiagnosticLogger.isRecording) DiagnosticLogger.event("input", "window_dispatch_end", origin + mapOf(
                        "key" to event.keyCode, "action" to event.action, "repeat" to event.repeatCount,
                        "from" to before, "to" to DiagnosticTrace.focusTarget, "consumed" to consumed,
                        "elapsedMs" to (System.nanoTime() - at) / 1_000_000))
                }
            }
        }
        if (callback != null && window != null) window.callback = callback
        onDispose {
            if (callback != null && window?.callback === callback) window.callback = original
            DiagnosticLogger.event("page", "dialog_closed", origin)
        }
    }
}
