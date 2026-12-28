package com.bili.tv.ui.screens

import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.MainActivity
import com.bili.tv.data.FirstRunNoticeStore
import org.junit.Assert.assertTrue
import org.junit.Test

/** Validate the full application's displayed frames, without advancing a Compose test clock. */
class DiagnosticAppFocusDeviceTest {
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

    private fun button(label: String): AccessibilityNodeInfo? {
        var node = nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }
        while (node != null && !node.isClickable) node = node.parent
        // UiAutomation may retain the previous focus flag after a fast direction change.
        if (node != null && !node.refresh()) return null
        return node
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (!condition()) {
            assertTrue("Timed out waiting for actual window focus/paint", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(50)
        }
    }

    private fun click(label: String) {
        waitFor { button(label) != null }
        assertTrue(button(label)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun remote(key: Int) {
        val descriptor = instrumentation.uiAutomation.executeShellCommand("input keyevent $key")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
    }

    private fun assertFocusAndPaint(confirm: Boolean) {
        waitFor {
            val cancel = button("取消") ?: return@waitFor false
            val accept = button("确认") ?: return@waitFor false
            if (cancel.isFocused == confirm || accept.isFocused != confirm) return@waitFor false
            // This TV's UiAutomation.takeScreenshot can throw in ScreenCapture.asBitmap.
            // Shell screencap captures the same displayed surface without forcing a redraw.
            val descriptor = instrumentation.uiAutomation.executeShellCommand("screencap -p")
            val bitmap = android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@waitFor false
            try {
                fun background(node: AccessibilityNodeInfo): Int {
                    val bounds = Rect().also { node.getBoundsInScreen(it) }
                    return bitmap.getPixel(bounds.left + bounds.width() / 5, bounds.centerY())
                }
                val cancelColor = background(cancel)
                val acceptColor = background(accept)
                if (confirm) {
                    Color.red(cancelColor) < 100 && Color.red(acceptColor) > 190 && Color.green(acceptColor) < 166
                } else {
                    Color.red(cancelColor) > 190 && Color.green(cancelColor) > 190 && Color.red(acceptColor) < 100
                }
            } finally { bitmap.recycle() }
        }
    }

    @Test fun realAppClearDialogSinglePressUpdatesBothFocusAndDisplayedHighlight() {
        FirstRunNoticeStore(instrumentation.targetContext).acknowledge()
        ActivityScenario.launch(MainActivity::class.java).use {
            click("设置")
            click("问题反馈")
            repeat(3) {
                click("清理记录")
                assertFocusAndPaint(confirm = false)
                remote(KeyEvent.KEYCODE_DPAD_RIGHT)
                assertFocusAndPaint(confirm = true)
                remote(KeyEvent.KEYCODE_DPAD_LEFT)
                assertFocusAndPaint(confirm = false)
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor { button("清理记录")?.isFocused == true }
            }
        }
    }

    @Test fun realSettingsUploadEntryShowsConfirmationAndBackRestoresFocus() {
        FirstRunNoticeStore(instrumentation.targetContext).acknowledge()
        ActivityScenario.launch(MainActivity::class.java).use {
            click("设置")
            click("问题反馈")
            click("上传日志")
            assertFocusAndPaint(confirm = false)
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertFocusAndPaint(confirm = true)
            remote(KeyEvent.KEYCODE_BACK)
            waitFor { button("上传日志")?.isFocused == true }
        }
    }
}
