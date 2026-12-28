package com.bili.tv.player

import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.LiveDanmakuClient
import com.bili.tv.data.LiveDanmakuEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

/** Explicit online smoke test; run separately from deterministic device regressions. */
class LiveDanmakuNetworkDeviceTest {
    @Test fun publicLiveRoomAuthenticatesAndReceivesRealDanmaku() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cookie = BiliAuthStore(context).cookie
        val rooms = BiliApiClient.liveRooms().items.filter { it.liveRoomId > 0 }
        assertTrue("No live rooms returned", rooms.isNotEmpty())
        val requestedRoom = InstrumentationRegistry.getArguments().getString("liveRoomId")?.toLongOrNull()
        val candidates = requestedRoom?.let { listOf(it) } ?: rooms.take(3).map { it.liveRoomId }
        var lastFailure: Exception? = null
        var reason = "waiting"
        for (roomId in candidates) try {
            val message = withTimeout(15_000) {
                LiveDanmakuClient.stream(roomId, cookie).first {
                    when (it) {
                        LiveDanmakuEvent.Connected -> reason = "authenticated"
                        is LiveDanmakuEvent.Reconnecting -> reason = it.reason
                        is LiveDanmakuEvent.Message -> Unit
                    }
                    it is LiveDanmakuEvent.Message
                } as LiveDanmakuEvent.Message
            }
            assertTrue(message.item.text.isNotBlank())
            android.util.Log.i("LiveDanmakuTest", "REAL_MESSAGE roomId=$roomId length=${message.item.text.length}")
            return@runBlocking
        } catch (error: Exception) {
            lastFailure = error
        }
        throw AssertionError("Live rooms $candidates: $reason", lastFailure)
    }
}
