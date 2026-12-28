package com.bili.tv.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.imageLoader
import coil.request.Options
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.LocalRouteActivation
import com.bili.tv.ui.RouteActivation
import com.bili.tv.ui.RouteActivationReason
import com.bili.tv.ui.theme.BiliTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real image fetching, cache, pixels and DPAD: delayed images must not consume the fade. */
class DashboardHeroTransitionDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun delayedCoverRetainsOldFrameThenWarmAndInterruptedSwitchesStillBlend() {
        val context = compose.activity
        val originalLoader = context.imageLoader
        val gate = CompletableDeferred<Unit>()
        val blueStarted = AtomicBoolean()
        val fetches = AtomicInteger()
        val host = UUID.randomUUID().toString()
        val loader = originalLoader.newBuilder().components {
            add(object : Fetcher.Factory<Uri> {
                override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
                    if (data.scheme != "hero-test" || data.host != host) return null
                    return object : Fetcher {
                        override suspend fun fetch(): FetchResult {
                            fetches.incrementAndGet()
                            if (data.lastPathSegment == "error") throw java.io.IOException("Fixture artwork unavailable")
                            val blue = data.lastPathSegment == "blue"
                            if (blue) { blueStarted.set(true); gate.await() }
                            val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(if (blue) android.graphics.Color.BLUE else android.graphics.Color.RED)
                            return DrawableResult(BitmapDrawable(context.resources, bitmap), false, DataSource.DISK)
                        }
                    }
                }
            })
        }.build()
        Coil.setImageLoader(loader)
        val prefs = context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
        val savedBanner = prefs.getBoolean("guest:banner", true)
        val savedHidden = prefs.getStringSet("guest:hidden", null)?.toSet()
        prefs.edit().putBoolean("guest:banner", true)
            .putStringSet("guest:hidden", DashboardRail.entries.map { it.name }.toSet()).commit()
        val authPrefs = context.getSharedPreferences("hero_transition_auth", Context.MODE_PRIVATE)
        authPrefs.edit().clear().commit()
        fun card(id: Int, color: String) = VideoItem("ss$id", "$color 横幅", "", "", "", "番剧", "", 0, 0, "",
            seasonId = id.toLong(), seasonType = 1, seasonLandscapeCoverUrl = "hero-test://$host/$color")
        val state = DashboardState().apply {
            reset(1); pageLoaded = true; pageRevision = 0
            highlights = listOf(card(1, "red"), card(2, "blue"), card(3, "red"), card(4, "blue"), card(5, "error"))
            bannerSucceeded("guest")
        }
        var opened: VideoItem? = null
        try {
            compose.setContent { BiliTheme {
                CompositionLocalProvider(LocalDashboardBannerPreloaded provides true,
                    LocalRouteActivation provides RouteActivation(reason = RouteActivationReason.BACK_RESTORE)) {
                    PersonalDashboard(state, HomeTabFocusState(), BiliAuthStore(authPrefs), 1, PgcPlaybackState(),
                        FocusRequester(), null, {}, {}, { opened = it })
                }
            } }
            compose.waitUntil(10_000) { sample().red > .9f }
            compose.onAllNodesWithTag("dashboard-hero-dot").assertCountEquals(5)
            compose.onNodeWithTag("dashboard-hero-detail")
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.mainClock.autoAdvance = false
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.waitUntil(5_000) {
                compose.mainClock.advanceTimeByFrame()
                blueStarted.get()
            }
            compose.mainClock.advanceTimeBy(800)
            assertTrue("Old cover must remain until its replacement is ready", sample().red > .9f)
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("Confirm must open the visible work while the next image is pending", 1L, opened?.seasonId)
            assertEquals(0, state.bannerIndex)
            compose.mainClock.advanceTimeByFrame()
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeByFrame()
            gate.complete(Unit)
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodesWithText("blue 横幅").fetchSemanticsNodes().isNotEmpty()
            }
            compose.mainClock.advanceTimeBy(180)
            assertBlend("Cold image must begin its fade after decoding")
            compose.mainClock.advanceTimeBy(600)
            assertTrue(sample().blue > .9f)
            val loaded = fetches.get()
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.mainClock.advanceTimeBy(180)
            assertBlend("Memory-cached cover must still animate")
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(150)
            assertBlend("An interrupted fade must retain the visible cover")
            compose.mainClock.advanceTimeBy(700)
            assertTrue(sample().blue > .9f)
            assertEquals("Both warm covers should reuse decoded images", loaded, fetches.get())
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
            compose.mainClock.autoAdvance = true
            repeat(3) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
            assertEquals(4, state.bannerIndex)
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(0, state.bannerIndex)
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals(4, state.bannerIndex)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("error 横幅").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("Failed artwork must not keep the previous work's blue cover", sample().blue < .1f)
            compose.onNodeWithTag("dashboard-hero-detail").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(5L, opened?.seasonId)
        } finally {
            gate.complete(Unit)
            compose.mainClock.autoAdvance = true
            Coil.setImageLoader(originalLoader)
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

    private fun sample(): Color {
        val pixels = compose.onNodeWithTag("dashboard-hero-artwork").captureToImage().toPixelMap()
        return pixels[(pixels.width * .98).toInt(), pixels.height / 4]
    }

    private fun assertBlend(message: String) {
        val color = sample()
        assertTrue("$message: red=${color.red}, blue=${color.blue}", color.red > .03f && color.blue > .03f)
    }
}
