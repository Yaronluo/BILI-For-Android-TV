package com.bili.tv.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused regression tests for hidden-controls OK play/pause:
 * - OK while controls are hidden toggles playback via [togglePlaybackHidden] and shows the
 *   lightweight feedback overlay, but NEVER opens the toolbar: controlsVisible stays false,
 *   toolbarNavigationActive stays false and directControlFocus stays null (pure state, asserted
 *   statically from the toggle body and the key branch).
 * - KeyUp for OK is consumed without a second toggle.
 * - The feedback fade is guarded by the incrementing playbackFeedbackToken so a repeated OK
 *   restarts the matching hold; pause holds 1500ms, resume 800ms (pure playbackFeedbackHoldMs).
 * - Up/Down still open the full toolbar without toggling playback.
 */
class PlayerHiddenOkPlaybackFeedbackTest {

    @Test
    fun feedbackHoldTimesAre1500And800() {
        assertEquals(1_500L, PLAYBACK_FEEDBACK_PAUSED_HOLD_MS)
        assertEquals(800L, PLAYBACK_FEEDBACK_PLAYING_HOLD_MS)
        assertEquals(1_500L, playbackFeedbackHoldMs(paused = true))
        assertEquals(800L, playbackFeedbackHoldMs(paused = false))
    }

    @Test
    fun hiddenOkToggleTogglesPlaybackWithoutOpeningToolbar() {
        val body = functionBody(playerScreenSource(), "fun togglePlaybackHidden()")
        val stateBody = functionBody(playerScreenSource(), "fun togglePlaybackState()")

        assertTrue(
            "hidden toggle must pause or play the player",
            body.contains("togglePlaybackState()") && stateBody.contains("player.pause()") && stateBody.contains("player.play()"),
        )
        assertTrue(
            "hidden toggle must show the lightweight feedback for the new state",
            body.contains("showPlaybackFeedback(paused = if (video.liveRoomId > 0L) !player.playWhenReady else !isPlaying)"),
        )
        assertFalse("hidden toggle must not open the toolbar", body.contains("controlsVisible"))
        assertFalse(
            "hidden toggle must not enable toolbar navigation",
            body.contains("toolbarNavigationActive"),
        )
        assertFalse(
            "hidden toggle must not change the direct control focus",
            body.contains("directControlFocus"),
        )
    }

    @Test
    fun hiddenOkKeyDownNeverOpensToolbarAndKeyUpIsConsumed() {
        val screen = playerScreenSource()
        val keyDown = textBetween(screen, "if (event.type == KeyEventType.KeyDown) {", "} else {")
        val okBranch = textBetween(
            keyDown,
            "Key.DirectionCenter, Key.Enter, Key.Spacebar -> {",
            "Key.DirectionLeft -> {",
        )

        assertTrue("hidden OK must call the hidden toggle", okBranch.contains("togglePlaybackHidden()"))
        assertFalse("hidden OK must not open the toolbar", okBranch.contains("controlsVisible = true"))
        assertFalse(
            "hidden OK must not enable toolbar navigation",
            okBranch.contains("toolbarNavigationActive = true"),
        )
        assertFalse(
            "hidden OK must not set the direct control focus",
            okBranch.contains("directControlFocus ="),
        )
        assertFalse("hidden OK must not call the toolbar-opening toggle", okBranch.contains("togglePlayback()"))

        val keyUp = textBetween(screen, "if (toolbarNavigationActive) return@onPreviewKeyEvent false", "if (event.type == KeyEventType.KeyDown) {")
        assertTrue(
            "KeyUp for OK/Enter/Space must be consumed",
            keyUp.contains("Key.DirectionCenter, Key.Enter, Key.Spacebar -> true"),
        )
        assertFalse("KeyUp must never toggle playback a second time", keyUp.contains("togglePlayback"))
    }

    @Test
    fun upDownStillOpenTheToolbarWithoutTogglingPlayback() {
        val screen = playerScreenSource()
        val keyDown = textBetween(screen, "if (event.type == KeyEventType.KeyDown) {", "} else {")
        val upDown = textBetween(keyDown, "Key.DirectionUp, Key.DirectionDown -> {", "else -> {")

        assertTrue("Up/Down must keep opening the full toolbar", upDown.contains("controlsVisible = true"))
        assertTrue(
            "Up/Down must keep handing navigation to the toolbar",
            upDown.contains("toolbarNavigationActive = true"),
        )
        assertFalse("Up/Down must not toggle playback", upDown.contains("togglePlayback"))
        assertTrue(
            "opening the toolbar must clear the lightweight feedback",
            upDown.contains("clearPlaybackFeedback()"),
        )
    }

    @Test
    fun feedbackOverlayIsLightweightAndTokenGuarded() {
        val screen = playerScreenSource()

        assertTrue("feedback overlay must exist", screen.contains("PlaybackFeedbackOverlay("))
        assertTrue(
            "feedback must render for the toggled-to state",
            screen.contains("paused = playbackFeedbackPaused"),
        )
        assertTrue(
            "feedback must carry the concise Up/Down hint",
            screen.contains("↑/↓ 打开控制栏"),
        )
        assertTrue(
            "feedback must be hidden while the full toolbar is visible",
            screen.contains("playbackFeedbackVisible &&") &&
                screen.contains("!controlsVisible && activePanel == null"),
        )
        assertTrue(
            "feedback fade must be guarded by the token so a repeated OK restarts it",
            screen.contains("LaunchedEffect(playbackFeedbackToken)") &&
                screen.contains("delay(playbackFeedbackHoldMs(playbackFeedbackPaused))"),
        )
        val clearCount = countOccurrences(screen, "clearPlaybackFeedback()")
        assertTrue(
            "feedback must be cleared on toolbar-open/panel/exit routes",
            clearCount >= 8,
        )
    }

    private fun playerScreenSource(): String = sourceFile("PlayerScreen.kt")

    private fun sourceFile(name: String): String {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/player/$name"),
            File("app/src/main/java/com/bili/tv/player/$name"),
            File("../src/main/java/com/bili/tv/player/$name"),
            File("../app/src/main/java/com/bili/tv/player/$name"),
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Cannot locate $name from ${System.getProperty("user.dir")}")
    }

    private fun countOccurrences(source: String, needle: String): Int {
        var count = 0
        var index = source.indexOf(needle)
        while (index >= 0) {
            count++
            index = source.indexOf(needle, index + needle.length)
        }
        return count
    }

    /** Slice from [signature] through its balanced closing brace (exclusive). */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        require(start >= 0) { "Missing $signature in source" }
        val brace = source.indexOf('{', start)
        var depth = 0
        var i = brace
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(brace + 1, i)
                }
            }
            i++
        }
        error("Unbalanced braces after $signature")
    }

    /** Slice from the end of [startMarker] up to [endMarker] (exclusive). */
    private fun textBetween(source: String, startMarker: String, endMarker: String): String {
        val start = source.indexOf(startMarker)
        require(start >= 0) { "Missing start marker: $startMarker" }
        val bodyStart = start + startMarker.length
        val end = source.indexOf(endMarker, bodyStart)
        require(end >= 0) { "Missing end marker: $endMarker after $startMarker" }
        return source.substring(bodyStart, end)
    }
}
