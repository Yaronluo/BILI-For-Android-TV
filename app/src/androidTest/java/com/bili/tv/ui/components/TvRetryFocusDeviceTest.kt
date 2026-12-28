package com.bili.tv.ui.components

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import com.bili.tv.ui.navigation.SideNavigation
import com.bili.tv.ui.navigation.RootDestination
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class TvRetryFocusDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun compactRetryReturnsFromSidebarWithoutReplacingNormalContentRestoration() {
        val registry = TvErrorFocusRegistry()
        val navigation = FocusRequester()
        val retry = FocusRequester()
        val card = FocusRequester()
        val showError = mutableStateOf(true)
        var contentRestores = 0
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                SideNavigation(current = RootDestination.Search, onDestination = {},
                    selectedFocusRequester = navigation, requestInitialFocus = false,
                    onReturnToContent = {
                        registry.requestFocus() || run { contentRestores++; card.requestFocus(); true }
                    })
                CompositionLocalProvider(LocalTvErrorFocusRegistry provides registry,
                    LocalNavigationFocusRequester provides navigation) {
                    Column(Modifier.align(Alignment.Center).padding(start = 100.dp)) {
                        Text("已有内容", Modifier.focusRequester(card).clickable {})
                        if (showError.value) TvErrorState(message = "下一页加载失败", compact = true,
                            focusRequester = retry, onRetry = {})
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        // Merely displaying a partial error must not override restoration to healthy content.
        compose.runOnIdle { navigation.requestFocus() }
        compose.onNodeWithContentDescription("搜索").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("已有内容").assertIsFocused()
        compose.runOnIdle { retry.requestFocus() }
        repeat(3) {
            compose.onNodeWithText("重试").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
            compose.onNodeWithContentDescription("搜索").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNodeWithText("重试").assertIsFocused()
        }
        compose.onNodeWithText("重试").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.runOnIdle { showError.value = false }
        compose.onNodeWithContentDescription("搜索").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("已有内容").assertIsFocused()
        compose.runOnIdle { assertEquals(2, contentRestores); assertFalse(registry.requestFocus()) }
    }

    @Test fun retryCanBeReenteredFromSidebarAfterMovingLeftAndDuringRetry() {
        val registry = TvErrorFocusRegistry()
        val navigation = FocusRequester()
        val loading = mutableStateOf(false)
        var requests = 0
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                SideNavigation(current = RootDestination.Search, onDestination = {},
                    selectedFocusRequester = navigation, requestInitialFocus = false,
                    onReturnToContent = { registry.requestFocus() })
                CompositionLocalProvider(LocalTvErrorFocusRegistry provides registry,
                    LocalNavigationFocusRequester provides navigation) {
                    TvErrorState(message = "timeout", modifier = Modifier.align(Alignment.Center),
                        loading = loading.value, onRetry = { requests++; loading.value = true })
                }
            }
        }
        // The sidebar intentionally gates entry for 600 ms when content owns initial focus.
        compose.mainClock.advanceTimeBy(1_000)
        repeat(3) {
            compose.onNodeWithText("重试").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
            compose.onNodeWithContentDescription("搜索").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            compose.onNodeWithText("重试").assertIsFocused()
        }
        compose.onNodeWithText("重试").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("正在重试…").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithContentDescription("搜索").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("正在重试…").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun busyRetryKeepsRemoteFocusAndRejectsDuplicateConfirmation() {
        val loading = mutableStateOf(false)
        val focus = FocusRequester()
        var requests = 0
        compose.setContent {
            TvErrorState(message = "连接失败", loading = loading.value, focusRequester = focus,
                onRetry = { requests++; loading.value = true })
        }
        compose.onNodeWithText("重试").assertIsFocused().performClick()
        compose.onNodeWithText("正在重试…").assertIsFocused().performClick()
        compose.runOnIdle { assertEquals(1, requests); loading.value = false }
        compose.onNodeWithText("重试").assertIsFocused().performClick()
        compose.runOnIdle { assertEquals(2, requests) }
    }
}
