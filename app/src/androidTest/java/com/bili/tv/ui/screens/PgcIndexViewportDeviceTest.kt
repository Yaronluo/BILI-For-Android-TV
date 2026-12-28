package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PgcIndexViewportDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun remote(key: Int) {
        android.os.SystemClock.sleep(180)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }
    private fun assertWholeCard() {
        val card = compose.onNode(isFocused()).getUnclippedBoundsInRoot()
        val viewport = compose.onNodeWithTag("index-scroll-content").getUnclippedBoundsInRoot()
        assertTrue("poster title must be inside the real viewport: $card / $viewport", card.top >= viewport.top && card.bottom <= viewport.bottom)
    }
    @Test fun filtersToFirstPosterAndHorizontalMovementRevealCompleteCard() {
        val order = BiliApiClient.PgcIndexOrder("-1", "综合排序", "0")
        val filters = listOf("area" to "地区", "style" to "风格", "year" to "年份", "is_finish" to "付费").map { (field, label) ->
            BiliApiClient.PgcIndexFilter(field, label, listOf(BiliApiClient.PgcIndexOption("-1", "全部")))
        }
        val base = "MOVIE:-1:0" + filters.sortedBy { it.field }.joinToString("") { ":${it.field}=-1" }
        val state = PgcIndexScreenState(PgcIndexCategory.MOVIE).apply {
            conditionsState.value = BiliApiClient.PgcIndexConditions(filters, listOf(order))
            selectedOrderState.value = order
            selectedFiltersState.value = filters.associate { it.field to "-1" }
            loadedConditionsKey = "MOVIE:0"; loadedContentKey = "$base:0"; loadedContentBaseKey = base
            loadingState.value = false
            videosState.value = (1..40).map { VideoItem("ss$it", "索引电影$it", "", "", "", "", "", 0, 0, "", isPgc = true, seasonType = 2) }
            totalState.intValue = 40
        }
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalRouteActive provides false) {
            Box(Modifier.fillMaxWidth().height(600.dp)) { PgcIndexScreen(state, {}, {}) }
        } } }
        compose.onNode(hasText("电影") and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        repeat(6) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onNode(hasText("索引电影1") and hasClickAction()).assertIsFocused()
        assertWholeCard()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(hasText("索引电影2") and hasClickAction()).assertIsFocused()
        assertWholeCard()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("索引电影7") and hasClickAction()).assertIsFocused()
        assertWholeCard()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(hasText("索引电影2") and hasClickAction()).assertIsFocused()
        assertWholeCard()
        // Several offscreen rows force disposal/recomposition, unlike a two-row fixture.
        repeat(6) { row ->
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("索引电影${7 + row * 5}") and hasClickAction()).assertIsFocused()
            assertWholeCard()
        }
        repeat(6) { row ->
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("索引电影${27 - row * 5}") and hasClickAction()).assertIsFocused()
            assertWholeCard()
        }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(isFocused()).assertExists()
        repeat(5) {
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(isFocused()).assertExists()
        }
    }
}
