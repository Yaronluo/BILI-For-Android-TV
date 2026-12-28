package com.bili.tv.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class VideoCardLayoutDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun movieDateAndBothCountsHaveSeparateBoundsAcrossWidthsAndFontScales() {
        val scale = mutableStateOf(1f)
        val width = mutableStateOf(180)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale.value)) {
                VideoCard(
                    video("movie", "电影").copy(isPgc = true, seasonId = 1, seasonType = 2,
                        duration = "2026-10-02上映", views = "1234.5万播放", danmaku = "678.9万弹幕"),
                    {}, width = width.value.dp,
                )
            }
        }
        for (fontScale in listOf(1f, 1.5f, 2f)) {
            for (cardWidth in listOf(180, 218, 252)) {
                compose.runOnIdle { scale.value = fontScale; width.value = cardWidth }
                val date = compose.onNodeWithText("2026-10-02上映", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val views = compose.onNodeWithText("1234.5万", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val danmaku = compose.onNodeWithText("678.9万", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertTrue("date must be above views", date.bottom <= views.top)
                assertTrue("date must be above danmaku", date.bottom <= danmaku.top)
                assertTrue("counts must not overlap", views.right <= danmaku.left)
            }
        }
    }

    @Test
    fun twoLinesRemainVisibleAndShortTitlesReserveTheSameHeightAcrossFontScales() {
        val scale = mutableStateOf(1f)
        val width = mutableStateOf(180)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale.value)) {
                Column {
                    VideoCardTitle("短标题", Modifier.width(width.value.dp).testTag("short"))
                    VideoCardTitle("很长的视频标题包含中文 English 12345，应该保留完整的两行文字，超出部分才在第二行省略。".repeat(5),
                        Modifier.width(width.value.dp).testTag("long"))
                }
            }
        }
        for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
            for (cardWidth in listOf(180, 218, 240)) {
                compose.runOnIdle { scale.value = fontScale; width.value = cardWidth }
                val results = mutableListOf<TextLayoutResult>()
                compose.onNodeWithTag("long").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                val layout = results.single()
                assertEquals("scale=$fontScale width=$cardWidth", 2, layout.lineCount)
                assertFalse("first line must remain complete", layout.isLineEllipsized(0))
                assertTrue("only the second line should ellipsize", layout.isLineEllipsized(1))
                // didOverflowHeight also reports text exceeding maxLines, which is expected
                // for an ellipsized title. Check the rendered second line's bounds instead.
                assertTrue("second line must fit at scale=$fontScale width=$cardWidth",
                    layout.getLineBottom(1) <= layout.size.height + 1)
                val shortBounds = compose.onNodeWithTag("short").fetchSemanticsNode().boundsInRoot
                val longBounds = compose.onNodeWithTag("long").fetchSemanticsNode().boundsInRoot
                assertEquals("short and long titles must align metadata", shortBounds.height, longBounds.height, 1f)
                android.util.Log.i("VideoCardLayoutTest", "scale=$fontScale width=$cardWidth " +
                    "lines=${layout.lineCount} secondBottom=${layout.getLineBottom(1)} height=${layout.size.height} " +
                    "shortHeight=${shortBounds.height} longHeight=${longBounds.height}")
            }
        }
    }

    @Test
    fun remoteFocusAndConfirmationDoNotRemeasureCards() {
        val first = FocusRequester()
        var clicks = 0
        compose.setContent {
            Row {
                VideoCard(video("one", "短标题"), { clicks++ },
                    modifier = Modifier.testTag("one").focusRequester(first), width = 218.dp)
                VideoCard(video("two", "长标题很长很长很长很长很长很长很长很长很长很长"), {},
                    modifier = Modifier.testTag("two"), width = 218.dp)
            }
        }
        // A preceding pointer/touch check can leave the TV in touch mode. Enter remote mode
        // through a real Android key before asserting Compose keyboard focus.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_UP)
        compose.waitForIdle()
        compose.runOnIdle { first.requestFocus() }
        val initial = compose.onNodeWithTag("one").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("one").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("two").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("one").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, clicks) }
        val restored = compose.onNodeWithTag("one").fetchSemanticsNode().boundsInRoot
        assertEquals(initial.width, restored.width, 1f)
        assertEquals(initial.height, restored.height, 1f)
    }

    private fun video(id: String, title: String) = VideoItem(
        id = id, title = title, subtitle = "UP 主", description = "", duration = "01:23",
        category = "", views = "123", accentStart = 0, accentEnd = 0, videoUrl = "",
    )
}
