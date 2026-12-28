package com.bili.tv.player

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.math.ceil

internal val DANMAKU_COLORFUL_GRADIENT_COLORS = intArrayOf(
    0xFFFF6699.toInt(),
    0xFFFFA64D.toInt(),
    0xFFFFE066.toInt(),
)

/** UI-owned bounded cache; expensive text rasterization runs on a worker. */
internal class DanmakuTextCache(private val onReady: () -> Unit) {
    data class Key(
        val text: String,
        val size: Float,
        val rgb: Int,
        val density: Float,
        val shadow: Boolean,
        val colorful: Int = 0,
        val flame: Boolean = false,
        val leftToRight: Boolean = false,
    )
    data class Entry(val bitmap: Bitmap, val padding: Float, val baseline: Float)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val entries = LinkedHashMap<Key, Entry>(32, 0.75f, true)
    private val visiblePending = LinkedHashSet<Key>()
    private val aheadPending = LinkedHashSet<Key>()
    private val rejected = LinkedHashSet<Key>()
    private var worker: Job? = null
    private var bytes = 0L
    private var generation = 0L
    var hits = 0L; private set
    var misses = 0L; private set
    val byteCount: Long get() = bytes
    val pendingCount: Int get() = visiblePending.size + aheadPending.size
    var builds = 0L; private set
    private var buildCpuNs = 0L
    private var buildCpuMaxNs = 0L
    val buildCpuMsAvg: Double get() = if (builds == 0L) 0.0 else buildCpuNs / builds / 1_000_000.0
    val buildCpuMsMax: Double get() = buildCpuMaxNs / 1_000_000.0

    fun lookup(key: Key): Entry? = entries[key].also { if (it == null) misses++ else hits++ }

    /** Returns true only for a newly queued build, so hits never spend a prewarm slot. */
    fun request(key: Key, visible: Boolean): Boolean {
        if (entries.containsKey(key) || key in rejected || key in visiblePending) return false
        if (key in aheadPending) {
            if (visible) { aheadPending.remove(key); visiblePending.add(key) }
            return false
        }
        if (pendingCount >= 48) {
            if (!visible || aheadPending.isEmpty()) return false
            aheadPending.remove(aheadPending.last())
        }
        if (visible) visiblePending.add(key) else aheadPending.add(key)
        startWorker()
        return true
    }

    fun getOrRequest(key: Key, request: Boolean = true): Entry? {
        lookup(key)?.let { return it }
        if (request) this.request(key, visible = true)
        return null
    }

    private fun startWorker() {
        if (worker?.isActive == true || pendingCount == 0) return
        val currentGeneration = generation
        worker = scope.launch {
            while (pendingCount > 0) {
                val batch = (visiblePending.asSequence() + aheadPending.asSequence()).take(2).toList()
                val rendered = withContext(Dispatchers.Default) {
                    batch.map { key ->
                        ensureActive()
                        val at = System.nanoTime()
                        Triple(key, render(key), System.nanoTime() - at)
                    }
                }
                if (generation != currentGeneration) return@launch
                for ((key, entry, cpuNs) in rendered) {
                    builds++; buildCpuNs += cpuNs; buildCpuMaxNs = maxOf(buildCpuMaxNs, cpuNs)
                    visiblePending.remove(key)
                    aheadPending.remove(key)
                    if (entry == null) {
                        if (rejected.size >= 512) rejected.clear()
                        rejected.add(key)
                        continue
                    }
                    entries.put(key, entry)?.let { bytes -= it.bitmap.allocationByteCount }
                    bytes += entry.bitmap.allocationByteCount
                    val iterator = entries.entries.iterator()
                    while ((bytes > 16L * 1024 * 1024 || entries.size > 256) && iterator.hasNext()) {
                        bytes -= iterator.next().value.bitmap.allocationByteCount
                        iterator.remove()
                    }
                }
                // Never recycle/reuse published bitmaps: hardware display lists can still hold
                // them after eviction. Dropping references lets Android release them safely.
                onReady()
                // Avoid a burst of dozens of rasterizations competing with high-quality video
                // decoding and bitmap uploads. Visible work wins the next small batch.
                delay(4)
            }
        }
    }

    fun discardPending() {
        generation++
        worker?.cancel()
        worker = null
        visiblePending.clear()
        aheadPending.clear()
    }

    fun clear() {
        discardPending()
        rejected.clear()
        entries.clear()
        bytes = 0L
    }

    fun release() { clear(); scope.cancel() }

    private fun render(key: Key): Entry? {
        if (key.flame) return renderFlame(key)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textSize = key.size
            color = Color.rgb((key.rgb shr 16) and 255, (key.rgb shr 8) and 255, key.rgb and 255)
        }
        val padding = ceil(3f * key.density).toFloat() + 2f
        val metrics = fill.fontMetrics
        val width = ceil(fill.measureText(key.text) + padding * 2).toInt().coerceAtLeast(1)
        val height = ceil(metrics.descent - metrics.ascent + padding * 2).toInt().coerceAtLeast(1)
        if (width.toLong() * height * 4 > 512 * 1024 || width > 4096 || height > 1024) return null
        val bitmap = try { createBitmap(width, height, Bitmap.Config.ARGB_8888) }
            catch (_: OutOfMemoryError) { return null }
        val canvas = Canvas(bitmap)
        val baseline = padding - metrics.ascent
        if (key.colorful > 0) {
            val outline = Paint(fill).apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 1.5f * key.density
                color = Color.BLACK
            }
            canvas.drawText(key.text, padding, baseline, outline)
            fill.shader = LinearGradient(
                padding,
                0f,
                (width - padding).coerceAtLeast(padding + 1f),
                0f,
                DANMAKU_COLORFUL_GRADIENT_COLORS,
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawText(key.text, padding, baseline, fill)
            return Entry(bitmap, padding, baseline)
        }
        if (key.shadow) {
            fill.setShadowLayer(1.5f * key.density, 0f, 0f, Color.BLACK)
        } else {
            val outline = Paint(fill).apply {
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 1.5f * key.density
                color = Color.BLACK
            }
            canvas.drawText(key.text, padding, baseline, outline)
        }
        canvas.drawText(key.text, padding, baseline, fill)
        return Entry(bitmap, padding, baseline)
    }

    private fun renderFlame(key: Key): Entry? {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textSize = key.size
            color = if (key.rgb == 0xFFFFFF) 0xFFFFF2DC.toInt()
            else Color.rgb((key.rgb shr 16) and 255, (key.rgb shr 8) and 255, key.rgb and 255)
        }
        val metrics = fill.fontMetrics
        val textHeight = (metrics.descent - metrics.ascent).coerceAtLeast(key.size)
        val textWidth = fill.measureText(key.text).coerceAtLeast(1f)
        val padding = ceil(4f * key.density).toFloat() + 2f
        val flameHead = textHeight * 1.45f
        val tailExtra = (textWidth * 0.42f).coerceIn(textHeight * 1.6f, textHeight * 4.2f)
        val ribbonHeight = textHeight * 1.32f
        val width = ceil(padding * 2f + tailExtra + textWidth + flameHead).toInt().coerceAtLeast(1)
        val height = ceil(padding * 2f + ribbonHeight * 1.24f).toInt().coerceAtLeast(1)
        if (width.toLong() * height * 4 > 1024 * 1024 || width > 4096 || height > 1024) return null
        val bitmap = try { createBitmap(width, height, Bitmap.Config.ARGB_8888) }
            catch (_: OutOfMemoryError) { return null }
        val canvas = Canvas(bitmap)

        val centerY = height / 2f
        val ribbonTop = centerY - ribbonHeight / 2f
        val ribbonBottom = centerY + ribbonHeight / 2f
        val textStartX = if (key.leftToRight) padding + tailExtra else padding + flameHead
        val flameCenterX = if (key.leftToRight) {
            textStartX + textWidth + flameHead * 0.34f
        } else {
            textStartX - flameHead * 0.34f
        }

        // 1. Warm translucent comet ribbon fading smoothly into the trailing edge.
        val ribbonLeft = if (key.leftToRight) padding else flameCenterX - flameHead * 0.25f
        val ribbonRight = if (key.leftToRight) flameCenterX + flameHead * 0.25f else width - padding
        val ribbonColors = intArrayOf(
            0x00461904,
            0x78762E0E,
            0xB2B04814.toInt(),
            0xD6E46B1C.toInt(),
        )
        val ribbonStops = floatArrayOf(0f, 0.32f, 0.78f, 1f)
        val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                if (key.leftToRight) ribbonLeft else ribbonRight,
                centerY,
                if (key.leftToRight) ribbonRight else ribbonLeft,
                centerY,
                ribbonColors,
                ribbonStops,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(
            RectF(ribbonLeft, ribbonTop, ribbonRight, ribbonBottom),
            ribbonHeight * 0.48f,
            ribbonHeight * 0.48f,
            ribbonPaint,
        )

        // Subtle horizontal speed-streak lines inside the ribbon.
        val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = (1.2f * key.density).coerceAtLeast(1f)
            shader = LinearGradient(
                if (key.leftToRight) ribbonLeft else ribbonRight,
                centerY,
                if (key.leftToRight) ribbonRight else ribbonLeft,
                centerY,
                intArrayOf(0x00FFAA44, 0x55FFBB55, 0x88FFDD88.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val streakOffsets = floatArrayOf(-ribbonHeight * 0.28f, ribbonHeight * 0.28f)
        for (dy in streakOffsets) {
            canvas.drawLine(ribbonLeft + ribbonHeight * 0.3f, centerY + dy, ribbonRight - ribbonHeight * 0.3f, centerY + dy, streakPaint)
        }

        // 2. Sculpted multi-layered flame head at the leading edge.
        val auraRadius = flameHead * 0.62f
        val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                flameCenterX,
                centerY,
                auraRadius,
                intArrayOf(0xC8FF8C1A.toInt(), 0x55FF4E00, 0x00FF2A00),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(flameCenterX, centerY, auraRadius, auraPaint)

        val dir = if (key.leftToRight) 1f else -1f
        val r = flameHead * 0.46f
        fun drawFlameTongue(scaleX: Float, scaleY: Float, color: Int) {
            val sx = r * scaleX
            val sy = r * scaleY
            val path = Path().apply {
                moveTo(flameCenterX + dir * sx * 0.95f, centerY)
                cubicTo(
                    flameCenterX + dir * sx * 0.45f, centerY - sy * 0.95f,
                    flameCenterX - dir * sx * 0.35f, centerY - sy * 1.12f,
                    flameCenterX - dir * sx * 1.10f, centerY - sy * 0.36f,
                )
                quadTo(
                    flameCenterX - dir * sx * 0.52f, centerY - sy * 0.14f,
                    flameCenterX - dir * sx * 0.92f, centerY,
                )
                quadTo(
                    flameCenterX - dir * sx * 0.52f, centerY + sy * 0.14f,
                    flameCenterX - dir * sx * 1.10f, centerY + sy * 0.36f,
                )
                cubicTo(
                    flameCenterX - dir * sx * 0.35f, centerY + sy * 1.12f,
                    flameCenterX + dir * sx * 0.45f, centerY + sy * 0.95f,
                    flameCenterX + dir * sx * 0.95f, centerY,
                )
                close()
            }
            val flamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawPath(path, flamePaint)
        }
        drawFlameTongue(1.08f, 1.04f, 0xE6E8520C.toInt())
        drawFlameTongue(0.80f, 0.78f, 0xF5FF9F1C.toInt())
        drawFlameTongue(0.48f, 0.48f, 0xFFFFF1A8.toInt())

        // 3. Crisp text inside the warm ribbon.
        val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
        val outline = Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = (1.6f * key.density).coerceAtLeast(1.5f)
            color = 0xCC2A1004.toInt()
        }
        canvas.drawText(key.text, textStartX, baseline, outline)
        canvas.drawText(key.text, textStartX, baseline, fill)
        return Entry(bitmap, textStartX, baseline)
    }
}
