package com.bili.tv.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DanmakuTextCacheDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun textBaselineColorAndOpacitySurviveBitmapCaching() {
        val cache = main { DanmakuTextCache {} }
        val key = DanmakuTextCache.Key("弹幕缓存测试", 42f, 0xFF3366, 1f, true)
        try {
            main { cache.getOrRequest(key) }
            await { main { cache.getOrRequest(key, request = false) != null } }
            val entry = main { cache.getOrRequest(key, request = false)!! }
            assertTrue(main { cache.hits > 0 && cache.byteCount > 0 })
            fun image(alpha: Int): Bitmap {
                val result = Bitmap.createBitmap(500, 100, Bitmap.Config.ARGB_8888)
                Canvas(result).drawBitmap(entry.bitmap, 20f - entry.padding, 70f - entry.baseline,
                    Paint().apply { this.alpha = alpha })
                return result
            }
            val opaque = image(255)
            val translucent = image(128)
            var coloredPixels = 0
            for (y in 0 until opaque.height) for (x in 0 until opaque.width) {
                val a = opaque.getPixel(x, y)
                val b = translucent.getPixel(x, y)
                if (Color.alpha(a) > 240 && Color.red(a) > 200) {
                    coloredPixels++
                    assertTrue("text must stay aligned with its baseline", y in 20..80)
                    assertTrue(Color.alpha(b) in 119..130)
                    assertTrue(Color.red(b) > 190)
                }
            }
            assertTrue("cached glyphs must be visible", coloredPixels > 50)
        } finally { main { cache.release() } }
    }

    @Test fun denseTextCacheStaysBoundedAndCanCancelInFlightRasterization() {
        val cache = main { DanmakuTextCache {} }
        try {
            repeat(10) { batch ->
                val keys = (0 until 32).map { index ->
                    DanmakuTextCache.Key("弹幕测试${batch * 32 + index}".repeat(3), 64f, 0xFFFFFF, 2f, true)
                }
                main { keys.forEach { cache.getOrRequest(it) } }
                await { main { keys.all { cache.getOrRequest(it, request = false) != null } } }
                assertTrue(main { cache.byteCount in 1..(16L * 1024 * 1024) })
            }
            main {
                repeat(48) { cache.getOrRequest(DanmakuTextCache.Key("取消任务$it", 40f, 0xFFFFFF, 1f, true)) }
                cache.clear()
            }
            SystemClock.sleep(200)
            assertEquals(0L, main { cache.byteCount })
            val oversized = DanmakuTextCache.Key("长弹幕".repeat(1000), 90f, 0xFFFFFF, 1f, true)
            main { cache.getOrRequest(oversized) }
            SystemClock.sleep(200)
            assertNull(main { cache.getOrRequest(oversized, request = false) })
        } finally { main { cache.release() } }
    }

    @Test fun visibleTextTakesPriorityAndSeekingKeepsReadyGlyphs() {
        val ready = DanmakuTextCache.Key("已缓存", 40f, 0xFFFFFF, 1f, true)
        val visible = ready.copy(text = "当前可见")
        val ahead = (0 until 40).map { ready.copy(text = "未来$it") }
        var builtWhenVisible = Long.MAX_VALUE
        lateinit var cache: DanmakuTextCache
        cache = main { DanmakuTextCache {
            if (builtWhenVisible == Long.MAX_VALUE && cache.lookup(visible) != null) builtWhenVisible = cache.builds
        } }
        try {
            main { cache.request(ready, visible = true) }
            await { main { cache.lookup(ready) != null } }
            val entry = main { cache.lookup(ready)!! }
            main {
                repeat(128) { assertFalse(cache.request(ready, visible = false)) }
                assertEquals(0, cache.pendingCount)
                ahead.forEach { assertTrue(cache.request(it, visible = false)) }
                assertTrue(cache.request(visible, visible = true))
            }
            await { main { cache.lookup(visible) != null } }
            assertTrue("visible text must run before the remaining ahead queue", main { builtWhenVisible <= 5 })
            main { cache.discardPending() }
            SystemClock.sleep(100)
            main {
                assertEquals(0, cache.pendingCount)
                assertSame(entry, cache.lookup(ready))
                assertTrue(cache.byteCount > 0)
            }
        } finally { main { cache.release() } }
    }

    private fun await(predicate: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 10_000
        while (!predicate() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(20)
        assertTrue("cache worker did not finish", predicate())
    }

    private fun <T> main(block: () -> T): T {
        val result = AtomicReference<T>()
        instrumentation.runOnMainSync { result.set(block()) }
        return result.get()
    }
}
