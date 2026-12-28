package com.bili.tv.data

/** Short-lived, account-isolated reuse for leaving/reopening a video. No disk credentials. */
internal class DanmakuWindowStore(
    private val maxVideos: Int = 2,
    private val maxItems: Int = 100_000,
    private val ttlMs: Long = 120_000L,
) {
    private data class Key(val cid: Long, val cookie: String)
    private data class Entry(val window: DanmakuWindow, val expiresAtMs: Long)
    private val entries = LinkedHashMap<Key, Entry>(4, 0.75f, true)

    @Synchronized
    fun get(cid: Long, cookie: String, nowMs: Long): DanmakuWindow? {
        trim(nowMs)
        return entries[Key(cid, cookie)]?.window
    }

    @Synchronized
    fun put(cid: Long, cookie: String, window: DanmakuWindow, nowMs: Long) {
        val key = Key(cid, cookie)
        entries.remove(key)
        if (window.itemCount() <= maxItems) entries[key] = Entry(window, nowMs + ttlMs)
        trim(nowMs)
    }

    @Synchronized
    fun remove(cid: Long, cookie: String) { entries.remove(Key(cid, cookie)) }

    private fun trim(nowMs: Long) {
        entries.entries.removeAll { it.value.expiresAtMs <= nowMs }
        var items = entries.values.sumOf { it.window.itemCount() }
        val iterator = entries.entries.iterator()
        while ((entries.size > maxVideos || items > maxItems) && iterator.hasNext()) {
            items -= iterator.next().value.window.itemCount()
            iterator.remove()
        }
    }
}
