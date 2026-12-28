package com.bili.tv.ui.screens

import com.bili.tv.data.BiliSettings
import com.bili.tv.data.PlaybackProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * RED→GREEN 目标（Sol Review 第二轮阻塞）：设置页加载状态必须与 profile storageId
 * 绑定——profile 切换后，新 profile 参与组合的第一帧就必须同步得到 loading（null），
 * 绝不复用上一个账号的已加载设置、绝不等异步 effect 清空；异步读取结果必须携带
 * 所属 profile，旧 profile 的结果在切换后不得回写新 profile。
 *
 * SettingsScreen 组合以 `remember(profile.storageId)` 作为 loadedSettings 的 key，
 * 并在 effect 回写时经 [profileSettingsLoadFor] 校验：任何跨 profile 的缓存/结果
 * 都会被同步丢弃为 loading。
 */
class SettingsScreenProfileLoadTest {

    private val base = BiliSettings()

    @Test
    fun profileSwitch_returnsLoadingSynchronously_neverReusesPreviousAccountSettings() {
        val accountA = ProfileSettingsLoad.loaded(PlaybackProfile.Account(1), base)

        // 切到另一个账号：第一帧必须同步是 loading，绝不允许显示上一个账号的值。
        val switched = profileSettingsLoadFor(PlaybackProfile.Account(2), accountA)
        assertEquals(PlaybackProfile.Account(2), switched.profile)
        assertNull("切换后不得复用旧账号已加载设置", switched.settings)

        // 反向切换同样成立。
        val accountB = ProfileSettingsLoad.loaded(PlaybackProfile.Account(2), base.copy(danmakuEnabled = false))
        val switchedBack = profileSettingsLoadFor(PlaybackProfile.Account(1), accountB)
        assertEquals(PlaybackProfile.Account(1), switchedBack.profile)
        assertNull(switchedBack.settings)
    }

    @Test
    fun accountToGuest_neverReusesAccountSettings() {
        val accountSettings = ProfileSettingsLoad.loaded(PlaybackProfile.Account(1), base)

        val guest = profileSettingsLoadFor(PlaybackProfile.Guest, accountSettings)

        assertEquals(PlaybackProfile.Guest, guest.profile)
        assertNull("游客 profile 不得复用账号已加载设置", guest.settings)
    }

    @Test
    fun legacyPending_neverReusesAccountOrGuestSettings() {
        val accountSettings = ProfileSettingsLoad.loaded(PlaybackProfile.Account(1), base)

        val pending = profileSettingsLoadFor(PlaybackProfile.LegacyPending, accountSettings)

        assertEquals(PlaybackProfile.LegacyPending, pending.profile)
        assertNull(pending.settings)
    }

    @Test
    fun staleResultFromPreviousProfile_isDroppedAtWriteSite() {
        // 模拟旧 profile 的异步结果在切换后才回来：effect 回写必须经校验函数丢弃。
        val stale = ProfileSettingsLoad.loaded(PlaybackProfile.Account(1), base)

        val guarded = profileSettingsLoadFor(PlaybackProfile.Account(2), stale)

        assertEquals(PlaybackProfile.Account(2), guarded.profile)
        assertNull("旧 profile 异步结果不得回写新 profile", guarded.settings)
    }

    @Test
    fun sameStorageId_reusesLoadedSettings() {
        val loaded = ProfileSettingsLoad.loaded(PlaybackProfile.Account(7), base)

        val reused = profileSettingsLoadFor(PlaybackProfile.Account(7), loaded)

        assertSame("同一 storageId 必须复用已加载设置", loaded, reused)
    }

    @Test
    fun firstComposition_withoutCachedValue_returnsLoading() {
        val first = profileSettingsLoadFor(PlaybackProfile.Guest, null)

        assertEquals(PlaybackProfile.Guest, first.profile)
        assertNull(first.settings)
    }
}
