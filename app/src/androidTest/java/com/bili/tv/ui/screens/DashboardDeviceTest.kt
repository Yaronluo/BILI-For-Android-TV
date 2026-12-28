package com.bili.tv.ui.screens

import android.content.Context
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.SavedAccount
import com.bili.tv.data.BiliHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import com.bili.tv.model.VideoItem
import com.bili.tv.model.FollowedCreator
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import com.bili.tv.ui.navigation.SideNavigation
import com.bili.tv.ui.navigation.RootDestination
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Seeded content checks actual DPAD focus and return on the installed device. */
@Composable
private fun DashboardRestoredTheme(content: @Composable () -> Unit) {
    BiliTheme {
        CompositionLocalProvider(com.bili.tv.ui.LocalRouteActivation provides
            com.bili.tv.ui.RouteActivation(reason = com.bili.tv.ui.RouteActivationReason.BACK_RESTORE)) { content() }
    }
}

class DashboardDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun remote(key: Int) { InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key); compose.waitForIdle() }
    private fun focus(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }
    private fun card(id: Int) = VideoItem("ss$id", "作品$id", "更新至12话", "简介", "", "番剧", "", 0, 0, "",
        seasonId = id.toLong(), isPgc = true, landscapeCoverUrl = "https://example.invalid/episode.png", seasonLandscapeCoverUrl = "https://example.invalid/landscape.png", progressSeconds = 30, durationSeconds = 100, watchedAt = id.toLong())

    @Test fun coldPageAllowsNavigationWhileBannerRequestsArePending() = guest {
        val original = BiliHttpClient.client
        val clientField = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val release = java.util.concurrent.CountDownLatch(1)
        val accepted = java.util.concurrent.atomic.AtomicInteger()
        val recover = java.util.concurrent.atomic.AtomicBoolean(false)
        val fixture = original.newBuilder().addInterceptor { chain ->
            accepted.incrementAndGet()
            check(release.await(30, java.util.concurrent.TimeUnit.SECONDS))
            val body = if (recover.get() && chain.request().url.encodedPath == "/pgc/season/index/result") {
                val items = (1..12).joinToString(",") {
                    """{"season_id":${920_000 + it},"title":"加载完成作品$it","ss_horizontal_cover":"https://example.invalid/whole.jpg"}"""
                }
                """{"code":0,"data":{"list":[$items],"total":12,"has_next":false}}"""
            } else """{"code":-500}"""
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        clientField.set(null, fixture)
            var showing by mutableStateOf(true)
            var active by mutableStateOf(false)
            try {
                val state = DashboardState().apply { reset(1) }
                val focusState = HomeTabFocusState()
                var opened: VideoItem? = null
                compose.setContent { DashboardRestoredTheme {
                    CompositionLocalProvider(LocalRouteActive provides active) {
                        if (showing) PersonalDashboard(state, focusState, BiliAuthStore(compose.activity), 1,
                            PgcPlaybackState(), FocusRequester(), null, {}, { opened = it }, {}, listOf(card(1)))
                    }
                } }
                // The first frame must not pretend a request failed before it even started.
                compose.onNodeWithText("正在挑选适合你的番剧与影视…").assertIsDisplayed()
                compose.onNodeWithText("重试").assertDoesNotExist()
                assertEquals(0, accepted.get())
                compose.runOnIdle { active = true }
                compose.onNodeWithTag("dashboard-content").assertIsDisplayed()
                compose.onNodeWithTag("dashboard-loading").assertDoesNotExist()
                compose.waitUntil(5000) { accepted.get() > 0 }
                compose.runOnIdle {
                    assertTrue("Banner network request is still pending", state.bannerLoading)
                    assertFalse("This is a cold page, not a restored snapshot", state.pageLoaded)
                }
                compose.onNodeWithText("正在挑选适合你的番剧与影视…").assertIsDisplayed()
                compose.onNodeWithText("重试").assertDoesNotExist()
                compose.onNodeWithText("作品1").performScrollTo()
                focus("作品1")
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(1L, opened?.seasonId)
                release.countDown()
                compose.waitUntil(20_000) { state.bannerRetryVisible }
                compose.onNodeWithText("重试").performScrollTo().assertIsDisplayed()
                recover.set(true)
                remote(KeyEvent.KEYCODE_DPAD_UP)
                focus("重试")
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(20_000) { state.highlights.isNotEmpty() && !state.bannerLoading }
                compose.onNodeWithText("重试").assertDoesNotExist()
                compose.onNodeWithTag("dashboard-hero-detail").assertIsDisplayed()
            } finally {
                release.countDown()
                compose.runOnIdle { showing = false }
                compose.waitForIdle()
                clientField.set(null, original)
            }
    }

    @Test fun limitedContinuePreviewChildMovementAndReturnRestoreExactCard() = guest {
        val state = DashboardState().apply { reset(1); pageLoaded = true; pageRevision = 0; highlights = listOf(card(99)); bannerLoadedAt = System.currentTimeMillis() }
        val focusState = HomeTabFocusState()
        var child by mutableStateOf(false)
        var opened: VideoItem? = null
        compose.setContent { DashboardRestoredTheme {
            if (!child) PersonalDashboard(state, focusState, BiliAuthStore(compose.activity), 1, PgcPlaybackState(),
                FocusRequester(), null, { opened = it; child = true }, { opened = it; child = true }, {},
                (1..12).map(::card))
            else Column {
                Text("子页面")
                FocusButton("子操作一", {})
                FocusButton("返回主页", { child = false })
            }
        } }
        compose.waitUntil(10000) { state.rails[DashboardRail.Continue]?.size == 12 }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("作品12").performScrollTo()
        focus("作品12")
        compose.onNodeWithText("作品8").assertIsDisplayed()
        val heroBounds = compose.onNodeWithTag("dashboard-hero").fetchSemanticsNode().boundsInRoot
        val fifthBounds = compose.onNode(hasText("作品8") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("Fifth card must fit without horizontal scrolling", fifthBounds.right <= heroBounds.right + 1f)
        compose.onNodeWithText("作品7").assertDoesNotExist()
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onNode(hasText("作品9") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(9L, opened!!.seasonId)
        focus("子操作一")
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("返回主页") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { !focusState.restoreVideoFocus }
        compose.onNode(hasText("作品9") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(hasText("作品10") and hasClickAction()).assertIsFocused()
    }

    @Test fun editOrderHideSaveAndReopenPersists() = guest {
        val state = DashboardState().apply { reset(1); pageLoaded = true; pageRevision = 0; highlights = listOf(card(99)); bannerLoadedAt = System.currentTimeMillis() }
        compose.setContent { DashboardRestoredTheme { PersonalDashboard(state, HomeTabFocusState(), BiliAuthStore(compose.activity),
            1, PgcPlaybackState(), FocusRequester(), null, {}, {}, {}) } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("编辑主页").performScrollTo()
        focus("编辑主页"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("热门横幅") and hasClickAction()).assertIsFocused()
        assertRowPaint("热门横幅", false)
        repeat(5) { remote(KeyEvent.KEYCODE_DPAD_DOWN) }
        compose.onNode(hasText("最爱的UP主") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        assertTrue("Footer must retain its full button height",
            compose.onNode(hasText("完成") and hasClickAction()).fetchSemanticsNode().boundsInRoot.height > 48f)
        repeat(5) { remote(KeyEvent.KEYCODE_DPAD_UP) }
        compose.onNode(hasText("热门横幅") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("继续播放") and hasClickAction()).assertIsFocused()
        val before = compose.onNode(hasText("继续播放") and hasClickAction()).fetchSemanticsNode().boundsInRoot.top
        longConfirm()
        compose.onNodeWithText("↑ ↓ 移动栏目 · 确认完成排序 · 返回取消").assertExists()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("继续播放") and hasClickAction()).assertIsFocused()
        val after = compose.onNode(hasText("继续播放") and hasClickAction()).fetchSemanticsNode().boundsInRoot.top
        assertTrue("The focused row must actually move down on screen", after > before)
        assertRowPaint("继续播放", true)
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onAllNodesWithText("继续播放").assertCountEquals(1)
        focus("完成"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { compose.activity.hasWindowFocus() }
        val prefs = compose.activity.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
        assertFalse(prefs.getBoolean("guest:banner", true))
        assertTrue(prefs.getString("guest:order", "")!!.startsWith("Bangumi,Continue"))
        focus("编辑主页"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("热门横幅") and hasClickAction()).assertIsFocused()
        compose.onNodeWithText("隐藏").assertExists()
        focus("恢复默认")
        val inactiveBanner = compose.onNode(hasText("热门横幅") and hasClickAction()).captureToImage().toPixelMap()
        assertTrue("Rows must clear their focus ring when the footer takes focus", inactiveBanner[1, inactiveBanner.height / 2].red < .5f)
        remote(KeyEvent.KEYCODE_BACK)
        compose.onNode(hasText("编辑主页") and hasClickAction()).assertIsFocused()
    }

    @Test fun bannerRemoteSwitchKeepsFocusAndConfirmOpensDetail() = guest {
        val artwork = java.io.File(compose.activity.cacheDir, "dashboard-solid-artwork.png")
        val bitmap = android.graphics.Bitmap.createBitmap(16, 10, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        artwork.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val wideArtwork = java.io.File(compose.activity.cacheDir, "dashboard-wide-artwork.png")
        val wideBitmap = android.graphics.Bitmap.createBitmap(64, 8, android.graphics.Bitmap.Config.ARGB_8888)
        wideBitmap.eraseColor(android.graphics.Color.BLUE)
        wideArtwork.outputStream().use { wideBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        wideBitmap.recycle()
        val state = DashboardState().apply {
            reset(1)
            pageLoaded = true; pageRevision = 0
            highlights = listOf(card(99).copy(seasonType = 1, episodeCount = 12,
                title = "用于检查标题两端渐变的非常长的番剧作品标题，不应突然截断出现",
                seasonEpisodeText = "全12话 · 每周一更新一话（完整集数说明）",
                rating = "9.2", publishedText = "2026年7月1日00:00", genreTags = listOf("音乐"),
                description = "这是一段用于检查横幅排版的作品简介，介绍故事背景、主要人物和作品特色。".repeat(8),
                seasonLandscapeCoverUrl = android.net.Uri.fromFile(artwork).toString()),
                card(100).copy(seasonLandscapeCoverUrl = android.net.Uri.fromFile(wideArtwork).toString())) + (101..108).map(::card)
            bannerLoadedAt = System.currentTimeMillis()
        }
        var opened: VideoItem? = null
        compose.setContent { DashboardRestoredTheme { PersonalDashboard(state, HomeTabFocusState(), BiliAuthStore(compose.activity),
            1, PgcPlaybackState(), FocusRequester(), null, {}, { fail("banner must open detail") }, { opened = it }) } }
        compose.waitForIdle()
        compose.waitUntil(5000) {
            val pixels = compose.onNodeWithTag("dashboard-hero").captureToImage().toPixelMap()
            pixels[(pixels.width * .985f).toInt(), (pixels.height * .4f).toInt()].red > .6f
        }
        val before = compose.onNodeWithTag("dashboard-hero").captureToImage().toPixelMap()
        val background = before[2, before.height - 2]
        val coverPixels = compose.onNodeWithTag("dashboard-hero-artwork").captureToImage().toPixelMap()
        val artworkBounds = compose.onNodeWithTag("dashboard-hero-artwork").fetchSemanticsNode().boundsInRoot
        val artworkTop = coverPixels[(coverPixels.width * .985f).toInt(), coverPixels.height / 4]
        val artworkBottom = coverPixels[(coverPixels.width * .985f).toInt(), coverPixels.height * 3 / 4]
        assertTrue("Artwork top must remain unfaded", artworkTop.red > .95f)
        assertTrue("Artwork must fill the right edge",
            coverPixels[(coverPixels.width * .985f).toInt(), coverPixels.height / 4].red > .95f)
        assertTrue("Artwork must remain bright above the narrow bottom fade", artworkBottom.red > .95f)
        val artworkEdge = coverPixels[(coverPixels.width * .985f).toInt(), (coverPixels.height * .96f).toInt()]
        assertTrue("Only the bottom edge must fade into the page", artworkEdge.red < .95f && artworkEdge.red > .3f)
        assertTrue("Artwork bottom edge must have no bright seam", coverPixels[(coverPixels.width * .985f).toInt(), coverPixels.height - 2].red < .15f)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("了解详细")
        compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
        val after = compose.onNodeWithTag("dashboard-hero").captureToImage().toPixelMap()
        val focusedBackground = after[2, after.height - 2]
        assertEquals("Hero focus must not paint a rectangular surface at the bottom", background.red, focusedBackground.red, .02f)
        assertEquals(background.green, focusedBackground.green, .02f)
        assertEquals(background.blue, focusedBackground.blue, .02f)
        compose.onNodeWithText("2026-07-01", substring = true).assertExists()
        compose.onAllNodesWithTag("dashboard-hero-dot").assertCountEquals(10)
        val heroBounds = compose.onNodeWithTag("dashboard-hero").fetchSemanticsNode().boundsInRoot
        val titleBounds = compose.onNodeWithTag("dashboard-hero-title").fetchSemanticsNode().boundsInRoot
        val metadataBounds = compose.onNodeWithTag("dashboard-hero-metadata").fetchSemanticsNode().boundsInRoot
        val descriptionBounds = compose.onNodeWithTag("dashboard-hero-description").fetchSemanticsNode().boundsInRoot
        assertTrue("Metadata must sit directly below the title", metadataBounds.top >= titleBounds.bottom && metadataBounds.top - titleBounds.bottom < 20f)
        val typesBounds = compose.onNodeWithTag("dashboard-hero-types").fetchSemanticsNode().boundsInRoot
        assertTrue("Types must follow metadata", typesBounds.top >= metadataBounds.bottom)
        assertTrue("Description must follow types", descriptionBounds.top >= typesBounds.bottom)
        compose.onNodeWithText("番剧 / 音乐").assertExists()
        compose.onNodeWithTag("dashboard-hero-title").assert(hasClickAction().not())
        assertTrue("Detail button must sit below description", compose.onNodeWithTag("dashboard-hero-detail").fetchSemanticsNode().boundsInRoot.top >= descriptionBounds.bottom)
        val dateBounds = compose.onNodeWithTag("dashboard-hero-date").getUnclippedBoundsInRoot()
        assertTrue("Date must stay near episode count", dateBounds.left - compose.onNodeWithText("12话", substring = true).getUnclippedBoundsInRoot().right <= androidx.compose.ui.unit.Dp(12f))
        assertTrue("Left copy must stay narrow", descriptionBounds.width < heroBounds.width * .4f)
        val leftInset = compose.onNodeWithTag("dashboard-hero-title").getUnclippedBoundsInRoot().left -
            compose.onNodeWithTag("dashboard-hero").getUnclippedBoundsInRoot().left
        assertTrue("Copy must sit close to the left edge", leftInset < androidx.compose.ui.unit.Dp(24f))
        assertEquals(heroBounds.right, compose.onNodeWithTag("dashboard-hero-artwork").fetchSemanticsNode().boundsInRoot.right, 1f)
        val textLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("dashboard-hero-title").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(textLayouts) }
        assertEquals(1, textLayouts.single().lineCount)
        textLayouts.clear()
        compose.onNodeWithTag("dashboard-hero-description").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(textLayouts) }
        assertEquals(5, textLayouts.single().lineCount)
        compose.onNodeWithText("12话", substring = true).assertExists()
        val episodeLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("全12话 · 每周一更新一话（完整集数说明）")
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(episodeLayouts) }
        assertFalse("Episode metadata must not be ellipsized", episodeLayouts.single().isLineEllipsized(0))
        assertTrue("Metadata can extend across the artwork", metadataBounds.width > titleBounds.width * 2)
        compose.onNodeWithText("★ 9.2 分", substring = true).assertExists()
        compose.onNodeWithText("切换作品", substring = true).assertDoesNotExist()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(1, state.bannerIndex)
        compose.waitUntil(5000) {
            val pixels = compose.onNodeWithTag("dashboard-hero-artwork").captureToImage().toPixelMap()
            pixels[(pixels.width * .98f).toInt(), pixels.height / 4].blue > .95f &&
                pixels[(pixels.width * .98f).toInt(), pixels.height / 4].red < .05f
        }
        assertEquals("Different source aspect ratios must share one fixed artwork viewport", artworkBounds,
            compose.onNodeWithTag("dashboard-hero-artwork").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
        compose.onNodeWithText("作品100").assertExists()
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(0, state.bannerIndex)
        compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
        compose.onNodeWithText("立即播放").assertDoesNotExist()
        compose.onNodeWithText("查看详情").assertDoesNotExist()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(99L, opened!!.seasonId)
    }

    @Test fun middleCardsMoveDownAndSidebarRightRestoresRealFocus() = guest {
        val state = DashboardState().apply { reset(1); pageLoaded = true; pageRevision = 0; highlights = listOf(card(99)); bannerLoadedAt = System.currentTimeMillis() }
        val savedFocus = HomeTabFocusState()
        val sidebar = FocusRequester()
        val top = FocusRequester()
        var sidebarFocused by mutableStateOf(false)
        compose.setContent { DashboardRestoredTheme { Row(Modifier.fillMaxSize()) {
            SideNavigation(RootDestination.Home, {}, sidebar, onReturnToContent = { savedFocus.requestSelectedVideoFocus() },
                onNavigationFocusChanged = { sidebarFocused = it }, modifier = Modifier.width(androidx.compose.ui.unit.Dp(68f)))
            Column(Modifier.weight(1f)) {
                FocusButton("顶部主页", {}, focusRequester = top)
                PersonalDashboard(state, savedFocus, BiliAuthStore(compose.activity), 1, PgcPlaybackState(), top, sidebar, {}, {}, {}, (1..12).map(::card))
            }
        } } }
        compose.waitUntil(10000) { state.rails[DashboardRail.Continue]?.size == 12 }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("作品12").performScrollTo()
        focus("作品12")
        // Hero title keeps its own left padding, so restore checks compare the title to itself
        // before/after the move instead of to the card edge.
        val heroTitleLeft = compose.onNodeWithTag("dashboard-hero-title").getUnclippedBoundsInRoot().left.value
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused().assertIsDisplayed()
        assertEquals(heroTitleLeft,
            compose.onNodeWithTag("dashboard-hero-title").getUnclippedBoundsInRoot().left.value, 1f)
        compose.runOnIdle { assertFalse("Returning to hero must not hand focus to sidebar", sidebarFocused) }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        for (title in listOf("作品11", "作品10")) {
            compose.onNodeWithText(title).performScrollTo()
            focus(title)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("登录") and hasClickAction()).assertIsFocused().assertIsDisplayed()
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNode(hasText("编辑主页") and hasClickAction()).assertIsFocused()
            // Return through DPAD so the lazy rail is composed before looking up its next card.
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText(title) and hasClickAction()).assertIsFocused().assertIsDisplayed()
        }
        compose.onNodeWithText("作品10").performScrollTo()
        focus("作品10")
        repeat(3) { remote(KeyEvent.KEYCODE_DPAD_LEFT) }
        compose.runOnIdle { assertTrue("Repeated Left must enter the sidebar", sidebarFocused) }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(hasText("作品12") and hasClickAction()).assertIsFocused()
    }

    @Test fun topTabsKeepFocusWhenEnteringAndLeavingDashboard() = guest {
        val state = HomeScreenState().apply { dashboard.reset(0); dashboard.highlights = listOf(card(99).copy(category = "样例")); dashboard.bannerLoadedAt = System.currentTimeMillis() }
        var selected by mutableStateOf(HomeTab.Main)
        val sidebar = FocusRequester()
        val pgc = PgcPlaybackState()
        compose.setContent { DashboardRestoredTheme { Row(Modifier.fillMaxSize()) {
            SideNavigation(RootDestination.Home, {}, sidebar, modifier = Modifier.width(androidx.compose.ui.unit.Dp(68f)))
            Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalNavigationFocusRequester provides sidebar) {
                HomeScreen(state, pgc, {}, {}, {}, selected, { selected = it })
            } }
        } } }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        for (title in listOf("推荐", "主页", "热门", "主页", "番剧", "主页", "影视", "主页")) {
            focus(title)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNode(hasText(title) and hasClickAction()).assertIsFocused()
        }
    }

    @Test fun middleHistoryCardsMoveToFollowingRailAndKeepColumnOnReturn() = guest {
        val state = DashboardState().apply {
            reset(1)
            pageLoaded = true; pageRevision = 0
            highlights = listOf(card(99))
            rails = mapOf(DashboardRail.Continue to (1..4).map(::card),
                DashboardRail.Bangumi to (11..15).map(::card), DashboardRail.Drama to (21..24).map(::card))
        }
        val fixturePrefs = compose.activity.getSharedPreferences("dashboard_navigation_fixture_auth", Context.MODE_PRIVATE)
        val auth = BiliAuthStore(fixturePrefs)
        auth.saveAccount(SavedAccount(1, "测试", "", "SESSDATA=fixture; DedeUserID=1"))
        try {
            // No network or user-account mutation: only exercise the real multi-rail layout.
            compose.setContent { DashboardRestoredTheme { CompositionLocalProvider(LocalRouteActive provides false) {
                PersonalDashboard(state, HomeTabFocusState(), auth, 1, PgcPlaybackState(), FocusRequester(), null, {}, {}, {})
            } } }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("作品2").performScrollTo(); focus("作品2")
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("作品12") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("作品2") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("作品2") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("作品13") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("作品23") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("作品13") and hasClickAction()).assertIsFocused()
            focus("作品15")
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNode(hasText("作品15") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("作品24") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("选择 UP 主") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("选择收藏夹") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("编辑主页") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("选择收藏夹") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("选择 UP 主") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("作品24") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("作品15") and hasClickAction()).assertIsFocused()
        } finally { fixturePrefs.edit().clear().commit() }
    }

    @Test fun creatorAvatarsSelectFiveMarkUpdatesAndOpenCorrectProfile() = guest {
        val state = DashboardState().apply {
            reset(1)
            pageLoaded = true; pageRevision = 0
            followedCreators = listOf(6L, 1L, 2L, 3L, 4L, 5L).map { FollowedCreator(it, "UP$it", "") }
            rails = mapOf(DashboardRail.Creators to dashboardChosenCreators(followedCreators, (1L..5L).toList()).map(::dashboardCreatorVideo))
            creatorUploads = mapOf(1L to 100L)
            highlights = listOf(card(99))
        }
        val prefs = compose.activity.getSharedPreferences("dashboard_creator_fixture_auth", Context.MODE_PRIVATE)
        val auth = BiliAuthStore(prefs)
        auth.saveAccount(SavedAccount(1, "测试", "", "SESSDATA=fixture; DedeUserID=1"))
        var opened: FollowedCreator? = null
        compose.activity.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE).edit()
            .putString("account:1:creators", "1,2,3,4,5").commit()
        try {
            compose.setContent { DashboardRestoredTheme { CompositionLocalProvider(LocalRouteActive provides false) {
                PersonalDashboard(state, HomeTabFocusState(), auth, 1, PgcPlaybackState(), FocusRequester(), null,
                    {}, {}, {}, onOpenCreator = { opened = it })
            } } }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            focus("了解详细")
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("UP1") and hasClickAction()).assertIsFocused()
            compose.onNodeWithTag("creator-update:1", useUnmergedTree = true).assertExists()
            val dot = compose.onNodeWithTag("creator-update:1", useUnmergedTree = true).captureToImage().toPixelMap()
            assertTrue("Update marker must actually paint pink", dot[dot.width / 2, dot.height / 2].red > .8f && dot[dot.width / 2, dot.height / 2].green < .6f)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1L, opened!!.mid)
            compose.onNodeWithTag("creator-update:1", useUnmergedTree = true).assertDoesNotExist()
            compose.runOnIdle { state.creatorUploads = mapOf(1L to 101L) }
            compose.onNodeWithTag("creator-update:1", useUnmergedTree = true).assertExists()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("选择 UP 主") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNode(hasText("UP1") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsFocused()
            remote(KeyEvent.KEYCODE_BACK)
            compose.onNodeWithText("选择关注的 UP 主").assertDoesNotExist()
            compose.waitUntil(5000) { compose.activity.hasWindowFocus() }
            compose.onNode(hasText("选择 UP 主") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNode(hasText("UP1") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsFocused()
            val firstAvatar = compose.onNode(hasText("UP1") and hasClickAction() and hasAnyAncestor(isDialog())).fetchSemanticsNode().boundsInRoot
            val secondAvatar = compose.onNode(hasText("UP2") and hasClickAction() and hasAnyAncestor(isDialog())).fetchSemanticsNode().boundsInRoot
            assertEquals(firstAvatar.top, secondAvatar.top, 1f)
            assertTrue(secondAvatar.left > firstAvatar.right)
            repeat(4) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
            compose.onNode(hasText("UP5") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsFocused()
            repeat(4) { remote(KeyEvent.KEYCODE_DPAD_LEFT) }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("UP6") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("最多选择 5 位，请先取消一位").assertExists()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNode(hasText("UP2") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("UP6") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            focus("保存选择"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.activity.hasWindowFocus() }
            compose.onNode(hasText("选择 UP 主") and hasClickAction()).assertIsFocused()
            compose.onNodeWithText("UP2").assertDoesNotExist()
            compose.onNodeWithText("UP6").assertExists()
            val layoutPrefs = compose.activity.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
            assertEquals(listOf(1L, 3L, 4L, 5L, 6L), dashboardCreatorIds(layoutPrefs.getString("account:1:creators", "")!!))
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("UP1") and hasClickAction()).assertIsFocused()
            repeat(4) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
            compose.onNode(hasText("UP6") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNode(hasText("UP6") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("选择收藏夹") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("编辑主页") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("选择收藏夹") and hasClickAction()).assertIsFocused()

        } finally { prefs.edit().clear().commit() }
    }

    @Test fun favoriteFoldersSaveFiveOpenExactFolderAndBackClosesPicker() = guest {
        val prefs = compose.activity.getSharedPreferences("dashboard_folder_fixture_auth", Context.MODE_PRIVATE)
        val auth = BiliAuthStore(prefs)
        auth.saveAccount(SavedAccount(1, "测试", "", "SESSDATA=fixture; DedeUserID=1"))
        val folders = (1L..6L).map { com.bili.tv.model.FavoriteFolder(it, "收藏$it", it.toInt()) }
        val state = DashboardState().apply { reset(1); pageLoaded = true; pageRevision = 0; favoriteFolders = folders; highlights = listOf(card(99)) }
        var opened: com.bili.tv.model.FavoriteFolder? = null
        try {
            compose.setContent { DashboardRestoredTheme { CompositionLocalProvider(LocalRouteActive provides false) {
                PersonalDashboard(state, HomeTabFocusState(), auth, 1, PgcPlaybackState(), FocusRequester(), null,
                    {}, {}, {}, onOpenFavorites = { opened = it })
            } } }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            focus("了解详细")
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            focus("选择收藏夹"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNode(hasText("收藏1") and hasClickAction()).assertIsFocused()
            repeat(5) { index ->
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                if (index < 4) remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            focus("保存选择"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { compose.activity.hasWindowFocus() }
            compose.onNode(hasText("选择收藏夹") and hasClickAction()).assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("收藏1") and hasClickAction()).assertIsFocused()
            repeat(4) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(5L, opened!!.id)
            remote(KeyEvent.KEYCODE_DPAD_UP)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNode(hasText("收藏1") and hasClickAction() and hasAnyAncestor(isDialog())).assertIsFocused()
            remote(KeyEvent.KEYCODE_BACK)
            compose.onNode(hasText("选择收藏夹") and hasClickAction()).assertIsFocused()
            val saved = compose.activity.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
            assertEquals("1,2,3,4,5", saved.getString("account:1:folders", ""))
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun independentFolderPageReturnsToPreviouslyFocusedVideo() = guest {
        val folder = com.bili.tv.model.FavoriteFolder(1, "独立收藏夹", 8)
        val state = FavoriteCollectionState().apply {
            page = 1; more = false
            resources = (1..8).map { id -> com.bili.tv.model.FavoriteResource("v$id", "作品$id", "",
                com.bili.tv.model.FavoriteResource.Kind.VIDEO, com.bili.tv.model.FavoriteResource.Status.PLAYABLE, "", card(id)) }
        }
        var child by mutableStateOf(false)
        var opened: VideoItem? = null
        compose.setContent { DashboardRestoredTheme {
            if (child) FocusButton("返回收藏内容", { child = false })
            else FavoriteCollectionScreen(folder, "fixture", 1, {}, { opened = it; child = true }, state)
        } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("作品6").performScrollTo()
        focus("作品6"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("ss6", opened!!.id)
        focus("返回收藏内容"); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("作品6") and hasClickAction()).assertIsFocused()
        compose.onNodeWithText("独立收藏夹").assertExists()
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(hasText("作品5") and hasClickAction()).assertIsFocused()
    }

    private fun longConfirm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val time = android.os.SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        instrumentation.sendKeySync(KeyEvent(time, time + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1))
        instrumentation.sendKeySync(KeyEvent(time, time + 620, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        compose.waitForIdle()
    }

    private fun assertRowPaint(title: String, moving: Boolean) {
        compose.waitUntil(2500) {
            compose.mainClock.advanceTimeBy(100)
            val pixels = compose.onNode(hasText(title) and hasClickAction()).captureToImage().toPixelMap()
            val border = pixels[1, pixels.height / 2]
            if (moving) border.red > .6f && border.green < .65f
            else border.red > .8f && border.green > .8f && border.blue > .8f
        }
    }

    private fun guest(test: () -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val auth = context.getSharedPreferences("bili_account_session", Context.MODE_PRIVATE)
        val layout = context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
        val savedMid = auth.getLong("current_mid", 0)
        val saved = layout.all.toMap()
        BiliAuthStore(context).selectGuest()
        layout.edit().clear().commit()
        // Product defaults hide every rail. Tests use both guest and isolated account:1
        // profiles, so explicitly enable their fixture rails without changing real accounts.
        layout.edit()
            .putStringSet("guest:hidden", emptySet())
            .putStringSet("account:1:hidden", emptySet())
            .commit()
        try { test() } finally {
            auth.edit().putLong("current_mid", savedMid).commit()
            layout.edit().clear().apply {
                saved.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Long -> putLong(key, value)
                    is Int -> putInt(key, value)
                    is Set<*> -> { @Suppress("UNCHECKED_CAST") putStringSet(key, value as Set<String>) }
                } }
            }.commit()
        }
    }
}
