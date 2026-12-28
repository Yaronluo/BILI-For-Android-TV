package com.bili.tv.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET_PACKAGE = "com.bili.tv"

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() = baselineProfileRule.collect(
        packageName = TARGET_PACKAGE,
        maxIterations = 8,
        stableIterations = 3,
        includeInStartupProfile = true,
    ) {
        launchAndDismissFirstRun()
    }

    @Test
    fun tvNavigation() = baselineProfileRule.collect(
        packageName = TARGET_PACKAGE,
        maxIterations = 8,
        stableIterations = 3,
        includeInStartupProfile = false,
    ) {
        launchAndDismissFirstRun()

        // Exercise the current Home focus path first, then enter Settings through its semantic
        // node so navigation profile collection does not depend on the number of sidebar items.
        Thread.sleep(2_000)
        device.pressDPadRight()
        repeat(2) { device.pressDPadRight() }
        repeat(2) { device.pressDPadLeft() }
        device.pressDPadDown()
        device.pressDPadUp()
        device.pressDPadLeft()
        val settingsNode = checkNotNull(device.findObject(By.desc("设置"))) {
            "Settings navigation item was not found while collecting the baseline profile"
        }
        checkNotNull(settingsNode.parent) {
            "Settings navigation item has no clickable parent"
        }.click()
        device.waitForIdle()
        device.pressDPadRight()
        repeat(2) { device.pressDPadDown() }
        device.waitForIdle()
    }

    @Test
    fun homeFeedAndPlayback() = baselineProfileRule.collect(
        packageName = TARGET_PACKAGE,
        maxIterations = 5,
        stableIterations = 2,
        includeInStartupProfile = false,
    ) {
        launchAndDismissFirstRun()

        // Allow the recommendation request and Kotlinx decoding to populate the first row,
        // then open its first card so the profile also covers Media3 + OkHttp playback setup.
        Thread.sleep(5_000)
        device.pressDPadRight()
        device.pressDPadDown()
        device.pressDPadCenter()
        Thread.sleep(6_000)
        device.waitForIdle()
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.launchAndDismissFirstRun() {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), 5_000)
        device.findObject(By.text("我已熟知"))?.click()
        device.waitForIdle()
    }
}
