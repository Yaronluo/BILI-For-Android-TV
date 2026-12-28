package com.bili.tv.data

internal data class DanmakuExpressionPeriod(
    val startMs: Long,
    val endMs: Long,
)

internal data class DanmakuExpression(
    val keywords: List<String>,
    val imageUrl: String,
    val periods: List<DanmakuExpressionPeriod> = emptyList(),
)

internal data class DanmakuSegmentView(
    val pageSizeMs: Long,
    val segmentLimit: Int,
    val totalCount: Long,
    val specialDmUrls: List<String> = emptyList(),
    val expressions: List<DanmakuExpression> = emptyList(),
)

private const val DEFAULT_DANMAKU_PAGE_SIZE_MS = 360_000L
private const val MAX_SPECIAL_DM_URLS = 16
private const val MAX_EXPRESSIONS = 32

/** Modes that use lane-based TV canvas scheduling (scrolling + top/bottom fixed). */
internal fun isTvRenderableDanmakuMode(mode: Int): Boolean = mode in 1..6

/** Mode 7 (advanced positioned) and Mode 9 (BAS text/animation) special danmaku. */
internal fun isSpecialDanmakuMode(mode: Int): Boolean = mode == 7 || mode == 9

/** All modes decoded from Bilibili protobuf segments (normal lanes + mode 7/9 special). */
internal fun isSupportedDanmakuMode(mode: Int): Boolean =
    isTvRenderableDanmakuMode(mode) || isSpecialDanmakuMode(mode)

internal object BiliDanmakuProto {
    fun parseView(bytes: ByteArray): DanmakuSegmentView {
        val reader = ProtoReader(bytes)
        var pageSizeMs = DEFAULT_DANMAKU_PAGE_SIZE_MS
        var segmentLimit = 0
        var totalCount = 0L
        val specialUrls = ArrayList<String>()
        val expressions = ArrayList<DanmakuExpression>()
        while (!reader.exhausted) {
            val tag = reader.readVarint().toInt()
            if (tag == 0) break
            when (tag ushr 3) {
                4 -> {
                    val segmentReader = ProtoReader(reader.readLengthDelimited())
                    while (!segmentReader.exhausted) {
                        val segmentTag = segmentReader.readVarint().toInt()
                        if (segmentTag == 0) break
                        when (segmentTag ushr 3) {
                            1 -> pageSizeMs = segmentReader.readVarint().coerceAtLeast(1L)
                            2 -> segmentLimit = segmentReader.readVarint().toInt().coerceAtLeast(0)
                            else -> segmentReader.skip(segmentTag and 7)
                        }
                    }
                }
                6 -> {
                    if ((tag and 7) == 2) {
                        val url = reader.readLengthDelimited().toString(Charsets.UTF_8).trim()
                        if (url.isNotBlank() && specialUrls.size < MAX_SPECIAL_DM_URLS) {
                            specialUrls.add(url)
                        }
                    } else {
                        reader.skip(tag and 7)
                    }
                }
                8 -> totalCount = reader.readVarint().coerceAtLeast(0L)
                12 -> {
                    if ((tag and 7) == 2 && expressions.size < MAX_EXPRESSIONS) {
                        parseExpressions(reader.readLengthDelimited(), expressions)
                    } else {
                        reader.skip(tag and 7)
                    }
                }
                else -> reader.skip(tag and 7)
            }
        }
        // Bilibili currently reports the page size in milliseconds. Retain a safe default if
        // an older response omits it or reports an implausibly small value.
        if (pageSizeMs < 60_000L) pageSizeMs = DEFAULT_DANMAKU_PAGE_SIZE_MS
        return DanmakuSegmentView(
            pageSizeMs = pageSizeMs,
            segmentLimit = segmentLimit,
            totalCount = totalCount,
            specialDmUrls = specialUrls.distinct(),
            expressions = expressions,
        )
    }

    private fun parseExpressions(bytes: ByteArray, out: MutableList<DanmakuExpression>) {
        val reader = ProtoReader(bytes)
        while (!reader.exhausted && out.size < MAX_EXPRESSIONS) {
            val tag = reader.readVarint().toInt()
            if (tag == 0) break
            if ((tag ushr 3) == 1 && (tag and 7) == 2) {
                parseExpression(reader.readLengthDelimited())?.let(out::add)
            } else {
                reader.skip(tag and 7)
            }
        }
    }

    private fun parseExpression(bytes: ByteArray): DanmakuExpression? {
        val reader = ProtoReader(bytes)
        val keywords = ArrayList<String>()
        var url = ""
        val periods = ArrayList<DanmakuExpressionPeriod>()
        while (!reader.exhausted) {
            val tag = reader.readVarint().toInt()
            if (tag == 0) break
            when (tag ushr 3) {
                1 -> if ((tag and 7) == 2) {
                    val kw = reader.readLengthDelimited().toString(Charsets.UTF_8).trim()
                    if (kw.isNotBlank()) keywords.add(kw)
                } else {
                    reader.skip(tag and 7)
                }
                2 -> if ((tag and 7) == 2) {
                    url = reader.readLengthDelimited().toString(Charsets.UTF_8).trim()
                } else {
                    reader.skip(tag and 7)
                }
                3 -> if ((tag and 7) == 2) {
                    parseExpressionPeriod(reader.readLengthDelimited())?.let(periods::add)
                } else {
                    reader.skip(tag and 7)
                }
                else -> reader.skip(tag and 7)
            }
        }
        if (keywords.isEmpty() || url.isBlank()) return null
        return DanmakuExpression(keywords.distinct(), url, periods)
    }

    private fun parseExpressionPeriod(bytes: ByteArray): DanmakuExpressionPeriod? {
        val reader = ProtoReader(bytes)
        var start = 0L
        var end = 0L
        while (!reader.exhausted) {
            val tag = reader.readVarint().toInt()
            if (tag == 0) break
            when (tag ushr 3) {
                1 -> start = reader.readVarint().coerceAtLeast(0L)
                2 -> end = reader.readVarint().coerceAtLeast(0L)
                else -> reader.skip(tag and 7)
            }
        }
        return DanmakuExpressionPeriod(start, end)
    }

    fun parseSegment(bytes: ByteArray): List<BiliApiClient.DanmakuItem> {
        val reader = ProtoReader(bytes)
        return buildList {
            while (!reader.exhausted) {
                val tag = reader.readVarint().toInt()
                if (tag == 0) break
                if (tag ushr 3 == 1 && tag and 7 == 2) {
                    parseElement(reader.readLengthDelimited())?.let(::add)
                } else {
                    reader.skip(tag and 7)
                }
            }
        }
    }

    private fun parseElement(bytes: ByteArray): BiliApiClient.DanmakuItem? {
        val reader = ProtoReader(bytes)
        var id = 0L
        var progress = 0L
        var mode = 1
        var fontSize = 25
        var color = 0xFFFFFFL
        var content = ""
        var idString = ""
        var colorful = 0
        while (!reader.exhausted) {
            val tag = reader.readVarint().toInt()
            if (tag == 0) break
            when (tag ushr 3) {
                1 -> id = reader.readVarint()
                2 -> progress = reader.readVarint()
                3 -> mode = reader.readVarint().toInt()
                4 -> fontSize = reader.readVarint().toInt()
                5 -> color = reader.readVarint()
                7 -> content = reader.readLengthDelimited().toString(Charsets.UTF_8).trim()
                12 -> idString = reader.readLengthDelimited().toString(Charsets.UTF_8)
                24 -> when (tag and 7) {
                    0 -> colorful = reader.readVarint().toInt().coerceAtLeast(0)
                    2 -> {
                        val colorfulReader = ProtoReader(reader.readLengthDelimited())
                        while (!colorfulReader.exhausted) {
                            val cTag = colorfulReader.readVarint().toInt()
                            if (cTag == 0) break
                            if ((cTag ushr 3) == 1 && (cTag and 7) == 0) {
                                colorful = colorfulReader.readVarint().toInt().coerceAtLeast(0)
                            } else {
                                colorfulReader.skip(cTag and 7)
                            }
                        }
                    }
                    else -> reader.skip(tag and 7)
                }
                else -> reader.skip(tag and 7)
            }
        }
        if (content.isBlank() || !isSupportedDanmakuMode(mode)) return null
        val stableId = id.takeIf { it > 0L }
            ?: idString.toLongOrNull()
            ?: (progress * 31 + content.hashCode())
        val normalizedFontSize = if (isSpecialDanmakuMode(mode)) {
            fontSize.coerceIn(12, 128)
        } else {
            fontSize.coerceIn(16, 42)
        }
        return BiliApiClient.DanmakuItem(
            id = stableId,
            timeMs = progress.coerceAtLeast(0L),
            mode = mode,
            fontSize = normalizedFontSize,
            color = color and 0xFFFFFF,
            text = content,
            colorful = colorful,
        )
    }
}

private class ProtoReader(private val bytes: ByteArray) {
    private var position = 0
    val exhausted: Boolean get() = position >= bytes.size

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (position < bytes.size && shift < 64) {
            val value = bytes[position++].toInt() and 0xFF
            result = result or ((value and 0x7F).toLong() shl shift)
            if (value and 0x80 == 0) return result
            shift += 7
        }
        throw IllegalArgumentException("Invalid protobuf varint")
    }

    fun readLengthDelimited(): ByteArray {
        val length = readVarint().toInt()
        require(length >= 0 && position + length <= bytes.size) { "Invalid protobuf length" }
        return bytes.copyOfRange(position, position + length).also { position += length }
    }

    fun skip(wireType: Int) {
        when (wireType) {
            0 -> readVarint()
            1 -> advance(8)
            2 -> advance(readVarint().toInt())
            5 -> advance(4)
            else -> throw IllegalArgumentException("Unsupported protobuf wire type $wireType")
        }
    }

    private fun advance(count: Int) {
        require(count >= 0 && position + count <= bytes.size) { "Invalid protobuf field" }
        position += count
    }
}
