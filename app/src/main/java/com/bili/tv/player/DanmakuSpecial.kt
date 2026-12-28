package com.bili.tv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.DanmakuExpression
import com.bili.tv.data.isSpecialDanmakuMode
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal const val MAX_CONCURRENT_SPECIAL_DANMAKU = 100
private const val MAX_SPECIAL_TEXT_CHARS = 400
private const val MAX_SPECIAL_LINES = 24
private const val MAX_SVG_POINTS = 256
private const val LEGACY_STAGE_WIDTH = 540f
private const val LEGACY_STAGE_HEIGHT = 384f
private const val SPECIAL_FONT_REFERENCE_HEIGHT = 540f

internal data class SpecialDanmakuRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

internal class SpecialDanmakuPath(
    val xs: FloatArray,
    val ys: FloatArray,
    private val cumulativeLengths: FloatArray,
) {
    val totalLength: Float get() = cumulativeLengths.lastOrNull() ?: 0f

    fun sample(fraction: Float): Pair<Float, Float> {
        if (xs.isEmpty()) return 0f to 0f
        if (xs.size == 1 || totalLength <= 1e-6f) return xs[0] to ys[0]
        val clamped = fraction.coerceIn(0f, 1f)
        val target = totalLength * clamped
        var low = 0
        var high = cumulativeLengths.lastIndex
        while (low < high) {
            val mid = (low + high) ushr 1
            if (cumulativeLengths[mid] < target) low = mid + 1 else high = mid
        }
        val index = low.coerceIn(1, xs.lastIndex)
        val prevDist = cumulativeLengths[index - 1]
        val segLen = (cumulativeLengths[index] - prevDist).coerceAtLeast(1e-6f)
        val localT = ((target - prevDist) / segLen).coerceIn(0f, 1f)
        val x = xs[index - 1] + (xs[index] - xs[index - 1]) * localT
        val y = ys[index - 1] + (ys[index] - ys[index - 1]) * localT
        return x to y
    }
}

internal data class SpecialDanmakuSpec(
    val id: Long,
    val startTimeMs: Long,
    val durationMs: Long,
    val color: Int,
    val fontSize: Int,
    val lines: List<String>,
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val alphaStart: Float,
    val alphaEnd: Float,
    val zRotateDeg: Float,
    val yRotateDeg: Float,
    val moveDurationMs: Long,
    val moveDelayMs: Long,
    val outline: Boolean,
    val linearSpeed: Boolean,
    val fontFamily: String,
    val path: SpecialDanmakuPath? = null,
    val anchorX: Float = 0f,
    val anchorY: Float = 0f,
)

internal fun isFlameSpecialDanmaku(item: BiliApiClient.DanmakuItem): Boolean =
    (item.mode in 1..3 || item.mode == 6) &&
        item.text.trimStart().startsWith("fff", ignoreCase = true)

internal fun matchDanmakuExpression(
    text: String,
    timeMs: Long,
    expressions: List<DanmakuExpression>,
): DanmakuExpression? {
    if (expressions.isEmpty()) return null
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.length > 32) return null
    val strippedPunct = trimmed.trimEnd('!', '！', '~', '～')
    val collapsedAscii = collapseTrailingAsciiLetters(strippedPunct)
    for (expr in expressions) {
        if (!isExpressionActiveAt(expr, timeMs)) continue
        for (keyword in expr.keywords) {
            if (trimmed.equals(keyword, ignoreCase = true) ||
                strippedPunct.equals(keyword, ignoreCase = true)
            ) {
                return expr
            }
            if (keyword.all { it.code < 128 } &&
                collapsedAscii.equals(collapseTrailingAsciiLetters(keyword), ignoreCase = true) &&
                strippedPunct.length >= keyword.length
            ) {
                return expr
            }
        }
    }
    return null
}

private fun isExpressionActiveAt(expression: DanmakuExpression, timeMs: Long): Boolean {
    if (expression.periods.isEmpty()) return true
    for (period in expression.periods) {
        if (period.startMs == 0L && period.endMs <= 1L) return true
        val scale = if (period.endMs in 2L..86_400L) 1_000L else 1L
        val start = period.startMs * scale
        val end = period.endMs * scale
        if (end <= 0L || timeMs in start..end) return true
    }
    return false
}

private fun collapseTrailingAsciiLetters(text: String): String {
    if (text.length < 2) return text
    val last = text.last()
    if (last.code >= 128 || !last.isLetter()) return text
    var end = text.length - 1
    while (end > 0 && text[end - 1].equals(last, ignoreCase = true)) end--
    return text.substring(0, end + 1)
}

internal fun decodeExpressionBitmap(bytes: ByteArray, maxHeightPx: Int = 128): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outHeight / (sample * 2) >= maxHeightPx) sample *= 2
    val decoded = try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    } catch (_: OutOfMemoryError) {
        return null
    } ?: return null
    if (decoded.height <= maxHeightPx) return decoded
    val targetWidth = max(1, (decoded.width.toFloat() * maxHeightPx / decoded.height.toFloat()).roundToInt())
    return try {
        val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, maxHeightPx, true)
        if (scaled !== decoded) decoded.recycle()
        scaled
    } catch (_: OutOfMemoryError) {
        decoded
    }
}

internal data class EvaluatedSpecialDanmaku(
    val spec: SpecialDanmakuSpec,
    val xPx: Float,
    val yPx: Float,
    val alpha: Float,
    val textSizePx: Float,
)

internal fun computeVideoContentRect(
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
    pixelWidthHeightRatio: Float = 1f,
): SpecialDanmakuRect {
    val vw = viewWidth.coerceAtLeast(1).toFloat()
    val vh = viewHeight.coerceAtLeast(1).toFloat()
    val ratio = pixelWidthHeightRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
    if (videoWidth <= 0 || videoHeight <= 0) {
        return SpecialDanmakuRect(0f, 0f, vw, vh)
    }
    val videoAspect = (videoWidth.toFloat() * ratio) / videoHeight.toFloat()
    val viewAspect = vw / vh
    return if (videoAspect > viewAspect) {
        val contentHeight = (vw / videoAspect).coerceAtLeast(1f)
        SpecialDanmakuRect(0f, (vh - contentHeight) / 2f, vw, contentHeight)
    } else {
        val contentWidth = (vh * videoAspect).coerceAtLeast(1f)
        SpecialDanmakuRect((vw - contentWidth) / 2f, 0f, contentWidth, vh)
    }
}

internal fun parseSpecialDanmaku(item: BiliApiClient.DanmakuItem): SpecialDanmakuSpec? {
    if (!isSpecialDanmakuMode(item.mode)) return null
    val raw = item.text.trim()
    if (!raw.startsWith("[")) return null
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
    if (array.length() < 5) return null

    val rawX1 = array.optFiniteFloat(0) ?: return null
    val rawY1 = array.optFiniteFloat(1) ?: return null
    val (alphaStart, alphaEnd) = parseAlphaRange(array.optString(2, "1-1"))
    val durationSec = array.optFiniteFloat(3) ?: return null
    if (durationSec <= 0f) return null
    val durationMs = (durationSec.toDouble() * 1000.0).roundToLong().coerceIn(100L, 60_000L)

    val rawText = array.optString(4, "")
        .replace("/n", "\n")
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .take(MAX_SPECIAL_TEXT_CHARS)
    val lines = rawText.split('\n').take(MAX_SPECIAL_LINES)
    if (lines.all { it.isBlank() }) return null

    val zRotate = array.optFiniteFloat(5) ?: 0f
    val yRotate = array.optFiniteFloat(6) ?: 0f
    val rawX2 = array.optFiniteFloat(7) ?: rawX1
    val rawY2 = array.optFiniteFloat(8) ?: rawY1

    val moveDurationMs = array.optFiniteFloat(9)?.roundToLong()?.coerceIn(0L, durationMs) ?: durationMs
    val moveDelayMs = array.optFiniteFloat(10)?.roundToLong()?.coerceIn(0L, durationMs) ?: 0L
    val outline = array.optFlexibleBoolean(11, defaultValue = true)
    val fontFamily = array.optString(12, "").trim()
    val linearSpeed = array.optFlexibleBoolean(13, defaultValue = false)
    val svgPath = if (array.length() > 14) parseSvgPolyline(array.optString(14, "")) else null

    val useLegacyX = abs(rawX1) > 1.5f || abs(rawX2) > 1.5f
    val useLegacyY = abs(rawY1) > 1.5f || abs(rawY2) > 1.5f
    val startX = if (useLegacyX) rawX1 / LEGACY_STAGE_WIDTH else rawX1
    val endX = if (useLegacyX) rawX2 / LEGACY_STAGE_WIDTH else rawX2
    val startY = if (useLegacyY) rawY1 / LEGACY_STAGE_HEIGHT else rawY1
    val endY = if (useLegacyY) rawY2 / LEGACY_STAGE_HEIGHT else rawY2

    return SpecialDanmakuSpec(
        id = item.id,
        startTimeMs = item.timeMs.coerceAtLeast(0L),
        durationMs = durationMs,
        color = (item.color and 0xFFFFFFL).toInt(),
        fontSize = item.fontSize.coerceIn(12, 128),
        lines = lines,
        startX = startX,
        startY = startY,
        endX = endX,
        endY = endY,
        alphaStart = alphaStart,
        alphaEnd = alphaEnd,
        zRotateDeg = zRotate,
        yRotateDeg = yRotate,
        moveDurationMs = moveDurationMs,
        moveDelayMs = moveDelayMs,
        outline = outline,
        linearSpeed = linearSpeed,
        fontFamily = fontFamily,
        path = svgPath,
    )
}

internal fun parseBasSpecialDanmaku(item: BiliApiClient.DanmakuItem): List<SpecialDanmakuSpec> {
    if (item.mode != 9) return emptyList()
    val script = item.text.trim()
    if (script.isEmpty() || !script.contains("def text", ignoreCase = true)) return emptyList()

    val defs = LinkedHashMap<String, MutableMap<String, String>>()
    val defOrder = ArrayList<String>()
    for (match in BAS_DEF_TEXT_REGEX.findAll(script)) {
        if (defs.size >= 16) break
        val name = match.groupValues[1].trim()
        val body = match.groupValues[2]
        if (name.isEmpty()) continue
        defs[name] = parseBasProperties(body)
        defOrder.add(name)
    }
    if (defs.isEmpty()) return emptyList()

    val transitions = HashMap<String, Pair<Map<String, String>, Long>>()
    for (match in BAS_SET_REGEX.findAll(script)) {
        val name = match.groupValues[1].trim()
        if (name !in defs || name in transitions) continue
        val props = parseBasProperties(match.groupValues[2])
        val durMs = parseBasDurationMs(match.groupValues[3]) ?: 0L
        transitions[name] = props to durMs
    }

    val results = ArrayList<SpecialDanmakuSpec>(defOrder.size)
    defOrder.forEachIndexed { idx, name ->
        val props = defs[name] ?: return@forEachIndexed
        val rawContent = props["content"]?.trim()?.removeSurrounding("\"")?.removeSurrounding("'")
            ?.replace("\\n", "\n")
            ?.replace("/n", "\n")
            ?.take(MAX_SPECIAL_TEXT_CHARS)
            .orEmpty()
        val lines = rawContent.split('\n').take(MAX_SPECIAL_LINES)
        if (lines.all { it.isBlank() }) return@forEachIndexed

        val trans = transitions[name]
        val transProps = trans?.first.orEmpty()
        val transDurMs = trans?.second ?: 0L

        val baseDur = parseBasDurationMs(props["duration"]) ?: (if (transDurMs > 0L) transDurMs else 4_000L)
        val totalDurationMs = max(baseDur, transDurMs).coerceIn(100L, 60_000L)
        val startX = parseBasCoord(props["x"], LEGACY_STAGE_WIDTH) ?: 0.5f
        val startY = parseBasCoord(props["y"], LEGACY_STAGE_HEIGHT) ?: 0.5f
        val endX = parseBasCoord(transProps["x"], LEGACY_STAGE_WIDTH) ?: startX
        val endY = parseBasCoord(transProps["y"], LEGACY_STAGE_HEIGHT) ?: startY
        val alphaStart = props["alpha"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        val alphaEnd = transProps["alpha"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: alphaStart
        val zRotate = (props["rotatez"] ?: props["rotation"])?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        val yRotate = props["rotatey"]?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        val anchorX = props["anchorx"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val anchorY = props["anchory"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        val color = parseBasColor(props["color"]) ?: (item.color and 0xFFFFFFL).toInt()
        val fontSize = parseBasFontSize(props["fontsize"], item.fontSize)
        val outline = props["textshadow"]?.let { it != "0" && !it.equals("false", ignoreCase = true) } ?: true
        val fontFamily = props["fontfamily"]?.trim()?.removeSurrounding("\"")?.removeSurrounding("'").orEmpty()

        results.add(
            SpecialDanmakuSpec(
                id = item.id * 31L + idx,
                startTimeMs = item.timeMs.coerceAtLeast(0L),
                durationMs = totalDurationMs,
                color = color,
                fontSize = fontSize,
                lines = lines,
                startX = startX,
                startY = startY,
                endX = endX,
                endY = endY,
                alphaStart = alphaStart,
                alphaEnd = alphaEnd,
                zRotateDeg = zRotate,
                yRotateDeg = yRotate,
                moveDurationMs = if (transDurMs > 0L) transDurMs.coerceIn(0L, totalDurationMs) else totalDurationMs,
                moveDelayMs = 0L,
                outline = outline,
                linearSpeed = true,
                fontFamily = fontFamily,
                anchorX = anchorX,
                anchorY = anchorY,
            ),
        )
    }
    return results
}

internal fun parseSpecialDanmakuList(
    segmentItems: List<BiliApiClient.DanmakuItem>,
    poolItems: List<BiliApiClient.DanmakuItem>,
): Pair<List<SpecialDanmakuSpec>, Long> {
    val seen = HashSet<Long>()
    val result = ArrayList<SpecialDanmakuSpec>()
    var maxDurationMs = 0L
    fun accept(item: BiliApiClient.DanmakuItem) {
        if (!isSpecialDanmakuMode(item.mode)) return
        if (!seen.add(item.id)) return
        val specs = when (item.mode) {
            7 -> listOfNotNull(parseSpecialDanmaku(item))
            9 -> parseBasSpecialDanmaku(item)
            else -> emptyList()
        }
        for (spec in specs) {
            result.add(spec)
            if (spec.durationMs > maxDurationMs) maxDurationMs = spec.durationMs
        }
    }
    for (item in segmentItems) accept(item)
    for (item in poolItems) accept(item)
    result.sortWith(compareBy(SpecialDanmakuSpec::startTimeMs, SpecialDanmakuSpec::id))
    return result to maxDurationMs
}

internal fun selectActiveSpecialDanmaku(
    specs: List<SpecialDanmakuSpec>,
    maxDurationMs: Long,
    positionMs: Long,
    maxConcurrent: Int = MAX_CONCURRENT_SPECIAL_DANMAKU,
): List<SpecialDanmakuSpec> {
    if (specs.isEmpty() || maxDurationMs <= 0L || maxConcurrent <= 0) return emptyList()
    val earliest = (positionMs - maxDurationMs).coerceAtLeast(0L)
    var low = 0
    var high = specs.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (specs[mid].startTimeMs < earliest) low = mid + 1 else high = mid
    }
    val active = ArrayList<SpecialDanmakuSpec>()
    var index = low
    while (index < specs.size) {
        val spec = specs[index++]
        if (spec.startTimeMs > positionMs) break
        val age = positionMs - spec.startTimeMs
        if (age in 0L until spec.durationMs) {
            active.add(spec)
        }
    }
    return if (active.size <= maxConcurrent) active else active.subList(active.size - maxConcurrent, active.size)
}

internal fun evaluateSpecialDanmaku(
    spec: SpecialDanmakuSpec,
    positionMs: Long,
    contentRect: SpecialDanmakuRect,
    globalOpacityPercent: Int,
): EvaluatedSpecialDanmaku? {
    val age = positionMs - spec.startTimeMs
    if (age < 0L || age >= spec.durationMs) return null
    val lifeT = (age.toFloat() / spec.durationMs.toFloat()).coerceIn(0f, 1f)
    val baseAlpha = (spec.alphaStart + (spec.alphaEnd - spec.alphaStart) * lifeT).coerceIn(0f, 1f)
    val alpha = (baseAlpha * (globalOpacityPercent.coerceIn(10, 100) / 100f)).coerceIn(0f, 1f)
    if (alpha <= 0.004f) return null

    val moveT = when {
        spec.moveDurationMs <= 0L -> if (age >= spec.moveDelayMs) 1f else 0f
        age <= spec.moveDelayMs -> 0f
        else -> {
            val raw = ((age - spec.moveDelayMs).toFloat() / spec.moveDurationMs.toFloat()).coerceIn(0f, 1f)
            if (spec.linearSpeed) raw else raw * (2f - raw)
        }
    }
    val (normX, normY) = if (spec.path != null) {
        spec.path.sample(moveT)
    } else {
        val x = spec.startX + (spec.endX - spec.startX) * moveT
        val y = spec.startY + (spec.endY - spec.startY) * moveT
        x to y
    }
    val textSizePx = (spec.fontSize * (contentRect.height / SPECIAL_FONT_REFERENCE_HEIGHT))
        .coerceIn(12f, (contentRect.height * 0.28f).coerceAtLeast(12f))
    return EvaluatedSpecialDanmaku(
        spec = spec,
        xPx = contentRect.left + normX * contentRect.width,
        yPx = contentRect.top + normY * contentRect.height,
        alpha = alpha,
        textSizePx = textSizePx,
    )
}

internal fun parseSvgPolyline(rawPath: String): SpecialDanmakuPath? {
    val trimmed = rawPath.trim()
    if (trimmed.isBlank()) return null
    val xs = ArrayList<Float>()
    val ys = ArrayList<Float>()
    fun pushPoint(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite() || xs.size >= MAX_SVG_POINTS) return
        xs.add(x)
        ys.add(y)
    }

    val tokens = SVG_TOKEN_REGEX.findAll(trimmed).map { it.value }.toList()
    if (tokens.isEmpty()) return null
    var index = 0
    var command = '\u0000'
    var curX = 0f
    var curY = 0f
    var startX = 0f
    var startY = 0f

    fun hasNumber(): Boolean = index < tokens.size && tokens[index].toFloatOrNull() != null
    fun nextNumber(): Float? = if (hasNumber()) tokens[index++].toFloatOrNull() else null

    while (index < tokens.size && xs.size < MAX_SVG_POINTS) {
        val token = tokens[index]
        if (token.length == 1 && token[0].isLetter()) {
            command = token[0]
            index++
            if (command == 'Z' || command == 'z') {
                curX = startX
                curY = startY
                pushPoint(curX, curY)
                continue
            }
        }
        if (command == '\u0000') break
        when (command) {
            'M', 'm' -> {
                val x = nextNumber() ?: break
                val y = nextNumber() ?: break
                if (command == 'm') { curX += x; curY += y } else { curX = x; curY = y }
                startX = curX; startY = curY
                pushPoint(curX, curY)
                command = if (command == 'm') 'l' else 'L'
            }
            'L', 'l' -> {
                val x = nextNumber() ?: break
                val y = nextNumber() ?: break
                if (command == 'l') { curX += x; curY += y } else { curX = x; curY = y }
                pushPoint(curX, curY)
            }
            'H', 'h' -> {
                val x = nextNumber() ?: break
                curX = if (command == 'h') curX + x else x
                pushPoint(curX, curY)
            }
            'V', 'v' -> {
                val y = nextNumber() ?: break
                curY = if (command == 'v') curY + y else y
                pushPoint(curX, curY)
            }
            'Q', 'q' -> {
                val cx = nextNumber() ?: break
                val cy = nextNumber() ?: break
                val x = nextNumber() ?: break
                val y = nextNumber() ?: break
                val ctrlX = if (command == 'q') curX + cx else cx
                val ctrlY = if (command == 'q') curY + cy else cy
                val endX = if (command == 'q') curX + x else x
                val endY = if (command == 'q') curY + y else y
                val p0x = curX; val p0y = curY
                val steps = 8
                for (s in 1..steps) {
                    val t = s.toFloat() / steps
                    val inv = 1f - t
                    val px = inv * inv * p0x + 2f * inv * t * ctrlX + t * t * endX
                    val py = inv * inv * p0y + 2f * inv * t * ctrlY + t * t * endY
                    pushPoint(px, py)
                }
                curX = endX; curY = endY
            }
            'C', 'c' -> {
                val c1x = nextNumber() ?: break
                val c1y = nextNumber() ?: break
                val c2x = nextNumber() ?: break
                val c2y = nextNumber() ?: break
                val x = nextNumber() ?: break
                val y = nextNumber() ?: break
                val p1x = if (command == 'c') curX + c1x else c1x
                val p1y = if (command == 'c') curY + c1y else c1y
                val p2x = if (command == 'c') curX + c2x else c2x
                val p2y = if (command == 'c') curY + c2y else c2y
                val endX = if (command == 'c') curX + x else x
                val endY = if (command == 'c') curY + y else y
                val p0x = curX; val p0y = curY
                val steps = 10
                for (s in 1..steps) {
                    val t = s.toFloat() / steps
                    val inv = 1f - t
                    val px = inv * inv * inv * p0x + 3f * inv * inv * t * p1x + 3f * inv * t * t * p2x + t * t * t * endX
                    val py = inv * inv * inv * p0y + 3f * inv * inv * t * p1y + 3f * inv * t * t * p2y + t * t * t * endY
                    pushPoint(px, py)
                }
                curX = endX; curY = endY
            }
            else -> break
        }
    }

    if (xs.size < 2) return null
    val legacyX = xs.any { abs(it) > 1.5f }
    val legacyY = ys.any { abs(it) > 1.5f }
    val outX = FloatArray(xs.size) { i -> if (legacyX) xs[i] / LEGACY_STAGE_WIDTH else xs[i] }
    val outY = FloatArray(ys.size) { i -> if (legacyY) ys[i] / LEGACY_STAGE_HEIGHT else ys[i] }
    val lengths = FloatArray(xs.size)
    var total = 0f
    for (i in 1 until xs.size) {
        total += hypot((outX[i] - outX[i - 1]).toDouble(), (outY[i] - outY[i - 1]).toDouble()).toFloat()
        lengths[i] = total
    }
    return SpecialDanmakuPath(outX, outY, lengths)
}

internal class SpecialDanmakuDrawer {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val camera = Camera()
    private val matrix = Matrix()

    fun draw(
        canvas: Canvas,
        evaluated: EvaluatedSpecialDanmaku,
        density: Float,
    ) {
        val spec = evaluated.spec
        val alphaInt = (evaluated.alpha * 255f).roundToInt().coerceIn(0, 255)
        if (alphaInt == 0) return

        val typeface = resolveTypeface(spec.fontFamily)
        fillPaint.typeface = typeface
        fillPaint.textSize = evaluated.textSizePx
        fillPaint.color = Color.argb(
            alphaInt,
            (spec.color shr 16) and 0xFF,
            (spec.color shr 8) and 0xFF,
            spec.color and 0xFF,
        )
        if (spec.outline) {
            outlinePaint.typeface = typeface
            outlinePaint.textSize = evaluated.textSizePx
            outlinePaint.strokeWidth = (1.5f * density).coerceAtLeast(1.5f)
            outlinePaint.color = Color.argb(alphaInt, 0, 0, 0)
        }

        val metrics = fillPaint.fontMetrics
        val lineHeight = (metrics.descent - metrics.ascent).coerceAtLeast(evaluated.textSizePx)
        val firstBaseline = -metrics.ascent
        var maxLineWidth = 0f
        if (spec.anchorX > 0.001f) {
            for (line in spec.lines) {
                val w = fillPaint.measureText(line)
                if (w > maxLineWidth) maxLineWidth = w
            }
        }
        val offsetX = -maxLineWidth * spec.anchorX
        val offsetY = -(lineHeight * spec.lines.size) * spec.anchorY

        canvas.save()
        canvas.translate(evaluated.xPx, evaluated.yPx)
        if (abs(spec.yRotateDeg) > 0.01f) {
            camera.save()
            camera.rotateY(-spec.yRotateDeg)
            camera.getMatrix(matrix)
            camera.restore()
            canvas.concat(matrix)
        }
        if (abs(spec.zRotateDeg) > 0.01f) {
            canvas.rotate(spec.zRotateDeg)
        }
        for (i in spec.lines.indices) {
            val line = spec.lines[i]
            if (line.isEmpty()) continue
            val y = offsetY + firstBaseline + i * lineHeight
            if (spec.outline) {
                canvas.drawText(line, offsetX, y, outlinePaint)
            }
            canvas.drawText(line, offsetX, y, fillPaint)
        }
        canvas.restore()
    }

    private fun resolveTypeface(fontFamily: String): Typeface {
        val normalized = fontFamily.lowercase()
        return when {
            normalized.contains("黑体") || normalized.contains("simhei") || normalized.contains("bold") -> Typeface.DEFAULT_BOLD
            normalized.contains("宋体") || normalized.contains("simsun") || normalized.contains("serif") -> Typeface.SERIF
            normalized.contains("mono") || normalized.contains("consolas") -> Typeface.MONOSPACE
            else -> Typeface.DEFAULT
        }
    }
}

private val SVG_TOKEN_REGEX = Regex("""[A-Za-z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")
private val BAS_DEF_TEXT_REGEX = Regex("""def\s+text\s+([A-Za-z0-9_]+)\s*\{([^}]*)\}""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val BAS_SET_REGEX = Regex("""set\s+([A-Za-z0-9_]+)\s*\{([^}]*)\}\s*([0-9.]+\s*(?:ms|s))?""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val BAS_PROP_REGEX = Regex("""([A-Za-z0-9_]+)\s*=\s*("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|[^\s,;\n]+)""")

private fun parseBasProperties(body: String): MutableMap<String, String> {
    val map = HashMap<String, String>()
    for (m in BAS_PROP_REGEX.findAll(body)) {
        map[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
    }
    return map
}

private fun parseBasDurationMs(raw: String?): Long? {
    val s = raw?.trim()?.lowercase() ?: return null
    return when {
        s.endsWith("ms") -> s.dropLast(2).trim().toDoubleOrNull()?.roundToLong()
        s.endsWith("s") -> s.dropLast(1).trim().toDoubleOrNull()?.times(1000.0)?.roundToLong()
        else -> s.toDoubleOrNull()?.times(1000.0)?.roundToLong()
    }?.takeIf { it >= 0L }
}

private fun parseBasCoord(raw: String?, legacySpan: Float): Float? {
    val s = raw?.trim() ?: return null
    if (s.endsWith("%")) {
        return s.dropLast(1).trim().toFloatOrNull()?.takeIf { it.isFinite() }?.div(100f)
    }
    val v = s.removeSuffix("px").trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
    return if (abs(v) > 1.5f) v / legacySpan else v
}

private fun parseBasColor(raw: String?): Int? {
    val s = raw?.trim()?.lowercase() ?: return null
    return when {
        s.startsWith("0x") -> s.drop(2).toLongOrNull(16)?.and(0xFFFFFFL)?.toInt()
        s.startsWith("#") -> s.drop(1).toLongOrNull(16)?.and(0xFFFFFFL)?.toInt()
        else -> s.toLongOrNull()?.and(0xFFFFFFL)?.toInt()
    }
}

private fun parseBasFontSize(raw: String?, fallback: Int): Int {
    val s = raw?.trim()?.lowercase() ?: return fallback.coerceIn(12, 128)
    val parsed = when {
        s.endsWith("%") -> s.dropLast(1).trim().toFloatOrNull()?.let { it * 5.4f }?.roundToInt()
        else -> s.removeSuffix("px").trim().toFloatOrNull()?.roundToInt()
    }
    return (parsed ?: fallback).coerceIn(12, 128)
}

private fun parseAlphaRange(raw: String): Pair<Float, Float> {
    val parts = raw.trim().split('-')
    val start = parts.getOrNull(0)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
    val end = parts.getOrNull(1)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: start
    return start to end
}

private fun JSONArray.optFiniteFloat(index: Int): Float? {
    if (index !in 0 until length() || isNull(index)) return null
    val value = opt(index) ?: return null
    val parsed = when (value) {
        is Number -> value.toFloat()
        is String -> value.trim().toFloatOrNull()
        else -> null
    }
    return parsed?.takeIf { it.isFinite() }
}

private fun JSONArray.optFlexibleBoolean(index: Int, defaultValue: Boolean): Boolean {
    if (index !in 0 until length() || isNull(index)) return defaultValue
    return when (val value = opt(index)) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> when (value.trim().lowercase()) {
            "1", "true", "yes" -> true
            "0", "false", "no" -> false
            else -> defaultValue
        }
        else -> defaultValue
    }
}
