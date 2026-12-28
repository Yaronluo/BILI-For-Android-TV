package com.bili.tv.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 旧版无前缀播放键（default_quality / danmaku_* 等）只原子迁移给升级时活动 profile 一次，
 * 不覆盖已初始化 profile；mid=0 过渡 profile legacy-pending 在取得真实 mid 后迁移。
 */
class PlaybackPreferencesMigrationTest {

    private val accountA = PlaybackProfile.Account(1001L)

    @Test
    fun missingSchemaCopiesLegacyPlaybackKeysToActiveAccount() {
        val preferences = preferencesOf(
            stringPreferencesKey("default_quality") to "P1080_60",
            stringPreferencesKey("danmaku_speed") to "FAST",
            booleanPreferencesKey("danmaku_filter_color") to true,
        ).toMutablePreferences()

        preferences.migrateLegacyPlaybackPreferences(accountA)

        val migrated = preferences.toPlaybackPreferences(accountA)
        assertEquals(DefaultQuality.P1080_60, migrated.defaultQuality)
        assertEquals(DanmakuSpeed.FAST, migrated.danmakuSpeed)
        assertTrue(migrated.danmakuFilterColor)
        assertTrue(preferences.isPlaybackInitialized(accountA))
    }

    @Test
    fun guestActiveProfileOnlyReceivesLegacyValues() {
        val preferences = preferencesOf(
            stringPreferencesKey("danmaku_speed") to "SLOW",
        ).toMutablePreferences()

        preferences.migrateLegacyPlaybackPreferences(PlaybackProfile.Guest)

        assertEquals(
            DanmakuSpeed.SLOW,
            preferences.toPlaybackPreferences(PlaybackProfile.Guest).danmakuSpeed,
        )
        assertEquals(
            DanmakuSpeed.STANDARD,
            preferences.toPlaybackPreferences(accountA).danmakuSpeed,
        )
    }

    @Test
    fun zeroMidCopiesLegacyValuesToLegacyPending() {
        val preferences = preferencesOf(
            stringPreferencesKey("audio_track_mode") to "HIGH_QUALITY",
        ).toMutablePreferences()

        preferences.migrateLegacyPlaybackPreferences(PlaybackProfile.LegacyPending)

        assertEquals(
            AudioTrackMode.HIGH_QUALITY,
            preferences.toPlaybackPreferences(PlaybackProfile.LegacyPending).audioTrackMode,
        )
        assertTrue(preferences.isPlaybackInitialized(PlaybackProfile.LegacyPending))
    }

    @Test
    fun otherProfilesNeverReceiveActiveAccountsLegacyValues() {
        val preferences = preferencesOf(
            stringPreferencesKey("danmaku_speed") to "FAST",
        ).toMutablePreferences()

        preferences.migrateLegacyPlaybackPreferences(accountA)

        assertEquals(
            DanmakuSpeed.STANDARD,
            preferences.toPlaybackPreferences(PlaybackProfile.Account(1002L)).danmakuSpeed,
        )
        assertEquals(
            DanmakuSpeed.STANDARD,
            preferences.toPlaybackPreferences(PlaybackProfile.Guest).danmakuSpeed,
        )
    }

    @Test
    fun secondMigrationNeverOverwritesModifiedProfileValues() {
        val preferences = preferencesOf(
            stringPreferencesKey("danmaku_speed") to "FAST",
        ).toMutablePreferences()
        preferences.migrateLegacyPlaybackPreferences(accountA)
        // 用户随后把 A 的弹幕速度改为 SLOW。
        preferences.writePlaybackPreferences(
            accountA,
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.SLOW),
        )

        preferences.migrateLegacyPlaybackPreferences(accountA)

        assertEquals(DanmakuSpeed.SLOW, preferences.toPlaybackPreferences(accountA).danmakuSpeed)
    }

    @Test
    fun migrationNeverOverwritesAnAlreadyInitializedProfile() {
        val preferences = preferencesOf(
            stringPreferencesKey("danmaku_speed") to "FAST",
        ).toMutablePreferences()
        // 真实账号已由用户初始化（先于迁移写入）：迁移必须让路。
        preferences.writePlaybackPreferences(
            accountA,
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.SLOW),
        )

        preferences.migrateLegacyPlaybackPreferences(accountA)

        assertEquals(DanmakuSpeed.SLOW, preferences.toPlaybackPreferences(accountA).danmakuSpeed)
    }

    @Test
    fun missingLegacyKeysLeaveProfileDefaults() {
        val preferences = preferencesOf().toMutablePreferences()

        preferences.migrateLegacyPlaybackPreferences(accountA)

        assertEquals(PlaybackPreferences(), preferences.toPlaybackPreferences(accountA))
    }

    @Test
    fun deviceKeysAreUntouchedByMigration() {
        val preferences = preferencesOf(
            stringPreferencesKey("cache_limit") to "ONE_GB",
            stringPreferencesKey("startup_page") to "SEARCH",
            stringPreferencesKey("video_codec") to "HEVC",
            booleanPreferencesKey("select_account_on_startup") to true,
            stringPreferencesKey("danmaku_speed") to "FAST",
        ).toMutablePreferences()
        val before = preferences.toDeviceSettings()

        preferences.migrateLegacyPlaybackPreferences(accountA)

        assertEquals(before, preferences.toDeviceSettings())
    }

    @Test
    fun schemaAlreadyMigratedNeverTouchesProfiles() {
        val preferences = preferencesOf(
            intPreferencesKey("account_playback_preferences_schema") to 1,
            stringPreferencesKey("danmaku_speed") to "FAST",
            booleanPreferencesKey("playback.account:1001.danmaku_filter_color") to true,
        ).toMutablePreferences()
        val before = preferences.toPlaybackPreferences(accountA)

        preferences.migrateLegacyPlaybackPreferences(accountA)

        assertEquals(before, preferences.toPlaybackPreferences(accountA))
        assertTrue(preferences.toPlaybackPreferences(accountA).danmakuFilterColor)
    }

    @Test
    fun migrationCopiesNewPlaybackFieldsToActiveProfile() {
        val preferences = preferencesOf(
            stringPreferencesKey("default_playback_speed") to "P1_5",
            booleanPreferencesKey("subtitle_default_enabled") to true,
        ).toMutablePreferences()

        preferences.migrateLegacyPlaybackPreferences(accountA)

        val migrated = preferences.toPlaybackPreferences(accountA)
        assertEquals(DefaultPlaybackSpeed.P1_5, migrated.defaultPlaybackSpeed)
        assertTrue(migrated.subtitleDefaultEnabled)
    }

    @Test
    fun removeProfileCleansNewPlaybackFields() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            accountA,
            PlaybackPreferences(
                defaultPlaybackSpeed = DefaultPlaybackSpeed.P1_5,
                subtitleDefaultEnabled = true,
            ),
        )

        preferences.removePlaybackProfile(accountA)

        assertEquals(PlaybackPreferences(), preferences.toPlaybackPreferences(accountA))
        assertFalse(preferences.isPlaybackInitialized(accountA))
    }

    @Test
    fun pendingMigrationCarriesNewPlaybackFields() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.LegacyPending,
            PlaybackPreferences(
                defaultPlaybackSpeed = DefaultPlaybackSpeed.P2_0,
                subtitleDefaultEnabled = true,
            ),
        )

        preferences.migratePendingPlaybackPreferences(1001L)

        val real = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))
        assertEquals(DefaultPlaybackSpeed.P2_0, real.defaultPlaybackSpeed)
        assertTrue(real.subtitleDefaultEnabled)
    }

    // ---- Task 4: legacy-pending → account:<mid> ----

    @Test
    fun pendingMigratesIntoUninitializedRealAccount() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.LegacyPending,
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.FAST, danmakuFilterColor = true),
        )

        preferences.migratePendingPlaybackPreferences(1001L)

        val real = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))
        assertEquals(DanmakuSpeed.FAST, real.danmakuSpeed)
        assertTrue(real.danmakuFilterColor)
        assertTrue(preferences.isPlaybackInitialized(PlaybackProfile.Account(1001L)))
        assertFalse(preferences.isPlaybackInitialized(PlaybackProfile.LegacyPending))
    }

    @Test
    fun pendingNeverOverwritesInitializedRealAccount() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.LegacyPending,
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.FAST),
        )
        preferences.writePlaybackPreferences(
            PlaybackProfile.Account(1001L),
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.SLOW),
        )

        preferences.migratePendingPlaybackPreferences(1001L)

        assertEquals(
            DanmakuSpeed.SLOW,
            preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L)).danmakuSpeed,
        )
        assertFalse(preferences.isPlaybackInitialized(PlaybackProfile.LegacyPending))
    }

    @Test
    fun pendingMigrationIsIdempotent() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.LegacyPending,
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.FAST),
        )

        preferences.migratePendingPlaybackPreferences(1001L)
        val afterFirst = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))
        preferences.migratePendingPlaybackPreferences(1001L)
        val afterSecond = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))

        assertEquals(afterFirst, afterSecond)
        assertEquals(DanmakuSpeed.FAST, afterSecond.danmakuSpeed)
    }

    @Test
    fun pendingMigrationWithoutPendingValuesIsNoOp() {
        val preferences = preferencesOf().toMutablePreferences()

        preferences.migratePendingPlaybackPreferences(1001L)

        assertEquals(
            PlaybackPreferences(),
            preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L)),
        )
    }
}
