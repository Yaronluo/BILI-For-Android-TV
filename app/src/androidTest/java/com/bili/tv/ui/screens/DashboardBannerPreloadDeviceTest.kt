package com.bili.tv.ui.screens

import android.content.Context
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import coil.imageLoader
import com.bili.tv.data.AccountLibraryRepository
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.data.SavedAccount
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean

class DashboardBannerPreloadDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun loadsBeforeHomeAndContinuesAcrossPageDisposalWithoutSelectingAgain() = scenario(false)
    @Test fun sessionSwitchCancelsOldWorkAndCannotPublishItsLateResponse() = scenario(true)

    private fun scenario(switchAccount: Boolean) {
        val context = compose.activity
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val layout = context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
        val savedLayout = layout.all
        val authPrefs = context.getSharedPreferences("banner_preload_fixture_auth", Context.MODE_PRIVATE)
        authPrefs.edit().clear().commit()
        val auth = BiliAuthStore(authPrefs)
        auth.selectGuest()
        val library = AccountLibraryRepository()
        val state = DashboardState()
        val focus = HomeTabFocusState()
        val pgc = PgcPlaybackState()
        val top = FocusRequester()
        val gate = CountDownLatch(1)
        val pending = AtomicInteger()
        val indexRequests = AtomicInteger()
        val generation = AtomicInteger(1)
        val held = AtomicBoolean(false)
        val oldReturned = AtomicBoolean(false)
        val seasonBase = 1_000_000_000L + System.nanoTime() % 100_000_000L
        val artwork = java.io.File(context.cacheDir, "preloaded-banner-${System.nanoTime()}.png")
        val bitmap = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        artwork.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val cover = android.net.Uri.fromFile(artwork).toString()
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val phase = generation.get()
            if (chain.request().url.encodedPath == "/pgc/season/index/result") indexRequests.incrementAndGet()
            // Hold one transport only: cancelled calls must not exhaust OkHttp's host slots.
            val blocked = phase == 1 && chain.request().url.encodedPath == "/pgc/season/index/result" &&
                held.compareAndSet(false, true)
            if (blocked) {
                pending.incrementAndGet()
                if (!gate.await(90, TimeUnit.SECONDS)) throw java.io.IOException("Preload fixture timed out")
            }
            val body = if (chain.request().url.encodedPath == "/pgc/season/index/result") {
                val items = (1..12).joinToString(",") {
                    """{"season_id":${seasonBase + phase * 10_000 + it},"title":"预加载作品$phase-$it","ss_horizontal_cover":"$cover"}"""
                }
                """{"code":0,"data":{"list":[$items],"total":12,"has_next":false}}"""
            } else if (chain.request().url.encodedPath == "/pgc/view/web/season") {
                val id = chain.request().url.queryParameter("season_id")?.toLongOrNull() ?: 0L
                """{"code":0,"result":{"season_id":$id,"title":"预加载作品$phase","type":1,"ss_horizontal_cover":"$cover","episodes":[]}}"""
            } else """{"code":0,"data":{"list":[],"filter":[],"order":[],"total":0},"result":{"list":[]}}"""
            if (blocked) oldReturned.set(true)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        layout.edit().clear().putBoolean("guest:banner", true).putBoolean("account:7654322:banner", true).commit()
        var showHome by mutableStateOf(false)
        var mounted by mutableStateOf(true)
        var session by mutableIntStateOf(0)
        var opened: VideoItem? = null
        try {
            compose.setContent { BiliTheme {
                if (mounted) {
                    DashboardBannerPreloader(state, auth, session, library)
                    CompositionLocalProvider(LocalDashboardBannerPreloaded provides true,
                        LocalAccountLibrary provides library, LocalRouteActive provides showHome) {
                        Box(Modifier.fillMaxSize()) {
                            if (showHome) PersonalDashboard(state, focus, auth, session, pgc, top, null,
                                {}, {}, { opened = it })
                            else Text("其他页面")
                        }
                    }
                }
            } }
            compose.waitUntil(5000) { pending.get() > 0 && state.bannerLoading }
            compose.onNodeWithText("其他页面").assertIsDisplayed()
            compose.onNodeWithTag("dashboard-content").assertDoesNotExist()
            if (switchAccount) {
                generation.set(2)
                compose.runOnIdle {
                    auth.saveAccount(SavedAccount(7654322L, "预加载测试账号", "", "SESSDATA=preload-fixture"))
                    session++
                }
                try {
                    compose.waitUntil(20_000) { state.bannerProfile == "account:7654322" && !state.bannerLoading }
                } catch (failure: Throwable) {
                    throw AssertionError("session=${state.session}, profile=${state.bannerProfile}, loading=${state.bannerLoading}, " +
                        "error=${state.bannerError}, highlights=${state.highlights.size}, requests=${indexRequests.get()}", failure)
                }
                assertTrue(state.highlights.all { it.seasonId in (seasonBase + 20_001)..(seasonBase + 20_012) })
                val selected = state.highlights.map { it.seasonId }
                gate.countDown() // The old transport returns only after the new account has succeeded.
                compose.waitUntil(5000) { oldReturned.get() }
                compose.waitForIdle()
                compose.runOnIdle {
                    assertEquals(selected, state.highlights.map { it.seasonId })
                    assertEquals("account:7654322", state.bannerProfile)
                    assertNull(state.bannerError)
                }
                assertEquals(0L, layout.getLong("guest:bannerRound", 0L))
                assertEquals(1L, layout.getLong("account:7654322:bannerRound", 0L))
            } else {
                compose.runOnIdle { showHome = true }
                compose.onNodeWithText("正在挑选适合你的番剧与影视…").assertIsDisplayed()
                compose.onNodeWithText("重试").assertDoesNotExist()
                compose.runOnIdle { showHome = false }
                compose.runOnIdle { assertTrue(state.bannerLoading) }
                gate.countDown()
                compose.waitUntil(20_000) { state.highlights.isNotEmpty() && !state.bannerLoading }
                // Only the background owner exists here, so this cache entry proves artwork warming.
                compose.waitUntil(10_000) { context.imageLoader.memoryCache?.keys.orEmpty().any { it.key.contains(artwork.name) } }
                val selected = state.highlights.map { it.seasonId }
                val requests = indexRequests.get()
                compose.runOnIdle { showHome = true }
                compose.onNodeWithTag("dashboard-hero-detail").assertIsDisplayed()
                compose.runOnIdle {
                    assertEquals(selected, state.highlights.map { it.seasonId })
                    assertEquals(requests, indexRequests.get())
                }
                assertEquals(1L, layout.getLong("guest:bannerRound", 0L))
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                compose.onNodeWithTag("dashboard-hero-detail")
                    .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused().assertIsDisplayed()
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitForIdle()
                assertEquals(state.highlights[state.bannerIndex].seasonId, opened?.seasonId)
                // A deliberate refresh may choose another batch; route re-entry above must not.
                compose.runOnIdle { state.refreshToken++ }
                compose.waitUntil(20_000) { layout.getLong("guest:bannerRound", 0L) == 2L && !state.bannerLoading }
                assertNotEquals(selected, state.highlights.map { it.seasonId })
                assertTrue(state.highlights.size <= DASHBOARD_HIGHLIGHT_COUNT)
                compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
            }
        } finally {
            gate.countDown()
            compose.runOnIdle { mounted = false }
            compose.waitForIdle()
            field.set(null, original)
            authPrefs.edit().clear().commit()
            layout.edit().clear().apply {
                savedLayout.forEach { (key, value) -> when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Long -> putLong(key, value)
                    is Int -> putInt(key, value)
                    is Set<*> -> { @Suppress("UNCHECKED_CAST") putStringSet(key, value as Set<String>) }
                } }
            }.commit()
            artwork.delete()
        }
    }
}
