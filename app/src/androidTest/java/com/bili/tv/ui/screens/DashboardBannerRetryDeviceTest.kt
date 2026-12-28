package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.RouteActivation
import com.bili.tv.ui.RouteActivationReason
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Production loaders and real DPAD with isolated HTTP responses; no real account is modified. */
class DashboardBannerRetryDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun failedAccountReselectionRetainsHeroAndManualRefreshRecovers() = scenario(manual = true)

    @Test fun failedAccountReselectionRetriesAfterRealMinuteOnlyOnReentry() = scenario(manual = false)

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }

    @Test fun failedNetworkStillPublishesSixCachedPublicWorks() = scenario(manual = true, cached = true)

    private fun scenario(manual: Boolean, cached: Boolean = false) {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val recover = AtomicBoolean(false)
        val requests = AtomicInteger()
        val artwork = java.io.File(compose.activity.cacheDir, "banner-retry-fixture.png")
        val bitmap = android.graphics.Bitmap.createBitmap(16, 9, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        artwork.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val cover = android.net.Uri.fromFile(artwork).toString()
        val metadataFile = java.io.File(compose.activity.cacheDir, "dashboard-season-metadata-v2.bin")
        val savedMetadata = metadataFile.takeIf { it.exists() }?.readBytes()
        metadataFile.delete()
        if (cached) kotlinx.coroutines.runBlocking {
            DashboardMetadataStore(compose.activity).update((1..6).map { id ->
                VideoItem("ss${930000 + id}", "缓存作品$id", "", "", "", "番剧", "", 0, 0, "",
                    seasonId = 930000L + id, seasonType = 1, seasonLandscapeCoverUrl = cover)
            })
        }
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val index = request.url.encodedPath == "/pgc/season/index/result"
            if (index) requests.incrementAndGet()
            val body = if (index && recover.get()) {
                val items = (1..12).joinToString(",") {
                    """{"season_id":${910_000 + it},"title":"恢复作品$it","cover":"$cover","ss_horizontal_cover":"$cover"}"""
                }
                """{"code":0,"data":{"list":[$items],"total":12,"has_next":false}}"""
            } else if (manual && index) {
                """{"code":0,"data":{"list":[],"total":0,"has_next":false}}"""
            } else """{"code":-1,"message":"横幅换批失败测试"}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val layout = compose.activity.getSharedPreferences("bili_dashboard", 0)
        val savedLayout = layout.all
        layout.edit().putBoolean("guest:banner", true).commit()
        val authPrefs = compose.activity.getSharedPreferences("banner_retry_fixture_auth", 0)
        authPrefs.edit().clear().commit()
        val old = VideoItem("ss909999", "旧账号横幅", "", "", "", "番剧", "", 0, 0, "",
            seasonId = 909999L, isPgc = true, seasonLandscapeCoverUrl = cover)
        val state = DashboardState().apply {
            reset(0); pageLoaded = true; highlights = listOf(old); bannerSucceeded("account:7654321")
        }
        val focus = HomeTabFocusState()
        val auth = BiliAuthStore(authPrefs)
        val pgc = PgcPlaybackState()
        val top = FocusRequester()
        var active by mutableStateOf(true)
        var activation by mutableStateOf(RouteActivation(1, RouteActivationReason.SESSION_CHANGE))
        var opened: VideoItem? = null
        try {
            compose.setContent { BiliTheme {
                Column {
                    FocusButton("刷新主页", { state.refreshToken++ }, modifier = Modifier.focusRequester(top))
                    Box(Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalRouteActive provides active, LocalRouteActivation provides activation) {
                            PersonalDashboard(state, focus, auth, 0, pgc, top, null, {}, {}, { opened = it })
                        }
                    }
                }
            } }
            if (cached) {
                compose.waitUntil(20_000) { state.bannerProfile == "guest" && !state.bannerLoading }
                assertEquals(6, state.highlights.size)
                assertEquals(6, state.highlights.map { it.seasonId }.distinct().size)
                assertTrue(state.highlightReasons.values.all {
                    it.kind == DashboardHighlightReasonKind.Discovery && it.seedSeasonId == 0L
                })
                compose.onAllNodesWithTag("dashboard-hero-dot").assertCountEquals(6)
                return
            }
            compose.waitUntil(20_000) { state.bannerFailedProfile == "guest" && !state.bannerLoading }
            assertTrue(requests.get() > 0)
            assertEquals("account:7654321", state.bannerProfile)
            assertEquals(listOf(old.id), state.highlights.map { it.id })
            remote(KeyEvent.KEYCODE_DPAD_DOWN) // Enter remote input mode before focus checks.
            compose.onNodeWithTag("dashboard-hero-detail")
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused().assertIsDisplayed()
            val failedCount = requests.get()
            compose.runOnIdle { activation = RouteActivation(2, RouteActivationReason.ROOT_SWITCH) }
            compose.waitForIdle()
            assertEquals("Immediate reentry must respect the cooldown", failedCount, requests.get())
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
            recover.set(true)
            if (manual) {
                remote(KeyEvent.KEYCODE_DPAD_UP)
                compose.onNodeWithText("刷新主页").assertIsFocused()
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
            } else {
                val waitMs = (state.bannerFailedAtMs + DASHBOARD_BANNER_RETRY_MS + 250L - System.currentTimeMillis())
                    .coerceAtLeast(0L)
                android.os.SystemClock.sleep(waitMs)
                compose.waitForIdle()
                assertEquals("Remaining on Home must not poll after a minute", failedCount, requests.get())
                compose.runOnIdle { active = false }
                compose.waitForIdle()
                compose.runOnIdle {
                    activation = RouteActivation(3, RouteActivationReason.ROOT_SWITCH)
                    active = true
                }
            }
            compose.waitUntil(20_000) { state.bannerProfile == "guest" && !state.bannerLoading }
            assertTrue(requests.get() > failedCount)
            assertNull(state.bannerFailedProfile)
            assertFalse(state.highlights.any { it.id == old.id })
            assertTrue(state.highlights.isNotEmpty())
            if (manual) compose.onNodeWithText("刷新主页").assertIsFocused()
            else compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
            compose.onNodeWithTag("dashboard-hero-detail")
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(state.highlights[state.bannerIndex].seasonId, opened?.seasonId)
            val successfulCount = requests.get()
            val previousRound = layout.getLong("guest:bannerRound", 0L)
            compose.runOnIdle { state.refreshToken++ }
            compose.waitUntil(20_000) { layout.getLong("guest:bannerRound", 0L) > previousRound && !state.bannerLoading }
            assertTrue("Explicit refresh must reselect a successful batch", requests.get() > successfulCount)
            val refreshedCount = requests.get()
            val refreshedIds = state.highlights.map { it.seasonId }
            compose.runOnIdle { activation = RouteActivation(4, RouteActivationReason.ROOT_SWITCH) }
            compose.waitForIdle()
            assertEquals("Successful batches must survive ordinary reentry", refreshedCount, requests.get())
            assertEquals(refreshedIds, state.highlights.map { it.seasonId })
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
        } finally {
            compose.runOnIdle { active = false }
            compose.waitForIdle()
            field.set(null, original)
            authPrefs.edit().clear().commit()
            layout.edit().apply {
                if (savedLayout.containsKey("guest:banner")) putBoolean("guest:banner", savedLayout["guest:banner"] as Boolean)
                else remove("guest:banner")
            }.commit()
            artwork.delete()
            if (savedMetadata == null) metadataFile.delete() else metadataFile.writeBytes(savedMetadata)
        }
    }
}
