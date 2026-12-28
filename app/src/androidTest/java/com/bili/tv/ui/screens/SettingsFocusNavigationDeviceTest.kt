package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.ui.navigation.RootDestination
import com.bili.tv.ui.navigation.SideNavigation
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Rule
import org.junit.Test

class SettingsFocusNavigationDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sidebarRightAndContentUpTargetTheSelectedSettingsTab() {
        val navigation = FocusRequester()
        val selectedTab = FocusRequester()

        compose.setContent {
            BiliTheme {
                Row(Modifier.fillMaxSize()) {
                    SideNavigation(
                        current = RootDestination.Settings,
                        onDestination = {},
                        selectedFocusRequester = navigation,
                        rightContentFocusRequester = selectedTab,
                        modifier = Modifier.width(68.dp),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        SettingsScreen(selectedTabFocusRequester = selectedTab)
                    }
                }
            }
        }

        compose.waitUntil(5_000) {
            runCatching { tab("general").assertExists() }.isSuccess
        }
        requestFocus(tab("playback"))
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithText("默认画质").assertIsDisplayed() }.isSuccess
        }

        val settingsItem = compose.onNodeWithTag("side-navigation-settings")
        requestFocus(settingsItem)
        settingsItem.assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        tab("playback").assertIsFocused()

        requestFocus(settingsItem)
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("side-navigation-avatar").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        tab("playback").assertIsFocused()

        compose.onNodeWithTag("side-navigation-avatar").let(::requestFocus)
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("side-navigation-mine").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        tab("playback").assertIsFocused()

        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("默认画质").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        tab("playback").assertIsFocused()
    }

    private fun tab(id: String) = compose.onNodeWithTag("settings-tab-$id")

    private fun requestFocus(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
        node.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }
}
