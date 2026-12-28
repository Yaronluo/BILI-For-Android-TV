package com.bili.tv.ui.screens

import android.content.Context
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.*
import com.bili.tv.model.*
import com.bili.tv.ui.*
import com.bili.tv.ui.theme.BiliTheme
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Deterministic API payloads; all keys and focus assertions execute on the installed device. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class AccountCollectionsDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val auth = BiliAuthStore(context)
    private val watch = mutableListOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L)
    private val requests = CopyOnWriteArrayList<String>()
    private var failWatch = false
    private var followed = true

    @Test fun dramaUsesOwnListAndRestoresScrolledCardAfterDetailMovement() = fixture {
        val mine = MineScreenState()
        val pgc = PgcPlaybackState()
        var section by mutableStateOf(MineSection.DRAMA)
        var opened by mutableStateOf<VideoItem?>(null)
        var activation by mutableStateOf(RouteActivation())
        val detail = DetailScreenState()
        compose.setContent { BiliTheme {
            CompositionLocalProvider(LocalRouteActivation provides activation) {
                val video = opened
                if (video != null) {
                    BackHandler { opened = null; activation = RouteActivation(activation.sequence + 1, RouteActivationReason.BACK_RESTORE) }
                    DetailScreen(video, { opened = null }, { _, _ -> }, {}, state = detail)
                } else MineScreen(mine, pgc, { opened = it }, {}, {}, { section = it }, initialSection = section)
            }
        } }
        compose.waitUntil(15000) { mine.followedDramaState.value.size == 15 && !mine.dramaLoadingState.value }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToIndex(4)
        focus("追剧9")
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(15000) { detail.page != null }
        compose.onAllNodesWithText("✓ 已追剧").assertCountEquals(1)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        // Move a real related-card focus horizontally before returning to the retained grid.
        focus("相关视频1")
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(hasText("相关视频2") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10000) { opened == null && !mine.focusState(section).restoreVideoFocus }
        compose.onNode(hasText("追剧9") and hasClickAction()).assertIsFocused()
        assertTrue(requests.any { it.contains("type=2") })
        assertFalse(requests.any { it.contains("type=1") })
    }

    @Test fun watchLaterLongPressCancelAndRemoveRestoreAdjacentFocus() = fixture {
        val mine = MineScreenState(); val pgc = PgcPlaybackState()
        var section by mutableStateOf(MineSection.WATCH_LATER)
        compose.setContent { BiliTheme { MineScreen(mine, pgc, {}, {}, {}, { section = it }, initialSection = section) } }
        compose.waitUntil(15000) { mine.watchLaterRepository.snapshot.value.loaded }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        focus("稍后视频2")
        longConfirm()
        compose.waitUntil(5000) { compose.onAllNodesWithText("移出稍后再看？").fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("取消") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { compose.onAllNodesWithText("移出稍后再看？").fetchSemanticsNodes().isEmpty() }
        compose.onNode(hasText("稍后视频2") and hasClickAction()).assertIsFocused()
        longConfirm()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(hasText("移除") and hasClickAction()).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { mine.watchLaterRepository.snapshot.value.resources.none { it.key == "2" } }
        compose.waitUntil(5000) { compose.onAllNodes(hasText("稍后视频3") and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("稍后视频3") and hasClickAction()).assertIsFocused()
        assertFalse(watch.contains(2L))
        assertEquals(1, requests.count { it.contains("/toview/del") })
    }

    @Test fun detailAddsAndRemovesWatchLaterWithoutChangingOtherEntries() = fixture {
        val repo = WatchLaterRepository()
        val state = DetailScreenState()
        compose.setContent { BiliTheme {
            val input = LocalInputModeManager.current
            LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
            DetailScreen(archive(20), {}, { _, _ -> }, {}, state = state, watchLaterRepository = repo)
        } }
        compose.waitUntil(15000) { state.page != null && repo.snapshot.value.loaded }
        // Hero is a single focus node; Right advances its visible action selection.
        repeat(4) { remote(KeyEvent.KEYCODE_DPAD_RIGHT) }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { repo.snapshot.value.resources.any { it.key == "20" } }
        compose.onNodeWithText("移出稍后再看").assertExists()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { repo.snapshot.value.resources.none { it.key == "20" } }
        assertEquals((1L..8L).toList(), repo.snapshot.value.resources.map { it.key.toLong() })
        assertFalse(watch.contains(20L))
    }

    @Test fun narrowTvDetailKeepsAllActionsInOneRowInsideTheHero() = fixture {
        val state = DetailScreenState()
        compose.setContent { BiliTheme {
            Box(Modifier.width(850.dp)) {
                DetailScreen(archive(20), {}, { _, _ -> }, {}, state = state)
            }
        } }
        compose.waitUntil(15000) { state.page != null }
        val play = compose.onNode(hasText("立即播放") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val watch = compose.onNode(hasText("加入稍后再看") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val like = compose.onNode(hasText("点赞") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val coin = compose.onNode(hasText("投币") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        val favorite = compose.onNode(hasText("收藏") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        listOf(watch, like, coin, favorite).forEach { bounds ->
            assertEquals("actions must share the play row", play.center.y, bounds.center.y, 3f)
            assertTrue("action must be fully visible", bounds.width > 70 && bounds.height > 60)
            assertTrue("action must stay inside the detail width", bounds.right <= compose.onRoot().fetchSemanticsNode().boundsInRoot.right)
        }
        assertEquals(like.top, coin.top, 1f)
        assertEquals(like.top, favorite.top, 1f)
        assertTrue("play must retain room for its label", play.width > 180)
    }

    @Test fun watchLaterFailedRefreshPreservesListAndReconfirmRetries() = fixture {
        val mine = MineScreenState(); val pgc = PgcPlaybackState()
        var section by mutableStateOf(MineSection.WATCH_LATER)
        compose.setContent { BiliTheme { MineScreen(mine, pgc, {}, {}, {}, { section = it }, initialSection = section) } }
        compose.waitUntil(15000) { mine.watchLaterRepository.snapshot.value.loaded }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        failWatch = true
        focus("稍后再看", true); remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { mine.watchLaterRepository.snapshot.value.error != null }
        compose.onNodeWithText("稍后视频1").assertExists()
        failWatch = false
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(10000) { mine.watchLaterRepository.snapshot.value.error == null && !mine.watchLaterRepository.snapshot.value.loading }
        assertEquals(8, mine.watchLaterRepository.snapshot.value.resources.size)
    }

    private fun focus(text: String, exact: Boolean = false) {
        compose.onNode(hasText(text, substring = !exact) and hasClickAction()).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.waitForIdle()
    }
    private fun remote(key: Int) { InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key); compose.waitForIdle() }
    private fun longConfirm() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val time = android.os.SystemClock.uptimeMillis()
        instrumentation.sendKeySync(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        instrumentation.sendKeySync(KeyEvent(time, time + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1))
        instrumentation.sendKeySync(KeyEvent(time, time + 620, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        compose.waitForIdle()
    }
    private fun archive(aid: Long) = VideoItem("BV$aid", "稍后视频$aid", "测试UP", "简介", "2:00", "视频", "1次观看", 0, 0, "", aid = aid, bvid = "BV$aid", cid = aid)
    private fun archiveJson(aid: Long, related: Boolean = false) = """{"aid":$aid,"bvid":"BV$aid","cid":$aid,"title":"${if (related) "相关视频" else "稍后视频"}$aid","duration":120,"owner":{"name":"测试UP"},"stat":{},"pages":[{"cid":$aid,"page":1,"part":"正片","duration":120}]}"""
    private fun fixture(test: () -> Unit) {
        val prefs = context.getSharedPreferences("bili_account_session", Context.MODE_PRIVATE)
        val backup = prefs.all.toMap()
        val original = BiliHttpClient.client
        val field = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
        prefs.edit().clear().commit(); auth.saveAccount(SavedAccount(1, "测试账号", "", "SESSDATA=fixture; bili_jct=fixture; DedeUserID=1"))
        field.set(null, original.newBuilder().addInterceptor { chain ->
            val request = chain.request(); val path = request.url.encodedPath
            requests.add(request.url.encodedPath + "?" + request.url.encodedQuery.orEmpty())
            val body = when {
                path.endsWith("/nav") -> """{"code":0,"data":{"isLogin":true,"mid":1,"uname":"测试账号"}}"""
                path == "/x/space/bangumi/follow/list" -> """{"code":0,"data":{"list":[${(1..15).joinToString(",") { """{"season_id":$it,"season_type":5,"title":"追剧$it","progress":{"text":"看到第2集 01:00"}}""" }}]}}"""
                path == "/pgc/view/web/season" -> {
                    val id = request.url.queryParameter("season_id") ?: "1"
                    """{"code":0,"result":{"season_id":$id,"title":"追剧$id","type":5,"episodes":[{"id":$id,"aid":$id,"cid":$id,"bvid":"BV$id","title":"1","duration":120000}],"seasons":[]}}"""
                }
                path.contains("/follow/add") -> { followed = true; """{"code":0}""" }
                path.contains("/follow/del") -> { followed = false; """{"code":0}""" }
                path.contains("/pgc/") && path.contains("/user/") -> """{"code":0,"result":{"follow":${if (followed) 1 else 0},"progress":{"last_ep_id":1,"last_time":60}}}"""
                path == "/x/v2/history/toview" -> if (failWatch) """{"code":-400,"message":"测试加载失败"}""" else synchronized(watch) { """{"code":0,"data":{"count":${watch.size},"list":[${watch.joinToString(",") { archiveJson(it) }}]}}""" }
                path.startsWith("/x/v2/history/toview/") -> {
                    val form = okio.Buffer(); request.body!!.writeTo(form)
                    val aid = Regex("aid=(\\d+)").find(form.readUtf8())!!.groupValues[1].toLong()
                    synchronized(watch) { if (path.endsWith("add")) { if (aid !in watch) watch.add(aid) } else watch.remove(aid) }
                    """{"code":0}"""
                }
                path == "/x/web-interface/view" -> {
                    val aid = request.url.queryParameter("bvid")!!.removePrefix("BV").toLong()
                    """{"code":0,"data":${archiveJson(aid)}}"""
                }
                path == "/x/web-interface/archive/related" -> """{"code":0,"data":[${archiveJson(1, true)},${archiveJson(2, true)}]}"""
                path.contains("related") -> """{"code":0,"data":{"season":[{"season_id":100,"season_type":5,"title":"相关视频1"},{"season_id":101,"season_type":5,"title":"相关视频2"}]}}"""
                else -> """{"code":0,"data":{"list":[],"favoured":false}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build())
        try { test() } finally {
            field.set(null, original)
            prefs.edit().clear().apply { backup.forEach { (key, value) -> when(value) {
                is String -> putString(key, value); is Long -> putLong(key, value); is Int -> putInt(key, value); is Boolean -> putBoolean(key, value)
            } } }.commit()
        }
    }
}
