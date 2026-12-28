package com.bili.tv.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RED→GREEN 目标：每账号（account:<mid>）与游客（guest）独立保存播放/弹幕默认偏好，
 * key 只使用稳定 mid，绝不使用昵称/头像/Cookie；legacy-pending 仅为 mid=0 过渡身份。
 */
class PlaybackPreferencesStoreTest {

    @Test
    fun resolvePlaybackProfile_loggedInMidUsesAccountNamespace() {
        val profile = resolvePlaybackProfile(currentMid = 1001L, isGuest = false, isLoggedIn = true)

        assertEquals(PlaybackProfile.Account(1001L), profile)
        assertEquals("account:1001", profile.storageId)
    }

    @Test
    fun differentMidsProduceDifferentKeys() {
        assertNotEquals(
            playbackPreferenceKey(PlaybackProfile.Account(1001L), "danmaku_speed"),
            playbackPreferenceKey(PlaybackProfile.Account(1002L), "danmaku_speed"),
        )
    }

    @Test
    fun guestKeysNeverCollideWithAccountKeys() {
        assertNotEquals(
            playbackPreferenceKey(PlaybackProfile.Guest, "danmaku_speed"),
            playbackPreferenceKey(PlaybackProfile.Account(1001L), "danmaku_speed"),
        )
        assertNotEquals(
            playbackPreferenceKey(PlaybackProfile.Guest, "danmaku_speed"),
            playbackPreferenceKey(PlaybackProfile.LegacyPending, "danmaku_speed"),
        )
    }

    @Test
    fun keysOnlyUseStableMidNeverNamesAvatarsOrCookies() {
        val key = playbackPreferenceKey(PlaybackProfile.Account(1001L), "default_quality")

        assertFalse(key.contains("name"))
        assertFalse(key.contains("avatar"))
        assertFalse(key.contains("cookie"))
        assertFalse(key.contains("SESSDATA"))
        assertTrue(key.startsWith("playback.account:1001."))
    }

    @Test
    fun profileAWriteDoesNotLeakIntoProfileBOrGuest() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.Account(1001L),
            PlaybackPreferences(danmakuSpeed = DanmakuSpeed.FAST),
        )

        val readA = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))
        val readB = preferences.toPlaybackPreferences(PlaybackProfile.Account(1002L))
        val readGuest = preferences.toPlaybackPreferences(PlaybackProfile.Guest)

        assertEquals(DanmakuSpeed.FAST, readA.danmakuSpeed)
        assertEquals(DanmakuSpeed.STANDARD, readB.danmakuSpeed)
        assertEquals(DanmakuSpeed.STANDARD, readGuest.danmakuSpeed)
    }

    @Test
    fun danmakuColorFilterIsolationAcrossProfiles() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.Account(1001L),
            PlaybackPreferences(danmakuFilterColor = true),
        )

        assertTrue(preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L)).danmakuFilterColor)
        assertFalse(preferences.toPlaybackPreferences(PlaybackProfile.Account(1002L)).danmakuFilterColor)
        assertFalse(preferences.toPlaybackPreferences(PlaybackProfile.Guest).danmakuFilterColor)
    }

    @Test
    fun danmakuSpecialToggleIsolationAcrossProfiles() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.Account(1001L),
            PlaybackPreferences(danmakuSpecialEnabled = false),
        )

        assertFalse(preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L)).danmakuSpecialEnabled)
        assertTrue(preferences.toPlaybackPreferences(PlaybackProfile.Account(1002L)).danmakuSpecialEnabled)
        assertTrue(preferences.toPlaybackPreferences(PlaybackProfile.Guest).danmakuSpecialEnabled)
    }

    @Test
    fun subtitleAppearanceIsIsolatedAcrossAccountsAndGuest() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.Account(1001L),
            PlaybackPreferences(
                subtitleFontSize = SubtitleFontSize.LARGE,
                subtitleBackgroundEnabled = true,
            ),
        )

        val accountA = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))
        val accountB = preferences.toPlaybackPreferences(PlaybackProfile.Account(1002L))
        val guest = preferences.toPlaybackPreferences(PlaybackProfile.Guest)
        assertEquals(SubtitleFontSize.LARGE, accountA.subtitleFontSize)
        assertTrue(accountA.subtitleBackgroundEnabled)
        assertEquals(SubtitleFontSize.NORMAL, accountB.subtitleFontSize)
        assertFalse(accountB.subtitleBackgroundEnabled)
        assertEquals(SubtitleFontSize.NORMAL, guest.subtitleFontSize)
        assertFalse(guest.subtitleBackgroundEnabled)
    }

    @Test
    fun subtitleDefaultEnabled_defaultsToOffForUnconfiguredProfile() {
        val decoded = preferencesOf().toPlaybackPreferences(PlaybackProfile.Account(1001L))

        assertEquals(DefaultPlaybackSpeed.P1_0, decoded.defaultPlaybackSpeed)
        assertEquals(1.0f, decoded.defaultPlaybackSpeed.speed, 0.0f)
        assertFalse(decoded.subtitleDefaultEnabled)
    }

    @Test
    fun defaultPlaybackSpeedAndSubtitleDecodeFromProfileKeys() {
        val preferences = preferencesOf(
            stringPreferencesKey("playback.account:1001.default_playback_speed") to "P2_0",
            booleanPreferencesKey("playback.account:1001.subtitle_default_enabled") to true,
        ).toMutablePreferences()

        val decoded = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))

        assertEquals(DefaultPlaybackSpeed.P2_0, decoded.defaultPlaybackSpeed)
        assertTrue(decoded.subtitleDefaultEnabled)
    }

    @Test
    fun defaultPlaybackSpeedInvalidPersistedValueFallsBackToOnePointZero() {
        val preferences = preferencesOf(
            stringPreferencesKey("playback.account:1001.default_playback_speed") to "1.75",
        ).toMutablePreferences()

        val decoded = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))

        assertEquals(DefaultPlaybackSpeed.P1_0, decoded.defaultPlaybackSpeed)
        assertEquals(1.0f, decoded.defaultPlaybackSpeed.speed, 0.0f)
    }

    @Test
    fun defaultPlaybackSpeedAndSubtitleAreIsolatedAcrossProfiles() {
        val preferences = preferencesOf().toMutablePreferences()
        preferences.writePlaybackPreferences(
            PlaybackProfile.Account(1001L),
            PlaybackPreferences(
                defaultPlaybackSpeed = DefaultPlaybackSpeed.P2_0,
                subtitleDefaultEnabled = true,
            ),
        )

        val readA = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))
        val readB = preferences.toPlaybackPreferences(PlaybackProfile.Account(1002L))
        val readGuest = preferences.toPlaybackPreferences(PlaybackProfile.Guest)

        assertEquals(DefaultPlaybackSpeed.P2_0, readA.defaultPlaybackSpeed)
        assertTrue(readA.subtitleDefaultEnabled)
        assertEquals(DefaultPlaybackSpeed.P1_0, readB.defaultPlaybackSpeed)
        assertFalse(readB.subtitleDefaultEnabled)
        assertEquals(DefaultPlaybackSpeed.P1_0, readGuest.defaultPlaybackSpeed)
        assertFalse(readGuest.subtitleDefaultEnabled)
    }

    @Test
    fun percentageFieldsAreClampedOnProfileDecode() {
        val preferences = preferencesOf(
            intPreferencesKey("playback.account:1001.danmaku_opacity") to 5,
            intPreferencesKey("playback.account:1001.danmaku_area") to 120,
        ).toMutablePreferences()

        val decoded = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))

        assertEquals(10, decoded.danmakuOpacity)
        assertEquals(100, decoded.danmakuArea)
    }

    @Test
    fun invalidEnumFallsBackWithoutBreakingSiblingFields() {
        val preferences = preferencesOf(
            stringPreferencesKey("playback.account:1001.default_quality") to "REMOVED_VALUE",
            booleanPreferencesKey("playback.account:1001.skip_opening_ending") to false,
        ).toMutablePreferences()

        val decoded = preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L))

        assertEquals(DefaultQuality.HIGHEST, decoded.defaultQuality)
        assertFalse(decoded.skipOpeningEnding)
    }

    @Test
    fun zeroMidWithLoginResolvesToLegacyPending() {
        assertEquals(
            PlaybackProfile.LegacyPending,
            resolvePlaybackProfile(currentMid = 0L, isGuest = false, isLoggedIn = true),
        )
    }

    @Test
    fun notLoggedInResolvesToGuestEvenWithStaleMid() {
        assertEquals(
            PlaybackProfile.Guest,
            resolvePlaybackProfile(currentMid = 0L, isGuest = false, isLoggedIn = false),
        )
        assertEquals(
            PlaybackProfile.Guest,
            resolvePlaybackProfile(currentMid = 1001L, isGuest = false, isLoggedIn = false),
        )
    }

    @Test
    fun guestFlagAlwaysResolvesToGuest() {
        assertEquals(
            PlaybackProfile.Guest,
            resolvePlaybackProfile(currentMid = 1001L, isGuest = true, isLoggedIn = true),
        )
    }

    @Test
    fun accountMidMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { PlaybackProfile.Account(0L) }
    }

    @Test
    fun fullSnapshotRoundTripPreservesEveryField() {
        val written = PlaybackPreferences(
            defaultQuality = DefaultQuality.P1080_60,
            defaultPlaybackSpeed = DefaultPlaybackSpeed.P2_0,
            playbackEndBehavior = PlaybackEndBehavior.STOP,
            audioTrackMode = AudioTrackMode.HIGH_QUALITY,
            skipOpeningEnding = false,
            subtitleDefaultEnabled = true,
            danmakuEnabled = false,
            danmakuOpacity = 25,
            danmakuFontSize = DanmakuFontSize.LARGE,
            danmakuArea = 50,
            danmakuSpeed = DanmakuSpeed.FAST,
            danmakuFilterScroll = true,
            danmakuFilterTop = true,
            danmakuFilterBottom = false,
            danmakuFilterColor = true,
        )
        val preferences = preferencesOf().toMutablePreferences()

        preferences.writePlaybackPreferences(PlaybackProfile.Account(1001L), written)

        assertEquals(written, preferences.toPlaybackPreferences(PlaybackProfile.Account(1001L)))
    }
}
