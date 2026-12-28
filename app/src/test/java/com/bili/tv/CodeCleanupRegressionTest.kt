package com.bili.tv

import com.bili.tv.data.SearchHistoryProfile
import com.bili.tv.data.WatchLaterRepository
import com.bili.tv.diagnostics.DiagnosticPrivacy
import com.bili.tv.model.FavoriteResource
import com.bili.tv.ui.components.formatByteSize
import com.bili.tv.ui.components.formatChineseCount
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeCleanupRegressionTest {

    @Test
    fun loggedOutSearchHistoryUsesGuestNamespace() {
        val loggedOut = SearchHistoryProfile.forSession(currentMid = 0L, isGuest = false, isLoggedIn = false)
        val guest = SearchHistoryProfile.guest()
        assertEquals(guest.storageKey, loggedOut.storageKey)
        assertEquals("mid_12345", SearchHistoryProfile.forSession(currentMid = 12345L, isGuest = false, isLoggedIn = true).storageKey)
    }

    @Test
    fun diagnosticPrivacyRedactsHyphenAndUnderscoreLegacyPendingProfile() {
        val hyphen = DiagnosticPrivacy.text("profile=legacy-pending action=play")
        val underscore = DiagnosticPrivacy.text("profileId=legacy_pending action=play")
        assertFalse(hyphen.contains("legacy-pending"))
        assertTrue(hyphen.contains("<redacted>"))
        assertFalse(underscore.contains("legacy_pending"))
        assertTrue(underscore.contains("<redacted>"))
    }

    @Test
    fun watchLaterRepositoryRefreshesOnBackwardClockJump() = runBlocking {
        var nowMs = 100_000L
        var loads = 0
        val repo = WatchLaterRepository(
            load = {
                loads++
                listOf(
                    FavoriteResource(
                        key = "BV1",
                        title = "T$loads",
                        coverUrl = "",
                        kind = FavoriteResource.Kind.VIDEO,
                        status = FavoriteResource.Status.PLAYABLE,
                        statusText = "",
                    ),
                )
            },
            clock = { nowMs },
        )
        repo.refresh(sessionRevision = 1, sessionCookie = "SESSDATA=ok")
        assertEquals(1, loads)
        // Within 60s forward window: stays cached
        nowMs = 120_000L
        repo.refresh(sessionRevision = 1, sessionCookie = "SESSDATA=ok")
        assertEquals(1, loads)
        // Backward clock jump: must NOT pin stale cache
        nowMs = 50_000L
        repo.refresh(sessionRevision = 1, sessionCookie = "SESSDATA=ok")
        assertEquals(2, loads)
    }

    @Test
    fun sharedFormattersMatchExpectedChineseCountAndByteFormats() {
        assertEquals("999", formatChineseCount(999L))
        assertEquals("1.0万", formatChineseCount(10_000L, trimZeroDecimal = false))
        assertEquals("1万", formatChineseCount(10_000L, trimZeroDecimal = true))
        assertEquals("2.5亿", formatChineseCount(250_000_000L, trimZeroDecimal = true))
        assertEquals("0 MB", formatByteSize(0L))
        assertEquals("512 B", formatByteSize(512L, includeSubMb = true))
        assertEquals("1.5 KB", formatByteSize(1536L, includeSubMb = true))
        assertEquals("1.5 GB", formatByteSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
