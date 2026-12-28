package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.BiliApplication
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.player.PlayerScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.net.SocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Real socket timeouts in the Debug process, followed by real public API recovery.
 * No system network changes, fabricated page errors, cookies or response fixtures.
 */
internal class TimeoutNetwork : AutoCloseable {
    private val original = BiliHttpClient.client
    private val clientField = BiliHttpClient.javaClass.getDeclaredField("client").apply { isAccessible = true }
    val accepted = AtomicInteger()
    private val sockets = CopyOnWriteArrayList<Socket>()
    private var listener: ServerSocket? = null

    fun fail(mediaOnly: Boolean = false) {
        if (listener == null) {
            val server = ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
            listener = server
            thread(isDaemon = true, name = "weak-network-stall") {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    sockets.add(socket)
                    accepted.incrementAndGet()
                    // Deliberately accept TCP and never return CONNECT/HTTP headers.
                }
            }
        }
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", listener!!.localPort))
        val builder = original.newBuilder()
            .readTimeout(800, java.util.concurrent.TimeUnit.MILLISECONDS)
            .connectTimeout(800, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (mediaOnly) builder.proxySelector(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> =
                if (uri.host == "bilibili.com" || uri.host?.endsWith(".bilibili.com") == true)
                    original.proxySelector.select(uri) else listOf(proxy)
            override fun connectFailed(uri: URI, address: SocketAddress, error: java.io.IOException) = Unit
        }) else builder.proxy(proxy)
        val fault = builder.build()
        clientField.set(null, fault)
        assertSame(fault, BiliHttpClient.client)
        val error = runBlocking {
            val url = if (mediaOnly) "https://weak-network.invalid/probe" else "https://api.bilibili.com/x/web-interface/nav"
            runCatching { BiliHttpClient.getCancellable(url, emptyMap(), 1500) }.exceptionOrNull()
        }
        assertTrue("Fault proxy must accept real TCP connections", accepted.get() > 0)
        assertTrue("Expected real timeout, got ${error?.javaClass?.simpleName}", error is java.io.InterruptedIOException)
    }

    fun restore() { clientField.set(null, original) }

    override fun close() {
        restore()
        listener?.close()
        sockets.forEach { runCatching { it.close() } }
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
    }
}

class WeakNetworkDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val network = TimeoutNetwork()
    private val accepted get() = network.accepted
    private fun timeoutNetwork() = network.fail()
    private fun restoreNetwork() = network.restore()
    @After fun cleanup() = network.close()

    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
    }

    private fun retry(text: String = "重试") {
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithText(text).assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    @Test fun homeTimeoutRetryAndFailedPaginationPreserveLoadedCards() {
        val state = HomeScreenState()
        val pgc = PgcPlaybackState()
        timeoutNetwork()
        compose.setContent { Box(Modifier.fillMaxSize()) {
            HomeScreen(state, pgc, {}, {}, {}, HomeTab.Popular, {})
        } }
        compose.waitUntil(20000) { !state.popular.snapshot().loading && state.popular.snapshot().error != null }
        assertTrue(accepted.get() > 0)
        assertTrue(state.popular.snapshot().error, isTimeout(state.popular.snapshot().error!!))
        restoreNetwork()
        retry()
        compose.waitUntil(30000) { !state.popular.snapshot().loading }
        assertNull(state.popular.snapshot().error)
        assertTrue("Public popular feed must contain cards for pagination", state.popular.snapshot().page!!.videos.isNotEmpty())
        val ids = state.popular.snapshot().page!!.videos.map { it.id }
        val page = state.popular.snapshot().pageNumber
        val before = accepted.get()
        timeoutNetwork()
        compose.onAllNodes(hasScrollAction()).onLast().performScrollToIndex(ids.size - 1)
        compose.waitUntil(20000) { state.popular.snapshot().moreError != null && !state.popular.snapshot().loadingMore }
        assertTrue(accepted.get() > before)
        assertEquals(ids, state.popular.snapshot().page!!.videos.map { it.id })
        assertEquals(page, state.popular.snapshot().pageNumber)
        restoreNetwork()
        // Bring the real pagination retry into view, then confirm with the remote.
        compose.onAllNodes(hasScrollAction()).onLast().performScrollToIndex(ids.size)
        retry()
        compose.waitUntil(30000) { state.popular.snapshot().pageNumber > page && !state.popular.snapshot().loadingMore }
        assertNull(state.popular.snapshot().moreError)
        assertEquals(ids, state.popular.snapshot().page!!.videos.take(ids.size).map { it.id })
    }

    @Test fun liveTimeoutThenRemoteRetryLoadsRealRooms() {
        val state = LiveScreenState()
        timeoutNetwork()
        compose.setContent { Box(Modifier.fillMaxSize()) { LiveScreen(state, "", 0, {}) } }
        compose.waitUntil(20000) { !state.loading && state.error != null }
        assertTrue(accepted.get() > 0)
        assertTrue(state.error, isTimeout(state.error!!))
        restoreNetwork()
        retry()
        compose.waitUntil(30000) { !state.loading && state.rooms.isNotEmpty() }
        assertNull(state.error)
    }

    private fun isTimeout(message: String) = Regex("timeout|timed out|超时", RegexOption.IGNORE_CASE).containsMatchIn(message)

    @Test fun playerSourceTimeoutThenRemoteRetryRendersFirstFrame() {
        val video = runBlocking { BiliApiClient.popular().first { it.bvid.isNotBlank() && !it.isPgc } }
        val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BiliApplication
        if (DiagnosticLogger.isRecording) DiagnosticLogger.stopRecording()
        DiagnosticLogger.startRecording()
        val reproduction = com.bili.tv.diagnostics.DiagnosticTrace.reproductionId
        timeoutNetwork()
        compose.setContent {
            PlayerScreen(video, {}, { _, _, _, _ -> }, { _, _, _, _ -> }, {}, { _, _, _ -> },
                { _, _, _, _, _ -> }, application.playbackSyncRepository, authoritativePositionMs = 15000L)
        }
        compose.waitUntil(25000) { runCatching { compose.onNodeWithText("重试").assertExists() }.isSuccess }
        assertTrue(accepted.get() > 0)
        val failures = DiagnosticLogger.readRecent(500).joinToString("\n")
        assertTrue("Must record real timeout", failures.contains("SocketTimeoutException") || failures.contains("InterruptedIOException"))
        restoreNetwork()
        retry()
        compose.waitUntil(45000) {
            DiagnosticLogger.readRecent(500).any { it.contains(" | player | first_frame") && it.contains("reproduction=$reproduction") }
        }
        val frame = DiagnosticLogger.readRecent(500).first { it.contains(" | player | first_frame") && it.contains("reproduction=$reproduction") }
        val position = Regex("positionMs=([0-9]+)").find(frame)!!.groupValues[1].toLong()
        assertTrue("Retry must retain requested 15-second resume position, got $position", position >= 12000L)
        compose.onNodeWithText("重试").assertDoesNotExist()
    }

}
