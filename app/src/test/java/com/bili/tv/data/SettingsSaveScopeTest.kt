package com.bili.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * RED→GREEN 目标（Sol Review Medium）：SettingsScreen 的 save() 曾对任何设置变化都连续
 * writeDeviceSettings + writePlaybackPreferences。planSettingsSave 按字段作用域拆分——
 * 通用设备字段（cacheLimit/startupPage/videoCodec/selectAccountOnStartup）只写设备，
 * 绝不初始化或重写 profile；账号字段（defaultQuality/playbackEndBehavior/audioTrackMode/
 * skipOpeningEnding 及全部现有弹幕字段）只写当前 profile，绝不重写设备。
 */
class SettingsSaveScopeTest {

    private val base = BiliSettings()

    // ---- 通用设备字段：只写设备，绝无账号写入 ----

    @Test
    fun cacheLimitChange_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(cacheLimit = CacheLimit.ONE_GB))

        assertNotNull("缓存限制是设备字段，必须写设备", plan.device)
        assertNull("缓存限制变化绝不允许产生账号写入", plan.playback)
    }

    @Test
    fun startupPageChange_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(startupPage = StartupPage.SEARCH))

        assertNotNull("启动页是设备字段，必须写设备", plan.device)
        assertNull("启动页变化绝不允许产生账号写入", plan.playback)
    }

    @Test
    fun videoCodecChange_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(videoCodec = VideoCodec.HEVC))

        assertNotNull("视频编码是设备字段，必须写设备", plan.device)
        assertNull("视频编码变化绝不允许产生账号写入", plan.playback)
    }

    @Test
    fun selectAccountOnStartupChange_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(selectAccountOnStartup = true))

        assertNotNull("启动选号是设备字段，必须写设备", plan.device)
        assertNull("启动选号变化绝不允许产生账号写入", plan.playback)
    }

    @Test
    fun homeTabVisibilityChange_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(showHomeTab = false))

        assertEquals(false, plan.device?.showHomeTab)
        assertNull("主页入口是设备字段，绝不允许产生账号写入", plan.playback)
    }

    @Test
    fun pgcBannerVisibilityChange_writesDeviceOnly() {
        val plan = planSettingsSave(base, base.copy(showPgcBanners = false))

        assertEquals(false, plan.device?.showPgcBanners)
        assertNull("横幅显示是设备字段，绝不允许产生账号写入", plan.playback)
    }

    // ---- 账号字段：只写当前 profile，绝无设备写入 ----

    @Test
    fun defaultQualityChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(defaultQuality = DefaultQuality.P1080))

        assertNull("画质是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("画质变化必须写当前 profile", plan.playback)
    }

    @Test
    fun playbackEndBehaviorChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(playbackEndBehavior = PlaybackEndBehavior.STOP))

        assertNull("播放完成行为是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("播放完成行为变化必须写当前 profile", plan.playback)
    }

    @Test
    fun audioTrackModeChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(audioTrackMode = AudioTrackMode.HIGH_QUALITY))

        assertNull("音轨模式是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("音轨模式变化必须写当前 profile", plan.playback)
    }

    @Test
    fun skipOpeningEndingChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(skipOpeningEnding = false))

        assertNull("跳片头片尾是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("跳片头片尾变化必须写当前 profile", plan.playback)
    }

    @Test
    fun subtitleAppearanceChange_writesCurrentPlaybackProfileOnly() {
        val plan = planSettingsSave(
            base,
            base.copy(subtitleFontSize = SubtitleFontSize.LARGE, subtitleBackgroundEnabled = true),
        )

        assertNull(plan.device)
        assertEquals(SubtitleFontSize.LARGE, plan.playback?.subtitleFontSize)
        assertEquals(true, plan.playback?.subtitleBackgroundEnabled)
    }

    @Test
    fun danmakuEnabledChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuEnabled = false))

        assertNull("弹幕开关是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("弹幕开关变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuOpacityChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuOpacity = 50))

        assertNull("弹幕不透明度是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("弹幕不透明度变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuFontSizeChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuFontSize = DanmakuFontSize.LARGE))

        assertNull("弹幕字号是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("弹幕字号变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuAreaChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuArea = 50))

        assertNull("弹幕显示区域是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("弹幕显示区域变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuSpeedChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuSpeed = DanmakuSpeed.FAST))

        assertNull("弹幕速度是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("弹幕速度变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuFilterScrollChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuFilterScroll = true))

        assertNull("屏蔽滚动弹幕是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("屏蔽滚动弹幕变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuFilterTopChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuFilterTop = true))

        assertNull("屏蔽顶部弹幕是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("屏蔽顶部弹幕变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuFilterBottomChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuFilterBottom = true))

        assertNull("屏蔽底部弹幕是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("屏蔽底部弹幕变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuFilterColorChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuFilterColor = true))

        assertNull("屏蔽彩色弹幕是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("屏蔽彩色弹幕变化必须写当前 profile", plan.playback)
    }

    @Test
    fun danmakuSpecialEnabledChange_writesPlaybackOnly() {
        val plan = planSettingsSave(base, base.copy(danmakuSpecialEnabled = false))

        assertNull("特效弹幕开关是账号字段，绝不允许重写设备", plan.device)
        assertNotNull("特效弹幕开关变化必须写当前 profile", plan.playback)
        assertEquals(false, plan.playback?.danmakuSpecialEnabled)
    }

    // ---- 组合与无变化 ----

    @Test
    fun noChange_writesNothing() {
        val plan = planSettingsSave(base, base)

        assertNull(plan.device)
        assertNull(plan.playback)
    }

    @Test
    fun uiScaleChoice_isStoredForTheDeviceWithoutChangingPlaybackPreferences() {
        val plan = planSettingsSave(base, base.copy(uiScale = TvUiScale.LARGE))

        assertEquals(TvUiScale.LARGE, plan.device?.uiScale)
        assertNull(plan.playback)
    }

    @Test
    fun deviceAndPlaybackChangeTogether_writeBothScopes() {
        val updated = base.copy(
            cacheLimit = CacheLimit.ONE_GB,
            defaultQuality = DefaultQuality.P1080,
        )

        val plan = planSettingsSave(base, updated)

        assertNotNull(plan.device)
        assertNotNull(plan.playback)
        assertEquals(CacheLimit.ONE_GB, plan.device?.cacheLimit)
        assertEquals(DefaultQuality.P1080, plan.playback?.defaultQuality)
    }

    @Test
    fun devicePlanCarriesOnlyDeviceFields() {
        val updated = base.copy(
            startupPage = StartupPage.DYNAMIC,
            defaultQuality = DefaultQuality.P480,
        )

        val plan = planSettingsSave(base, updated)

        // 设备写入值只由设备字段构成：updated 中账号字段的变化不会混入设备计划。
        assertEquals(updated.toDeviceSettings(), plan.device)
    }
}
