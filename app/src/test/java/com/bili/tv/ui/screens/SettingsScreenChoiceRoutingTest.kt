package com.bili.tv.ui.screens

import com.bili.tv.data.BiliSettings
import com.bili.tv.data.DefaultPlaybackSpeed
import com.bili.tv.data.StartupPage
import com.bili.tv.data.planSettingsSave
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RED→GREEN 目标（Sol Review Medium）：设置页选择弹窗必须按 ChoiceSetting 正确路由——
 * 设备类选择（缓存限制/启动页/视频编码）只写设备全局，播放/弹幕类选择只写当前 profile；
 * 直接 toggle（启动时选择账号等）同样按字段作用域路由。任何“设备选择产生账号写入”或
 * “播放选择产生设备写入”都会让这里失败。
 */
class SettingsScreenChoiceRoutingTest {

    private val base = BiliSettings()

    // ---- 选择弹窗按 ChoiceSetting 路由 ----

    @Test
    fun deviceChoiceOverlays_neverWritePlaybackProfile() {
        val deviceChoices = listOf(
            ChoiceSetting.CACHE_LIMIT,
            ChoiceSetting.STARTUP_PAGE,
            ChoiceSetting.UI_SCALE,
            ChoiceSetting.VIDEO_CODEC,
        )
        deviceChoices.forEach { choice ->
            val options = settingsChoiceOptions(choice, base)
            assertTrue("$choice 必须提供可选项", options.any { !it.selected })
            options.filterNot(SettingsChoiceOption::selected).forEach { option ->
                val plan = planSettingsSave(base, option.updatedSettings)
                assertNotNull("$choice 选择必须写设备", plan.device)
                assertNull("$choice 是设备字段，选择它绝不允许初始化/重写 profile", plan.playback)
            }
        }
    }

    @Test
    fun playbackChoiceOverlays_neverRewriteDevice() {
        val playbackChoices = listOf(
            ChoiceSetting.DEFAULT_QUALITY,
            ChoiceSetting.DEFAULT_PLAYBACK_SPEED,
            ChoiceSetting.PLAYBACK_END,
            ChoiceSetting.AUDIO_TRACK,
            ChoiceSetting.SUBTITLE_FONT_SIZE,
            ChoiceSetting.DANMAKU_OPACITY,
            ChoiceSetting.DANMAKU_FONT_SIZE,
            ChoiceSetting.DANMAKU_AREA,
            ChoiceSetting.DANMAKU_SPEED,
        )
        playbackChoices.forEach { choice ->
            val options = settingsChoiceOptions(choice, base)
            assertTrue("$choice 必须提供可选项", options.any { !it.selected })
            options.filterNot(SettingsChoiceOption::selected).forEach { option ->
                val plan = planSettingsSave(base, option.updatedSettings)
                assertNull("$choice 是账号字段，选择它绝不允许重写设备", plan.device)
                assertNotNull("$choice 选择必须写当前 profile", plan.playback)
            }
        }
    }

    @Test
    fun defaultPlaybackSpeedChoice_offersOnlySixOfficialTiers() {
        val options = settingsChoiceOptions(ChoiceSetting.DEFAULT_PLAYBACK_SPEED, base)

        assertEquals(6, options.size)
        assertEquals(
            listOf("0.5x", "0.75x", "1.0x", "1.25x", "1.5x", "2.0x"),
            options.map { it.label },
        )
        assertEquals("1.0x", options.single { it.selected }.label)
    }

    @Test
    fun startupPageChoice_includesLiveAndKeepsItAsADeviceSetting() {
        val options = settingsChoiceOptions(ChoiceSetting.STARTUP_PAGE, base)

        assertEquals(listOf("首页", "直播", "搜索", "动态", "我的"), options.map { it.label })
        val live = options.single { it.label == "直播" }
        assertEquals(StartupPage.LIVE, live.updatedSettings.startupPage)
        val plan = planSettingsSave(base, live.updatedSettings)
        assertNotNull(plan.device)
        assertNull(plan.playback)
    }

    // ---- 直接 toggle 同样按字段作用域路由 ----

    @Test
    fun selectAccountOnStartupToggle_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(selectAccountOnStartup = true))

        assertNotNull(plan.device)
        assertNull(plan.playback)
    }

    @Test
    fun playbackAndDanmakuToggles_neverRewriteDevice() {
        val plan = planSettingsSave(
            base,
            base.copy(
                skipOpeningEnding = false,
                danmakuEnabled = false,
                subtitleDefaultEnabled = true,
                subtitleBackgroundEnabled = true,
                danmakuFilterScroll = true,
                danmakuFilterTop = true,
                danmakuFilterBottom = true,
                danmakuFilterColor = true,
            ),
        )

        assertNull(plan.device)
        assertNotNull(plan.playback)
    }
}
