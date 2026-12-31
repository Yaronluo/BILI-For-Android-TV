package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsFocusNavigationTest {
    @Test
    fun `sidebar right target is wired to the selected settings tab`() {
        val app = source("app/src/main/java/com/bili/tv/ui/BiliApp.kt")
        val sidebar = source("app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt")
        val settings = source("app/src/main/java/com/bili/tv/ui/screens/SettingsScreen.kt")

        assertTrue(app.contains("rightContentFocusRequester = settingsTabFocusRequester"))
        assertTrue(app.contains("selectedTabFocusRequester = settingsTabFocusRequester"))
        assertTrue(sidebar.contains("rightContentFocusRequester != null ->"))
        assertTrue(sidebar.contains("onRight = if (rightContentFocusRequester != null)"))
        assertTrue(settings.contains("selectedTabFocusRequester.takeIf { tab == selected }"))
    }

    @Test
    fun `settings content exits upward to the selected tab`() {
        val settings = source("app/src/main/java/com/bili/tv/ui/screens/SettingsScreen.kt")
        val tvComponents = source("app/src/main/java/com/bili/tv/ui/components/TvComponents.kt")
        val diagnostics = source("app/src/main/java/com/bili/tv/ui/screens/DiagnosticLogContent.kt")

        assertTrue(settings.contains(".focusProperties { up = FocusRequester.Cancel }"))
        assertEquals(5, "upFocusRequester = activeTabFocusRequester".toRegex()
            .findAll(settings).count())
        assertTrue(settings.contains("DiagnosticLogContent(upFocusRequester = activeTabFocusRequester)"))
        assertTrue(settings.contains(".focusProperties { up = upFocusRequester }"))
        assertTrue(tvComponents.contains("if (upFocusRequester != null) up = upFocusRequester"))
        assertTrue(diagnostics.contains("Modifier.focusProperties { up = upFocusRequester }"))
    }

    @Test
    fun `dialogs guard touch mode focus requests and settings tabs handle narrow windows`() {
        val app = source("app/src/main/java/com/bili/tv/ui/BiliApp.kt")
        val settings = source("app/src/main/java/com/bili/tv/ui/screens/SettingsScreen.kt")
        val diagnostics = source("app/src/main/java/com/bili/tv/ui/screens/DiagnosticLogContent.kt")

        val firstRunDialog = app.substringAfter("private fun FirstRunNoticeDialog(")
            .substringBefore("private fun FirstRunInfoRow(")
        assertTrue(firstRunDialog.indexOf("Dialog(") < firstRunDialog.indexOf("requestFocusConfirmed("))
        assertTrue(firstRunDialog.contains("inputModeManager.inputMode != InputMode.Touch"))

        assertTrue(settings.contains(".horizontalScroll(rememberScrollState())"))
        assertTrue(settings.contains("if (windowInfo.isWindowFocused) FocusRequester.Default"))

        assertEquals(
            0,
            "if \\(requestFocusConfirmed\\((uploadFocus|clearFocus)".toRegex()
                .findAll(diagnostics).count(),
        )
        assertTrue(diagnostics.contains("widthIn(max = 540.dp)"))
        assertTrue(diagnostics.contains("widthIn(max = if (stacked) 460.dp else 820.dp)"))
    }

    private fun source(path: String): String {
        val file = listOf(path, path.removePrefix("app/"))
            .map(::File)
            .firstOrNull(File::isFile)
            ?: error("Cannot locate $path from ${File(".").absolutePath}")
        return file.readText()
    }
}
