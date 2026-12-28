package com.bili.tv.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliSettingsStoreTest {
    @Test
    fun preferencesDecodeSettingsAndClampPercentages() {
        val preferences = preferencesOf(
            stringPreferencesKey("cache_limit") to "FIVE_HUNDRED_TWELVE_MB",
            stringPreferencesKey("startup_page") to "SEARCH",
            stringPreferencesKey("video_codec") to "HEVC",
            booleanPreferencesKey("danmaku_enabled") to false,
            intPreferencesKey("danmaku_opacity") to 5,
            intPreferencesKey("danmaku_area") to 120,
        )

        val settings = preferences.toBiliSettings()

        assertEquals(CacheLimit.FIVE_HUNDRED_TWELVE_MB, settings.cacheLimit)
        assertEquals(StartupPage.SEARCH, settings.startupPage)
        assertEquals(VideoCodec.HEVC, settings.videoCodec)
        assertFalse(settings.danmakuEnabled)
        assertEquals(10, settings.danmakuOpacity)
        assertEquals(100, settings.danmakuArea)
    }

    @Test
    fun preferencesDecodeLiveStartupPage() {
        val settings = preferencesOf(
            stringPreferencesKey("startup_page") to "LIVE",
        ).toBiliSettings()

        assertEquals(StartupPage.LIVE, settings.startupPage)
        assertEquals("直播", settings.startupPage.label)
    }

    @Test
    fun invalidEnumsFallBackWithoutBreakingOtherSettings() {
        val preferences = preferencesOf(
            stringPreferencesKey("default_quality") to "REMOVED_VALUE",
            booleanPreferencesKey("skip_opening_ending") to false,
        )

        val settings = preferences.toBiliSettings()

        assertEquals(DefaultQuality.HIGHEST, settings.defaultQuality)
        assertFalse(settings.skipOpeningEnding)
    }

    @Test
    fun defaultPlaybackSpeed_defaultsToOnePointZero() {
        val settings = preferencesOf().toBiliSettings()

        assertEquals(DefaultPlaybackSpeed.P1_0, settings.defaultPlaybackSpeed)
        assertEquals(1.0f, settings.defaultPlaybackSpeed.speed, 0.0f)
    }

    @Test
    fun defaultPlaybackSpeed_decodesStoredValue() {
        val settings = preferencesOf(
            stringPreferencesKey("default_playback_speed") to "P1_5",
        ).toBiliSettings()

        assertEquals(DefaultPlaybackSpeed.P1_5, settings.defaultPlaybackSpeed)
        assertEquals(1.5f, settings.defaultPlaybackSpeed.speed, 0.0f)
    }

    @Test
    fun defaultPlaybackSpeed_invalidPersistedValueFallsBackToOnePointZero() {
        val settings = preferencesOf(
            stringPreferencesKey("default_playback_speed") to "P1_75",
        ).toBiliSettings()

        assertEquals(DefaultPlaybackSpeed.P1_0, settings.defaultPlaybackSpeed)
        assertEquals(1.0f, settings.defaultPlaybackSpeed.speed, 0.0f)
    }

    @Test
    fun subtitleDefaultEnabled_defaultsToOff() {
        assertFalse(preferencesOf().toBiliSettings().subtitleDefaultEnabled)
    }

    @Test
    fun subtitleDefaultEnabled_decodesStoredValue() {
        val settings = preferencesOf(
            booleanPreferencesKey("subtitle_default_enabled") to true,
        ).toBiliSettings()

        assertTrue(settings.subtitleDefaultEnabled)
    }

    @Test
    fun selectAccountOnStartup_defaultsToOff() {
        assertFalse(preferencesOf().toBiliSettings().selectAccountOnStartup)
    }

    @Test
    fun selectAccountOnStartup_decodesStoredValue() {
        val preferences = preferencesOf(
            booleanPreferencesKey("select_account_on_startup") to true,
        )

        assertTrue(preferences.toBiliSettings().selectAccountOnStartup)
    }

    @Test
    fun displayPreferences_defaultToEnabled() {
        val settings = preferencesOf().toBiliSettings()

        assertTrue(settings.showHomeTab)
        assertTrue(settings.showPgcBanners)
    }

    @Test
    fun displayPreferences_decodeStoredValues() {
        val settings = preferencesOf(
            booleanPreferencesKey("show_home_tab") to false,
            booleanPreferencesKey("show_pgc_banners") to false,
        ).toBiliSettings()

        assertFalse(settings.showHomeTab)
        assertFalse(settings.showPgcBanners)
    }

    @Test
    fun cacheLimit_defaultsTo256Mb() {
        assertEquals(
            CacheLimit.TWO_HUNDRED_FIFTY_SIX_MB,
            preferencesOf().toBiliSettings().cacheLimit,
        )
    }

    @Test
    fun cacheLimit_decodesLegacyOneGbAndTwoGb() {
        assertEquals(
            CacheLimit.ONE_GB,
            preferencesOf(stringPreferencesKey("cache_limit") to "ONE_GB")
                .toBiliSettings().cacheLimit,
        )
        assertEquals(
            CacheLimit.TWO_GB,
            preferencesOf(stringPreferencesKey("cache_limit") to "TWO_GB")
                .toBiliSettings().cacheLimit,
        )
    }

    @Test
    fun cacheLimit_decodes128Mb() {
        assertEquals(
            CacheLimit.ONE_HUNDRED_TWENTY_EIGHT_MB,
            preferencesOf(stringPreferencesKey("cache_limit") to "ONE_HUNDRED_TWENTY_EIGHT_MB")
                .toBiliSettings().cacheLimit,
        )
    }

    @Test
    fun danmakuSpeed_defaultsToStandard() {
        assertEquals(DanmakuSpeed.STANDARD, preferencesOf().toBiliSettings().danmakuSpeed)
    }

    @Test
    fun danmakuSpeed_decodesStoredValue() {
        val settings = preferencesOf(
            stringPreferencesKey("danmaku_speed") to "FAST",
        ).toBiliSettings()

        assertEquals(DanmakuSpeed.FAST, settings.danmakuSpeed)
        assertEquals(DanmakuSpeed.FAST.scrollDurationMs, 6_000L)
    }

    @Test
    fun danmakuSpeed_invalidValueFallsBackToStandard() {
        val settings = preferencesOf(
            stringPreferencesKey("danmaku_speed") to "TURBO",
        ).toBiliSettings()

        assertEquals(DanmakuSpeed.STANDARD, settings.danmakuSpeed)
    }

    @Test
    fun danmakuFilters_defaultToOff() {
        val settings = preferencesOf().toBiliSettings()

        assertFalse(settings.danmakuFilterScroll)
        assertFalse(settings.danmakuFilterTop)
        assertFalse(settings.danmakuFilterBottom)
        assertFalse(settings.danmakuFilterColor)
    }

    @Test
    fun danmakuFilters_decodeStoredValues() {
        val settings = preferencesOf(
            booleanPreferencesKey("danmaku_filter_scroll") to true,
            booleanPreferencesKey("danmaku_filter_top") to true,
            booleanPreferencesKey("danmaku_filter_bottom") to true,
            booleanPreferencesKey("danmaku_filter_color") to true,
        ).toBiliSettings()

        assertTrue(settings.danmakuFilterScroll)
        assertTrue(settings.danmakuFilterTop)
        assertTrue(settings.danmakuFilterBottom)
        assertTrue(settings.danmakuFilterColor)
    }
}
