package com.bili.tv.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val BENCHMARK_TARGET_PACKAGE = "com.bili.tv"

@RunWith(AndroidJUnit4::class)
class FramePerformanceBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun homeHorizontalNavigation() = measureHomeFrames {
        repeat(3) { device.pressDPadRight() }
        repeat(3) { device.pressDPadLeft() }
    }

    @Test
    fun homeVerticalNavigation() = measureHomeFrames {
        repeat(3) { device.pressDPadDown() }
        repeat(3) { device.pressDPadUp() }
    }

    @Test
    fun enterAndExitPlayer() = benchmarkRule.measureRepeated(
        packageName = BENCHMARK_TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Full(),
        // This TV's Codec2 AAC service can become wedged after many rapid MediaCodec restarts.
        // Two iterations still catch player-entry regressions without stress-looping the decoder.
        iterations = 2,
        startupMode = StartupMode.WARM,
        setupBlock = {
            launchHomeFeed()
        },
    ) {
        device.pressDPadCenter()
        check(device.wait(Until.hasObject(By.descContains("播放进度")), 10_000)) {
            "Player did not become visible during the benchmark"
        }
        repeat(3) { device.pressBack() }
        check(device.wait(Until.hasObject(By.text("推荐")), 5_000)) {
            "Home did not become visible after leaving the player"
        }
        Thread.sleep(1_500)
    }

    private fun measureHomeFrames(block: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit) =
        benchmarkRule.measureRepeated(
            packageName = BENCHMARK_TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Full(),
            iterations = 8,
            startupMode = StartupMode.WARM,
            setupBlock = {
                launchHomeFeed()
            },
            measureBlock = block,
        )

    private fun androidx.benchmark.macro.MacrobenchmarkScope.launchHomeFeed() {
        pressHome()
        startActivityAndWait()
        check(device.wait(Until.hasObject(By.pkg(BENCHMARK_TARGET_PACKAGE).depth(0)), 5_000)) {
            "App root did not become visible during benchmark setup"
        }
        device.findObject(By.text("我已熟知"))?.click()
        Thread.sleep(5_000)
        device.pressDPadRight()
        device.waitForIdle()
    }
}
