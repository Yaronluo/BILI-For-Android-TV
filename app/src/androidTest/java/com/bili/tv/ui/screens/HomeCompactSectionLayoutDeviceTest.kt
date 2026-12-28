package com.bili.tv.ui.screens

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.compactCardColumns
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeCompactSectionLayoutDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun nextSectionFollowsCardContentAcrossPhoneWidthsAndTvMode() {
        val width = mutableStateOf(1000)
        val compact = mutableStateOf(true)
        val focusState = HomeTabFocusState()
        val sections = listOf(
            HomeSection("我的追番", "", (1..5).map { video("追番$it") }),
            HomeSection("番剧推荐", "", (1..5).map { video("推荐$it") }),
        )
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1.5f, 1f),
                LocalCompactUi provides compact.value,
            ) {
                BiliTheme {
                    Box(Modifier.width(width.value.dp).height(580.dp).background(BiliBackground)) {
                        SectionFeed(
                            sections = sections, focusState = focusState, loggedIn = true,
                            onOpenVideo = {}, onOpenMyBangumi = {}, onOpenPgcIndex = {},
                            loadingMore = false, hasMore = false, loadMoreError = null,
                            onLoadMore = {}, onRetry = {}, navigationFocusRequester = null,
                            topFocusRequester = FocusRequester(), restoreDataReady = true,
                        )
                    }
                }
            }
        }
        for ((viewportWidth, compactMode) in listOf(700 to true, 1000 to true, 1150 to true, 1000 to false)) {
            compose.runOnIdle { width.value = viewportWidth; compact.value = compactMode }
            compose.waitForIdle()
            val columns = compactCardColumns(viewportWidth - 16f, 5, compactMode)
            val titleBottom = (1..columns).maxOf { index ->
                compose.onNodeWithText("追番$index").assertIsDisplayed()
                    .fetchSemanticsNode().boundsInRoot.bottom
            }
            val nextTop = compose.onNodeWithText("番剧推荐").assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot.top
            val gap = nextTop - titleBottom
            assertTrue("width=$viewportWidth compact=$compactMode gap=$gap", gap in 0f..120f)
            val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "screencap -p /data/local/tmp/home-section-$viewportWidth-$compactMode.png",
            )
            ParcelFileDescriptor.AutoCloseInputStream(screenshot).use { it.readBytes() }
        }
    }

    private fun video(title: String) = VideoItem(
        id = title, title = title, subtitle = "", description = "", duration = "全12话",
        category = "番剧", views = "", accentStart = 0xFF355B86, accentEnd = 0xFF334466,
        videoUrl = "", isPgc = true, watchedEpisodeLabel = "第1话", progressSeconds = 30,
    )
}
