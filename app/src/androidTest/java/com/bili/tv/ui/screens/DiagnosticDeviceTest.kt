package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.diagnostics.DiagnosticDownloadServer
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.diagnostics.DiagnosticUploader
import com.bili.tv.diagnostics.DiagnosticUploads
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.net.Socket
import java.util.zip.ZipFile
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import android.os.SystemClock
import com.bili.tv.data.BiliApiClient
import com.bili.tv.player.DanmakuRenderView
import com.bili.tv.player.DanmakuFilters

class DiagnosticDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    @Test fun repeatedUploadDuringCooldownShowsWaitWithoutPackagingOrErrorEvidence() {
        val file = java.io.File(context.noBackupFilesDir, "diagnostic-upload-after")
        val original = file.takeIf { it.exists() }?.readBytes()
        DiagnosticUploads.forgetFinished()
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        try {
            com.bili.tv.diagnostics.UploadAdmission.defer(context, 600)
            val errors = DiagnosticLogger.evidenceCount
            val exports = DiagnosticLogger.readRecent(2000).count { " | diagnostics | export_completed | " in it }
            val receipt = DiagnosticLogger.lastUploadReceipt()
            repeat(2) {
                compose.onNodeWithText("上传日志").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("确认").assertExists() }.isSuccess }
                compose.onNodeWithText("确认").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
                remote(KeyEvent.KEYCODE_DPAD_CENTER)
                compose.waitUntil(5_000) { !DiagnosticUploads.state.value.active && DiagnosticUploads.state.value.message.contains("提交间隔限制") }
                assertFalse(DiagnosticUploads.state.value.message.contains("上传失败"))
                compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("上传日志").assertIsFocused() }.isSuccess }
                assertEquals(receipt, DiagnosticLogger.lastUploadReceipt())
                assertEquals(errors, DiagnosticLogger.evidenceCount)
                assertEquals(exports, DiagnosticLogger.readRecent(2000).count { " | diagnostics | export_completed | " in it })
            }
        } finally {
            DiagnosticUploads.stop()
            DiagnosticUploads.forgetFinished()
            if (original == null) file.delete() else file.writeBytes(original)
        }
    }

    @Test fun settingsClearDialogStartsOnCancelAndRestoresTriggerAfterEveryDismissal() {
        compose.setContent { Box(Modifier.fillMaxSize()) { SettingsScreen() } }
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithText("问题反馈").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("清理记录").assertExists() }.isSuccess }
        compose.onNodeWithText("清理记录").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithText("清理记录").assertIsFocused()
        val before = DiagnosticLogger.evidenceCount
        repeat(3) { attempt ->
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeBy(100)
                runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess
            }
            assertCancelHighlightVisible()
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNodeWithText("确认").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_LEFT)
            compose.onNodeWithText("取消").assertIsFocused()
            assertCancelHighlightVisible()
            if (attempt == 1) remote(KeyEvent.KEYCODE_BACK) else remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("清理全部记录").assertDoesNotExist()
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeBy(100)
                runCatching { compose.onNodeWithText("清理记录").assertIsFocused() }.isSuccess
            }
            assertEquals("Cancel/back must preserve diagnostic evidence", before, DiagnosticLogger.evidenceCount)
        }
    }

    @Test fun uploadButtonIsVisibleAndCancelOrBackRestoresFocusWithoutUploading() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        val receipt = DiagnosticLogger.lastUploadReceipt()
        compose.onNodeWithText("上传日志").assertExists()
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithText("上传日志").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithText("上传日志").assertIsFocused()
        repeat(2) { attempt ->
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) { runCatching { compose.onNodeWithText("提交诊断报告").assertExists() }.isSuccess }
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeBy(100)
                runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess
            }
            if (attempt == 0) remote(KeyEvent.KEYCODE_DPAD_CENTER) else remote(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeBy(100)
                var windowFocused = false
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    windowFocused = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                        .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first().hasWindowFocus()
                }
                windowFocused && runCatching { compose.onNodeWithText("上传日志").assertIsFocused() }.isSuccess
            }
            assertEquals(receipt, DiagnosticLogger.lastUploadReceipt())
        }
    }

    @Test fun syntheticReportUploadsThroughConfiguredHttpsEndpoint() {
        org.junit.Assume.assumeTrue(
            InstrumentationRegistry.getArguments().getString("diagnosticLiveUpload") == "true"
        )
        // This sends only this fixture, never the emulator's retained diagnostic logs.
        val file = java.io.File.createTempFile("synthetic-report-", ".zip", context.cacheDir)
        try {
            java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("summary.txt"))
                zip.write("BILI DIAGNOSTIC REPORT v1\ndevice=Synthetic upload acceptance\n".toByteArray())
                zip.closeEntry()
            }
            val id = DiagnosticUploader.upload(file)
            assertTrue(id.matches(Regex("[a-f0-9-]{36}")))
            assertEquals(id, DiagnosticLogger.lastUploadReceipt())
            println("Synthetic upload acceptance report: $id")
        } finally { file.delete() }
    }

    @Test fun confirmedUploadContinuesAfterLeavingFeedbackAndRestoresReceipt() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("diagnosticLiveUpload") == "true")
        val showFeedback = androidx.compose.runtime.mutableStateOf(true)
        val oldReceipt = DiagnosticLogger.lastUploadReceipt()
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                if (showFeedback.value) DiagnosticLogContent()
                else androidx.compose.material3.Text("应用内其他页面")
            }
        }
        compose.onNodeWithText("上传日志").performClick()
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("确认").assertExists() }.isSuccess }
        compose.onNodeWithText("确认").performClick()
        compose.runOnUiThread {
            assertTrue("Upload has started before leaving the page", DiagnosticUploads.state.value.active)
            showFeedback.value = false
        }
        compose.waitUntil(180_000) { !DiagnosticUploads.state.value.active }
        val state = DiagnosticUploads.state.value
        assertNotNull(state.message, state.receipt)
        assertNotEquals(oldReceipt, state.receipt)
        assertEquals(state.receipt, DiagnosticLogger.lastUploadReceipt())
        compose.runOnUiThread { showFeedback.value = true }
        compose.onNodeWithText("提交成功，报告编号：${state.receipt}").assertExists()
        println("Page-independent upload acceptance report: ${state.receipt}")
    }

    @Test fun leavingTheAppStopsTheUploadAndReturningDoesNotResumeIt() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        // Keep preparation blocked briefly, so the lifecycle boundary is tested without uploading logs.
        val writerField = DiagnosticLogger::class.java.getDeclaredField("writer").apply { isAccessible = true }
        val writer = writerField.get(DiagnosticLogger) as java.util.concurrent.ExecutorService
        val blocked = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        writer.submit { blocked.countDown(); release.await() }
        val before = DiagnosticLogger.lastUploadReceipt()
        try {
            assertTrue(blocked.await(3, java.util.concurrent.TimeUnit.SECONDS))
            compose.onNodeWithText("上传日志").performClick()
            compose.onNodeWithText("确认").performClick()
            assertTrue(DiagnosticUploads.state.value.active)
            val command = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent 3")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (DiagnosticUploads.state.value.active && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50)
            assertFalse(DiagnosticUploads.state.value.active)
            assertTrue(DiagnosticUploads.state.value.message.contains("已停止"))
        } finally { DiagnosticUploads.stop(); release.countDown() }
        // Resume the same activity, not a new upload. No automatic retry on re-entry.
        lateinit var host: android.app.Activity
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            host = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.STOPPED).first { it.packageName == context.packageName }
            host.startActivity(android.content.Intent(host, host.javaClass).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        val resumedDeadline = SystemClock.elapsedRealtime() + 5000
        var resumed = false
        while (!resumed && SystemClock.elapsedRealtime() < resumedDeadline) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                resumed = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).contains(host)
            }
            if (!resumed) SystemClock.sleep(50)
        }
        assertTrue("Returned to the same app activity", resumed)
        assertFalse(DiagnosticUploads.state.value.active)
        assertEquals(before, DiagnosticLogger.lastUploadReceipt())
    }

    private fun assertCancelHighlightVisible() {
        // PixelCopy observes the TV's real window frames, not just Compose's test clock.
        compose.waitUntil(2000) {
            compose.mainClock.advanceTimeBy(100)
            val pixels = compose.onNodeWithText("取消").captureToImage().toPixelMap()
            val background = pixels[pixels.width / 5, pixels.height / 2]
            background.red > 0.75f && background.green > 0.75f && background.blue > 0.75f
        }
    }

    @Test fun touchOpenedClearDialogMovesOnEverySingleDirectionPress() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        repeat(3) {
            compose.onNodeWithText("清理记录").performTouchInput { click() }
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeBy(100)
                runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess
            }
            repeat(3) {
                remote(KeyEvent.KEYCODE_DPAD_RIGHT)
                compose.onNodeWithText("确认").assertIsFocused()
                remote(KeyEvent.KEYCODE_DPAD_LEFT)
                compose.onNodeWithText("取消").assertIsFocused()
                assertCancelHighlightVisible()
            }
            remote(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("清理全部记录").assertDoesNotExist()
        }
    }

    @Test fun clearDialogKeepsConfirmAfterWindowFocusReturns() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        compose.onNodeWithText("清理记录").performClick()
        compose.waitUntil(5000) {
            runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess
        }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("确认").assertIsFocused()
        lateinit var interruption: android.app.Dialog
        compose.runOnUiThread {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).single()
            interruption = android.app.Dialog(activity).apply {
                setContentView(android.widget.TextView(activity).apply { text = "Temporary window" })
                show()
            }
        }
        compose.waitUntil(5000) { interruption.window?.decorView?.hasWindowFocus() == true }
        compose.runOnUiThread { interruption.dismiss() }
        compose.waitUntil(5000) {
            runCatching { compose.onNodeWithText("确认").assertIsFocused() }.isSuccess
        }
        // Wait through the bounded initial-focus retries to detect a late jump to cancel.
        SystemClock.sleep(500)
        compose.onNodeWithText("确认").assertIsFocused()
        assertDialogHighlights(confirm = true)
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText("清理全部记录").assertDoesNotExist()
    }

    private fun assertDialogHighlights(confirm: Boolean) {
        compose.waitUntil(2000) {
            val cancelPixels = compose.onNodeWithText("取消").captureToImage().toPixelMap()
            val confirmPixels = compose.onNodeWithText("确认").captureToImage().toPixelMap()
            val cancelBackground = cancelPixels[cancelPixels.width / 5, cancelPixels.height / 2]
            val confirmBackground = confirmPixels[confirmPixels.width / 5, confirmPixels.height / 2]
            if (confirm) {
                cancelBackground.red < 0.4f && confirmBackground.red > 0.75f && confirmBackground.green < 0.65f
            } else {
                cancelBackground.red > 0.75f && cancelBackground.green > 0.75f && confirmBackground.red < 0.4f
            }
        }
    }

    @Test fun clearDialogRapidDirectionsHighlightAndActivateTheActualTarget() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val before = DiagnosticLogger.evidenceCount
        repeat(2) { attempt ->
            compose.onNodeWithText("清理记录").performClick()
            compose.waitUntil(5000) {
                runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess
            }
            repeat(8) {
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            }
            compose.waitForIdle()
            compose.onNodeWithText("取消").assertIsFocused()
            assertDialogHighlights(confirm = false)
            remote(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNodeWithText("确认").assertIsFocused()
            assertDialogHighlights(confirm = true)
            // No test-clock delay between selecting the final target and activating it.
            if (attempt == 0) instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5000) {
                runCatching { compose.onNodeWithText("清理全部记录").assertDoesNotExist() }.isSuccess
            }
            if (attempt == 0) {
                compose.onNodeWithText("全部诊断记录已清理").assertDoesNotExist()
            } else {
                compose.waitUntil(5000) {
                    runCatching { compose.onNodeWithText("全部诊断记录已清理").assertExists() }.isSuccess
                }
            }
            compose.waitUntil(5000) {
                runCatching { compose.onNodeWithText("清理记录").assertIsFocused() }.isSuccess
            }
            assertEquals(if (attempt == 0) before else 0, DiagnosticLogger.evidenceCount)
        }
    }

    @Test fun clearAllRemovesFaultsActiveRecordingAndCachedExportsButCancelPreservesThem() {
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
        val marker = "clear_all_${System.nanoTime()}"
        DiagnosticLogger.error("diagnostics", marker, IllegalStateException(marker))
        DiagnosticLogger.startRecording()
        val oldArchive = DiagnosticLogger.exportReport(context, "清理测试")
        val oldUpload = java.io.File(context.cacheDir, "diagnostic-upload-active/interrupted.zip")
        oldUpload.parentFile!!.mkdirs()
        oldUpload.writeText("interrupted test upload")
        val before = DiagnosticLogger.evidenceCount
        assertTrue(before > 0)
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        compose.onNodeWithText("清理记录").performClick()
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(before, DiagnosticLogger.evidenceCount)
        assertTrue(DiagnosticLogger.isRecording)
        assertTrue(oldArchive.exists())
        assertTrue(oldUpload.exists())
        compose.onNodeWithText("清理记录").performClick()
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("全部诊断记录已清理").assertExists() }.isSuccess }
        assertEquals(0, DiagnosticLogger.evidenceCount)
        assertEquals(0, DiagnosticLogger.crashCount)
        assertFalse(DiagnosticLogger.isRecording)
        assertFalse(oldArchive.exists())
        assertFalse(oldUpload.exists())
        compose.onNodeWithText("开始记录问题").assertExists()
        compose.onNodeWithText("手机扫码下载").performClick()
        compose.waitUntil(15000) { runCatching { compose.onNodeWithText("下载完整诊断包").assertExists() }.isSuccess }
        val newArchive = java.io.File(context.cacheDir, "diagnostic-exports").listFiles().orEmpty().single { it.extension == "zip" }
        assertNotEquals(oldArchive.name, newArchive.name)
        ZipFile(newArchive).use { zip ->
            val contents = zip.entries().toList().filter { it.name.endsWith(".txt") || it.name.endsWith(".log") }
                .joinToString { zip.getInputStream(it).reader().readText() }
            assertFalse(contents.contains(marker))
            assertFalse(zip.entries().toList().any { it.name.startsWith("evidence/") })
        }
        remote(KeyEvent.KEYCODE_BACK)
    }

    @Test fun diagnosticActionsAlignAndNavigateWithoutFileSaveEntry() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        compose.onNodeWithText("保存 ZIP 文件").assertDoesNotExist()
        val labels = listOf("上传日志", "手机扫码下载", "开始记录问题")
        val bounds = labels.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertTrue(bounds.all { kotlin.math.abs(it.top - bounds.first().top) < 2f })
        assertTrue(bounds.all { kotlin.math.abs(it.width - bounds.first().width) < 2f })
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithText("上传日志").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("手机扫码下载").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("开始记录问题").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithText("手机扫码下载").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNodeWithText("上传日志").assertIsFocused()
    }

    @Test fun fullRetainedReportUploadShowsServerReceiptAfterExplicitConfirmation() {
        org.junit.Assume.assumeTrue(
            InstrumentationRegistry.getArguments().getString("diagnosticLiveUpload") == "true"
        )
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        val previous = DiagnosticLogger.lastUploadReceipt()
        compose.onNodeWithText("上传日志").performClick()
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(180000) {
            runCatching { compose.onNodeWithText("提交成功，报告编号：", substring = true).assertExists() }.isSuccess
        }
        assertNotEquals(previous, DiagnosticLogger.lastUploadReceipt())
        println("Full retained report accepted: " + DiagnosticLogger.lastUploadReceipt())
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("上传日志").assertIsFocused() }.isSuccess }
    }

    @Test fun realCanvasRendererExportsFrameDrawAndVisibleCountsAndPauseEpochs() {
        val playing = java.util.concurrent.atomic.AtomicBoolean(true)
        val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()
        val started = SystemClock.elapsedRealtime()
        val player = java.lang.reflect.Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { proxy, method, args ->
            when (method.name) {
                "getCurrentPosition" -> SystemClock.elapsedRealtime() - started
                "isPlaying" -> playing.get()
                "getPlaybackState" -> Player.STATE_READY
                "getPlaybackParameters" -> androidx.media3.common.PlaybackParameters.DEFAULT
                "addListener" -> { listeners.add(args!![0] as Player.Listener); null }
                "removeListener" -> { listeners.remove(args!![0] as Player.Listener); null }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "diagnostic-test-player"
                else -> when (method.returnType) { java.lang.Boolean.TYPE -> false; java.lang.Long.TYPE -> 0L; java.lang.Integer.TYPE -> 0; else -> null }
            }
        } as Player
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
        DiagnosticLogger.startRecording()
        val reproduction = com.bili.tv.diagnostics.DiagnosticTrace.reproductionId
        val items = (0 until 120).map { i -> BiliApiClient.DanmakuItem(i.toLong(), i * 100L,
            listOf(1, 4, 5, 7)[i % 4], 25, if (i % 5 == 0) 0xFF0000 else 0xFFFFFF, "diagnostic") }
        compose.setContent {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                DanmakuRenderView(context).apply { bind(player, items, 100, 1f, 75, 1f, 1f, 9000, DanmakuFilters(hideColor = true)) }
            })
        }
        Thread.sleep(6500)
        compose.runOnUiThread { playing.set(false); listeners.forEach { it.onIsPlayingChanged(false) } }
        Thread.sleep(2000)
        compose.runOnUiThread { playing.set(true); listeners.forEach { it.onIsPlayingChanged(true) } }
        Thread.sleep(5500)
        compose.runOnUiThread { playing.set(false); listeners.forEach { it.onIsPlayingChanged(false) } }
        DiagnosticLogger.stopRecording()
        ZipFile(DiagnosticLogger.exportReport(context, "弹幕问题")).use { zip ->
            val text = zip.entries().toList().filter { it.name.endsWith(".log") }
                .joinToString("\n") { zip.getInputStream(it).reader().readText() }
            val summaries = text.lineSequence().filter { it.contains(" | danmaku | render_summary") && it.contains("reproduction=$reproduction") }.toList()
            fun value(line: String, key: String) = Regex("(?:^| )$key=([0-9.]+)").find(line)?.groupValues?.get(1)?.toDouble() ?: 0.0
            assertTrue(summaries.any { value(it, "intervalMsSamples") > 0 && value(it, "drawCpuMsAvg") > 0 })
            assertTrue(summaries.any { value(it, "onScreenMax") > 0 })
            assertTrue(summaries.any { value(it, "unsupported") > 0 && value(it, "filtered") > 0 })
            assertTrue(summaries.any { value(it, "placementMsSamples") > 0 })
            assertTrue(summaries.any { it.contains("reason=playing_changed") })
            assertTrue(text.contains("metricScope=view_cpu_not_gpu_or_presented_frames"))
            assertNotNull(zip.getEntry("manifest.txt"))
        }
    }

    @Test fun navigationRecordsLogicalTargetsAndConsumedHandlers() {
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
        DiagnosticLogger.startRecording()
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        compose.onNodeWithText("手机扫码下载").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(15000) { runCatching { compose.onNodeWithText("关闭").assertIsFocused() }.isSuccess }
        remote(KeyEvent.KEYCODE_DPAD_LEFT); remote(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) { runCatching { compose.onNodeWithText("手机扫码下载").assertIsFocused() }.isSuccess }
        val lines = DiagnosticLogger.readRecent(500).joinToString("\n")
        assertTrue(lines.contains("target_changed")); assertTrue(lines.contains("window_dispatch_end"))
        assertTrue(lines.lineSequence().any { it.contains("window_dispatch_end") && it.contains("key=4") && it.contains("consumed=true") })
        assertTrue(lines.contains("dialog_opened")); assertTrue(lines.contains("dialog_closed"))
        DiagnosticLogger.stopRecording()
    }

    @Test fun queuedFormattingPreservesCallerSnapshotAndRedactsBeforeExport() {
        val writerField = DiagnosticLogger.javaClass.getDeclaredField("writer").apply { isAccessible = true }
        val writer = writerField.get(DiagnosticLogger) as java.util.concurrent.ThreadPoolExecutor
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val marker = "async_snapshot_${System.nanoTime()}"
        writer.execute { entered.countDown(); release.await(5, java.util.concurrent.TimeUnit.SECONDS) }
        assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
        val value = StringBuilder("captured")
        try {
            compose.runOnUiThread {
                DiagnosticLogger.event("diagnostics", marker,
                    mapOf("value" to value, "cookie" to "async-secret", "message" to "Bearer async-secret"))
                value.clear().append("mutated")
            }
            // Formatting/writing is queued; emitting the event did not wait on the blocked writer.
            assertTrue(writer.queue.isNotEmpty())
        } finally { release.countDown() }
        ZipFile(DiagnosticLogger.exportReport(context)).use { zip ->
            val line = zip.entries().toList().filter { it.name.endsWith(".log") }
                .flatMap { zip.getInputStream(it).reader().readLines() }.first { it.contains(marker) }
            assertTrue(line.contains("value=captured"))
            assertTrue(line.contains("thread=main"))
            assertFalse(line.contains("mutated"))
            assertFalse(line.contains("async-secret"))
        }
    }

    @Test fun saturatedWriterIsBoundedAndExportDeclaresTheMissingEvents() {
        val writerField = DiagnosticLogger.javaClass.getDeclaredField("writer").apply { isAccessible = true }
        val writer = writerField.get(DiagnosticLogger) as java.util.concurrent.ThreadPoolExecutor
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        writer.execute { entered.countDown(); release.await(5, java.util.concurrent.TimeUnit.SECONDS) }
        assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
        try {
            repeat(600) { DiagnosticLogger.event("diagnostics", "queue_test", mapOf("index" to it)) }
            assertTrue(writer.queue.size <= 512)
            assertTrue((DiagnosticLogger.healthFields()["dropped"] as Long) > 0)
        } finally { release.countDown() }
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (writer.queue.isNotEmpty() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(10)
        ZipFile(DiagnosticLogger.exportReport(context)).use { zip ->
            val summary = zip.getInputStream(zip.getEntry("summary.txt")).reader().readText()
            assertTrue(summary.contains("incomplete=true"))
        }
    }

    @Test fun reproductionExportsFullStackAndArchiveDownloadIsExact() {
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
        DiagnosticLogger.startRecording()
        DiagnosticLogger.event("focus", "test_return_navigation", mapOf("cookie" to "test-secret"))
        DiagnosticLogger.error("player", "test_nested_error", IllegalStateException("outer", IllegalArgumentException("nested-cause")))
        DiagnosticLogger.stopRecording()
        val file = DiagnosticLogger.exportReport(context, "播放问题")
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList()
            assertTrue(entries.any { it.name.startsWith("evidence/reproduction-") })
            val text = entries.filter { it.name.endsWith(".log") || it.name.endsWith(".txt") }
                .joinToString { zip.getInputStream(it).reader().readText() }
            assertTrue(text.contains("nested-cause")); assertTrue(text.contains("Caused by:"))
            assertFalse(text.contains("test-secret")); assertTrue(text.contains("test_return_navigation"))
        }
        DiagnosticDownloadServer(file).use { server ->
            val data = Socket("127.0.0.1", server.port).use {
                it.soTimeout = 5000
                it.getOutputStream().write("GET ${server.path} HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
                it.getInputStream().readBytes()
            }
            val marker = "\r\n\r\n".toByteArray()
            val offset = (0..data.size - 4).first { index -> marker.indices.all { data[index + it] == marker[it] } } + 4
            assertArrayEquals(file.readBytes(), data.copyOfRange(offset, data.size))
        }
    }

    @Test fun remoteNavigationQrBackAndClearCancelPreserveEvidence() {
        compose.setContent { Box(Modifier.fillMaxSize()) { DiagnosticLogContent() } }
        remote(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText("手机扫码下载").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(15000) { runCatching { compose.onNodeWithText("下载完整诊断包").assertExists() }.isSuccess }
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5000) { compose.mainClock.advanceTimeBy(100); runCatching { compose.onNodeWithText("关闭").assertIsFocused() }.isSuccess }
        repeat(2) { remote(KeyEvent.KEYCODE_DPAD_RIGHT); compose.onNodeWithText("关闭").assertIsFocused() }
        remote(KeyEvent.KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5000) { compose.mainClock.advanceTimeBy(100); runCatching { compose.onNodeWithText("手机扫码下载").assertIsFocused() }.isSuccess }
        compose.onNodeWithText("手机扫码下载").assertIsFocused()
        compose.onNodeWithText("清理记录").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5000) { compose.mainClock.advanceTimeBy(100); runCatching { compose.onNodeWithText("取消").assertIsFocused() }.isSuccess }
        val before = DiagnosticLogger.evidenceCount
        remote(KeyEvent.KEYCODE_BACK)
        assertEquals(before, DiagnosticLogger.evidenceCount)
        compose.onNodeWithText("上传日志").assertExists()
        compose.onNodeWithText("问题类型：播放问题").assertDoesNotExist()
        compose.onNodeWithText("筛选：全部").assertDoesNotExist()
    }
}
