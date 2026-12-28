package com.bili.tv.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Player preview-scrubbing wiring invariants: the hidden-controls path keeps the untouched
 * default PreviewSeekController (10s short press, fast hold curve); the focused progress-bar
 * path uses a parameterized 5s instance with a clearly slower hold curve; OK on the focused bar
 * enters fine positioning (1s short press, very slow hold) that pauses and restores the original
 * play state. KeyUp commits exactly one seek on the scrub paths, hidden Left/Right shows a
 * compact scrub HUD instead of the full toolbar, and the progress bar renders the preview target
 * while controls are visible.
 */
class PlayerPreviewScrubWiringTest {

    @Test
    fun playerUsesParameterizedPreviewSeekControllersNotImmediateSeek() {
        val screen = playerScreenSource()
        val support = supportSource()

        assertTrue("support must define PreviewSeekController", support.contains("class PreviewSeekController"))
        assertTrue(
            "hidden path must keep the default 10s controller instance",
            screen.contains("remember(video.id) { PreviewSeekController() }"),
        )
        assertTrue(
            "focused progress-bar path must use the parameterized 5s controller",
            screen.contains("shortPressStepMs = BAR_SEEK_STEP_MS"),
        )
        assertTrue(
            "fine positioning must use the parameterized 1s controller",
            screen.contains("shortPressStepMs = FINE_SEEK_STEP_MS"),
        )
        assertFalse(
            "immediate-per-KeyDown seek acceleration must be gone from the player",
            screen.contains("AcceleratingSeekController"),
        )
    }

    @Test
    fun hiddenControlsLeftRightDrivePreviewAndCommitOnKeyUp() {
        val screen = playerScreenSource()

        assertTrue(
            "hidden-controls Left must start/update the preview",
            screen.contains("onPreviewKeyDown(-1)"),
        )
        assertTrue(
            "hidden-controls Right must start/update the preview",
            screen.contains("onPreviewKeyDown(1)"),
        )
        assertTrue(
            "KeyUp must commit exactly one seek",
            screen.contains("commitPreview()"),
        )
        assertTrue(
            "the compact scrub HUD must exist for hidden controls",
            screen.contains("PlayerScrubHud"),
        )
    }

    @Test
    fun focusedProgressBarScrubsSlowlyAndEntersFineModeOnOk() {
        val screen = playerScreenSource()

        assertTrue(
            "progress bar must drive the scrub preview instead of its own seek controller",
            screen.contains("onPreviewKeyDown: (Int) -> Unit"),
        )
        assertTrue(
            "progress bar must render the preview target while active",
            screen.contains("if (previewActive) {"),
        )
        assertTrue(
            "the visible 5s-per-press hint must be rendered next to the focused progress bar",
            screen.contains("每次5秒"),
        )
        assertTrue(
            "OK on the focused progress bar must enter fine positioning",
            screen.contains("onFineMode"),
        )
        assertTrue(
            "fine positioning must record and restore the original play/pause state",
            screen.contains("fineModeWasPlaying"),
        )
        assertTrue(
            "fine positioning must commit exactly one seek on OK and restore the play state",
            screen.contains("commitFineMode()"),
        )
        assertTrue(
            "fine positioning must show the mode, target time and OK/Back actions",
            screen.contains("精细定位"),
        )
        assertTrue(
            "the hidden-controls HUD must carry a concise discoverability hint",
            screen.contains("快退/快进 10 秒"),
        )
    }

    @Test
    fun previewResetsOnPanelRouteAndFocusLifecycle() {
        val screen = playerScreenSource()
        // cancelPreview must be wired into the panel open/close and auto-hide lifecycle paths.
        val cancelCount = countOccurrences(screen, "cancelPreview()")
        assertTrue("cancelPreview() must be wired into lifecycle paths", cancelCount >= 4)
    }

    @Test
    fun hiddenCommitKeepsResultSnapshotAndGuardedHide() {
        val screen = playerScreenSource()
        assertTrue(
            "hidden commit must save the final target snapshot instead of zeroing the HUD",
            screen.contains("previewResultTargetMs = target"),
        )
        assertTrue(
            "hidden commit must save the signed relative movement from the preview base",
            screen.contains("previewResultOffsetMs = target - baseMs"),
        )
        assertTrue(
            "the result text must read 已定位到 with a 前进/后退 clause",
            screen.contains("已定位到"),
        )
        assertTrue(
            "the result text must never render ±0",
            screen.contains("formatResultOffsetText"),
        )
        assertTrue(
            "the result snapshot must hold for 1500ms before the fade",
            screen.contains("PREVIEW_RESULT_HOLD_MS = 1_500L") &&
                screen.contains("delay(PREVIEW_RESULT_HOLD_MS)"),
        )
        assertTrue(
            "the result hide must be guarded by the incrementing token so a re-press cancels it",
            screen.contains("LaunchedEffect(previewResultToken)") &&
                screen.contains("previewResultToken++"),
        )
        assertTrue(
            "the result fade-out must be ~200ms",
            screen.contains("fadeOut(animationSpec = tween(200))"),
        )
        assertTrue(
            "the HUD must stay visible across the preview->result transition",
            screen.contains("(previewActive || previewResultActive)"),
        )
    }

    private fun playerScreenSource(): String = sourceFile("PlayerScreen.kt") + "\n" + sourceFile("PlayerControlBar.kt")

    private fun supportSource(): String = sourceFile("PlayerPlaybackSupport.kt")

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
}
