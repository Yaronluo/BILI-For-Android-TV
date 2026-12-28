package com.bili.tv.ui.screens

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real public season/API on the connected TV; no response fixtures or network replacement. */
class PgcLongSeasonDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun conanFullSeasonLoadsAndRemoteCanSelectEarlyAndLastEpisodes() {
        val state = DetailScreenState()
        var selected: VideoItem? = null
        var backs = 0
        val started = SystemClock.elapsedRealtime()
        compose.setContent {
            BiliTheme {
                DetailScreen(
                    video = VideoItem(id = "ss33378", title = "名侦探柯南", subtitle = "", description = "",
                        duration = "", category = "番剧", views = "", accentStart = 0L,
                        accentEnd = 0L, videoUrl = "", isPgc = true, seasonId = 33378, seasonType = 1),
                    onBack = { backs++ }, onPlay = { item, _ -> selected = item },
                    onOpenVideo = {}, state = state,
                )
            }
        }
        compose.waitUntil(60000) { (state.page?.episodes?.size ?: 0) > 1000 }
        val episodes = state.page!!.episodes
        val loadMs = SystemClock.elapsedRealtime() - started
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(1)
        compose.onNodeWithText("选集 · 共 ${episodes.size} 集").assertExists()
        Log.i("PgcLongSeasonTest", "title=${state.page!!.video.title} episodes=${episodes.size} initialDetailMs=$loadMs series=${state.page!!.series.size}")

        // Request focus on a real visible episode, then drive actual Android DPAD events.
        remote(KeyEvent.KEYCODE_DPAD_UP)
        val first = episodes.first()
        compose.onNodeWithText(first.subtitle).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithText(first.subtitle).assertIsFocused()
        repeat(5) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onNodeWithText(episodes[5].subtitle).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(episodes[5].epId, selected?.epId) }

        // Verify the end is available too, without thousands of remote presses.
        compose.onNode(hasScrollAction() and hasAnyChild(hasText(episodes[5].subtitle)))
            .performScrollToIndex(episodes.lastIndex)
        compose.onNodeWithText(episodes.last().subtitle)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithText(episodes.last().subtitle).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(episodes.last().epId, selected?.epId) }
        remote(KeyEvent.KEYCODE_BACK)
        compose.runOnIdle { assertEquals(1, backs) }
        Log.i("PgcLongSeasonTest", "remote earlyEp=${episodes[5].epId} lastEp=${episodes.last().epId} back=passed")
    }

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }
}
