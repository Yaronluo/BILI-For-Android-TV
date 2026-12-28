package com.bili.tv.ui.screens

import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.*
import com.bili.tv.model.*
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.TvUiDensity
import com.bili.tv.ui.theme.BiliTheme
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AccountMutationDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val auth = BiliAuthStore(context)
    private val modifications = AtomicInteger()
    private var started: CountDownLatch? = null
    private var release: CountDownLatch? = null
    private var dynamicFails = false
    private var blockUploads = false
    private val uploadRequests = AtomicInteger()
    private val readRequests = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private fun account(mid: Long) = SavedAccount(mid, "测试账号", "", "SESSDATA=fixture$mid; bili_jct=fixture; DedeUserID=$mid")

    @Test fun dashboardAndFullPagesSharePersonalSnapshotsAndReconciliation() = fixture {
        var bangumiReads = 0
        var dramaReads = 0
        var laterReads = 0
        val historyCard = VideoItem("history-shared", "共享历史", "", "", "", "", "", 0, 0, "",
            progressSeconds = 10, durationSeconds = 100, watchedAt = 10)
        val bangumiCard = historyCard.copy(id = "ss1", title = "共享追番", isPgc = true, seasonId = 1, seasonType = 1)
        val library = AccountLibraryRepository(
            bangumi = FollowedBangumiRepository(loadPage = { _, _, _, _ -> bangumiReads++; listOf(bangumiCard) }, enrich = { items, _ -> items }),
            drama = FollowedBangumiRepository(followType = 2, loadPage = { _, _, _, _ -> dramaReads++; emptyList() }, enrich = { items, _ -> items }),
            watchLater = WatchLaterRepository(load = { laterReads++; emptyList() }),
        )
        library.startSession(0, auth.cookie)
        kotlinx.coroutines.runBlocking {
            library.history.read { VideoPage(listOf(historyCard), hasMore = false) }
            library.folders.read { listOf(FavoriteFolder(7, "共享收藏夹", 0)) }
            library.creatorPage().read { BiliApiClient.FollowedCreatorsPage(listOf(FollowedCreator(8, "共享UP", "")), 1, false, 1) }
            library.bangumi.refresh(this, auth.cookie, 1, 0)
            library.drama.refresh(this, auth.cookie, 1, 0)
            library.watchLater.refresh(0, auth.cookie)
        }
        val dashboard = DashboardState().apply { reset(0); bannerLoadFinished = true }
        val mine = MineScreenState(library.watchLater)
        val pgc = PgcPlaybackState(followedBangumiRepository = library.bangumi, followedDramaRepository = library.drama)
        val creators = FollowedCreatorsScreenState()
        var section by mutableStateOf<MineSection?>(null)
        var creatorPage by mutableStateOf(false)
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalAccountLibrary provides library) {
            if (creatorPage) FollowedCreatorsScreen(creators, {}, {}, 0)
            else section?.let { MineScreen(mine, pgc, {}, {}, {}, {}, initialSection = it) }
                ?: PersonalDashboard(dashboard, HomeTabFocusState(), auth, 0, pgc, FocusRequester(), null, {}, {}, {})
        } } }
        compose.waitUntil(10_000) { dashboard.pageLoaded && !dashboard.updatesPending }
        assertEquals(listOf("history-shared"), dashboard.rails[DashboardRail.Continue].orEmpty().map { it.id })
        assertEquals(listOf("ss1"), dashboard.rails[DashboardRail.Bangumi].orEmpty().map { it.id })
        compose.runOnIdle { section = MineSection.HISTORY }
        compose.waitUntil(10_000) { mine.historyState.value.any { it.id == historyCard.id } && !mine.loadingState.value }
        compose.runOnIdle { section = MineSection.BANGUMI }
        compose.waitUntil(10_000) { mine.followedBangumiState.value.any { it.id == "ss1" } }
        compose.runOnIdle { section = MineSection.WATCH_LATER }
        compose.waitForIdle()
        compose.runOnIdle { section = MineSection.FAVORITES }
        compose.waitUntil(10_000) { mine.favoriteFoldersState.value.any { it.title == "共享收藏夹" } }
        compose.runOnIdle { creatorPage = true }
        compose.waitUntil(10_000) { !creators.loadingState.value && creators.creatorsState.value.any { it.name == "共享UP" } }
        assertEquals(1, bangumiReads); assertEquals(1, dramaReads); assertEquals(1, laterReads)
        listOf("/x/web-interface/history/cursor", "/x/v3/fav/folder/created/list-all", "/x/relation/followings").forEach {
            assertEquals("Fresh shared data must prevent a duplicate request: $it", 0, readRequests[it]?.get() ?: 0)
        }
        // A real full-page refresh publishes its new first page; Home must observe it on return.
        compose.runOnIdle { creatorPage = false; section = MineSection.HISTORY; library.history.invalidate(); mine.historyCloudDirtyState.value = true }
        compose.waitUntil(10_000) { library.history.snapshot.value.successfulAtMs > 0 && library.history.snapshot.value.value?.items?.isEmpty() == true }
        compose.runOnIdle { section = null }
        compose.waitUntil(10_000) { dashboard.rails[DashboardRail.Continue].orEmpty().isEmpty() }
        compose.onNodeWithTag("dashboard-loading").assertDoesNotExist()
        assertEquals(1, readRequests["/x/web-interface/history/cursor"]?.get())
    }

    @Test fun bangumiPreviewLoadsOnePageAndMineBrowsesRemainingPagesWithReturnFocus() =
        followedPreviewPagination(MineSection.BANGUMI)

    @Test fun dramaPreviewLoadsOnePageAndMineBrowsesRemainingPagesWithReturnFocus() =
        followedPreviewPagination(MineSection.DRAMA)

    private fun followedPreviewPagination(section: MineSection) = fixture {
        val isDrama = section == MineSection.DRAMA
        val label = if (isDrama) "追剧" else "追番"
        val rail = if (isDrama) DashboardRail.Drama else DashboardRail.Bangumi
        val pages = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val cards = (1L..45L).map { id -> VideoItem("ss$id", "分页$label$id", "", "", "", label, "", 0, 0, "",
            seasonId = id, seasonType = if (isDrama) 2 else 1, isPgc = true) }
        val repository = FollowedBangumiRepository(followType = if (isDrama) 2 else 1,
            loadPage = { _, _, page, size ->
                pages += page
                cards.drop((page - 1) * size).take(size)
            }, enrich = { items, _ -> items })
        val library = AccountLibraryRepository(
            bangumi = if (!isDrama) repository else FollowedBangumiRepository(loadPage = { _, _, _, _ -> emptyList() }, enrich = { items, _ -> items }),
            drama = if (isDrama) repository else FollowedBangumiRepository(followType = 2, loadPage = { _, _, _, _ -> emptyList() }, enrich = { items, _ -> items }),
            watchLater = WatchLaterRepository(load = { emptyList() }),
        )
        library.startSession(0, auth.cookie)
        kotlinx.coroutines.runBlocking {
            library.history.read { VideoPage(emptyList(), hasMore = false) }
            library.folders.read { emptyList() }
            library.creatorPage().read { BiliApiClient.FollowedCreatorsPage(emptyList(), 1, false, 0) }
        }
        val dashboard = DashboardState().apply { reset(0); bannerLoadFinished = true }
        val mine = MineScreenState(library.watchLater)
        fun currentVideos() = if (isDrama) mine.followedDramaState.value else mine.followedBangumiState.value
        fun hasMore() = if (isDrama) mine.dramaHasMoreState.value else mine.bangumiHasMoreState.value
        val pgc = PgcPlaybackState(followedBangumiRepository = library.bangumi, followedDramaRepository = library.drama)
        var showMine by mutableStateOf(false)
        var opened by mutableStateOf<VideoItem?>(null)
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalAccountLibrary provides library) {
            if (opened != null) {
                androidx.activity.compose.BackHandler { opened = null }
                FocusButton("返回$label", onClick = { opened = null })
            } else if (showMine) mineViewport {
                MineScreen(mine, pgc, { opened = it }, {}, {}, {}, initialSection = section)
            }
            else PersonalDashboard(dashboard, HomeTabFocusState(), auth, 0, pgc, FocusRequester(), null, {}, {}, {})
        } } }
        compose.waitUntil(10_000) { dashboard.pageLoaded && !dashboard.updatesPending }
        assertEquals(listOf(1), pages.toList())
        assertEquals(20, repository.snapshot.value.videos.size)
        assertEquals(5, dashboard.rails[rail].orEmpty().size)
        compose.runOnIdle { showMine = true }
        compose.waitUntil(10_000) { currentVideos().size == 20 && !mine.loadingState.value }
        assertEquals(listOf(1), pages.toList())
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasText("分页${label}1") and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        repeat(12) {
            android.os.SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            run {
                val focused = compose.onNode(isFocused()).getUnclippedBoundsInRoot()
                val viewport = compose.onNodeWithTag("mine-scroll-content").getUnclippedBoundsInRoot()
                assertTrue("focused poster row must fit above the viewport bottom", focused.bottom <= viewport.bottom + androidx.compose.ui.unit.Dp(1f))
                assertTrue("focused poster must fit below the viewport top", focused.top >= viewport.top - androidx.compose.ui.unit.Dp(1f))
            }
        }
        compose.waitUntil(10_000) { currentVideos().size == 45 && !hasMore() }
        // A newly appended row may land after a direction event; wait for an actual visible
        // last-page card instead of assuming eight events always place the viewport there.
        repeat(8) {
            if (compose.onAllNodes(hasText("分页${label}41") and hasClickAction()).fetchSemanticsNodes().isEmpty()) {
                remote(KeyEvent.KEYCODE_DPAD_DOWN)
            }
        }
        compose.onNode(hasText("分页${label}41") and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals("ss41", opened?.id) }
        remote(KeyEvent.KEYCODE_BACK)
        compose.onNode(hasText("分页${label}41") and hasClickAction()).assertIsFocused()
        repeat(8) {
            // Separate deliberate key presses beyond the screen's 160ms repeat throttle.
            android.os.SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_UP)
            val focused = compose.onNode(isFocused()).getUnclippedBoundsInRoot()
            val viewport = compose.onNodeWithTag("mine-scroll-content").getUnclippedBoundsInRoot()
            assertTrue("upward focus must keep the complete poster visible", focused.top >= viewport.top - androidx.compose.ui.unit.Dp(1f) && focused.bottom <= viewport.bottom + androidx.compose.ui.unit.Dp(1f))
        }
        compose.onNode(hasText("分页${label}1") and hasClickAction()).assertIsFocused()
        run {
            compose.onNodeWithTag("mine-scroll-content").performScrollToIndex(3)
            compose.onNode(hasText("分页${label}1") and hasClickAction())
                .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNode(hasText("分页${label}2") and hasClickAction()).assertIsFocused()
            val card = compose.onNode(isFocused()).getUnclippedBoundsInRoot()
            val viewport = compose.onNodeWithTag("mine-scroll-content").getUnclippedBoundsInRoot()
            assertTrue("horizontal landing must reveal the complete poster", card.top >= viewport.top && card.bottom <= viewport.bottom)
            repeat(3) {
                android.os.SystemClock.sleep(200)
                remote(KeyEvent.KEYCODE_DPAD_UP)
                compose.onNodeWithText("我的$label").assertIsFocused()
                val profile = compose.onNodeWithTag("mine-profile-card").getUnclippedBoundsInRoot()
                assertTrue("returning to the tab must reveal the entire profile card",
                    profile.top >= viewport.top && profile.bottom <= viewport.bottom)
                val tabBounds = compose.onNodeWithText("我的$label").getUnclippedBoundsInRoot()
                compose.mainClock.advanceTimeBy(600)
                compose.waitForIdle()
                assertEquals("a stale poster must not pull the viewport back down", tabBounds,
                    compose.onNodeWithText("我的$label").getUnclippedBoundsInRoot())
                android.os.SystemClock.sleep(200)
                remote(KeyEvent.KEYCODE_DPAD_DOWN)
                compose.onNode(hasText("分页${label}2") and hasClickAction()).assertIsFocused()
                val posterBounds = compose.onNode(isFocused()).getUnclippedBoundsInRoot()
                assertTrue("tab Down must still reveal the complete poster", posterBounds.top >= viewport.top && posterBounds.bottom <= viewport.bottom)
            }
            // Change direction before waiting for the horizontal visibility correction. The
            // pending correction must not undo the following top landing on either page.
            android.os.SystemClock.sleep(200)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            compose.waitForIdle()
            compose.onNodeWithText("我的$label").assertIsFocused()
            val topLanding = compose.onNodeWithTag("mine-profile-card").getUnclippedBoundsInRoot()
            compose.mainClock.advanceTimeBy(600)
            compose.waitForIdle()
            assertEquals("pending horizontal correction must not move the profile", topLanding,
                compose.onNodeWithTag("mine-profile-card").getUnclippedBoundsInRoot())
            assertTrue(topLanding.top >= viewport.top && topLanding.bottom <= viewport.bottom)
            repeat(3) {
                android.os.SystemClock.sleep(200)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                // Compose animations use the test clock, so wall-clock sleep alone does not
                // advance the tab-entry focus coroutine into the first row.
                compose.mainClock.advanceTimeBy(80)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
                compose.waitForIdle()
                compose.onNodeWithText("我的$label").assertIsFocused()
                val profile = compose.onNodeWithTag("mine-profile-card").getUnclippedBoundsInRoot()
                assertTrue("reversing tab entry must cancel its scroll", profile.top >= viewport.top && profile.bottom <= viewport.bottom)
            }
        }
        assertEquals(listOf(1, 2, 3), pages.toList())
        compose.runOnIdle { showMine = false }
        compose.waitUntil(10_000) { dashboard.pageLoaded && !dashboard.updatesPending }
        compose.onNodeWithTag("dashboard-loading").assertDoesNotExist()
        assertEquals(listOf(1, 2, 3), pages.toList())
    }

    @Composable private fun mineViewport(content: @Composable () -> Unit) {
        TvUiDensity(TvUiScale.AUTO) {
            Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.width(68.dp))
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }

    @Test fun watchLaterFirstRowUpReturnsToTabAndRevealsProfile() = fixture {
        val resources = (1..5).map { index ->
            val video = VideoItem("later$index", "稍后测试$index", "", "", "", "", "", 0, 0, "")
            FavoriteResource(video.id, video.title, "", FavoriteResource.Kind.VIDEO,
                FavoriteResource.Status.PLAYABLE, "", video)
        }
        val library = AccountLibraryRepository(watchLater = WatchLaterRepository(load = { resources }))
        library.startSession(0, auth.cookie)
        val mine = MineScreenState(library.watchLater)
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalAccountLibrary provides library) {
            mineViewport { MineScreen(mine, PgcPlaybackState(), {}, {}, {}, {}, initialSection = MineSection.WATCH_LATER) }
        } } }
        compose.waitUntil(10_000) { !mine.loadingState.value && library.watchLater.snapshot.value.loaded }
        compose.onNode(hasText("稍后再看") and hasClickAction())
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        repeat(3) {
            android.os.SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNode(hasText("稍后测试1") and hasClickAction()).assertIsFocused()
            android.os.SystemClock.sleep(200)
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNode(hasText("稍后再看") and hasClickAction()).assertIsFocused()
            val viewport = compose.onNodeWithTag("mine-scroll-content").getUnclippedBoundsInRoot()
            val profile = compose.onNodeWithTag("mine-profile-card").getUnclippedBoundsInRoot()
            assertTrue("watch-later Up must reveal the full profile", profile.top >= viewport.top && profile.bottom <= viewport.bottom)
        }
    }

    @Test fun mineFolderOpensSeparateCollectionAndReturnsToSameFolder() = fixture {
        val library = AccountLibraryRepository()
        library.startSession(0, auth.cookie)
        val folder = FavoriteFolder(7, "独立跳转收藏夹", 2)
        kotlinx.coroutines.runBlocking {
            library.history.read { VideoPage(emptyList(), hasMore = false) }
            library.folders.read { listOf(folder) }
        }
        val mine = MineScreenState(library.watchLater)
        val collection = FavoriteCollectionState().apply { page = 1; more = false }
        var opened by mutableStateOf<FavoriteFolder?>(null)
        compose.setContent { BiliTheme { CompositionLocalProvider(LocalAccountLibrary provides library) {
            if (opened != null) FavoriteCollectionScreen(opened!!, auth.cookie, 0, { opened = null }, {}, collection)
            else MineScreen(mine, PgcPlaybackState(), {}, {}, {}, {}, initialSection = MineSection.FAVORITES,
                onOpenFavorites = { opened = it })
        } } }
        compose.waitUntil(10_000) { mine.favoriteFoldersState.value.isNotEmpty() && !mine.loadingState.value }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(folder.title).performScrollTo()
        compose.onNode(hasText(folder.title) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(folder.id, opened?.id) }
        compose.onNodeWithTag("mine-scroll-content").assertDoesNotExist()
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) { opened == null }
        compose.onNode(hasText(folder.title) and hasClickAction()).assertIsFocused()
    }

    @Test fun dynamicSuccessNotifiesDashboardButFailureDoesNot() = fixture {
        val state = DynamicScreenState()
        val dashboard = DashboardState().apply { reset(0); pageLoaded = true; updatesPending = false
            followedCreators = listOf(FollowedCreator(7, "测试UP", "")) }
        val notifications = AtomicInteger()
        compose.setContent {
            val refreshScope = rememberCoroutineScope()
            BiliTheme { DynamicScreen(state, {}, {}, {}, onSuccessfulRefresh = {
                notifications.incrementAndGet(); dashboard.requestUploadCheck()
                refreshScope.launch { refreshDashboardCreatorUploads(dashboard, context, auth, 0) }
            }) }
        }
        compose.waitUntil(10_000) { state.loadedContentKey != null && !state.loadingState.value && uploadRequests.get() == 1 && !dashboard.updatesPending }
        assertEquals(1, notifications.get())
        assertEquals(1, uploadRequests.get())
        compose.runOnIdle { dashboard.updatesPending = false; dynamicFails = true; state.reloadKeyState.intValue++ }
        compose.waitUntil(10_000) { state.loadedContentKey == "0:1:true" && !state.loadingState.value }
        assertNotNull(state.errorMessageState.value)
        assertEquals(1, notifications.get())
        assertEquals(1, uploadRequests.get())
        assertFalse(dashboard.updatesPending)
        compose.runOnIdle { dynamicFails = false; state.reloadKeyState.intValue++ }
        compose.waitUntil(10_000) { state.loadedContentKey == "0:2:true" && !state.loadingState.value && uploadRequests.get() == 2 && !dashboard.updatesPending }
        assertEquals(2, notifications.get())
        assertEquals(2, uploadRequests.get())
    }

    @Test fun oldAccountUploadResponseCannotCompleteNewAccountCheck() = fixture {
        val dashboard = DashboardState().apply { reset(0); pageLoaded = true
            followedCreators = listOf(FollowedCreator(7, "测试UP", "")) }
        blockUploads = true; started = CountDownLatch(1); release = CountDownLatch(1)
        var completed by mutableStateOf(false)
        compose.setContent { BiliTheme {
            LaunchedEffect(Unit) { refreshDashboardCreatorUploads(dashboard, context, auth, 0); completed = true }
            FocusButton("账号隔离样例", {})
        } }
        assertTrue(started!!.await(5, TimeUnit.SECONDS))
        compose.runOnIdle { auth.saveAccount(account(2)); dashboard.reset(1); dashboard.pageLoaded = true }
        release!!.countDown()
        compose.waitUntil(5000) { completed }
        assertTrue(dashboard.updatesPending)
        assertTrue(dashboard.creatorUploads.isEmpty())
    }

    @Test fun creatorLongNameKeepsBadgesHorizontalAndSeparateFromStatistics() = fixture {
        val profile = CreatorProfileScreenState(7, "测试UP", "")
        compose.setContent { BiliTheme { TvUiDensity(TvUiScale.AUTO) {
            CreatorProfileScreen(profile, 7, "测试UP", "", {}, {})
        } } }
        compose.waitUntil(10000) { !profile.profileLoadingState.value }
        listOf("极客湾Geekerwan", "这是一个特别特别长的UP主名字Geekerwan01234567890123456789").forEach { name ->
            compose.runOnIdle {
                profile.profileState.value = profile.profileState.value.copy(
                    name = name, level = 6, vipLabel = "年度大会员",
                    officialTitle = "2025百大UP主、2024年度商业影响力UP主、知名UP主",
                    signature = "这是较长的个人简介，用于检查身份信息不会与右侧统计和关注按钮重叠。".repeat(3),
                )
            }
            compose.waitForIdle()
            val title = compose.onNodeWithText(name, useUnmergedTree = true)
            val badge = compose.onNodeWithText("年度大会员", useUnmergedTree = true)
            listOf(title, badge).forEach { node ->
                val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertEquals("Name and membership must stay on one line", 1, layouts.single().lineCount)
            }
            val titleBounds = title.fetchSemanticsNode().boundsInRoot
            val badgeBounds = badge.fetchSemanticsNode().boundsInRoot
            val statsBounds = compose.onNodeWithText("粉丝", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("Badges have their own row below the name", badgeBounds.top >= titleBounds.bottom)
            assertTrue("Identity text must leave room for statistics", titleBounds.right < statsBounds.left)
            badge.assertIsDisplayed()
            compose.onNodeWithText("已关注").assertIsDisplayed()
        }
    }

    @Test fun successfulUnfollowUpdatesRetainedListAndReturnFocus() = fixture {
        val retained = FollowedCreatorsScreenState().apply {
            creatorsState.value = listOf(FollowedCreator(7, "测试UP", ""), FollowedCreator(8, "保留UP", ""))
            selectedMid = 8
            loadedSessionRevision = 0
            loadedLoggedIn = true
            loadedContentKey = "0:0:true"
        }
        val dynamic = DynamicScreenState()
        var creator by mutableStateOf(true)
        val profile = CreatorProfileScreenState(7, "测试UP", "")
        compose.setContent {
            BiliTheme {
                if (creator) CreatorProfileScreen(profile, 7, "测试UP", "", { creator = false }, {},
                    onFollowChanged = { mid, following -> retained.applyLocalFollowChange(mid, following); dynamic.followRelationsDirty = true })
                else FollowedCreatorsScreen(retained, {}, {}, sessionRevision = 0)
            }
        }
        compose.waitUntil(10000) { !profile.profileLoadingState.value && profile.profileState.value.isFollowing }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        select("已关注")
        compose.waitUntil(5000) { dynamic.followRelationsDirty }
        assertEquals(listOf(8L), retained.creatorsState.value.map { it.mid })
        assertEquals(1, modifications.get())
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        retained.restoreFocus = true
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10000) { !creator && !retained.loadingState.value }
        compose.waitUntil(5000) { !retained.restoreFocus }
        compose.onNodeWithText("保留UP").assertExists()
        compose.onNode(hasText("保留UP") and hasClickAction()).assertIsFocused()
        compose.onAllNodesWithText("测试UP").assertCountEquals(0)
        assertEquals(listOf(8L), retained.creatorsState.value.map { it.mid })
    }

    @Test fun delayedFollowResponseFromOldAccountDoesNotChangeNewAccount() = fixture {
        val profile = CreatorProfileScreenState(7, "测试UP", "")
        var session by mutableIntStateOf(0)
        var notifications = 0
        started = CountDownLatch(1); release = CountDownLatch(1)
        compose.setContent { BiliTheme { CreatorProfileScreen(profile, 7, "测试UP", "", {}, {},
            sessionRevision = session, onFollowChanged = { _, _ -> notifications++ }) } }
        compose.waitUntil(10000) { !profile.profileLoadingState.value && profile.profileState.value.isFollowing }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        select("已关注")
        assertTrue(started!!.await(5, TimeUnit.SECONDS))
        // Repeated OK while busy must not dispatch a second mutation.
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, modifications.get())
        auth.saveAccount(account(2))
        compose.runOnIdle { session++ }
        compose.waitUntil(10000) { !profile.profileLoadingState.value && !profile.profileState.value.isFollowing }
        release!!.countDown()
        compose.waitUntil(5000) { profile.followActionJob?.isCompleted == true }
        compose.waitForIdle()
        assertEquals(0, notifications)
        assertFalse(profile.profileState.value.isFollowing)
    }

    @Test fun detailFavoriteRemovalUpdatesCachedFolderBeforeReturning() = fixture {
        val video = VideoItem("2", "待取消视频", "", "", "", "", "", 0, 0, "", aid = 2, cid = 2,
            bvid = "BV1xx411c7mD", seasonId = 1, isPgc = true)
        val mine = MineScreenState().apply {
            favoriteFoldersState.value = listOf(FavoriteFolder(7, "收藏夹", 2))
            selectedFolderState.value = favoriteFoldersState.value.first()
            favoriteResourcesState.value = listOf(
                FavoriteResource("1", "保留视频", "", FavoriteResource.Kind.VIDEO, FavoriteResource.Status.PLAYABLE, "", video.copy(id = "1", aid = 1, title = "保留视频")),
                FavoriteResource("2", video.title, "", FavoriteResource.Kind.VIDEO, FavoriteResource.Status.PLAYABLE, "", video))
            favoriteTotalCountState.intValue = 2
        }
        val collection = FavoriteCollectionState().apply {
            resources = mine.favoriteResourcesState.value
            selected = "2"
            page = 2
        }
        var detail by mutableStateOf(false)
        val detailState = DetailScreenState()
        compose.setContent { BiliTheme {
            if (detail) DetailScreen(video, { detail = false }, { _, _ -> }, {}, state = detailState, onFavoriteChanged = { item, previous, selected ->
                mine.applyLocalFavoriteChange(item, previous, selected)
                if (7L in previous - selected) collection.applyFavoriteChange(item, false)
            })
            else {
                val focus = remember { FocusRequester() }
                Row { mine.favoriteResourcesState.value.forEachIndexed { index, item ->
                    FocusButton(item.title, { detail = true }, focusRequester = if (index == 0) focus else null)
                } }
                LaunchedEffect(Unit) { withFrameNanos { }; focus.requestFocus() }
            }
        } }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        select("待取消视频")
        compose.waitUntil(10000) { detailState.page != null }
        compose.waitUntil(10000) { compose.onAllNodes((hasText("收藏") or hasText("已收藏")) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        // The TV hero owns one real focus node and moves its visual action selection with DPAD.
        // Its child action buttons deliberately cannot receive RequestFocus individually.
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
        compose.onAllNodes(isFocused()).assertCountEquals(1)
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { compose.onAllNodesWithText("确定").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5000) { compose.onAllNodes(hasText("收藏夹", substring = true) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("收藏夹", substring = true) and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        select("确定")
        compose.waitUntil(10000) { mine.favoritesCloudDirtyState.value }
        assertEquals(listOf(1L), mine.favoriteResourcesState.value.map { it.video!!.aid })
        assertEquals(1, mine.favoriteTotalCountState.intValue)
        assertEquals(listOf(1L), collection.resources.map { it.video!!.aid })
        assertEquals("1", collection.selected)
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) { !detail }
        compose.onNodeWithText("保留视频").assertIsFocused()
        compose.onAllNodesWithText("待取消视频").assertCountEquals(0)
    }

    private fun select(text: String) { compose.onNode(hasText(text) and hasClickAction())
        .performSemanticsAction(SemanticsActions.RequestFocus) { it() }; remote(KeyEvent.KEYCODE_DPAD_CENTER) }
    private fun remote(key: Int) { InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key); compose.waitForIdle() }
    private fun fixture(test: () -> Unit) {
        val prefs = context.getSharedPreferences("bili_account_session", Context.MODE_PRIVATE)
        val backup = prefs.all.toMap()
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        prefs.edit().clear().commit(); auth.saveAccount(account(1))
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            readRequests.computeIfAbsent(path) { AtomicInteger() }.incrementAndGet()
            val body = when {
                path.endsWith("/arc/search") -> {
                    uploadRequests.incrementAndGet()
                    if (blockUploads) { started?.countDown(); release?.await(10, TimeUnit.SECONDS) }
                    """{"code":0,"data":{"list":{"vlist":[]},"page":{"count":0}}}"""
                }
                path.endsWith("/feed/all") -> if (dynamicFails) """{"code":-1,"message":"动态失败样例"}"""
                    else """{"code":0,"data":{"items":[],"offset":"","has_more":false}}"""
                path == "/x/relation/modify" -> { modifications.incrementAndGet(); started?.countDown(); release?.await(10, TimeUnit.SECONDS); """{"code":0}""" }
                path.endsWith("/card") -> """{"code":0,"data":{"card":{"mid":7,"name":"测试UP"},"following":${!request.header("Cookie").orEmpty().contains("fixture2")}}}"""
                path.endsWith("/nav") -> """{"code":0,"data":{"isLogin":true,"mid":1,"uname":"测试账号","wbi_img":{"img_url":"https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png","sub_url":"https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"}}}"""
                path.endsWith("/followings") -> """{"code":0,"data":{"list":[{"mid":8,"uname":"保留UP"}],"total":1}}"""
                path.endsWith("/list-all") -> """{"code":0,"data":{"list":[{"id":7,"title":"收藏夹","media_count":2,"fav_state":1}]}}"""
                path.endsWith("/season") -> """{"code":0,"result":{"season_id":1,"title":"待取消视频","type":1,"episodes":[{"id":2,"aid":2,"cid":2,"bvid":"BV1xx411c7mD","title":"1","duration":120000}],"seasons":[]}}"""
                else -> """{"code":0,"data":{"list":[],"medias":[],"archives":[],"favoured":true}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .addHeader("Set-Cookie", "buvid3=fixture; Path=/")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        try { test() } finally {
            release?.countDown(); field.set(null, original)
            prefs.edit().clear().apply { backup.forEach { (key, value) -> when (value) {
                is String -> putString(key, value); is Long -> putLong(key, value); is Int -> putInt(key, value); is Boolean -> putBoolean(key, value)
            } } }.commit()
        }
    }
}
