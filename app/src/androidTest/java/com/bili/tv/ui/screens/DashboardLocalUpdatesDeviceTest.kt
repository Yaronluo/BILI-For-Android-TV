package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.*
import com.bili.tv.model.*
import com.bili.tv.ui.*
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.theme.BiliTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DashboardLocalUpdatesDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun video(id: Int, title: String) = VideoItem("ss$id", title, "", "", "", "", "", 0, 0, "",
        aid = id.toLong(), bvid = "BVlocal$id", seasonId = id.toLong(), seasonType = 1, isPgc = true)

    @Test fun successfulLocalChangesSurviveStaleSnapshotsAndRestoreVisibleNeighbor() {
        val context = compose.activity
        val originalClient = BiliHttpClient.client
        val clientField = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        clientField.set(null, originalClient.newBuilder().addInterceptor { chain ->
            val body = when (chain.request().url.encodedPath) {
                "/x/web-interface/nav" -> """{"code":0,"data":{"wbi_img":{"img_url":"https://example.invalid/${"a".repeat(32)}.png","sub_url":"https://example.invalid/${"b".repeat(32)}.png"}}}"""
                "/x/space/wbi/arc/search" -> """{"code":0,"data":{"list":{"vlist":[]},"page":{"count":0}}}"""
                else -> """{"code":0,"data":{"list":[],"total":0,"has_more":false}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val authPrefs = context.getSharedPreferences("dashboard_local_fixture_auth", 0)
        val auth = BiliAuthStore(authPrefs)
        auth.saveAccount(SavedAccount(987, "本机更新测试", "", "SESSDATA=local; DedeUserID=987"))
        val prefs = context.getSharedPreferences("bili_dashboard", 0)
        val profile = "account:987"
        val savedBanner = prefs.getBoolean("$profile:banner", true)
        val savedHidden = prefs.getStringSet("$profile:hidden", null)?.toSet()
        val savedFolders = prefs.getString("$profile:folders", null)
        prefs.edit().putBoolean("$profile:banner", false).putStringSet("$profile:hidden", emptySet())
            .putString("$profile:folders", "7").commit()
        val old = video(1, "旧追番")
        val neighbor = video(2, "保留追番")
        val added = video(3, "新追番")
        val drama = video(4, "新追剧").copy(seasonType = 2)
        val later = video(5, "本机稍后再看").copy(isPgc = false, seasonId = 0, seasonType = 0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val library = AccountLibraryRepository(
            bangumi = FollowedBangumiRepository(loadPage = { _, _, _, _ -> listOf(old, neighbor) }, enrich = { items, _ -> items }),
            drama = FollowedBangumiRepository(followType = 2, loadPage = { _, _, _, _ -> emptyList() }, enrich = { items, _ -> items }),
            watchLater = WatchLaterRepository(load = { emptyList() }),
        )
        library.startSession(1, auth.cookie)
        runBlocking {
            library.history.read { VideoPage(emptyList(), hasMore = false) }
            library.folders.read { listOf(FavoriteFolder(7, "本机收藏夹", 2)) }
            library.bangumi.refresh(scope, auth.cookie, 987, 1)
            library.bangumi.snapshot.first { it.complete }
            library.watchLater.refresh(1, auth.cookie)
        }
        val state = DashboardState().apply { reset(1); pageLoaded = true; pageRevision = 0; bannerSucceeded(profile)
            updatesPending = false; updatesHandledCreatorToken = 0; updatesHandledRevision = 0
            followedCreators = listOf(FollowedCreator(1, "旧UP", ""))
            rails = mapOf(DashboardRail.Bangumi to listOf(old, neighbor))
        }
        val focus = HomeTabFocusState()
        val pgc = PgcPlaybackState(scope, library.bangumi, library.drama)
        var child by mutableStateOf(false)
        var mounted by mutableStateOf(true)
        try {
            compose.setContent { BiliTheme { if (mounted) CompositionLocalProvider(
                LocalAccountLibrary provides library,
                LocalRouteActivation provides RouteActivation(reason = RouteActivationReason.BACK_RESTORE),
            ) {
                if (!child) PersonalDashboard(state, focus, auth, 1, pgc, FocusRequester(), null,
                    { child = true }, {}, {})
                else {
                    BackHandler { child = false }
                    FocusButton("执行本机变更", {
                        state.localMembership(DashboardRail.Bangumi, old, false, 1)
                        state.localMembership(DashboardRail.Bangumi, added, true, 1)
                        state.localMembership(DashboardRail.Drama, drama, true, 1)
                        state.localMembership(DashboardRail.Later, later, true, 1)
                        state.localFavorite(later, emptySet(), setOf(7), 1)
                        state.creatorFollowsChanged(1, false)
                        state.creatorFollowsChanged(2, true, FollowedCreator(2, "新UP", ""))
                    })
                }
            } } }
            compose.waitForIdle()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("旧追番").performScrollTo()
            compose.onNode(hasText("旧追番") and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.waitForIdle()
            val top = compose.onNode(hasText("旧追番") and hasClickAction()).fetchSemanticsNode().boundsInRoot.top
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("执行本机变更").performClick()
            remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) { !focus.restoreVideoFocus }
            compose.onNode(hasText("保留追番") and hasClickAction()).assertIsFocused().assertIsDisplayed()
            assertEquals(top, compose.onNode(hasText("保留追番") and hasClickAction()).fetchSemanticsNode().boundsInRoot.top, 2f)
            // Late shared snapshots contain the pre-mutation state.
            compose.runOnIdle { library.bangumi.applyFollowChange(old, true) }
            runBlocking { library.folders.read(force = true) { listOf(FavoriteFolder(7, "本机收藏夹", 2)) }
                library.watchLater.refresh(1, auth.cookie, force = true) }
            compose.waitForIdle()
            compose.runOnIdle {
                assertEquals(listOf(2L, 3L), state.rails.getValue(DashboardRail.Bangumi).map { it.seasonId })
                assertEquals(4L, state.rails.getValue(DashboardRail.Drama).single().seasonId)
                assertEquals(later.id, state.rails.getValue(DashboardRail.Later).single().id)
                assertEquals(3, state.favoriteFolders.single().mediaCount)
                assertEquals(listOf(2L), state.followedCreators.map { it.mid })
                assertEquals("新UP", state.rails.getValue(DashboardRail.Creators).single().title)
            }
            compose.onNode(hasText("保留追番") and hasClickAction()).assertIsFocused().assertIsDisplayed()
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNode(hasText("新追番") and hasClickAction()).assertIsFocused().assertIsDisplayed()
        } finally {
            compose.runOnIdle { mounted = false }
            scope.cancel()
            clientField.set(null, originalClient)
            authPrefs.edit().clear().commit()
            prefs.edit().putBoolean("$profile:banner", savedBanner).apply {
                if (savedHidden == null) remove("$profile:hidden") else putStringSet("$profile:hidden", savedHidden)
                if (savedFolders == null) remove("$profile:folders") else putString("$profile:folders", savedFolders)
            }.commit()
        }
    }

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        android.os.SystemClock.sleep(160)
        compose.waitForIdle()
    }
}
