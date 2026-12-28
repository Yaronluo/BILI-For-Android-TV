package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.VideoCard
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real DPAD focus across the card renderers used by video, live, PGC and history pages. */
class CardFocusMotionDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cardsRiseAndReturnWithoutRemeasuringOrLosingRemoteFocus() {
        val first = FocusRequester()
        val sizes = mutableMapOf<Int, IntSize>()
        var clicks = 0
        val sample = VideoItem("sample", "作品", "UP 主", "", "01:23", "", "123", 0L, 0L, "")
        compose.setContent {
            BiliTheme {
                Row(Modifier.fillMaxSize().padding(28.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    for (index in 0..4) {
                        val modifier = Modifier.width(150.dp).testTag("card$index")
                            .onSizeChanged { sizes[index] = it }
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                        when (index) {
                            0 -> VideoCard(sample, { clicks++ }, modifier, width = null)
                            1 -> VideoCard(sample.copy(id = "live", liveRoomId = 1L), { clicks++ }, modifier, width = null)
                            2 -> PosterVideoCard(sample.copy(id = "poster", isPgc = true), { clicks++ }, modifier)
                            3 -> LandscapePosterVideoCard(sample.copy(id = "landscape", isPgc = true), modifier) { clicks++ }
                            4 -> HistoryVideoCard(sample.copy(id = "history"), { clicks++ }, modifier)
                        }
                    }
                }
            }
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun remote(key: Int) {
            instrumentation.sendKeyDownUpSync(key)
            compose.waitForIdle()
        }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.runOnIdle { first.requestFocus() }
        compose.waitForIdle()
        val baseline = (0..4).map { compose.onNodeWithTag("card$it").fetchSemanticsNode().boundsInRoot }
        val measured = sizes.toMap()
        for (index in 0..4) {
            val node = compose.onNodeWithTag("card$index")
            node.assertIsFocused().assertIsDisplayed()
            val raised = node.fetchSemanticsNode().boundsInRoot
            if (index > 0) {
                assertEquals("focus rectangle must remain stable", baseline[index].top, raised.top, 1f)
                assertEquals("focus width must remain stable", baseline[index].width, raised.width, 1f)
                // Read the rendered white cover ring, not transformed accessibility geometry.
                // The paint must still rise even though navigation coordinates stay fixed.
                val pixels = compose.onRoot().captureToImage().toPixelMap()
                val x = baseline[index].center.x.toInt().coerceIn(0, pixels.width - 1)
                val top = baseline[index].top.toInt()
                val ringTop = ((top - 20).coerceAtLeast(0)..(top + 10).coerceAtMost(pixels.height - 1))
                    .firstOrNull { y ->
                        val color = pixels[x, y]
                        color.red > .9f && color.green > .9f && color.blue > .9f
                    }
                assertNotNull("card $index must render its focused white ring", ringTop)
                assertTrue("card $index paint should rise", ringTop!! < top - 1)
                val previous = compose.onNodeWithTag("card${index - 1}").fetchSemanticsNode().boundsInRoot
                if (index > 1) assertEquals("previous card returns", baseline[index - 1].top, previous.top, 1f)
            }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            if (index < 4) remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_LEFT) }
        compose.onNodeWithTag("card0").assertIsFocused()
        val restored = compose.onNodeWithTag("card0").fetchSemanticsNode().boundsInRoot
        assertEquals(baseline[0].top, restored.top, 1f)
        assertEquals(baseline[0].width, restored.width, 1f)
        compose.runOnIdle {
            assertEquals("focus does not change layout size", measured, sizes)
            assertEquals(5, clicks)
        }
    }
}
