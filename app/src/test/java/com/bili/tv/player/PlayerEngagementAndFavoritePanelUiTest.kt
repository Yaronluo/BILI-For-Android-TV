package com.bili.tv.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 播放器 UI 美化聚焦回归测试（源码级静态断言，与 DanmakuPanelScrollFocusTest 同风格）：
 * 1) HomeScreen 不再保留本地 HomeClock，PlayerScreen 不再保留本地 PlayerToolbarClock——统一
 *    时间胶囊已抽到 ui/components 的 TimeCapsule（约 88x38dp、12dp 圆角、轻微深色横向渐变、
 *    1dp 低透明白描边、HH:mm 19sp SemiBold，无图标）；PlayerScreen 复用同一组件且显示时机
 *    （controlsVisible && activePanel == null）不变；
 * 2) MorePanel 标题为静态不可聚焦的“更多”，390dp 面板/点赞→投币→收藏顺序/首焦点保留，
 *    各项使用播放器专用卡片 PlayerEngagementActionCard 的纵向全宽列表，普通视频增加直接稍后再看；
 *    专用卡片的默认样式仍保留 34dp 图标、主标签、固定状态槽，
 *    默认深色半透明细描边、焦点 1.04 白描边提亮 BiliPink 图标、已完成淡粉底/粉色描边保留勾、
 *    处理中不跳动；未操作且非 busy 时小状态为“支持一下”）；公共 EngagementActionButton 必须
 *    保持详情页旧基线（84dp 宽/27dp 图标/原 value+label 结构/原焦点与颜色），不得被本次美化影响；
 * 3) FavoritePanel 增加已选数量摘要、圆角方形勾选框，保存按钮仅在选择有变化时强调并可保存，
 *    无变化显示“无需保存”且不可触发，面板收到初始已选集合。
 */
class PlayerEngagementAndFavoritePanelUiTest {

    @Test
    fun `homeClock is removed in favor of the shared time capsule`() {
        val home = homeScreenSource()
        assertFalse(
            "HomeScreen must no longer define a local HomeClock",
            home.contains("private fun HomeClock("),
        )
        assertFalse(
            "HomeScreen must no longer call HomeClock in the tab bar",
            home.contains("HomeClock()"),
        )
        assertFalse(
            "HomeScreen must no longer define the local formatHomeTime",
            home.contains("formatHomeTime"),
        )
        // 统一实现已抽到 ui/components 的 TimeCapsule。
        val clock = timeCapsuleSource()
        assertFalse("TimeCapsule must have no background", clock.contains(".background("))
        assertFalse("TimeCapsule must have no border", clock.contains(".border("))
        assertTrue(
            "TimeCapsule must render HH:mm at 19sp SemiBold",
            clock.contains("fontSize = 19.sp") && clock.contains("FontWeight.SemiBold"),
        )
        assertFalse(
            "TimeCapsule must contain NO linear clock icon (no Canvas drawing)",
            clock.contains("Canvas("),
        )
        assertTrue(
            "TimeCapsule must keep the aligned minute refresh logic",
            clock.contains("delay(60_000L - now % 60_000L + 50L)"),
        )
    }

    @Test
    fun `player reuses the shared time capsule with the unchanged control-bar gate`() {
        val screen = playerScreenSource()
        assertFalse(
            "PlayerScreen must no longer define a local PlayerToolbarClock",
            screen.contains("private fun PlayerToolbarClock("),
        )
        assertFalse(
            "PlayerScreen must no longer define the local formatWallClockTime",
            screen.contains("formatWallClockTime"),
        )
        assertTrue(
            "PlayerScreen must reuse the shared TimeCapsule",
            screen.contains("TimeCapsule()"),
        )
        // 显示时机不变：仍只随控制栏（TopEnd 的 controlsVisible && activePanel == null）出现。
        val callSite = screen.substringBefore("TimeCapsule()").takeLast(420)
        assertTrue(
            "TimeCapsule must still be gated by the control bar visibility",
            callSite.contains("controlsVisible && activePanel == null") && callSite.contains("Alignment.TopEnd"),
        )
    }

    @Test
    fun `morePanel keeps a static non-focusable title while order and first focus are preserved`() {
        val panel = morePanelSource()
        assertTrue(
            "MorePanel title must be the static 更多 label",
            panel.contains("title = \"更多\""),
        )
        assertFalse(
            "MorePanel must not hand the title to an interactive slot",
            panel.contains("titleContent = {"),
        )
        assertFalse(
            "MorePanel title must not be focusable (no new focus node before the close button)",
            panel.contains("morePanelTitleScale") || panel.contains(".focusable()"),
        )
        assertTrue(
            "MorePanel must keep a short non-interactive subtitle",
            panel.contains("常用操作"),
        )
        assertTrue(
            "MorePanel must keep the 390dp right-side panel",
            readSource("app/src/main/java/com/bili/tv/player/PlayerPanels.kt")
                .substringAfter("internal fun PlayerSidePanel(")
                .substringBefore("SmallCloseButton")
                .contains(".width(390.dp)"),
        )
        // 顺序必须保持 点赞→投币→收藏。
        val like = panel.indexOf("EngagementIcon.LIKE")
        val coin = panel.indexOf("EngagementIcon.COIN")
        val favorite = panel.indexOf("EngagementIcon.FAVORITE")
        assertTrue("LIKE/COIN/FAVORITE buttons must exist", like >= 0 && coin > like && favorite > coin)
        // 首焦点仍在点赞按钮。
        val likeButton = panel.substring(like, coin)
        assertTrue(
            "first focus must stay on the LIKE button",
            likeButton.contains("focusRequester = firstFocus"),
        )
        // 纵向全宽列表避免把新增操作挤进一行。
        val buttonsRegion = panel.substringAfter("常用操作")
        assertEquals(
            "the vertical action list must not squeeze actions into horizontal weights",
            0,
            Regex("Modifier\\s*\\.\\s*weight\\(1f\\)").findAll(buttonsRegion).count(),
        )
        // MorePanel 必须使用播放器专用卡片，不再直接调用公共 EngagementActionButton。
        assertEquals(
            "MorePanel must use the dedicated PlayerEngagementActionCard for all four actions",
            4,
            Regex(Regex.escape("PlayerEngagementActionCard(")).findAll(panel).count(),
        )
        assertFalse(
            "MorePanel must no longer call the shared EngagementActionButton",
            panel.contains("EngagementActionButton("),
        )
    }

    @Test
    fun `public engagement button keeps the pre-change baseline for the detail screen`() {
        val button = engagementButtonSource()
        assertTrue(
            "shared button must keep its own fixed 84dp width",
            button.contains(".width(84.dp)"),
        )
        assertTrue(
            "shared button must keep the 27dp icon",
            button.contains("modifier = Modifier.size(27.dp)"),
        )
        assertTrue(
            "value must remain the primary 13sp text with busy fallback",
            button.contains("text = if (busy) \"处理中…\" else value") &&
                button.contains("fontSize = 13.sp"),
        )
        assertTrue(
            "label must remain the secondary 11sp text rendered below the value",
            button.contains("if (label.isNotBlank())") && button.contains("fontSize = 11.sp"),
        )
        assertTrue(
            "focus must keep the original 1.055 scale",
            button.contains("if (displayedFocus) 1.055f else 1f"),
        )
        assertTrue(
            "default background must stay transparent and focus must use the soft white overlay",
            button.contains("else -> Color.Transparent") &&
                button.contains("displayedFocus -> Color.White.copy(alpha = 0.16f)"),
        )
        assertTrue(
            "border must keep the 1.5dp width and stay transparent unless activated",
            button.contains(".border(1.5.dp, borderColor, RoundedCornerShape(12.dp))") &&
                button.contains("else Color.Transparent"),
        )
        assertTrue(
            "icon color must follow the original rule",
            button.contains(
                "color = if (activated) BiliPink else Color.White.copy(alpha = if (displayedFocus) 1f else 0.92f)",
            ),
        )
        assertFalse(
            "the shared button must not carry the player-only 34dp icon or fixed status slot",
            button.contains("modifier = Modifier.size(34.dp)") && button.contains("Modifier.height(16.dp)"),
        )
    }

    @Test
    fun `player engagement card keeps the new card style with 34dp icon and main label`() {
        val card = playerEngagementCardSource()
        assertTrue(
            "card must draw a ~34dp icon",
            card.contains("modifier = Modifier.size(34.dp)"),
        )
        assertTrue(
            "card must show the main label at 15sp SemiBold",
            card.contains("fontSize = 15.sp") && card.contains("FontWeight.SemiBold"),
        )
        assertTrue(
            "status text must live in a fixed-height slot so busy text cannot jump the layout",
            card.contains("Modifier.height(16.dp)") && card.contains("maxLines = 1"),
        )
        assertTrue(
            "focus must scale to ~1.04 via the shared high-damping spring",
            card.contains("if (focused) 1.04f else 1f"),
        )
        assertTrue(
            "focus must use a white high-contrast border and brightened fill",
            card.contains("focused -> Color.White") &&
                card.contains("focused -> if (activated) BiliPink.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.16f)"),
        )
        assertTrue(
            "focus and activated states must color the icon BiliPink",
            card.contains("focused -> BiliPink") && card.contains("activated -> BiliPink"),
        )
        assertTrue(
            "default state must be a dark semi-transparent thin border",
            card.contains("Color(0xFF070B12).copy(alpha = 0.40f)") &&
                card.contains("else -> Color.White.copy(alpha = 0.10f)"),
        )
        assertTrue(
            "completed state must keep the soft pink fill/border",
            card.contains("activated -> BiliPink.copy(alpha = 0.16f)") &&
                card.contains("activated -> BiliPink.copy(alpha = 0.85f)"),
        )
        assertTrue(
            "completed state must keep the small checkmark on the icon",
            card.contains("activated = activated") && card.contains("if (activated)"),
        )
        assertTrue(
            "card must use the shared short focus animations",
            card.contains("animateTvFocusFloatAsState") && card.contains("animateTvFocusColorAsState"),
        )
    }

    @Test
    fun `player engagement card defaults to 支持一下 with stable busy and done states`() {
        val card = playerEngagementCardSource()
        assertTrue(
            "un-operated non-busy cards must default to 支持一下",
            card.contains("else -> statusOverride ?: \"支持一下\""),
        )
        assertTrue(
            "activated cards must show 已点赞/已投币/已收藏",
            card.contains("\"已点赞\"") && card.contains("\"已投币\"") && card.contains("\"已收藏\""),
        )
        assertTrue(
            "busy cards must show 处理中…",
            card.contains("busy -> \"处理中…\""),
        )
        assertTrue(
            "all statuses must be derived from activated/busy and swapped in the fixed slot",
            card.contains("val statusText = when {") && card.contains("activated -> when (icon) {"),
        )
    }

    @Test
    fun `favorite panel shows selected summary and only enables saving on real changes`() {
        val panel = favoritePanelSource()
        assertTrue(
            "FavoritePanel must receive the initial selected set",
            panel.contains("initialSelectedFolderIds: Set<Long>"),
        )
        assertTrue(
            "FavoritePanel must show a selected-count summary",
            panel.contains("append(\"已选 \")") && panel.contains("append(\" 个收藏夹\")") &&
                panel.contains("selectedFolderIds.size.toString()"),
        )
        assertTrue(
            "save button must compare live selection against the initial set",
            panel.contains("val hasChanges = selectedFolderIds != initialSelectedFolderIds"),
        )
        assertTrue(
            "unchanged selection must render 无需保存 and be non-triggerable",
            panel.contains("else -> \"无需保存\"") && panel.contains("if (saveEnabled) onConfirm()"),
        )
        assertTrue(
            "changed selection must emphasize the save button",
            panel.contains("hasChanges -> \"保存收藏夹\"") &&
                panel.contains("primary = hasChanges && !saving"),
        )
        // 底部保存按钮继续固定。
        val afterList = panel.substringAfter("firstFocusRequester = firstFocus")
        assertTrue(
            "save button must stay fixed below the list",
            afterList.contains("Spacer(Modifier.height(12.dp))") && afterList.contains("FocusButton("),
        )
    }

    @Test
    fun `favorite panel wiring captures the initial set at load and after save`() {
        val screen = playerScreenSource()
        assertTrue(
            "PlayerScreen must hold an initialFavoriteFolderIds snapshot state",
            screen.contains("var initialFavoriteFolderIds by remember(video.id)"),
        )
        assertTrue(
            "initial set must be captured right after loading server selection",
            screen.contains(
                "initialFavoriteFolderIds = selectedFavoriteFolderIds",
            ),
        )
        assertEquals(
            "initial snapshot must be updated on load success and again after save success",
            2,
            Regex("initialFavoriteFolderIds = selectedFavoriteFolderIds").findAll(screen).count(),
        )
        val call = screen.substringAfter("PlayerPanel.FAVORITE -> FavoritePanel(")
            .substringBefore("onClose = ::closePanel,")
        assertTrue(
            "FavoritePanel call site must pass the initial selected set",
            call.contains("initialSelectedFolderIds = initialFavoriteFolderIds"),
        )
    }

    @Test
    fun `folder rows use a clear rounded-square checkbox with distinct focus and selected states`() {
        val picker = folderPickerSource()
        assertTrue(
            "checkbox must be a rounded square",
            picker.contains("RoundedCornerShape(6.dp)") && picker.contains(".size(22.dp)"),
        )
        assertTrue(
            "selected checkbox must be pink with a white check",
            picker.contains("selected -> BiliPink") &&
                picker.contains("color = if (selected) Color.White else Color(0xFF111827)"),
        )
        assertTrue(
            "focused checkbox must be white with a dark check (matching the white row)",
            picker.contains("focused -> Color.White") && picker.contains("focused -> Color(0xFF9CA3AF)"),
        )
        assertTrue(
            "focused row must keep white background with dark text",
            picker.contains("focused -> Color.White") &&
                picker.contains("val foreground = if (focused) Color(0xFF111827) else Color.White"),
        )
        assertTrue(
            "selected row must keep the light pink background",
            picker.contains("selected -> BiliPink.copy(alpha = 0.22f)"),
        )
        assertFalse(
            "circle checkbox must be gone",
            picker.contains("CircleShape"),
        )
    }

    private fun timeCapsuleSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/ui/components/TimeCapsule.kt",
            start = "fun TimeCapsule(",
            end = "private fun formatWallClock",
        )

    private fun homeScreenSource(): String =
        readSource("app/src/main/java/com/bili/tv/ui/screens/HomeScreen.kt")

    private fun morePanelSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/player/PlayerPanels.kt",
            start = "internal fun MorePanel(",
            end = "internal fun FavoritePanel(",
        )

    private fun favoritePanelSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/player/PlayerPanels.kt",
            start = "internal fun FavoritePanel(",
            end = "internal fun PlayerSidePanel(",
        )

    private fun engagementButtonSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/ui/components/EngagementActions.kt",
            start = "fun EngagementActionButton(",
            end = "fun EngagementIconGraphic(",
        )

    private fun playerEngagementCardSource(): String =
        sourceRegion(
            file = "app/src/main/java/com/bili/tv/ui/components/EngagementActions.kt",
            start = "fun PlayerEngagementActionCard(",
            end = "fun FavoriteFolderPicker(",
        )

    private fun folderPickerSource(): String {
        val source = readSource("app/src/main/java/com/bili/tv/ui/components/EngagementActions.kt")
        val start = source.indexOf("fun FavoriteFolderPicker(")
        assertTrue("FavoriteFolderPicker must exist", start >= 0)
        return source.substring(start)
    }

    private fun playerScreenSource(): String =
        readSource("app/src/main/java/com/bili/tv/player/PlayerScreen.kt")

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
