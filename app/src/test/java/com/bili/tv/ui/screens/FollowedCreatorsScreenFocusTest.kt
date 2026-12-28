package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowedCreatorsScreenFocusTest {
    @Test
    fun initialEntryFocus_waitsForTheActiveRouteAndConfirmsTheBackButton() {
        val source = sourceFile().readText()

        assertTrue(
            "the followed-creators page must have a route-aware initial focus effect",
            source.contains("LaunchedEffect(routeActive, state.restoreFocus, loading, creators.size, error)"),
        )
        assertTrue(
            "creator-card restoration must not run against an outgoing route",
            source.contains("LaunchedEffect(routeActive, state.restoreFocus, loading, creators, error)") &&
                source.contains("if (!routeActive || !state.restoreFocus || loading)"),
        )
        assertTrue(
            "the initial request must claim a restore activation before the async restore clears it",
            source.contains("if (state.restoreFocus) {") &&
                source.contains("initialEntryFocusRequested = true") &&
                source.contains("state.restoreFocus = false"),
        )
        assertTrue(
            "the request must confirm the back button rather than trusting requestFocus success",
            source.contains("requester = backFocusRequester") &&
                source.contains("isFocused = { backButtonFocused }"),
        )
        assertTrue(
            "the route must leave Touch input mode before requesting a clickable focus target",
            source.contains("requestInputMode(InputMode.Keyboard)"),
        )
        assertTrue(
            "the entry request must survive a slow route transition",
            source.contains("attempts = 60") && source.contains("retryDelayMs = 16L"),
        )
        assertFalse(
            "the old one-shot delayed request must not remain as a competing focus path",
            source.contains("LaunchedEffect(Unit)") || source.contains("delay(80)"),
        )
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/FollowedCreatorsScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/FollowedCreatorsScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/FollowedCreatorsScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/FollowedCreatorsScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate FollowedCreatorsScreen.kt from ${System.getProperty("user.dir")}")
    }
}
