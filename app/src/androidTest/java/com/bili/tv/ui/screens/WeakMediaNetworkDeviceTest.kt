package com.bili.tv.ui.screens

import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.MainActivity
import com.bili.tv.diagnostics.DiagnosticLogger
import org.junit.Assert.*
import org.junit.Test

/** Full app navigation and real Choreographer timing; no isolated player composition. */
class WeakMediaNetworkDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun nodes(): List<AccessibilityNodeInfo> {
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            result.add(node)
            repeat(node.childCount) { visit(node.getChild(it)) }
        }
        visit(instrumentation.uiAutomation.rootInActiveWindow)
        return result
    }
    private fun waitFor(timeout: Long = 30000, condition: () -> Boolean) {
        val until = android.os.SystemClock.elapsedRealtime() + timeout
        while (!condition()) {
            check(android.os.SystemClock.elapsedRealtime() < until) { "Timed out; visible texts: ${nodes().mapNotNull { it.text }.joinToString()}" }
            Thread.sleep(150)
        }
    }
    private fun text(value: String) = nodes().firstOrNull { it.text?.toString() == value }
    private fun isVideoCard(node: AccessibilityNodeInfo): Boolean {
        val bounds = android.graphics.Rect().also { node.getBoundsInScreen(it) }
        return node.contentDescription?.contains("，") == true && bounds.left > 150 && bounds.width() > 200 && bounds.height() > 100
    }
    private fun activate(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        check(target != null)
        if (target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        } else check(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    @Test fun realAppMediaTimeoutThenRemoteReplayRestoresPlayback() {
        TimeoutNetwork().use { network ->
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor { nodes().any(::isVideoCard) }
                val card = nodes().first(::isVideoCard)
                if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
                DiagnosticLogger.startRecording()
                val reproduction = com.bili.tv.diagnostics.DiagnosticTrace.reproductionId
                network.fail(mediaOnly = true)
                val before = network.accepted.get()
                activate(card)
                waitFor(60000) { text("重新播放") != null }
                assertTrue(network.accepted.get() > before)
                assertTrue(DiagnosticLogger.readRecent(800).any { line -> line.contains("ERROR_CODE_IO_NETWORK") && line.contains("reproduction=$reproduction") })
                network.restore()
                // The real error modal must initially own remote focus.
                assertTrue(nodes().any { node -> node.isFocused && (node.text?.toString() == "重新播放" || node.contentDescription?.toString() == "重新播放" || (0 until node.childCount).any { node.getChild(it)?.text?.toString() == "重新播放" }) })
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor(45000) { DiagnosticLogger.readRecent(800).any { line -> line.contains(" | player | first_frame") && line.contains("reproduction=$reproduction") } }
                assertNull(text("重新播放"))
            }
        }
    }
}
