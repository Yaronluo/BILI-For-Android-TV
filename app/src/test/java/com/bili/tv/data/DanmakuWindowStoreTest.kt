package com.bili.tv.data

import org.junit.Assert.*
import org.junit.Test

class DanmakuWindowStoreTest {
    @Test fun reuseIsIsolatedByVideoAndAccountAndExpiresAtDeadline() {
        val store = DanmakuWindowStore(ttlMs = 100)
        val window = window(1)
        store.put(21, "account-a", window, 1000)
        assertSame(window, store.get(21, "account-a", 1099))
        assertNull(store.get(22, "account-a", 1099))
        assertNull(store.get(21, "account-b", 1099))
        assertNull(store.get(21, "", 1099))
        assertNull(store.get(21, "account-a", 1100))
    }

    @Test fun recentReadProtectsVideoAndTotalItemsStayBounded() {
        val store = DanmakuWindowStore(maxVideos = 2, maxItems = 3)
        val first = window(1)
        store.put(1, "", first, 0)
        store.put(2, "", window(1), 0)
        assertSame(first, store.get(1, "", 1))
        store.put(3, "", window(2), 2)
        assertNull(store.get(2, "", 2))
        assertSame(first, store.get(1, "", 2))
        assertNotNull(store.get(3, "", 2))
        store.put(4, "", window(4), 3)
        assertNull(store.get(4, "", 3))
        assertSame(first, store.get(1, "", 3))
    }

    @Test fun mutationOfSharedWindowCannotBypassStoreItemLimit() {
        val store = DanmakuWindowStore(maxItems = 2)
        val window = window(1)
        store.put(1, "", window, 0)
        window.put(2, items(2), 0)
        assertNull(store.get(1, "", 1))
    }

    private fun window(count: Int) = DanmakuWindow(360_000, 3).apply { put(1, items(count), 0) }
    private fun items(count: Int) = (0 until count).map {
        BiliApiClient.DanmakuItem(it.toLong(), it * 200L, 1, 25, 0xFFFFFF, "测试")
    }
}
