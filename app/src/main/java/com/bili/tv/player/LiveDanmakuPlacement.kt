package com.bili.tv.player

import com.bili.tv.data.BiliApiClient

/** Worker-owned live admission state. History trimming never changes active placements. */
internal class LiveDanmakuPlacement(
    private val engine: DanmakuPlacementEngine,
    private val scrollDurationMs: Long,
    private val fixedDurationMs: Long,
    private val filters: DanmakuFilters,
) {
    private data class Pending(val item: BiliApiClient.DanmakuItem, var nextTryMs: Long)
    private val pending = ArrayDeque<Pending>()
    var dropped = 0; private set
    var attemptsLastUpdate = 0; private set

    fun update(incoming: List<BiliApiClient.DanmakuItem>, nowMs: Long,
        shouldYield: () -> Boolean = { false },
    ): List<PreparedDanmaku> {
        engine.placements.removeAll {
            nowMs - it.item.timeMs >= if (it.item.isFixedDanmaku()) fixedDurationMs else scrollDurationMs
        }
        for (item in incoming) {
            if (!isLiveRenderable(item) || filters.hides(item)) continue
            if (pending.size >= MAX_PENDING) { pending.removeFirst(); dropped++ }
            pending.addLast(Pending(item, item.timeMs))
        }
        attemptsLastUpdate = 0
        var scanned = 0
        val scanLimit = pending.size
        while (pending.isNotEmpty() && scanned++ < scanLimit && attemptsLastUpdate < MAX_PER_UPDATE) {
            if (shouldYield()) break
            val entry = pending.removeFirst()
            if (nowMs - entry.item.timeMs > MAX_WAIT_MS) { dropped++; continue }
            if (entry.nextTryMs > nowMs) { pending.addLast(entry); continue }
            attemptsLastUpdate++
            val before = engine.placements.size
            // Start at admission, never part-way across the screen after queueing.
            engine.appendTail(listOf(entry.item.copy(timeMs = nowMs)), startIndex = 0)
            if (engine.placements.size == before) {
                entry.nextTryMs = nowMs + RETRY_MS
                pending.addLast(entry)
            }
        }
        return engine.placements.toList()
    }

    fun nextUpdateMs(): Long = minOf(
        pending.minOfOrNull { it.nextTryMs } ?: Long.MAX_VALUE,
        engine.placements.minOfOrNull { it.item.timeMs +
            if (it.item.isFixedDanmaku()) fixedDurationMs else scrollDurationMs } ?: Long.MAX_VALUE,
    )

    val pendingCount: Int get() = pending.size

    private fun isLiveRenderable(item: BiliApiClient.DanmakuItem) = item.mode in 1..6 && item.text.isNotBlank()

    companion object {
        const val MAX_PENDING = 256
        const val MAX_PER_UPDATE = 48
        const val MAX_WAIT_MS = 1_200L
        private const val RETRY_MS = 220L
    }
}
