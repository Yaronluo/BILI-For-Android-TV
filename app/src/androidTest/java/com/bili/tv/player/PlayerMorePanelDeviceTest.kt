package com.bili.tv.player

import android.view.KeyEvent
import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class PlayerMorePanelDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun verticalRowsStayVisibleAndRemoteFocusCannotEscapeSideways() {
        compose.setContent { BiliTheme {
            val input = LocalInputModeManager.current
            LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
            MorePanel(null, BiliApiClient.VideoEngagementState(), {}, {}, true, false, false, null, {})
        } }
        compose.waitUntil(5000) { compose.onAllNodes(hasText("点赞") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        val labels = listOf("点赞", "投币", "收藏", "加入稍后再看")
        val rows = labels.map { compose.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().boundsInRoot }
        rows.zipWithNext().forEach { (previous, next) ->
            assertTrue(next.top >= previous.bottom)
            // Focus enlarges its row; centers stay aligned and width differs only by the focus paint.
            assertEquals(previous.center.x, next.center.x, 1f)
            assertEquals(previous.width, next.width, previous.width * 0.05f)
        }
        assertTrue(rows.last().bottom <= compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom)
        labels.forEachIndexed { index, label ->
            if (index > 0) remote(KeyEvent.KEYCODE_DPAD_DOWN)
            action(label).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            action(label).assertIsFocused()
        }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        action(labels.last()).assertIsFocused()
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        action("点赞").assertIsFocused()
        compose.onNodeWithText("视频详情").assertDoesNotExist()
    }

    @Test fun watchLaterKeepsFocusAndIgnoresRepeatedConfirmWhileBusy() {
        var added by mutableStateOf(false)
        var busy by mutableStateOf<MoreAction?>(null)
        var failure by mutableStateOf<String?>(null)
        var calls = 0
        compose.setContent { BiliTheme {
            val input = LocalInputModeManager.current
            LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
            MorePanel(busy, BiliApiClient.VideoEngagementState(), { action ->
                assertEquals(MoreAction.WATCH_LATER, action)
                calls++
                busy = action
            }, {}, true, added, false, failure, {})
        } }
        compose.waitUntil(5000) { compose.onAllNodes(hasText("点赞") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        action("加入稍后再看").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(1, calls); added = true; busy = null }
        action("移出稍后再看").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(2, calls); busy = null; failure = "测试失败"; added = false }
        compose.onNodeWithText("加载失败，确定重试").assertExists()
        action("加入稍后再看").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(3, calls) }
    }

    private fun action(label: String) = compose.onNode(hasText(label) and hasClickAction())
    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }
}
