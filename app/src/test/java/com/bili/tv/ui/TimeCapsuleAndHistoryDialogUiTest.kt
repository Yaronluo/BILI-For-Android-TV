package com.bili.tv.ui

import com.bili.tv.ui.screens.PgcIndexCategory
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第二轮 UI 优化聚焦回归测试（源码级静态断言，与 PlayerEngagementAndFavoritePanelUiTest
 * 同风格）：
 * 1) 全应用统一时间抽到 ui/components 的 TimeCapsule：纯 HH:mm 19sp SemiBold、无背景、无边框、
 *    无图标、自带对齐分钟刷新，纯展示不可
 *    聚焦、不拦截按键；
 * 2) BiliApp 外层路由容器只对右上角留空的路由在约 top 22dp/end 26dp 显示；Live/Dynamic/
 *    PgcIndex 把空间完整让给分类、卡片或筛选内容，
 *    弹窗仍覆盖在路由内容之上；Home 移除本地 HomeClock、Player 复用同一组件且
 *    controlsVisible && activePanel == null 显示 gate 不变；
 * 3) 历史删除发现性：historyVideoSections 只在首个日期标题的辅助文字出现一次
 *    “长按确认键可删除记录”，不新增焦点节点或额外列表 item、不改变 LazyColumn 索引；
 * 4) HistoryDeleteDialog 视觉增强（粉红危险强调条/更明确标题/深色次级卡片/明确说明/粉红红
 *    语义危险按钮）同时完整保留 620dp、22dp 圆角、默认焦点取消、左右键切换、长按释放防误触、
 *    加载/错误逻辑、删除行为与帧泵，且不新增焦点节点。
 */
class TimeCapsuleAndHistoryDialogUiTest {

    @Test
    fun `clock visibility follows actual top-end occupancy`() {
        assertTrue(Route.Home.showsGlobalClock())
        assertTrue(Route.Search.showsGlobalClock())
        assertTrue(Route.Mine.showsGlobalClock())
        assertFalse(Route.Live.showsGlobalClock())
        assertFalse(Route.Dynamic.showsGlobalClock())
        assertFalse(Route.PgcIndex(PgcIndexCategory.BANGUMI).showsGlobalClock())
    }

    @Test
    fun `biliApp overlays plain time only on routes with free top-end space`() {
        val app = biliAppSource()
        // 路由必须显式声明右上角是否留空；Player 沿用自身控制栏显示时机。
        assertTrue(
            "BiliApp must gate the overlay through route top-end occupancy",
            app.contains("if (current.showsGlobalClock()) {"),
        )
        assertTrue(app.contains("Route.Live,") && app.contains("Route.Dynamic,") && app.contains("is Route.PgcIndex,"))
        // 全局时钟必须整体移出 SingleRouteMotion 的 route lambda：转场中每个 motion route
        // 不得再各自生成一个时钟；普通页面内容之上只有一个后绘制 overlay。
        val motionRegion = app.substringAfter("SingleRouteMotion(")
            .substringBefore("if (current.showsGlobalClock()) {")
        assertFalse(
            "the global TimeCapsule must not live inside the SingleRouteMotion route lambda",
            motionRegion.contains("TimeCapsule("),
        )
        // 源码中全局调用只有一次，且落在 SingleRouteMotion 闭合之后的 overlay 区域、
        // Dialog 层（弹窗）之前。
        assertEquals(
            "BiliApp must contain exactly one global TimeCapsule call",
            1,
            Regex("TimeCapsule\\(").findAll(app).count(),
        )
        val overlayRegion = app.substringAfter("if (current.showsGlobalClock()) {")
            .substringBefore("if (showFirstRunNotice) {")
        assertTrue(
            "the single TimeCapsule must sit in the overlay region after the motion closure and before the dialog layer",
            overlayRegion.contains("TimeCapsule("),
        )
        assertTrue(
            "BiliApp must place the shared TimeCapsule in the outer route container",
            app.contains("TimeCapsule("),
        )
        assertTrue(
            "overlay must sit at TopEnd with ~22dp top / 26dp end padding",
            app.contains(".align(Alignment.TopEnd)") &&
                app.contains(".padding(top = 22.dp, end = 26.dp)"),
        )
        // 弹窗层渲染在路由内容（含时钟 overlay）之后，独立 Dialog 窗口仍覆盖在其上。
        assertTrue(
            "overlay must render before the dialog layer so dialogs stay on top",
            app.indexOf("TimeCapsule(") < app.indexOf("if (showFirstRunNotice) {"),
        )
        // 纯文字时间规格与纯展示性质。
        val capsule = timeCapsuleSource()
        assertTrue(
            "TimeCapsule must render HH:mm at 19sp SemiBold",
            capsule.contains("fontSize = 19.sp") && capsule.contains("FontWeight.SemiBold"),
        )
        assertFalse("TimeCapsule must have no background", capsule.contains(".background("))
        assertFalse("TimeCapsule must have no border", capsule.contains(".border("))
        assertFalse(
            "TimeCapsule must contain NO linear clock icon",
            capsule.contains("Canvas("),
        )
        assertTrue(
            "TimeCapsule must refresh aligned to the minute",
            capsule.contains("delay(60_000L - now % 60_000L + 50L)"),
        )
        assertFalse(
            "TimeCapsule must not be focusable",
            capsule.contains(".focusable("),
        )
        assertFalse(
            "TimeCapsule must not intercept keys",
            capsule.contains("onPreviewKeyEvent"),
        )
        assertFalse(
            "TimeCapsule must not be clickable",
            capsule.contains(".clickable("),
        )
    }

    @Test
    fun `home keeps no duplicate clock after extraction`() {
        val home = homeScreenSource()
        assertFalse(
            "HomeScreen must no longer define HomeClock",
            home.contains("HomeClock"),
        )
        assertFalse(
            "HomeScreen must no longer define formatHomeTime",
            home.contains("formatHomeTime"),
        )
        val tabBar = home.substringAfter("private fun HomeTabBar(").substringBefore("private fun HomeTabItem(")
        assertFalse(
            "HomeTabBar must no longer host a local clock",
            tabBar.contains("Clock"),
        )
    }

    @Test
    fun `player reuses the shared capsule with the unchanged visibility gate`() {
        val screen = playerScreenSource()
        assertFalse(
            "PlayerScreen must no longer define PlayerToolbarClock",
            screen.contains("PlayerToolbarClock"),
        )
        assertFalse(
            "PlayerScreen must no longer define formatWallClockTime",
            screen.contains("formatWallClockTime"),
        )
        assertTrue(
            "PlayerScreen must reuse the shared TimeCapsule",
            screen.contains("TimeCapsule()"),
        )
        // 显示时机不变：仍只随控制栏（TopEnd 的 controlsVisible && activePanel == null）出现。
        val callSite = screen.substringBefore("TimeCapsule()").takeLast(420)
        assertTrue(
            "shared capsule must stay gated by controlsVisible && activePanel == null at TopEnd",
            callSite.contains("controlsVisible && activePanel == null") && callSite.contains("Alignment.TopEnd"),
        )
    }

    @Test
    fun `history delete hint appears only once on the first date heading without extra items`() {
        val sections = historyVideoSectionsSource()
        assertEquals(
            "hint text must appear exactly once in the lazy scope",
            1,
            Regex(Regex.escape("长按确认键可删除记录")).findAll(sections).count(),
        )
        assertTrue(
            "hint must ride the existing AccountSectionHeading subtitle slot of the first section only",
            sections.contains("subtitle = if (sectionIndex == 0) \"长按确认键可删除记录\" else null"),
        )
        assertTrue(
            "iteration must stay a forEachIndexed over the same sections list",
            sections.contains("sections.forEachIndexed { sectionIndex, section ->"),
        )
        // 不新增 item/焦点节点：每 section 仍是原 heading item + 行 item。
        assertTrue(
            "heading must still be a plain item with the same stable key",
            sections.contains("item(key = historySectionHeadingKey(section)) {"),
        )
        assertFalse(
            "no extra hint item node may be introduced",
            sections.contains("item(key = \"history-delete-hint\")"),
        )
    }

    @Test
    fun `history delete dialog keeps behavior and adds danger hierarchy`() {
        val dialog = historyDeleteDialogSource()
        // 保留的基线：尺寸/圆角/默认取消焦点/左右切换/长按防误触/加载错误/删除行为/帧泵。
        assertTrue("dialog must keep ~620dp width", dialog.contains(".width(620.dp)"))
        assertTrue("dialog must keep 22dp corners", dialog.contains("RoundedCornerShape(22.dp)"))
        assertTrue(
            "default focus must still land on cancel",
            dialog.contains("cancelFocusRequester.requestFocus()"),
        )
        assertTrue(
            "left/right must still switch selected action and focus",
            dialog.contains("Key.DirectionLeft -> {") && dialog.contains("deleteActionSelected = false") &&
                dialog.contains("Key.DirectionRight -> {") && dialog.contains("deleteActionSelected = true"),
        )
        assertTrue(
            "long-press/repeat anti-mistouch logic must be preserved",
            dialog.contains("freshConfirmPressStarted") &&
                dialog.contains("event.nativeKeyEvent.repeatCount == 0") &&
                dialog.contains("!event.nativeKeyEvent.isLongPress"),
        )
        assertTrue(
            "loading label and guard must be preserved",
            dialog.contains("if (loading) \"删除中…\" else \"移除记录\"") &&
                dialog.contains("if (!loading) onDelete()"),
        )
        assertTrue(
            "error rendering must be preserved",
            dialog.contains("errorMessage") && dialog.contains("Color(0xFFFF8FA3)"),
        )
        assertTrue(
            "framePump must be kept for device focus-redraw compatibility",
            dialog.contains("historyDeleteDialogFramePump") && dialog.contains("framePump.dp"),
        )
        // 新层级：粉红危险强调条 + 更明确标题 + 深色次级卡片 + 明确说明 + 危险按钮语义。
        assertTrue(
            "dialog must keep a pink danger accent marker",
            dialog.contains("HistoryDangerRed") && dialog.contains(".width(48.dp)") && dialog.contains(".height(4.dp)"),
        )
        assertTrue(
            "title must be the clearer 移除观看记录？",
            dialog.contains("\"移除观看记录？\""),
        )
        assertTrue(
            "video title must live in a dark secondary card",
            dialog.contains("\"即将移除\"") && dialog.contains("Color(0xFF1A2132)"),
        )
        assertTrue(
            "description must state the irreversible sync removal",
            dialog.contains("将同步从 B 站账号历史中移除，且无法撤销"),
        )
        assertTrue(
            "danger button must use pink/red semantics",
            dialog.contains("HistoryDangerButton(") && dialog.contains("HistoryDangerRed = Color(0xFFE5484D)"),
        )
        // 不新增焦点节点：仍只有取消与删除两个 focus requester。
        assertEquals(
            "dialog must keep exactly the cancel and delete focus requesters",
            2,
            Regex("FocusRequester\\(\\)").findAll(dialog).count(),
        )
    }

    private fun biliAppSource(): String =
        readSource("app/src/main/java/com/bili/tv/ui/BiliApp.kt")

    private fun timeCapsuleSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/ui/components/TimeCapsule.kt",
            start = "fun TimeCapsule(",
            end = "private fun formatWallClock",
        )

    private fun homeScreenSource(): String =
        readSource("app/src/main/java/com/bili/tv/ui/screens/HomeScreen.kt")

    private fun playerScreenSource(): String =
        readSource("app/src/main/java/com/bili/tv/player/PlayerScreen.kt")

    private fun historyVideoSectionsSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/ui/screens/MineComponents.kt",
            start = "internal fun LazyListScope.historyVideoSections(",
            end = "internal fun historyFocusTarget(",
        )

    private fun historyDeleteDialogSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/ui/screens/MineComponents.kt",
            start = "internal fun HistoryDeleteDialog(",
            end = "internal fun historyDateSections(",
        )

    private fun sourceRegion(file: String, start: String, end: String): String {
        val source = readSource(file)
        val startIndex = source.indexOf(start)
        val endIndex = source.indexOf(end, startIndex + 1)
        assertTrue("region $start must exist in $file", startIndex >= 0)
        assertTrue("region end $end must exist in $file", endIndex > startIndex)
        return source.substring(startIndex, endIndex)
    }

    private fun readSource(relative: String): String {
        val candidates = listOf(relative, "src/main/java/${relative.removePrefix("app/src/main/java/")}")
        val file = candidates.map(::File).firstOrNull(File::exists)
            ?: error("$relative not found from ${System.getProperty("user.dir")}")
        return file.readText()
    }
}
