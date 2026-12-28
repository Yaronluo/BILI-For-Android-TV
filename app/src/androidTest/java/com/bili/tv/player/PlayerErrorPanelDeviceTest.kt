package com.bili.tv.player

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.ui.components.FocusButton
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlayerErrorPanelDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun localizedPlaybackHintKeepsItsHttpStatus() {
        val hint = "播放线路返回异常响应（HTTP 567），请稍后重试或更换网络。"
        compose.setContent {
            PlayerErrorPanel("视频连接持续失败", hint, onRetry = {}, onBack = {}, hintIsLocalized = true)
        }
        compose.onNodeWithText(hint).assertExists()
        compose.onNodeWithText("重新播放").assertIsFocused()
    }

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }

    @Test fun focusCannotEscapeToUnderlyingPlayerAndBothActionsRemainReachable() {
        val visible = mutableStateOf(true)
        var backgroundClicks = 0
        var retries = 0
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                FocusButton(text = "底层播放按钮", onClick = { backgroundClicks++ })
                if (visible.value) PlayerErrorPanel("视频加载失败", "请检查网络后重试。",
                    onRetry = { retries++; visible.value = false }, onBack = { visible.value = false })
            }
        }
        repeat(3) {
            compose.onNodeWithText("重新播放").assertIsFocused()
            listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT).forEach {
                remote(it)
                compose.onNodeWithText("重新播放").assertIsFocused()
            }
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNodeWithText("退出视频").assertIsFocused()
            listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT).forEach {
                remote(it)
                compose.onNodeWithText("退出视频").assertIsFocused()
            }
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
        }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, retries); assertEquals(0, backgroundClicks) }
    }

    @Test fun backExitsTheVideoInsteadOfRevealingTheUnderlyingToolbar() {
        val visible = mutableStateOf(true)
        var exits = 0
        compose.setContent {
            if (visible.value) PlayerErrorPanel("视频加载失败", "请稍后重试。", onRetry = {},
                onBack = { exits++; visible.value = false })
        }
        compose.onNodeWithText("重新播放").assertIsFocused()
        remote(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("重新播放").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun endedLiveWithSingleActionAlsoContainsFocus() {
        compose.setContent {
            PlayerErrorPanel("直播已结束", "主播已结束本场直播。", onRetry = {}, onBack = {},
                primaryText = "返回直播列表", showBack = false)
        }
        listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN).forEach {
            remote(it)
            compose.onNodeWithText("返回直播列表").assertIsFocused()
        }
        compose.onNodeWithText("退出视频").assertDoesNotExist()
    }
}
