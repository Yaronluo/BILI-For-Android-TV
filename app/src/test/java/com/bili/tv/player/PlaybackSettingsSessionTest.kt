package com.bili.tv.player

import com.bili.tv.data.PlaybackProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * RED→GREEN 目标（Sol Review Medium）：PlayerScreen 的 loadedSettings 曾只
 * remember(settingsStore)、会话默认状态也无 key——下一次播放入口快照换成新 profile 时旧
 * BiliSettings 非空，remember 状态不会重新初始化，短暂沿用旧 profile。现在 loadedSettings
 * 与全部会话默认状态统一按稳定 entry profile key（playbackSettingsSessionKey，即
 * entryProfile.storageId）重建：key 不变（同一播放入口、播放中账号切换不热替换）则会话
 * 保留；key 变化（离开重进或 route 替换形成新 entryProfile）则同步进入 loading/重置并用
 * 新 profile 偏好初始化。本测试精确断言 key 语义：key 相等 ⇔ entryProfile 相等。
 */
class PlaybackSettingsSessionTest {

    @Test
    fun sessionKeyEqualsEntryProfileStorageId() {
        assertEquals("guest", playbackSettingsSessionKey(PlaybackProfile.Guest))
        assertEquals("account:1001", playbackSettingsSessionKey(PlaybackProfile.Account(1001L)))
        assertEquals("legacy-pending", playbackSettingsSessionKey(PlaybackProfile.LegacyPending))
    }

    @Test
    fun sessionKeyIsStableAcrossCallsForSameProfile() {
        val guest = PlaybackProfile.Guest
        assertEquals(playbackSettingsSessionKey(guest), playbackSettingsSessionKey(guest))
        val account = PlaybackProfile.Account(1001L)
        assertEquals(playbackSettingsSessionKey(account), playbackSettingsSessionKey(account))
    }

    @Test
    fun profileSwitchFormsNewSessionKey() {
        assertNotEquals(
            playbackSettingsSessionKey(PlaybackProfile.Guest),
            playbackSettingsSessionKey(PlaybackProfile.Account(1001L)),
        )
        assertNotEquals(
            playbackSettingsSessionKey(PlaybackProfile.Account(1001L)),
            playbackSettingsSessionKey(PlaybackProfile.Account(1002L)),
        )
        assertNotEquals(
            playbackSettingsSessionKey(PlaybackProfile.LegacyPending),
            playbackSettingsSessionKey(PlaybackProfile.Account(1001L)),
        )
    }

    @Test
    fun sessionKeyEqualityMirrorsProfileEquality() {
        // remember(settingsSessionKey) 的重建语义由此保证：同一播放入口内 entryProfile 快照
        // 不变 → key 不变 → 会话不重建（账号切换不热替换）；新入口 profile 快照变化 → key
        // 变化 → 同步清空 loadedSettings 并重置会话默认，绝不短暂沿用旧 profile。
        val profiles = listOf<PlaybackProfile>(
            PlaybackProfile.Guest,
            PlaybackProfile.LegacyPending,
            PlaybackProfile.Account(1001L),
            PlaybackProfile.Account(1002L),
        )
        for (a in profiles) {
            for (b in profiles) {
                assertEquals(
                    "key 相等 ⇔ entryProfile 相等，保证 reset 语义与 profile 切换一一对应",
                    a == b,
                    playbackSettingsSessionKey(a) == playbackSettingsSessionKey(b),
                )
            }
        }
    }

    @Test
    fun sessionKeyNeverUsesNamesAvatarsOrCookies() {
        val key = playbackSettingsSessionKey(PlaybackProfile.Account(1001L))

        assertFalse(key.contains("name"))
        assertFalse(key.contains("avatar"))
        assertFalse(key.contains("cookie"))
        assertFalse(key.contains("SESSDATA"))
    }
}
