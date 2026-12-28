package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.ui.components.TvErrorState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AccountTabErrorDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun downFromTabFallsBackToRetryWhenTheSavedContentTargetDisappears() {
        val tabs = AccountTab.entries.associateWith { FocusRequester() }
        var attempts = 0
        compose.setContent {
            Column(Modifier.fillMaxSize()) {
                AccountTabBar(selectedTab = AccountTab.Bangumi, focusRequesters = tabs,
                    onFocused = { _, _ -> }, onSelect = {},
                    onDownFocusRequested = { attempts++; false })
                TvErrorState(message = "timeout", onRetry = {}, requestInitialFocus = false)
            }
            LaunchedEffect(Unit) { tabs.getValue(AccountTab.Bangumi).requestFocus() }
        }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText(AccountTab.Bangumi.title).assertIsFocused()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        compose.onNodeWithText("重试").assertIsFocused()
        compose.runOnIdle { assertEquals(1, attempts) }
    }
}
