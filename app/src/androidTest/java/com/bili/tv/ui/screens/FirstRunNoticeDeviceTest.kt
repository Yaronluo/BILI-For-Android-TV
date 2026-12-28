package com.bili.tv.ui.screens

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.MainActivity
import com.bili.tv.data.FirstRunNoticeStore
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verify first-run disclaimer focus and dismissal through the real TV input path. */
class FirstRunNoticeDeviceTest {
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
        var node = nodes().firstOrNull {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }
        while (node != null && !node.isClickable) node = node.parent
        if (node != null && !node.refresh()) return null
        return node
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (!condition()) {
            assertTrue("Timed out waiting for the first-run disclaimer", SystemClock.elapsedRealtime() < deadline)
            SystemClock.sleep(50)
        }
    }

    private fun remote(key: Int) {
        val descriptor = instrumentation.uiAutomation.executeShellCommand("input keyevent $key")
        android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
    }

    @Test
    fun upgradedNoticeRequiresNewAcknowledgementAndKeepsRemoteFocus() {
        val preferences = instrumentation.targetContext.getSharedPreferences(
            "bili_first_run_notice",
            Context.MODE_PRIVATE,
        )
        val currentKey = "acknowledged_telemetry_v6"
        val oldKey = "acknowledged_telemetry_v5"
        val hadCurrentKey = preferences.contains(currentKey)
        val hadOldKey = preferences.contains(oldKey)
        val previouslyAcknowledged = preferences.getBoolean(currentKey, false)
        val previouslyAcknowledgedOld = preferences.getBoolean(oldKey, false)
        assertTrue("Could not set up an installation that acknowledged v4", preferences.edit()
            .putBoolean(oldKey, true).remove(currentKey).commit())

        try {
            assertTrue("Old acknowledgement must not skip the updated notice",
                !FirstRunNoticeStore(instrumentation.targetContext).isAcknowledged())
            ActivityScenario.launch(MainActivity::class.java).use {
                waitFor { button("我已熟知")?.isFocused == true }

                remote(KeyEvent.KEYCODE_BACK)
                waitFor {
                    button("我已熟知")?.isFocused == true &&
                        !preferences.getBoolean(currentKey, false)
                }

                repeat(10) { remote(KeyEvent.KEYCODE_DPAD_DOWN); SystemClock.sleep(160) }
                waitFor {
                    nodes().any { node -> node.text?.toString()?.contains("开发者运营的服务器并保存") == true } &&
                        button("我已熟知")?.isFocused == true
                }
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                waitFor {
                    button("我已熟知") == null && preferences.getBoolean(currentKey, false)
                }
            }
            assertTrue("New acknowledgement must survive reopening the store",
                FirstRunNoticeStore(instrumentation.targetContext).isAcknowledged())
            ActivityScenario.launch(MainActivity::class.java).use {
                instrumentation.waitForIdleSync()
                assertTrue("Acknowledged notice must not reappear on the next launch",
                    button("我已熟知") == null)
            }
        } finally {
            val restore = preferences.edit()
            if (hadCurrentKey) restore.putBoolean(currentKey, previouslyAcknowledged) else restore.remove(currentKey)
            if (hadOldKey) restore.putBoolean(oldKey, previouslyAcknowledgedOld) else restore.remove(oldKey)
            assertTrue("Could not restore first-run notice state", restore.commit())
        }
    }
}
