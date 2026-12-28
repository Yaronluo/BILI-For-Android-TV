package com.bili.tv.player

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalView
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaybackScreenOnDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rootViewOwnsAndReleasesTheKeepScreenOnRequest() {
        var playWhenReady by mutableStateOf(true)
        var hasError by mutableStateOf(false)
        var effectActive by mutableStateOf(true)
        lateinit var playerView: PlayerView
        lateinit var rootView: View
        compose.runOnUiThread {
            playerView = PlayerView(InstrumentationRegistry.getInstrumentation().targetContext).apply {
                useController = false
            }
        }
        compose.setContent {
            rootView = LocalView.current
            AndroidView(factory = { playerView })
            if (effectActive) {
                PlaybackScreenOnEffect(rootView, playWhenReady, hasError)
            }
        }

        compose.waitForIdle()
        assertTrue(rootView.keepScreenOn)
        awaitWindowKeepScreenOn(expected = true)

        compose.runOnIdle { playWhenReady = false }
        compose.waitForIdle()
        assertFalse(rootView.keepScreenOn)
        awaitWindowKeepScreenOn(expected = false)

        compose.runOnIdle {
            playWhenReady = true
            hasError = true
        }
        compose.waitForIdle()
        assertFalse(rootView.keepScreenOn)
        awaitWindowKeepScreenOn(expected = false)

        compose.runOnIdle {
            hasError = false
        }
        compose.waitForIdle()
        assertTrue(rootView.keepScreenOn)
        awaitWindowKeepScreenOn(expected = true)

        compose.runOnIdle { effectActive = false }
        compose.waitForIdle()
        assertFalse(rootView.keepScreenOn)
        awaitWindowKeepScreenOn(expected = false)
    }

    private fun awaitWindowKeepScreenOn(expected: Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (attachedWindowHasKeepScreenOn() == expected) return
            SystemClock.sleep(100)
        }
        val dump = appWindowDump()
        assertEquals(dump, expected, dump.contains("KEEP_SCREEN_ON"))
    }

    private fun attachedWindowHasKeepScreenOn(): Boolean = appWindowDump().contains("KEEP_SCREEN_ON")

    private fun appWindowDump(): String {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val packageName = instrumentation.targetContext.packageName
        val command = "dumpsys window windows | grep -A8 \"Window{.*$packageName\""
        return instrumentation.uiAutomation.executeShellCommand(command).use { descriptor ->
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().readText()
        }
    }
}
