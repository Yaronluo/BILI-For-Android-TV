package com.bili.tv.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePageWiringTest {
    @Test
    fun `sidebar and root router expose live destination`() {
        val navigation = source("app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt")
        val app = source("app/src/main/java/com/bili/tv/ui/BiliApp.kt")

        assertTrue(navigation.contains("Live(\"直播\")"))
        assertTrue(navigation.contains("RootDestination.Live"))
        assertTrue(app.contains("data object Live : Route"))
        assertTrue(app.contains("Route.Live -> RootShell(") || app.contains("Route.Live -> TvShell("))
        assertTrue(app.contains("destination = RootDestination.Live"))
    }

    @Test
    fun `startup page settings expose live and route to live`() {
        val settings = source("app/src/main/java/com/bili/tv/data/BiliSettingsStore.kt")
        val app = source("app/src/main/java/com/bili/tv/ui/BiliApp.kt")

        assertTrue(settings.contains("LIVE(\"直播\")"))
        assertTrue(app.contains("StartupPage.LIVE -> Route.Live"))
    }

    @Test
    fun `live page directly reuses home recommendation grid movement`() {
        val screen = source("app/src/main/java/com/bili/tv/ui/screens/LiveScreen.kt")
        val home = source("app/src/main/java/com/bili/tv/ui/screens/HomeScreen.kt")

        assertTrue(screen.contains("VideoFeed("))
        assertTrue(screen.contains("focusState = focusState"))
        assertTrue(screen.contains("topFocusRequester = topFocusRequester"))
        assertTrue(home.contains("internal fun VideoFeed("))
        assertTrue(home.contains("compactCardColumns((maxWidth - 16.dp).value, 4, LocalCompactUi.current)"))
        assertTrue(home.contains("columns = GridCells.Fixed(columns)"))
        assertTrue(home.contains("rememberTvVerticalKeyThrottle()"))
        assertTrue(home.contains("GridVerticalFocusMover()"))
        assertTrue(home.contains("gridState.animateItemIntoViewSafeZone(nextIndex + headerItems)"))
        assertTrue(home.contains("requestSelectedVideoFocus(restoreSavedViewport = false)"))
    }

    @Test
    fun `live page defaults to recommendation and exposes requested category order`() {
        val screen = source("app/src/main/java/com/bili/tv/ui/screens/LiveScreen.kt")

        assertTrue(screen.contains("internal var selectedCategory by mutableStateOf(LiveCategory.Recommended)"))
        assertTrue(screen.contains("Following(\"关注\")"))
        assertTrue(screen.contains("Recommended(\"推荐\")"))
        assertTrue(screen.indexOf("Following(\"关注\")") < screen.indexOf("Recommended(\"推荐\")"))
        listOf(
            "网游", "手游", "单机游戏", "娱乐", "电台", "虚拟主播",
            "生活", "知识", "赛事", "互动玩法", "购物",
        ).forEach { title -> assertTrue("missing $title", screen.contains("\"$title\"")) }
        assertTrue(!screen.contains("\"聊天室\""))
        assertTrue(!screen.contains("\"帮我玩\""))
        assertTrue(screen.contains("LazyRow("))
        assertTrue(screen.contains("contentPadding = PaddingValues(horizontal = 8.dp)"))
        assertTrue(screen.contains("animateScrollToItem"))
    }

    @Test
    fun `live page loads following recommendation and area pagination`() {
        val screen = source("app/src/main/java/com/bili/tv/ui/screens/LiveScreen.kt")
        val home = source("app/src/main/java/com/bili/tv/ui/screens/HomeScreen.kt")
        val overlay = source("app/src/main/java/com/bili/tv/ui/components/OfficialVideoMeta.kt")

        assertTrue(screen.contains("BiliApiClient.followedLiveRooms(cookie, page)"))
        assertTrue(screen.contains("BiliApiClient.liveRooms(page)"))
        assertTrue(screen.contains("BiliApiClient.liveAreaRooms("))
        assertTrue(screen.contains("Interactive(\"互动玩法\", 15)"))
        assertTrue(screen.contains("loadPage(category, nextPage)"))
        assertTrue(screen.contains("onOpenVideo = onPlayRoom"))
        assertTrue(home.contains("VideoCard(video = video"))
        assertTrue(source("app/src/main/java/com/bili/tv/ui/components/TvComponents.kt").contains("isLive = video.liveRoomId > 0L"))
        assertTrue(overlay.contains("if (isLive) OfficialViewerCountIcon()"))
        assertTrue(overlay.contains("if (!isLive && danmaku.isNotBlank()) {\n            VideoStat("))
    }

    @Test
    fun `live category and terminal states isolate viewport restore`() {
        val screen = source("app/src/main/java/com/bili/tv/ui/screens/LiveScreen.kt")
        assertTrue(screen.contains("focusState(category).rootViewportRevision++"))
        assertTrue(screen.contains("${'$'}{category.name}:${'$'}sessionRevision:${'$'}{focusState.rootViewportRevision}"))
        assertTrue(screen.contains("initialLoading = state.loading"))
        assertTrue(screen.contains("if (routeActive && !state.loading && !hasRooms)"))
        assertTrue(screen.contains("focusState.restoreVideoFocus = false"))
    }

    @Test
    fun `player resolves live source instead of archive source`() {
        val player = source("app/src/main/java/com/bili/tv/player/PlayerScreen.kt") + "\n" +
            source("app/src/main/java/com/bili/tv/player/PlayerControlBar.kt")
        val build = source("app/build.gradle.kts")

        assertTrue(player.contains("selected.liveRoomId > 0L -> BiliApiClient.livePlaySource("))
        assertTrue(player.contains("if (video.liveRoomId > 0L) return"))
        assertTrue(build.contains("androidx.media3:media3-exoplayer-hls:1.4.1"))
    }

    @Test
    fun `live player keeps quality and danmaku and hides vod-only controls and seeking`() {
        val player = source("app/src/main/java/com/bili/tv/player/PlayerScreen.kt") + "\n" +
            source("app/src/main/java/com/bili/tv/player/PlayerControlBar.kt")

        assertTrue(player.contains("isLive = video.liveRoomId > 0L"))
        assertTrue(player.contains("if (!isLive) {\n                PlayerControlButton(label = \"下一个\""))
        assertTrue(
            player.contains(
                "if (!isLive) {\n" +
                    "                PlayerControlButton(label = \"下一个\"" +
                    ", icon = PlayerIcon.NEXT, onClick = onNext)\n" +
                    "            }\n" +
                    "            PlayerControlButton(label = \"弹幕\"",
            ),
        )
        assertTrue(player.contains("PlayerControlButton(label = \"画质\", icon = PlayerIcon.QUALITY"))
        assertTrue(player.contains("if (video.liveRoomId > 0L) {\n                    BiliApiClient.livePlaySource("))
        assertTrue(player.contains("upFocusRequester = progressFocus.takeUnless { isLive }"))
        assertTrue(player.contains("text = if (isLive) \"直播中\""))
        assertTrue(player.contains("video.liveRoomId <= 0L && !controlsVisible"))
        assertTrue(player.contains("showProgress = video.liveRoomId <= 0L"))
        assertTrue(player.contains("if (video.liveRoomId <= 0L) commitPreview()"))
    }

    @Test
    fun `live playback end returns to live list without vod autoplay`() {
        val player = source("app/src/main/java/com/bili/tv/player/PlayerScreen.kt") + "\n" +
            source("app/src/main/java/com/bili/tv/player/PlayerControlBar.kt")

        assertTrue(player.contains("playbackState == Player.STATE_ENDED"))
        assertTrue(player.contains("errorMessage = \"直播已结束\""))
        assertTrue(player.contains("主播已结束本场直播，请返回直播列表。"))
        assertTrue(player.contains("primaryText = if (liveEnded) \"返回直播列表\""))
        assertTrue(player.contains("if (video.liveRoomId > 0L) {\n            nextUpPresentation = null"))
    }

    private fun source(path: String): String {
        val candidates = listOf(path, path.removePrefix("app/"))
        return candidates.map(::File).firstOrNull(File::isFile)?.readText()
            ?: error("Cannot locate $path from ${File(".").absolutePath}")
    }
}
