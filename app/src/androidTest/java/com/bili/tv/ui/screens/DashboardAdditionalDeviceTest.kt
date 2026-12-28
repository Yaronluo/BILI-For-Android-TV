package com.bili.tv.ui.screens

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.bili.tv.data.*
import com.bili.tv.model.*
import com.bili.tv.ui.LocalRouteActive
import com.bili.tv.ui.components.*
import com.bili.tv.ui.theme.BiliTheme
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DashboardAdditionalDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun video(id: Int) = VideoItem("BVcache$id", "缓存作品$id", "", "", "", "", "", 0, 0, "",
        seasonId = id.toLong(), seasonLandscapeCoverUrl = "https://example.invalid/season.png")

    @Test fun movieHistoryOnlyShowsTitleBelowCover() {
        compose.setContent { BiliTheme {
            Row {
                HistoryVideoCard(video(1).copy(title = "电影历史", subtitle = "不应出现的来源", isPgc = true,
                    seasonType = 2, partTitle = "原版"), {}, modifier = Modifier.width(240.dp))
                HistoryVideoCard(video(2).copy(title = "动画剧场版", subtitle = "番剧影视", isPgc = true,
                    seasonType = 1), {}, modifier = Modifier.width(240.dp))
                HistoryVideoCard(video(3).copy(title = "云端电影", category = "电影", subtitle = "原版", isPgc = true,
                    seasonType = 0), {}, modifier = Modifier.width(240.dp))
                HistoryVideoCard(video(4).copy(title = "刀剑神域进击篇：暮色黄昏", subtitle = "单集电影来源", isPgc = true,
                    seasonType = 1, episodeCount = 1), {}, modifier = Modifier.width(240.dp))
            }
        } }
        compose.onNodeWithText("电影历史").assertExists()
        compose.onNodeWithText("不应出现的来源").assertDoesNotExist()
        compose.onNodeWithText("原版").assertDoesNotExist()
        compose.onNodeWithText("番剧影视").assertDoesNotExist()
        compose.onNodeWithText("单集电影来源").assertDoesNotExist()
    }

    @Test fun cloudHistoryWithoutMovieMetadataDoesNotShowGenericPgcSource() {
        val movies = listOf("今夜，就算这份爱恋从世界上消失", "刀剑神域进击篇：暮色黄昏").mapIndexed { index, title ->
            BiliApiClient.historyVideo(org.json.JSONObject().apply {
                put("title", title)
                put("duration", 7200)
                put("history", org.json.JSONObject().put("business", "pgc").put("epid", index + 1))
            })!!
        }
        assertTrue(movies.all { it.seasonType == 0 && it.episodeCount == 0 && it.subtitle == "番剧影视" })
        compose.setContent { BiliTheme {
            Row {
                movies.forEach { HistoryVideoCard(it, {}, modifier = Modifier.width(240.dp)) }
                HistoryVideoCard(video(8).copy(title = "连续剧历史", isPgc = true,
                    seasonType = 4, subtitle = "第3集"), {}, modifier = Modifier.width(240.dp))
                HistoryVideoCard(video(9).copy(title = "投稿历史", subtitle = "投稿UP主"), {}, modifier = Modifier.width(240.dp))
            }
        } }
        movies.forEach { compose.onNodeWithText(it.title).assertExists() }
        compose.onNodeWithText("番剧影视").assertDoesNotExist()
        compose.onNodeWithText("第3集").assertExists()
        compose.onNodeWithText("投稿UP主").assertExists()
    }

    @Test fun watchLaterShowsFiveCardsInOneRow() {
        val prefs = compose.activity.getSharedPreferences("five_later_fixture_auth", 0)
        val auth = BiliAuthStore(prefs)
        auth.saveAccount(SavedAccount(7654321, "测试", "", "SESSDATA=fixture; DedeUserID=7654321"))
        val state = DashboardState().apply { reset(1); pageLoaded = true; pageRevision = 0
            rails = mapOf(DashboardRail.Later to (1..5).map { video(it).copy(title = "稍后卡片$it") }) }
        try {
            compose.setContent { BiliTheme { CompositionLocalProvider(LocalRouteActive provides false) {
                PersonalDashboard(state, HomeTabFocusState(), auth, 1, PgcPlaybackState(), FocusRequester(), null, {}, {}, {})
            } } }
            compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).performScrollToIndex(4)
            compose.onNodeWithText("稍后卡片1").performScrollTo()
            val nodes = (1..5).map { compose.onNode(hasText("稍后卡片$it") and hasClickAction()).getUnclippedBoundsInRoot() }
            val viewport = compose.onRoot().getUnclippedBoundsInRoot()
            assertTrue(nodes.all { it.right <= viewport.right && it.left >= viewport.left })
            assertTrue(nodes.all { kotlin.math.abs(it.top.value - nodes.first().top.value) < 1f })
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun dashboardReturnTtlDirtyAndManualRefreshUseSeparateRequests() {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val counts = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            counts.computeIfAbsent(request.url.encodedPath) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
            val body = when (request.url.encodedPath) {
                "/x/relation/followings" -> """{"code":0,"data":{"total":1,"list":[{"mid":42,"uname":"刷新测试UP","face":""}]}}"""
                "/x/web-interface/nav" -> """{"code":0,"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png","sub_url":"https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"}}}"""
                "/x/space/wbi/arc/search" -> """{"code":0,"data":{"list":{"vlist":[]},"page":{"count":0}}}"""
                else -> """{"code":0,"data":{"list":[],"total":0,"has_more":false,"cursor":{"max":0,"view_at":0,"business":""}}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val authPrefs = compose.activity.getSharedPreferences("dashboard_refresh_fixture_auth", 0)
        val auth = BiliAuthStore(authPrefs)
        auth.saveAccount(SavedAccount(7654323, "刷新测试", "", "SESSDATA=fixture; DedeUserID=7654323"))
        val prefs = compose.activity.getSharedPreferences("bili_dashboard", 0)
        val key = "account:7654323:banner"
        val savedBanner = prefs.getBoolean(key, true)
        val hiddenKey = "account:7654323:hidden"
        val savedHidden = prefs.getStringSet(hiddenKey, null)?.toSet()
        prefs.edit().putBoolean(key, false).putStringSet(hiddenKey, emptySet()).commit()
        val state = DashboardState()
        val focusState = HomeTabFocusState()
        val library = com.bili.tv.data.AccountLibraryRepository()
        val requestScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
        val pgc = PgcPlaybackState(requestScope, library.bangumi, library.drama)
        var activation by mutableStateOf(com.bili.tv.ui.RouteActivation())
        var visible by mutableStateOf(true)
        fun snapshot() = counts.mapValues { it.value.get() }
        try {
            compose.setContent { BiliTheme { if (visible) CompositionLocalProvider(
                com.bili.tv.ui.LocalRouteActivation provides activation, LocalAccountLibrary provides library) {
                PersonalDashboard(state, focusState, auth, 0, pgc, FocusRequester(), null, {}, {}, {})
            } } }
            try { compose.waitUntil(20_000) { state.pageLoaded && state.bannerLoadFinished && !state.updatesPending } }
            catch (e: Throwable) {
                android.util.Log.e("SharedRefreshFixture", "initial page=${state.pageLoaded}; banner=${state.bannerLoadFinished}/${state.bannerLoading}; uploads=${state.updatesHandledRevision}; loading=${state.loading}; pending=${state.pendingRails}; errors=${state.errors}; locked=${state.uploadMutex.isLocked}; reads=${snapshot()}")
                throw e
            }
            compose.runOnIdle { assertTrue("Fixture must load all rails successfully: ${state.errors}", state.errors.isEmpty()) }
            val initial = snapshot()
            compose.runOnIdle {
                state.railSuccessfulAt.keys.toList().forEach { state.railSuccessfulAt[it] = 1L }
                activation = com.bili.tv.ui.RouteActivation(1, com.bili.tv.ui.RouteActivationReason.BACK_RESTORE)
            }
            compose.waitForIdle()
            assertEquals(initial, snapshot())
            compose.runOnIdle { state.invalidate(DashboardRail.Favorites) }
            compose.waitUntil(5000) { state.dirtyVersion(DashboardRail.Favorites) == null }
            val dirty = snapshot()
            assertTrue(dirty.entries.any { (path, count) -> path.contains("/fav/folder/") && count > (initial[path] ?: 0) })
            assertEquals(initial.filterKeys { !it.contains("/fav/folder/") }, dirty.filterKeys { !it.contains("/fav/folder/") })
            compose.runOnIdle {
                state.railSuccessfulAt.keys.toList().forEach { state.railSuccessfulAt[it] = System.currentTimeMillis() }
                activation = com.bili.tv.ui.RouteActivation(2, com.bili.tv.ui.RouteActivationReason.ROOT_SWITCH)
            }
            compose.waitForIdle()
            assertEquals(dirty, snapshot())
            // The preview still looks fresh, but its shared source is stale. Re-entering
            // must ask that source directly, without first visiting the history page.
            compose.runOnIdle {
                library.history.invalidate()
                activation = com.bili.tv.ui.RouteActivation(3, com.bili.tv.ui.RouteActivationReason.ROOT_SWITCH)
            }
            compose.waitUntil(5000) {
                (counts["/x/web-interface/history/cursor"]?.get() ?: 0) > (dirty["/x/web-interface/history/cursor"] ?: 0)
            }
            compose.waitUntil(5000) { state.loading.isEmpty() && state.pendingRails.isEmpty() }
            val refreshed = snapshot()
            assertEquals(dirty.filterKeys { !it.contains("/history/") }, refreshed.filterKeys { !it.contains("/history/") })
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            compose.runOnIdle { state.railSuccessfulAt[DashboardRail.Later] = 1L; visible = true }
            compose.waitUntil(5000) { state.railSuccessfulAt[DashboardRail.Later] != 1L }
            val expired = snapshot()
            assertEquals(refreshed.filterKeys { !it.contains("/toview") }, expired.filterKeys { !it.contains("/toview") })
            compose.runOnIdle { state.requestUploadCheck() }
            compose.waitUntil(5000) { !state.updatesPending }
            val checked = snapshot()
            assertEquals(expired.filterKeys { !it.contains("/arc/search") }, checked.filterKeys { !it.contains("/arc/search") })
            assertTrue(checked.getValue("/x/space/wbi/arc/search") > expired.getValue("/x/space/wbi/arc/search"))
            compose.runOnIdle { state.refreshToken++ }
            try { compose.waitUntil(20_000) { state.pageRevision == 1 && state.updatesHandledRevision == 1 } }
            catch (e: Throwable) {
                android.util.Log.e("SharedRefreshFixture", "page=${state.pageRevision}; uploads=${state.updatesHandledRevision}; loading=${state.loading}; pending=${state.pendingRails}; errors=${state.errors}; locked=${state.uploadMutex.isLocked}")
                throw AssertionError("page=${state.pageRevision}; uploads=${state.updatesHandledRevision}; loading=${state.loading}; pending=${state.pendingRails}; errors=${state.errors}; locked=${state.uploadMutex.isLocked}", e)
            }
            val manual = snapshot()
            assertTrue(manual.getValue("/x/relation/followings") > checked.getValue("/x/relation/followings"))
            assertTrue(manual.getValue("/x/space/wbi/arc/search") > checked.getValue("/x/space/wbi/arc/search"))
            compose.waitForIdle()
            compose.runOnIdle {
                state.favoriteFolders = listOf(FavoriteFolder(11, "待删除收藏夹", 1))
                state.rails = state.rails + (DashboardRail.Favorites to state.favoriteFolders.map(::dashboardFolderVideo))
            }
            compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("继续播放"))).performScrollToIndex(5)
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("待删除收藏夹") and hasClickAction())
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.onNode(hasText("待删除收藏夹") and hasClickAction()).assertIsFocused()
            compose.runOnIdle { state.invalidate(DashboardRail.Favorites) }
            compose.waitUntil(5000) { state.dirtyVersion(DashboardRail.Favorites) == null && !focusState.restoreVideoFocus }
            compose.waitForIdle()
            try { compose.onAllNodes(hasText("选择收藏夹") and isFocused()).assertCountEquals(1) }
            catch (e: AssertionError) { throw AssertionError("selected=${state.selectedKey}; restore=${focusState.restoreVideoFocus}; tab=${focusState.returnToSelectedTab}; rails=${state.rails[DashboardRail.Favorites]}", e) }
        } finally {
            compose.runOnIdle { visible = false }; compose.waitForIdle()
            requestScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            field.set(null, original)
            authPrefs.edit().clear().commit()
            prefs.edit().putBoolean(key, savedBanner).apply {
                if (savedHidden == null) remove(hiddenKey) else putStringSet(hiddenKey, savedHidden)
            }.commit()
        }
    }

    @Test fun creatorUploadChecksStartAfterPageIsVisibleAndDoNotBlockIt() {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val waiting = java.util.concurrent.atomic.AtomicBoolean(false)
        val paths = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val release = java.util.concurrent.CountDownLatch(1)
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            paths.add(request.url.encodedPath)
            val body = when {
                request.url.encodedPath == "/x/relation/followings" ->
                    """{"code":0,"data":{"total":1,"list":[{"mid":42,"uname":"后台提醒UP","face":""}]}}"""
                request.url.encodedPath == "/x/web-interface/nav" ->
                    """{"code":0,"data":{"wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png","sub_url":"https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"}}}"""
                request.url.encodedPath.contains("/arc/search") -> {
                    waiting.set(true)
                    release.await(20, java.util.concurrent.TimeUnit.SECONDS)
                    """{"code":0,"data":{"list":{"vlist":[]},"page":{"count":0}}}"""
                }
                else -> """{"code":0,"data":{"list":[],"total":0,"has_more":false}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        val authPrefs = compose.activity.getSharedPreferences("dashboard_upload_fixture_auth", 0)
        val auth = BiliAuthStore(authPrefs)
        auth.saveAccount(SavedAccount(7654322, "提醒测试", "", "SESSDATA=fixture; DedeUserID=7654322"))
        val prefs = compose.activity.getSharedPreferences("bili_dashboard", 0)
        val key = "account:7654322:banner"
        val savedBanner = prefs.getBoolean(key, true)
        prefs.edit().putBoolean(key, false).commit()
        val state = DashboardState()
        var visible by mutableStateOf(true)
        try {
            compose.setContent { BiliTheme { if (visible) PersonalDashboard(state, HomeTabFocusState(), auth,
                0, PgcPlaybackState(), FocusRequester(), null, {}, {}, {}) } }
            try { compose.waitUntil(10_000) { state.pageLoaded && waiting.get() } }
            catch (e: Exception) { throw AssertionError("visible=${state.pageLoaded}; loading=${state.loading}; creators=${state.followedCreators.map { it.mid }}; paths=$paths", e) }
            compose.onNodeWithTag("dashboard-loading").assertDoesNotExist()
            assertEquals("后台提醒UP", state.followedCreators.single().name)
            assertFalse(DashboardRail.Creators in state.loading)
        } finally {
            release.countDown()
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            field.set(null, original)
            authPrefs.edit().clear().commit()
            prefs.edit().putBoolean(key, savedBanner).commit()
        }
    }

    @Test fun staticMetadataPersistsAcrossStoreInstancesAndExpires() = runBlocking {
        val file = java.io.File(compose.activity.cacheDir, "dashboard-season-metadata-v2.bin")
        val original = file.takeIf { it.exists() }?.readBytes()
        try {
            file.delete()
            DashboardMetadataStore(compose.activity).update(listOf(video(900).copy(genreTags = listOf("音乐"),
                videoUrl = "private-play-url", progressSeconds = 42, watchedEpisodeLabel = "第2话")), now = 1000)
            val restored = DashboardMetadataStore(compose.activity).read(now = 2000).getValue(900)
            assertEquals(listOf("音乐"), restored.genreTags)
            assertEquals("", restored.videoUrl)
            assertEquals(0L, restored.progressSeconds)
            assertEquals("", restored.watchedEpisodeLabel)
            assertTrue(DashboardMetadataStore(compose.activity).read(now = 1000 + DASHBOARD_METADATA_TTL_MS).isEmpty())
        } finally {
            if (original == null) file.delete() else file.writeBytes(original)
        }
    }

    @Test fun bannerRequestRunsOnlyAtLaunchAndExplicitFailureRetry() {
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val requests = java.util.concurrent.atomic.AtomicInteger()
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            requests.incrementAndGet()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"code":-1,"message":"启动横幅失败样例"}""".toResponseBody("application/json".toMediaType())).build()
        }.build())
        val layout = compose.activity.getSharedPreferences("bili_dashboard", 0)
        val savedBanner = layout.getBoolean("guest:banner", true)
        layout.edit().putBoolean("guest:banner", true).commit()
        val authPrefs = compose.activity.getSharedPreferences("banner_launch_fixture_auth", 0)
        authPrefs.edit().clear().commit()
        var state by mutableStateOf(DashboardState())
        var activation by mutableStateOf(com.bili.tv.ui.RouteActivation())
        var visible by mutableStateOf(true)
        try {
            compose.setContent { BiliTheme { if (visible) CompositionLocalProvider(
                com.bili.tv.ui.LocalRouteActivation provides activation) {
                PersonalDashboard(state, HomeTabFocusState(), BiliAuthStore(authPrefs), 0,
                    PgcPlaybackState(), FocusRequester(), null, {}, {}, {})
            } } }
            compose.waitUntil(10_000) { state.bannerLoadFinished && state.pageLoaded }
            val launched = requests.get()
            assertTrue(launched > 0)
            compose.runOnIdle { state.refreshToken++ }
            compose.waitUntil(10_000) { state.pageRevision == 1 && !state.bannerLoading && requests.get() > launched }
            val manuallyRetried = requests.get()
            compose.runOnIdle { activation = com.bili.tv.ui.RouteActivation(1, com.bili.tv.ui.RouteActivationReason.ROOT_SWITCH) }
            compose.waitForIdle()
            compose.runOnIdle { activation = com.bili.tv.ui.RouteActivation(2, com.bili.tv.ui.RouteActivationReason.BACK_RESTORE) }
            compose.waitForIdle()
            assertEquals("Immediate entry and back must not retry a failed banner before the cooldown", manuallyRetried, requests.get())
            compose.onNodeWithText("重试").performSemanticsAction(SemanticsActions.OnClick) { it() }
            compose.waitUntil(10_000) { state.bannerLoadFinished && state.pageRevision == 2 }
            val retried = requests.get()
            assertTrue(retried > manuallyRetried)
            compose.runOnIdle { state = DashboardState() }
            compose.waitUntil(10_000) { state.bannerLoadFinished && state.pageLoaded }
            assertTrue("A new application state must load a new banner", requests.get() > retried)
        } finally {
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            field.set(null, original)
            authPrefs.edit().clear().commit()
            layout.edit().putBoolean("guest:banner", savedBanner).commit()
        }
    }

    @Test fun pageRemainsHiddenUntilSlowFavoriteRequestFailsThenShowsRetry() {
        val authPrefs = compose.activity.getSharedPreferences("dashboard_loading_fixture_auth", 0)
        val layoutPrefs = compose.activity.getSharedPreferences("bili_dashboard", 0)
        val bannerKey = "account:7654321:banner"
        val savedBanner = layoutPrefs.getBoolean(bannerKey, true)
        val auth = BiliAuthStore(authPrefs)
        auth.saveAccount(SavedAccount(7654321, "加载测试", "", "SESSDATA=fixture; DedeUserID=7654321"))
        layoutPrefs.edit().putBoolean(bannerKey, false).commit()
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val waiting = java.util.concurrent.atomic.AtomicBoolean(false)
        val paths = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val release = java.util.concurrent.CountDownLatch(1)
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            paths.add(request.url.encodedPath)
            val folder = request.url.encodedPath.contains("/fav/folder/created/")
            if (folder) { waiting.set(true); release.await(30, java.util.concurrent.TimeUnit.SECONDS) }
            val body = if (folder) """{"code":-1,"message":"收藏夹延迟失败"}"""
                else """{"code":0,"data":{"list":[],"total":0,"has_more":false}}"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        var visible by mutableStateOf(true)
        val state = DashboardState()
        try {
            compose.setContent { BiliTheme { if (visible) PersonalDashboard(state, HomeTabFocusState(), auth,
                0, PgcPlaybackState(), FocusRequester(), null, {}, {}, {}) } }
            compose.waitUntil(5000) { waiting.get() }
            try { compose.waitUntil(20_000) { state.loading == setOf(DashboardRail.Favorites) } }
            catch (e: Throwable) {
                android.util.Log.e("SharedRefreshFixture", "Pending=${state.loading}; failed=${state.errors.keys}; paths=$paths")
                throw AssertionError("Pending=${state.loading}; failed=${state.errors.keys}; paths=$paths", e)
            }
            compose.onNodeWithTag("dashboard-loading").assertExists()
            compose.onNodeWithText("编辑主页").assertDoesNotExist()
            release.countDown()
            compose.waitUntil(5000) { state.pageLoaded }
            compose.onNodeWithTag("dashboard-loading").assertDoesNotExist()
            compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("继续播放")))
                .performScrollToIndex(5)
            compose.onNodeWithText("重试收藏夹").assertExists()
        } finally {
            release.countDown()
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            field.set(null, original)
            authPrefs.edit().clear().commit()
            layoutPrefs.edit().putBoolean(bannerKey, savedBanner).commit()
        }
    }

    @Test fun favoriteCoverUsesUniformLandscapeFrame() {
        val artwork = java.io.File(compose.activity.cacheDir, "dashboard-folder-ratio.png")
        val bitmap = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLUE)
        artwork.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        compose.setContent { BiliTheme {
            Box(Modifier.padding(30.dp)) {
                DashboardFolderCard(dashboardFolderVideo(FavoriteFolder(1, "原比例收藏夹", 5,
                    coverUrl = Uri.fromFile(artwork).toString())), Modifier.width(240.dp), {})
            }
        } }
        compose.waitUntil(5000) {
            val bounds = compose.onNodeWithTag("dashboard-folder-cover", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            kotlin.math.abs(bounds.width / bounds.height - 16f / 9f) < .02f
        }
        // Layout can settle before Coil's asynchronous image request has painted the cover.
        compose.waitUntil(5000) {
            val pixels = compose.onNodeWithTag("dashboard-folder-cover", useUnmergedTree = true).captureToImage().toPixelMap()
            pixels[pixels.width / 2, pixels.height / 10].blue > .8f &&
                pixels[pixels.width / 2, pixels.height * 9 / 10].blue > .8f
        }
        val pixels = compose.onNodeWithTag("dashboard-folder-cover", useUnmergedTree = true).captureToImage().toPixelMap()
        assertTrue(pixels[pixels.width / 2, pixels.height / 10].blue > .8f)
        assertTrue(pixels[pixels.width / 2, pixels.height * 9 / 10].blue > .8f)
        artwork.delete()
    }

    @Test fun favoriteFolderAutomaticallyAppendsWithoutMovingFocusedCard() {
        fun payload(ids: IntRange, more: Boolean) = """{"code":0,"data":{"info":{"media_count":28},"has_more":$more,"medias":[${ids.joinToString(",") { """{"id":$it,"type":2,"bvid":"BV$it","title":"收藏视频$it"}""" }}]}}"""
        val state = FavoriteCollectionState().apply {
            resources = BiliApiClient.decodeFavoriteFolderPage(payload(1..20, true)).items
            page = 1
        }
        val original = BiliHttpClient.client
        var visible by mutableStateOf(true)
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val requests = java.util.concurrent.atomic.AtomicInteger()
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val isPage = request.url.encodedPath == "/x/v3/fav/resource/list"
            if (isPage) requests.incrementAndGet()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body((if (isPage) payload(21..28, false) else """{"code":0,"data":[]}""")
                    .toResponseBody("application/json".toMediaType())).build()
        }.build())
        try {
            compose.setContent { BiliTheme {
                if (visible) FavoriteCollectionScreen(FavoriteFolder(1, "自动分页收藏夹", 28), "SESSDATA=fixture", 0, {}, {}, state)
            } }
            compose.onNodeWithText("返回", substring = false).assertDoesNotExist()
            compose.onNodeWithText("加载更多", substring = false).assertDoesNotExist()
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(19)
            compose.onNode(hasText("收藏视频20") and hasClickAction())
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            compose.waitUntil(5000) { state.resources.size == 28 && !state.loading }
            compose.onNode(hasText("收藏视频20") and hasClickAction()).assertIsFocused()
            assertEquals(2, state.page)
            assertFalse(state.more)
            assertEquals(1, requests.get())
        } finally {
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
            field.set(null, original)
        }
    }

    @Test fun coldDashboardShowsOnePageLoaderBeforeContentArrives() = runBlocking {
        var visible by mutableStateOf(true)
        try {
            val state = DashboardState()
            compose.setContent { BiliTheme { if (visible) CompositionLocalProvider(LocalRouteActive provides false) {
                PersonalDashboard(state, HomeTabFocusState(), BiliAuthStore(compose.activity.getSharedPreferences("snapshot_fixture_auth", 0)), 0,
                    PgcPlaybackState(), FocusRequester(), null, {}, {}, {})
            } } }
            compose.waitForIdle()
            assertTrue(state.highlights.isEmpty())
            compose.onNodeWithTag("dashboard-loading").assertExists()
            compose.onNodeWithTag("dashboard-hero").assertDoesNotExist()
        } finally {
            compose.runOnIdle { visible = false }
            compose.waitForIdle()
        }
    }

    @Test fun cardFocusDoesNotPaintDefaultDarkRectangle() {
        val artwork = java.io.File(compose.activity.cacheDir, "focus-white.png")
        val bitmap = android.graphics.Bitmap.createBitmap(64, 36, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        artwork.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val away = FocusRequester()
        compose.setContent { BiliTheme {
            Column(Modifier.fillMaxSize().background(Color(0xFF182438)).padding(30.dp)) {
                VideoCard(video(1).copy(coverUrl = Uri.fromFile(artwork).toString()), {})
                FocusButton("移开焦点", {}, focusRequester = away)
            }
            LaunchedEffect(Unit) { away.requestFocus() }
        } }
        val node = compose.onNode(hasText("缓存作品1") and hasClickAction())
        compose.waitUntil(5000) { val p = node.captureToImage().toPixelMap(); p[p.width / 2, p.height / 10].red > .8f }
        val before = node.captureToImage().toPixelMap().let { it[it.width / 2, it.height / 10].red }
        node.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        val after = node.captureToImage().toPixelMap().let { it[it.width / 2, it.height / 10].red }
        assertEquals("Focus feedback must not darken the card surface", before, after, .03f)
    }
}
