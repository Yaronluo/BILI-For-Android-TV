package com.bili.tv.ui.screens

import android.content.Context
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.RouteActivation
import com.bili.tv.ui.RouteActivationReason
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real six-card policy output, displayed reasons, DPAD navigation and detail-return focus. */
class DashboardRecommendationsDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun sixSelectionsKeepTheirReasonsAndRestoreTheLastCardAfterDetail() = scenario(true)

    @Test fun fourMatchesAndNoUpdateStillShowSixCardsAndReturnToTheSixth() = scenario(false)

    private fun scenario(withUpdate: Boolean) {
        val context = compose.activity
        val prefs = context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
        val savedBanner = prefs.getBoolean("guest:banner", true)
        val savedHidden = prefs.getStringSet("guest:hidden", null)?.toSet()
        prefs.edit().putBoolean("guest:banner", true)
            .putStringSet("guest:hidden", DashboardRail.entries.map { it.name }.toSet()).commit()
        val authPrefs = context.getSharedPreferences("recommendation_fixture_auth", Context.MODE_PRIVATE)
        authPrefs.edit().clear().commit()
        val auth = BiliAuthStore(authPrefs)
        val art = java.io.File(context.cacheDir, "recommendation-fixture.png")
        val bitmap = android.graphics.Bitmap.createBitmap(160, 90, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(35, 65, 105))
        art.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val cover = android.net.Uri.fromFile(art).toString()
        fun card(id: Int, type: Int, tags: List<String>, title: String) = VideoItem("ss$id", title, "", "用于验证推荐规则、理由和遥控器返回的本地作品。", "", "", "",
            0, 0, "", seasonId = id.toLong(), seasonType = type, genreTags = tags,
            seasonLandscapeCoverUrl = cover)
        val seed = card(990, 1, listOf("漫画改", "搞笑", "社团", "运动"), "碧蓝之海 第二季")
        val followed = card(980, 1, listOf("推理"), "追番更新").copy(watchedEpisodeLabel = "第3话")
        val documentary = card(1, 3, listOf("人文", "运动", "社会"), "此志无双")
        val pool = listOf(documentary) + (if (withUpdate) listOf(followed.copy(seasonEpisodeText = "更新至4话")) else emptyList()) +
            (2..if (withUpdate) 9 else 5).map { card(it, 1, listOf("搞笑", "社团"), "社团喜剧$it") } +
            listOf(card(10, 1, listOf("奇幻"), "同门类新发现").copy(rating = "9.9"),
                card(11, 1, listOf("悬疑"), "候补新发现").copy(rating = "8.8"))
        val selections = dashboardRecommendations(pool, emptyList(), listOf(seed, followed), emptyMap(), 1)
        assertEquals(6, selections.size)
        if (!withUpdate) {
            assertEquals(4, selections.count { it.reason.kind == DashboardHighlightReasonKind.Taste })
            assertEquals(2, selections.count { it.reason.kind == DashboardHighlightReasonKind.Discovery })
        }
        val state = DashboardState().apply {
            reset(1); pageLoaded = true; pageRevision = 0
            highlights = selections.map { it.video }
            highlightReasons = selections.associate { it.video.seasonId to it.reason }
            bannerSucceeded("guest")
        }
        val focus = HomeTabFocusState()
        var detail by mutableStateOf(false)
        var opened: VideoItem? = null
        try {
            compose.setContent { BiliTheme {
                CompositionLocalProvider(LocalDashboardBannerPreloaded provides true,
                    LocalRouteActivation provides RouteActivation(reason = RouteActivationReason.BACK_RESTORE)) {
                    if (detail) {
                        BackHandler { focus.restoreVideoFocus = true; detail = false }
                        val requester = remember { FocusRequester() }
                        FocusButton("返回首页", { focus.restoreVideoFocus = true; detail = false }, Modifier.focusRequester(requester))
                        LaunchedEffect(Unit) { requester.requestFocus() }
                    } else PersonalDashboard(state, focus, auth, 1, PgcPlaybackState(), FocusRequester(), null,
                        {}, { fail("Hero must open detail, not start playback") }, { opened = it; detail = true })
                }
            } }
            compose.onNodeWithTag("dashboard-hero-detail")
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onAllNodesWithTag("dashboard-hero-dot").assertCountEquals(6)
            for (index in selections.indices) {
                assertEquals(index, state.bannerIndex)
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText(dashboardHighlightReasonText(selections[index].reason)).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
                compose.onNodeWithText("此志无双").assertDoesNotExist()
                if (index == 1) screenshot("dashboard-recommendations.png")
                if (index < selections.lastIndex) {
                    if (index == 0) compose.mainClock.autoAdvance = false
                    remote(KeyEvent.KEYCODE_DPAD_RIGHT)
                    if (index == 0) {
                        compose.mainClock.advanceTimeByFrame()
                        compose.waitForIdle()
                        // Each fading slide owns its original reason, including the outgoing one.
                        compose.waitUntil(5_000) {
                            compose.mainClock.advanceTimeByFrame()
                            compose.onAllNodesWithTag("dashboard-hero-slide-${selections[1].video.seasonId}")
                                .fetchSemanticsNodes().isNotEmpty()
                        }
                        selections.take(2).forEach { selection ->
                            compose.onNode(hasTestTag("dashboard-hero-reason") and hasAnyAncestor(
                                hasTestTag("dashboard-hero-slide-${selection.video.seasonId}")))
                                .assertTextEquals(dashboardHighlightReasonText(selection.reason))
                        }
                        compose.mainClock.advanceTimeBy(650)
                        compose.mainClock.autoAdvance = true
                    }
                }
            }
            val selected = selections.last().video.seasonId
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(selected, opened?.seasonId)
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5_000) { !focus.restoreVideoFocus }
            assertEquals(selections.lastIndex, state.bannerIndex)
            assertEquals(selections.map { it.video.seasonId }, state.highlights.map { it.seasonId })
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused().assertIsDisplayed()
            screenshot("dashboard-recommendations-return.png")
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(0, state.bannerIndex)
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals(5, state.bannerIndex)
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
        } finally {
            compose.mainClock.autoAdvance = true
            prefs.edit().putBoolean("guest:banner", savedBanner).apply {
                if (savedHidden == null) remove("guest:hidden") else putStringSet("guest:hidden", savedHidden)
            }.commit()
            authPrefs.edit().clear().commit()
        }
    }

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            java.io.File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
    }
}
