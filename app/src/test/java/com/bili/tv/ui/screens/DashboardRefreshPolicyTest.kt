package com.bili.tv.ui.screens

import org.junit.Assert.*
import org.junit.Test

class DashboardRefreshPolicyTest {
    @Test fun ordinaryReturnNeverRefreshesExpiredLoadedRails() {
        DashboardRail.entries.forEach {
            assertFalse(dashboardRailNeedsRefresh(1L, false, false, false))
        }
    }
    @Test fun genuineEntryAsksRepositoryEvenWhenPreviewWasRecentlyUpdated() {
        assertTrue(dashboardRailNeedsRefresh(System.currentTimeMillis(), true, false, false))
        assertTrue(dashboardRailNeedsRefresh(1L, true, false, false))
    }
    @Test fun missingManualAndDirtyDataRefreshEvenOnReturn() {
        DashboardRail.entries.forEach {
            assertTrue(dashboardRailNeedsRefresh(null, false, false, false))
            assertTrue(dashboardRailNeedsRefresh(1L, false, true, false))
            assertTrue(dashboardRailNeedsRefresh(1L, false, false, true))
        }
    }
    @Test fun lateCompletionCannotClearANewerMutationAndAccountResetClearsIt() {
        val state = DashboardState().apply { reset(1) }
        state.invalidate(DashboardRail.Favorites)
        val started = state.dirtyVersion(DashboardRail.Favorites)
        state.invalidate(DashboardRail.Favorites)
        state.refreshed(DashboardRail.Favorites, started)
        assertNotNull(state.dirtyVersion(DashboardRail.Favorites))
        state.refreshed(DashboardRail.Favorites, state.dirtyVersion(DashboardRail.Favorites))
        assertNull(state.dirtyVersion(DashboardRail.Favorites))
        state.invalidate(DashboardRail.Later)
        state.reset(2)
        assertNull(state.dirtyVersion(DashboardRail.Later))
        assertTrue(state.railSuccessfulAt.isEmpty())
        assertTrue(state.updatesPending)
    }
}
