package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutScrollFocusTest {
    /**
     * Regression guard for the TV D-pad scroll failure: AboutContent must take the
     * remaining height of the settings Column via a weight modifier at the call
     * site, and its LazyColumn must no longer use fillMaxHeight (which stretched
     * it past the screen and made the logical viewport think everything was
     * already visible, so scrolling never happened).
     */
    @Test
    fun `about content takes remaining column height without fillMaxHeight`() {
        val source = settingsScreenSource()
        val aboutCall = source
            .substringAfter("SettingsTab.ABOUT -> AboutContent(")
            .substringBefore("SettingsTab.DEVICE")
        assertTrue(
            "AboutContent call must pass Modifier.weight(1f) so it uses the remaining column height",
            aboutCall.contains("Modifier.weight(1f)"),
        )
        val aboutContent = aboutContentSource(source)
        val modifierChain = aboutContent.substringBefore("horizontalAlignment = Alignment.CenterHorizontally")
        assertTrue(
            "AboutContent LazyColumn must not use fillMaxHeight",
            !modifierChain.contains("fillMaxHeight"),
        )
    }

    /**
     * Source-structure guard for the TV D-pad scroll failure: the hand-rolled
     * container-level key handling (onPreviewKeyEvent + focusable + aboutKeyAction
     * + ABOUT_SCROLL_PAGE_FRACTION) proved unreliable on real TVs and must be gone.
     * D-pad focus now moves into the DisclaimerCard child and the LazyColumn's
     * standard focus bring-into-view handles scrolling.
     */
    @Test
    fun `about container no longer intercepts focus or preview key events`() {
        val source = settingsScreenSource()
        assertFalse(
            "aboutKeyAction decision helper must be removed",
            source.contains("aboutKeyAction("),
        )
        assertFalse(
            "AboutKeyAction enum must be removed",
            source.contains("AboutKeyAction"),
        )
        assertFalse(
            "ABOUT_SCROLL_PAGE_FRACTION constant must be removed",
            source.contains("ABOUT_SCROLL_PAGE_FRACTION"),
        )
        val aboutContent = aboutContentSource(source)
        val modifierChain = aboutContent.substringBefore("horizontalAlignment = Alignment.CenterHorizontally")
        assertFalse(
            "AboutContent LazyColumn must not use onPreviewKeyEvent",
            modifierChain.contains("onPreviewKeyEvent"),
        )
        assertFalse(
            "AboutContent LazyColumn must not be focusable",
            modifierChain.contains(".focusable()"),
        )
    }

    /**
     * The DisclaimerCard is the new focusable LazyColumn item: its call site must
     * carry onFocusChanged + focusable so a D-pad Down from the tab bar focuses
     * the whole card and the standard focus system brings it into view.
     */
    @Test
    fun `disclaimer card call carries focusable and onFocusChanged`() {
        val source = settingsScreenSource()
        val aboutContent = aboutContentSource(source)
        val disclaimerCall = aboutContent.substringAfter("DisclaimerCard(")
        assertTrue(
            "DisclaimerCard call must pass onFocusChanged",
            disclaimerCall.contains("onFocusChanged"),
        )
        assertTrue(
            "DisclaimerCard call must pass focusable",
            disclaimerCall.contains("focusable"),
        )
    }

    private fun aboutContentSource(source: String): String =
        source
            .substringAfter("private fun AboutContent(")
            .substringBefore("private fun DeviceContent(")

    private fun settingsScreenSource(): String {
        val candidates = listOf(
            "src/main/java/com/bili/tv/ui/screens/SettingsScreen.kt",
            "app/src/main/java/com/bili/tv/ui/screens/SettingsScreen.kt",
        )
        val file = candidates.map(::File).firstOrNull(File::exists)
            ?: error("SettingsScreen.kt not found from ${System.getProperty("user.dir")}")
        return file.readText()
    }
}
