package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.SavedAccount
import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CardFocusScrollStabilityDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun video(index: Int) = VideoItem("video$index", "稳定卡片$index", "UP主", "", "01:23", "", "", 0L, 0L, "")
    private fun remote(key: Int) = InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
    private fun focus(index: Int) {
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("稳定卡片$index") and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }
    private fun rapidRoundTrips(firstIndex: Int, scrollPosition: () -> Float) {
        val samples = mutableListOf<Float>()
        samples += scrollPosition()
        compose.mainClock.autoAdvance = false
        try {
            repeat(24) { step ->
                remote(if (step % 2 == 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                repeat(3) {
                    compose.mainClock.advanceTimeByFrame()
                    compose.runOnIdle { samples += scrollPosition() }
                }
                val expected = if (step % 2 == 0) firstIndex + 1 else firstIndex
                compose.onNode(hasText("稳定卡片$expected") and hasClickAction()).assertIsFocused().assertIsDisplayed()
            }
            compose.mainClock.advanceTimeBy(1000)
            compose.runOnIdle { samples += scrollPosition() }
        } finally { compose.mainClock.autoAdvance = true }
        android.util.Log.i("CardScrollStability", "min=${samples.min()} max=${samples.max()} samples=$samples")
        assertTrue("horizontal focus moved the vertical viewport: $samples", samples.max() - samples.min() <= 0.001f)
    }

    @Test fun favoriteCollectionRapidLeftRightKeepsVerticalViewportStill() {
        val state = FavoriteCollectionState().apply {
            page = 1; more = false
            resources = (1..32).map { FavoriteResource("v$it", "稳定卡片$it", "", FavoriteResource.Kind.VIDEO,
                FavoriteResource.Status.PLAYABLE, "", video(it)) }
            selected = "v9"
        }
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalRouteActive provides false) {
            FavoriteCollectionScreen(FavoriteFolder(1L, "稳定收藏夹", 32), "", 0, {}, {}, state)
        } } }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(9)
        focus(9)
        val scroll = compose.onAllNodes(hasScrollAction()).onFirst()
        val range = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        rapidRoundTrips(9) { range.value() }
        compose.onNode(hasText("稳定卡片9") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_DOWN); compose.waitForIdle()
        compose.onNode(hasText("稳定卡片13") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_UP); compose.waitForIdle()
        compose.onNode(hasText("稳定卡片9") and hasClickAction()).assertIsFocused().assertIsDisplayed()
    }

    @Test fun dashboardRapidLeftRightKeepsVerticalViewportStill() {
        val prefs = compose.activity.getSharedPreferences("bili_dashboard", 0)
        val authPrefs = compose.activity.getSharedPreferences("card_scroll_fixture_auth", 0)
        val auth = BiliAuthStore(authPrefs)
        auth.saveAccount(SavedAccount(7654399L, "稳定测试", "", "SESSDATA=fixture; DedeUserID=7654399"))
        val profile = "account:7654399"
        prefs.edit().putBoolean("$profile:banner", false)
            .putStringSet("$profile:hidden", emptySet()).commit()
        val state = DashboardState().apply {
            reset(1); pageLoaded = true; pageRevision = 0
            rails = mapOf(DashboardRail.Continue to (1..5).map(::video),
                DashboardRail.Bangumi to (6..10).map(::video), DashboardRail.Drama to (11..15).map(::video),
                DashboardRail.Later to (16..20).map(::video))
        }
        try {
            compose.setContent { BiliTheme { CompositionLocalProvider(LocalRouteActive provides false) {
                PersonalDashboard(state, HomeTabFocusState(), auth, 1, PgcPlaybackState(), FocusRequester(), null, {}, {}, {})
            } } }
            val scroll = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            scroll.performScrollToIndex(1)
            focus(6)
            val range = scroll.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        rapidRoundTrips(6) { range.value() }
            compose.onNode(hasText("稳定卡片6") and hasClickAction()).assertIsFocused().assertIsDisplayed()
            remote(KeyEvent.KEYCODE_DPAD_DOWN); compose.waitForIdle()
            compose.onNode(hasText("稳定卡片11") and hasClickAction()).assertIsFocused().assertIsDisplayed()
            remote(KeyEvent.KEYCODE_DPAD_UP); compose.waitForIdle()
            compose.onNode(hasText("稳定卡片6") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        } finally {
            prefs.edit().remove("$profile:banner").remove("$profile:hidden").commit()
            authPrefs.edit().clear().commit()
        }
    }
}
