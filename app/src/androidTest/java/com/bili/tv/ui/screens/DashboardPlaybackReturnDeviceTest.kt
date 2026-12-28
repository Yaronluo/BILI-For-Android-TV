package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.*
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.navigation.*
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody

class DashboardPlaybackReturnDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun recommendedPlaybackThenHomeTabShowsNewLocalVideoBeforeCloudRefresh() {
        val context = compose.activity
        val auth = BiliAuthStore(context)
        val profile = if (auth.cookie.isBlank()) "guest" else "account:${auth.currentMid}"
        val prefs = context.getSharedPreferences("bili_dashboard", 0)
        val savedBanner = prefs.getBoolean("$profile:banner", true)
        val savedHidden = prefs.getStringSet("$profile:hidden", null)?.toSet()
        prefs.edit().putBoolean("$profile:banner", false)
            .putStringSet("$profile:hidden", DashboardRail.entries.filter { it != DashboardRail.Continue }.map { it.name }.toSet()).commit()
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"code":0,"data":{"list":[],"total":0,"has_more":false}}""".toResponseBody("application/json".toMediaType())).build()
        }.build())
        val fresh = VideoItem("BVnewRecommendation", "推荐刚看的新视频", "", "", "", "", "", 0, 0, "",
            aid = 100, bvid = "BVnewRecommendation", cid = 100, durationSeconds = 600)
        val state = HomeScreenState().apply {
            dashboard.reset(0); dashboard.pageLoaded = true; dashboard.pageRevision = 0; dashboard.bannerSucceeded(profile)
            dashboard.updatesPending = false; dashboard.updatesHandledCreatorToken = 0; dashboard.updatesHandledRevision = 0
            dashboard.rails = mapOf(DashboardRail.Continue to (1..5).map { id -> fresh.copy(
                id = "BVold$id", bvid = "BVold$id", aid = id.toLong(), title = "旧历史$id", progressSeconds = 30, watchedAt = id.toLong()) })
            loadedContentKey = "Recommended:0:0:1"; loadedTab = HomeTab.Recommended; loadedSessionRevision = 0
            remoteStateState.value = HomeRemoteState(loading = false, videos = listOf(fresh), hasMore = false)
        }
        var selected by mutableStateOf(HomeTab.Main)
        var playing by mutableStateOf<VideoItem?>(null)
        var activation by mutableStateOf(RouteActivation(10, RouteActivationReason.BACK_RESTORE))
        var mounted by mutableStateOf(true)
        val pgc = PgcPlaybackState()
        fun selectTab(title: String) {
            compose.onNode(hasText(title) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        try {
            compose.setContent { BiliTheme { if (mounted) CompositionLocalProvider(LocalRouteActivation provides activation) {
                if (playing == null) HomeScreen(state, pgc, { playing = it }, {}, {}, selected, { selected = it },
                    // The homepage must work independently of Mine's history snapshot.
                    localHistory = emptyList())
                else {
                    BackHandler {
                        state.dashboard.recordLocalPlayback(playing!!.copy(id = "${playing!!.bvid}-p1"), 4_800, 600_000, false, 0)
                        activation = RouteActivation(activation.sequence + 1, RouteActivationReason.BACK_RESTORE)
                        playing = null
                    }
                    FocusButton("推荐播放器", {})
                }
            } } }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            selectTab("推荐")
            compose.onNode(hasText(fresh.title) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.runOnIdle { assertEquals(fresh.bvid, playing?.bvid) }
            remote(KeyEvent.KEYCODE_BACK)
            compose.onNode(hasText(fresh.title) and hasClickAction()).assertIsFocused()
            selectTab("主页")
            compose.runOnIdle { assertEquals(HomeTab.Main, selected) }
            compose.onNode(hasText(fresh.title) and hasClickAction()).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(fresh.bvid, state.dashboard.rails.getValue(DashboardRail.Continue).first().bvid)
                assertEquals(4L, state.dashboard.rails.getValue(DashboardRail.Continue).first().progressSeconds)
            }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText(fresh.title) and hasClickAction()).assertIsFocused().assertIsDisplayed()
            val beforeReturn = compose.onNode(hasText(fresh.title) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { !state.focusState(HomeTab.Main).restoreVideoFocus }
            compose.onNode(hasText(fresh.title) and hasClickAction()).assertIsFocused().assertIsDisplayed()
            val afterReturn = compose.onNode(hasText(fresh.title) and hasClickAction()).fetchSemanticsNode().boundsInRoot
            assertEquals(beforeReturn.left, afterReturn.left, 2f)
            assertEquals(beforeReturn.top, afterReturn.top, 2f)
        } finally {
            compose.runOnIdle { mounted = false }
            field.set(null, original)
            prefs.edit().putBoolean("$profile:banner", savedBanner).apply {
                if (savedHidden == null) remove("$profile:hidden") else putStringSet("$profile:hidden", savedHidden)
            }.commit()
        }
    }

    @Test fun checkpointAndBackRestoreMiddleContinueCard() {
        val context = compose.activity
        val prefs = context.getSharedPreferences("bili_dashboard", 0)
        val saved = prefs.all.toMap()
        val auth = BiliAuthStore(context)
        val profile = if (auth.cookie.isBlank()) "guest" else "account:${auth.currentMid}"
        prefs.edit().putBoolean("$profile:banner", false)
            .putStringSet("$profile:hidden", DashboardRail.entries.filter { it != DashboardRail.Continue }.map { it.name }.toSet()).commit()
        val cards = (1..5).map { id -> VideoItem("BVreturn$id", "返回卡片$id", "", "", "", "", "", 0, 0, "",
            bvid = "BVreturn$id", cid = id.toLong(), progressSeconds = 30, durationSeconds = 600, watchedAt = (10 - id).toLong()) }
        val state = HomeScreenState().apply { dashboard.reset(0); dashboard.pageLoaded = true; dashboard.pageRevision = 0 }
        val focus = state.focusState(HomeTab.Main)
        val pgc = PgcPlaybackState()
        var playing by mutableStateOf<VideoItem?>(null)
        var history by mutableStateOf(cards)
        var activation by mutableStateOf(RouteActivation(reason = RouteActivationReason.BACK_RESTORE))
        var mounted by mutableStateOf(true)
        try {
            compose.setContent { BiliTheme { if (mounted) {
                if (playing == null) CompositionLocalProvider(LocalRouteActivation provides activation) {
                    val sidebar = remember { FocusRequester() }
                    Row(Modifier.fillMaxSize()) {
                        SideNavigation(RootDestination.Home, {}, sidebar,
                            requestInitialFocus = !focus.restoreVideoFocus, suspendFocus = focus.restoreVideoFocus)
                        Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalNavigationFocusRequester provides sidebar) {
                            HomeScreen(state, pgc, {}, {}, {}, HomeTab.Main, {}, localHistory = history,
                                onPlayVideo = { playing = it })
                        } }
                    }
                } else {
                    BackHandler {
                        // The player resolves an archive history card into its exact part.
                        val video = playing!!.copy(id = "${playing!!.bvid}-p2", partNumber = 2)
                        state.dashboard.recordLocalPlayback(video, 60_000, 600_000, false, 0)
                        history = listOf(video.copy(progressSeconds = 60, watchedAt = 100)) + history.filterNot { it.bvid == video.bvid }
                        activation = RouteActivation(activation.sequence + 1, RouteActivationReason.BACK_RESTORE)
                        playing = null
                    }
                    FocusButton("播放器操作", {})
                }
            } } }
            compose.waitUntil(10000) { state.dashboard.rails[DashboardRail.Continue]?.size == 5 }
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("返回卡片3").performScrollTo()
            compose.onNode(hasText("返回卡片3") and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.waitForIdle()
            val before = compose.onNode(hasText("返回卡片3") and hasClickAction()).fetchSemanticsNode().boundsInRoot
            repeat(3) {
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.runOnIdle { assertEquals("BVreturn3", playing?.id) }
                remote(KeyEvent.KEYCODE_BACK)
                compose.waitUntil(10000) { !focus.restoreVideoFocus }
                compose.onNode(hasText("返回卡片3") and hasClickAction()).assertIsFocused().assertIsDisplayed()
                val after = compose.onNode(hasText("返回卡片3") and hasClickAction()).fetchSemanticsNode().boundsInRoot
                assertEquals(before.left, after.left, 2f)
                assertEquals(before.top, after.top, 2f)
                // A delayed checkpoint/acknowledgement can arrive after restoration finishes.
                compose.runOnIdle {
                    history = history.map { if (it.bvid == "BVreturn3") it.copy(watchedAt = it.watchedAt + 1) else it }
                }
                android.os.SystemClock.sleep(250)
                compose.waitForIdle()
                compose.onNode(hasText("返回卡片3") and hasClickAction()).assertIsFocused()
                val settled = compose.onNode(hasText("返回卡片3") and hasClickAction()).fetchSemanticsNode().boundsInRoot
                assertEquals(before.left, settled.left, 2f)
                assertEquals(before.top, settled.top, 2f)
            }
        } finally {
            compose.runOnIdle { mounted = false }
            prefs.edit().clear().apply {
                saved.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Long -> putLong(key, value)
                    is Int -> putInt(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                } }
            }.commit()
        }
    }

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        android.os.SystemClock.sleep(160)
        compose.waitForIdle()
    }
}
