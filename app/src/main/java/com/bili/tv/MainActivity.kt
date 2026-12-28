package com.bili.tv

import android.os.Bundle
import android.os.Build
import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.ui.BiliApp
import com.bili.tv.ui.theme.BiliTheme

class MainActivity : ComponentActivity() {
    private var stopFrameMonitor: (() -> Unit)? = null
    private var lastImeVisible: Boolean? = null
    private val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        recordImeVisibility(source = "global_layout")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val originalCallback = window.callback
        window.callback = object : android.view.Window.Callback by originalCallback {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val trackedKey = event.keyCode in com.bili.tv.diagnostics.DIAGNOSTIC_TV_KEY_CODES
                if (event.action == KeyEvent.ACTION_DOWN && trackedKey)
                    com.bili.tv.diagnostics.DiagnosticTrace.lastInput = "${event.downTime}-${event.keyCode}-${event.repeatCount}"
                recordRemoteKey(event, trackedKey)
                val before = com.bili.tv.diagnostics.DiagnosticTrace.focusTarget
                val start = System.nanoTime()
                val consumed = originalCallback.dispatchKeyEvent(event)
                if (DiagnosticLogger.isRecording && trackedKey) {
                    DiagnosticLogger.event("input", "key_dispatch_end", mapOf("key" to event.keyCode, "action" to event.action,
                        "from" to before, "to" to com.bili.tv.diagnostics.DiagnosticTrace.focusTarget, "consumed" to consumed,
                        "dispatchMs" to (System.nanoTime() - start) / 1_000_000, "arrivalDelayMs" to android.os.SystemClock.uptimeMillis() - event.eventTime))
                }
                return consumed
            }
        }
        stopFrameMonitor = com.bili.tv.diagnostics.DiagnosticSystemMonitor.monitorFrames(this)
        configureFullscreen()
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)
        DiagnosticLogger.event(
            "window",
            "content_created",
            mapOf("restored" to (savedInstanceState != null)),
        )
        setContent {
            BiliTheme {
                BiliApp(onExitApp = ::finish)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
        DiagnosticLogger.event(
            category = "window",
            name = "focus_changed",
            fields = mapOf(
                "hasFocus" to hasFocus,
                "currentView" to describeView(currentFocus),
                "imeVisible" to isImeVisible(),
            ),
        )
        recordImeVisibility(source = "window_focus")
    }

    private fun configureFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Android 15+ enforces transparent edge-to-edge bars; keep the legacy setup below it.
        if (Build.VERSION.SDK_INT < 35) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                window.isStatusBarContrastEnforced = false
            }
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            DiagnosticLogger.event(
                "input",
                "back_key_down",
                mapOf(
                    "currentView" to describeView(currentFocus),
                    "imeVisible" to isImeVisible(),
                ),
            )
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun recordRemoteKey(event: KeyEvent, trackedKey: Boolean) {
        if (DiagnosticLogger.isRecording && trackedKey) {
            DiagnosticLogger.event("input", "remote_key", mapOf(
                "key" to KeyEvent.keyCodeToString(event.keyCode), "action" to event.action,
                "repeat" to event.repeatCount, "currentView" to describeView(currentFocus),
            ))
        }
    }

    override fun onDestroy() {
        window.decorView.viewTreeObserver.takeIf { it.isAlive }
            ?.removeOnGlobalLayoutListener(globalLayoutListener)
        stopFrameMonitor?.invoke()
        super.onDestroy()
    }

    private fun recordImeVisibility(source: String) {
        val visible = isImeVisible() ?: return
        if (visible == lastImeVisible) return
        lastImeVisible = visible
        DiagnosticLogger.event(
            category = "ime",
            name = "visibility_changed",
            fields = mapOf(
                "visible" to visible,
                "source" to source,
                "currentView" to describeView(currentFocus),
            ),
        )
    }

    private fun isImeVisible(): Boolean? = ViewCompat.getRootWindowInsets(window.decorView)
        ?.isVisible(WindowInsetsCompat.Type.ime())

    private fun describeView(view: View?): String {
        if (view == null) return "none"
        val idName = if (view.id == View.NO_ID) {
            "no-id"
        } else {
            runCatching { resources.getResourceEntryName(view.id) }.getOrDefault(view.id.toString())
        }
        return "${view.javaClass.simpleName}#$idName"
    }

}
