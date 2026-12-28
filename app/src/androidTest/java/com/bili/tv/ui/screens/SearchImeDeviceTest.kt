package com.bili.tv.ui.screens

import android.app.Activity
import android.view.KeyEvent
import android.widget.EditText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.ui.components.FocusButton
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SearchImeDeviceTest {
    @get:Rule val compose = createComposeRule()

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
        Thread.sleep(220)
    }

    @Test fun confirmShowsKeyboardBackStaysHiddenReconfirmShowsAndSubmitDisposesEditor() {
        lateinit var activity: Activity
        var editing = false
        var submitted = ""
        compose.setContent {
            activity = LocalContext.current as Activity
            var query by remember { mutableStateOf("") }
            var isEditing by remember { mutableStateOf(false) }
            val input = remember { FocusRequester() }
            val content = remember { FocusRequester() }
            editing = isEditing
            Column(Modifier.fillMaxSize()) {
                SearchInput(query, input, true,
                    onMoveDown = { isEditing = false; content.requestFocus() },
                    editing = isEditing, onEditingChange = { isEditing = it },
                    onEditorMountedChange = {}, onFocusedChange = {}, onEditingStarted = {},
                    onQueryChange = { query = it },
                    onSubmit = { submitted = query; isEditing = false; content.requestFocus() },
                )
                FocusButton(text = "结果", focusRequester = content, onClick = {})
            }
        }
        fun visible(): Boolean {
            var result = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                result = ViewCompat.getRootWindowInsets(activity.window.decorView)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            return result
        }
        compose.onNode(hasText("搜索视频、UP主或关键词") and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.runOnIdle { assertFalse(editing) }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { visible() }
        compose.runOnIdle {
            assertTrue(editing)
            (activity.currentFocus as EditText).setText("java")
        }
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(3_000) { !visible() }
        Thread.sleep(700)
        assertFalse("Back must cancel any pending show retry", visible())
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { visible() }
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(3_000) { !visible() }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.runOnIdle { assertFalse(editing) }
        compose.onNodeWithText("结果").assertIsFocused()
        compose.onNode(hasText("java") and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { visible() }
        remote(KeyEvent.KEYCODE_ENTER)
        compose.waitUntil(3_000) { !visible() }
        compose.runOnIdle {
            assertEquals("java", submitted)
            assertFalse(editing)
        }
        compose.onNodeWithText("结果").assertIsFocused()
    }
}
