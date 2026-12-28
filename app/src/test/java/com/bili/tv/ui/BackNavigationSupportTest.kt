package com.bili.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackNavigationSupportTest {
    @Test
    fun rootSwitch_replacesHistoryInsteadOfStackingRoots() {
        val stack = mutableListOf("home", "detail", "player")

        assertTrue(replaceWithRootRoute(stack, "dynamic"))
        assertEquals(listOf("dynamic"), stack)
        assertFalse(replaceWithRootRoute(stack, "dynamic"))
    }

    @Test
    fun navigateStack_playerOnTopReplacesInsteadOfStacking() {
        val stack = mutableListOf("home", "player:A")

        navigateStack(
            stack = stack,
            route = "player:B",
            shouldReplaceTop = { it.startsWith("player:") },
            maxDepth = 5,
        )

        assertEquals(listOf("home", "player:B"), stack)
    }

    @Test
    fun navigateStack_homeTopStillStacksPlayer() {
        val stack = mutableListOf("home")

        navigateStack(
            stack = stack,
            route = "player:B",
            shouldReplaceTop = { it.startsWith("player:") },
            maxDepth = 5,
        )

        assertEquals(listOf("home", "player:B"), stack)
    }

    @Test
    fun navigateStack_previousScreenStillStacksNormally() {
        val stack = mutableListOf("home")

        navigateStack(
            stack = stack,
            route = "detail:B",
            shouldReplaceTop = { false },
            maxDepth = 5,
        )

        assertEquals(listOf("home", "detail:B"), stack)
    }

    @Test
    fun replaceTopAndPushRoutes_playerRecommendationKeepsNewDetailAsParent() {
        val stack = mutableListOf("home", "detail:A", "player:A")

        replaceTopAndPushRoutes(
            stack = stack,
            routes = listOf("detail:B", "player:B"),
            maxDepth = 6,
        )

        assertEquals(listOf("home", "detail:A", "detail:B", "player:B"), stack)
    }

    @Test
    fun navigateStack_respectsDepthCap() {
        val stack = mutableListOf("home", "detail", "player", "creator", "search")

        navigateStack(
            stack = stack,
            route = "settings",
            shouldReplaceTop = { false },
            maxDepth = 5,
        )

        assertEquals(listOf("home", "player", "creator", "search", "settings"), stack)
    }

    @Test
    fun exitGate_requiresSecondBackWithinWindow() {
        val gate = TvExitConfirmationGate(confirmationWindowMs = 2_000L)

        assertFalse(gate.shouldExit(nowMs = 1_000L))
        assertTrue(gate.shouldExit(nowMs = 2_999L))
        assertFalse(gate.shouldExit(nowMs = 3_100L))
    }

    @Test
    fun exitGate_resetsAfterNavigationOrClockRollback() {
        val gate = TvExitConfirmationGate(confirmationWindowMs = 2_000L)

        assertFalse(gate.shouldExit(nowMs = 5_000L))
        gate.reset()
        assertFalse(gate.shouldExit(nowMs = 5_100L))
        assertFalse(gate.shouldExit(nowMs = 4_900L))
    }

    @Test
    fun backRestore_doesNotAllowStaleContentRefresh() {
        val activation = RouteActivation(
            sequence = 1L,
            reason = RouteActivationReason.BACK_RESTORE,
        )

        assertFalse(activation.shouldRefreshStaleContent)
    }

    @Test
    fun genuineRouteEntriesAllowStaleContentRefresh() {
        val reasons = listOf(
            RouteActivationReason.INITIAL,
            RouteActivationReason.FORWARD_NAVIGATION,
            RouteActivationReason.ROOT_SWITCH,
            RouteActivationReason.SESSION_CHANGE,
        )

        reasons.forEach { reason ->
            assertTrue(
                "${reason.name} should permit stale-content refresh",
                RouteActivation(reason = reason).shouldRefreshStaleContent,
            )
        }
    }
}
