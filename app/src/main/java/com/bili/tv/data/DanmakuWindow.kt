package com.bili.tv.data

/** Session-local segment cache. Empty successful pages are cached too. */
internal class DanmakuWindow(
    val pageSizeMs: Long,
    val segmentCount: Int,
    val reportedTotalCount: Long = 0L,
    val specialDmUrls: List<String> = emptyList(),
    val expressions: List<DanmakuExpression> = emptyList(),
) {
    private val pages = HashMap<Int, List<BiliApiClient.DanmakuItem>>()
    private var cachedSnapshot: List<BiliApiClient.DanmakuItem>? = null
    private var cachedSpecialItems: List<BiliApiClient.DanmakuItem>? = null
    private var version = 0L

    @Synchronized
    fun itemCount(): Int = pages.values.sumOf { it.size } + (cachedSpecialItems?.size ?: 0)

    @Synchronized
    fun specialPoolLoaded(): Boolean = cachedSpecialItems != null

    @Synchronized
    fun specialPoolItems(): List<BiliApiClient.DanmakuItem> = cachedSpecialItems.orEmpty()

    @Synchronized
    fun setSpecialPoolItems(items: List<BiliApiClient.DanmakuItem>) {
        cachedSpecialItems = items
    }

    @Synchronized
    fun isComplete(): Boolean = pages.size >= segmentCount.coerceAtLeast(1)

    fun segmentAt(positionMs: Long): Int =
        (positionMs.coerceAtLeast(0L) / pageSizeMs.coerceAtLeast(1L) + 1L)
            .coerceIn(1L, segmentCount.coerceAtLeast(1).toLong()).toInt()

    @Synchronized
    fun requests(positionMs: Long): List<Int> {
        val current = segmentAt(positionMs)
        // The current page is always first, including after a large seek. The previous page
        // is last so its still-visible tail can cross a segment boundary.
        return listOf(current, current + 1, current + 2, current - 1)
            .filter { it in 1..segmentCount && !pages.containsKey(it) }
    }

    @Synchronized
    fun put(segment: Int, items: List<BiliApiClient.DanmakuItem>, positionMs: Long) {
        pages[segment] = items
        val current = segmentAt(positionMs)
        pages.keys.retainAll((current - 2..current + 2).toSet())
        cachedSnapshot = null
        version++
    }

    fun snapshot(): List<BiliApiClient.DanmakuItem> {
        val input = synchronized(this) {
            cachedSnapshot?.let { return it }
            version to pages.values.toList()
        }
        // Sorting stays outside the lock, so a cancelled/restarted loader cannot block the
        // UI or publish an old snapshot into a newer window's cache.
        val result = input.second.flatten().distinctBy { it.id }.sortedWith(compareBy({ it.timeMs }, { it.id }))
        synchronized(this) { if (version == input.first) cachedSnapshot = result }
        return result
    }
}
