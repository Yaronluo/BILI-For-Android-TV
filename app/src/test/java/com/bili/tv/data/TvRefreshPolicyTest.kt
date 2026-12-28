package com.bili.tv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRefreshPolicyTest {
    @Test
    fun firstLoad_isAlwaysDue() {
        assertTrue(shouldRefreshTvContent(0L, 1_000L, TV_HOME_REFRESH_TTL_MS))
    }

    @Test
    fun cachedSnapshot_isFreshUntilTtl() {
        assertFalse(shouldRefreshTvContent(100_000L, 100_000L + TV_HOME_REFRESH_TTL_MS - 1L, TV_HOME_REFRESH_TTL_MS))
        assertTrue(shouldRefreshTvContent(100_000L, 100_000L + TV_HOME_REFRESH_TTL_MS, TV_HOME_REFRESH_TTL_MS))
    }

    @Test
    fun clockRollback_isTreatedAsStale() {
        assertTrue(shouldRefreshTvContent(100_000L, 99_999L, TV_HOME_REFRESH_TTL_MS))
    }
}
