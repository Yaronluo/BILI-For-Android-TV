package com.bili.tv.ui

import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalRouteActive = staticCompositionLocalOf { true }

/**
 * Explains why the currently rendered route became active.
 *
 * A back-stack pop restores the existing parent-page snapshot. It must not turn an expired TTL
 * into a network refresh before the saved viewport and focus have been restored.
 */
internal enum class RouteActivationReason {
    INITIAL,
    FORWARD_NAVIGATION,
    ROOT_SWITCH,
    SESSION_CHANGE,
    BACK_RESTORE,
}

internal data class RouteActivation(
    val sequence: Long = 0L,
    val reason: RouteActivationReason = RouteActivationReason.INITIAL,
) {
    internal val shouldRefreshStaleContent: Boolean
        get() = reason != RouteActivationReason.BACK_RESTORE
}

internal val LocalRouteActivation = staticCompositionLocalOf { RouteActivation() }

internal class TvExitConfirmationGate(
    private val confirmationWindowMs: Long,
) {
    private var lastBackAtMs = Long.MIN_VALUE

    fun shouldExit(nowMs: Long): Boolean {
        val previous = lastBackAtMs
        val confirmed = previous != Long.MIN_VALUE &&
            nowMs >= previous &&
            nowMs - previous <= confirmationWindowMs
        lastBackAtMs = if (confirmed) Long.MIN_VALUE else nowMs
        return confirmed
    }

    fun reset() {
        lastBackAtMs = Long.MIN_VALUE
    }
}

internal fun <T> replaceWithRootRoute(stack: MutableList<T>, route: T): Boolean {
    if (stack.size == 1 && stack.first() == route) return false
    stack.clear()
    stack.add(route)
    return true
}

/**
 * Pushes [route] onto [stack] (capped at [maxDepth]), unless [shouldReplaceTop] says the current
 * top should be replaced by [route]. Used for player-to-player navigation so a chain of played
 * videos does not stack up and force the user to back out through every video.
 */
internal fun <T> navigateStack(
    stack: MutableList<T>,
    route: T,
    shouldReplaceTop: (top: T) -> Boolean,
    maxDepth: Int,
) {
    if (stack.lastOrNull() == route) return
    val top = stack.last()
    if (shouldReplaceTop(top)) {
        stack[stack.lastIndex] = route
        return
    }
    while (stack.size >= maxDepth) {
        stack.removeAt(1)
    }
    stack.add(route)
}

/**
 * Replaces the current top route with a short route chain while keeping the existing parent
 * routes intact. This is used when a player-owned detail overlay starts a new PGC: the new detail
 * page must become the player's parent so Back exits to that page rather than to the old title.
 */
internal fun <T> replaceTopAndPushRoutes(
    stack: MutableList<T>,
    routes: List<T>,
    maxDepth: Int,
) {
    if (routes.isEmpty()) return
    require(maxDepth >= routes.size) { "maxDepth must fit the replacement route chain" }
    if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    while (stack.size + routes.size > maxDepth && stack.size > 1) {
        stack.removeAt(1)
    }
    stack.addAll(routes)
}
