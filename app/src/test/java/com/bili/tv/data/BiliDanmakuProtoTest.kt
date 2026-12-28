package com.bili.tv.data

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliDanmakuProtoTest {
    @Test
    fun parsesViewSegmentMetadata() {
        val segmentConfig = message(
            varintField(1, 360_000),
            varintField(2, 5),
        )
        val exprPeriod = message(varintField(2, 1))
        val exprItem = message(
            stringField(1, "前方高能"),
            stringField(2, "https://i0.hdslb.com/bfs/feed-admin/gaone.png"),
            bytesField(3, exprPeriod),
        )
        val expressions = message(bytesField(1, exprItem))
        val payload = message(
            bytesField(4, segmentConfig),
            stringField(6, "https://i0.hdslb.com/bfs/dm/special-1.pb"),
            stringField(6, "https://i0.hdslb.com/bfs/dm/special-2.pb"),
            varintField(8, 12_345),
            bytesField(12, expressions),
        )

        assertEquals(
            DanmakuSegmentView(
                pageSizeMs = 360_000,
                segmentLimit = 5,
                totalCount = 12_345,
                specialDmUrls = listOf(
                    "https://i0.hdslb.com/bfs/dm/special-1.pb",
                    "https://i0.hdslb.com/bfs/dm/special-2.pb",
                ),
                expressions = listOf(
                    DanmakuExpression(
                        keywords = listOf("前方高能"),
                        imageUrl = "https://i0.hdslb.com/bfs/feed-admin/gaone.png",
                        periods = listOf(DanmakuExpressionPeriod(0L, 1L)),
                    ),
                ),
            ),
            BiliDanmakuProto.parseView(payload),
        )
    }

    @Test
    fun parsesRenderableElementsAndDropsUnsupportedModes() {
        val normal = message(
            varintField(1, 987_654_321),
            varintField(2, 12_500),
            varintField(3, 1),
            varintField(4, 25),
            varintField(5, 0xFF66AA),
            stringField(7, "第一条弹幕"),
            varintField(13, 4), // attr bitmask must NOT be mistaken for colorful
            varintField(24, 60_001),
        )
        val plainWithAttr = message(
            varintField(1, 987_654_322),
            varintField(2, 12_600),
            varintField(3, 1),
            varintField(4, 25),
            varintField(5, 0xFFFFFF),
            stringField(7, "普通带attr弹幕"),
            varintField(13, 2),
        )
        val advanced = message(
            varintField(1, 2),
            varintField(2, 13_000),
            varintField(3, 7),
            varintField(4, 60),
            stringField(7, """[0.1,0.2,"1-0",3,"高级弹幕"]"""),
        )
        val code = message(
            varintField(1, 3),
            varintField(2, 13_500),
            varintField(3, 8),
            stringField(7, "代码弹幕"),
        )
        val bas = message(
            varintField(1, 4),
            varintField(2, 14_000),
            varintField(3, 9),
            stringField(7, "BAS 弹幕"),
        )
        val payload = message(
            bytesField(1, normal),
            bytesField(1, plainWithAttr),
            bytesField(1, advanced),
            bytesField(1, code),
            bytesField(1, bas),
        )

        val items = BiliDanmakuProto.parseSegment(payload)

        assertEquals(4, items.size)
        assertEquals(987_654_321, items[0].id)
        assertEquals(12_500, items[0].timeMs)
        assertEquals("第一条弹幕", items[0].text)
        assertEquals(0xFF66AA, items[0].color)
        assertEquals(60_001, items[0].colorful)
        assertEquals(0, items[1].colorful)
        assertEquals(2L, items[2].id)
        assertEquals(7, items[2].mode)
        assertEquals(60, items[2].fontSize)
        assertEquals(4L, items[3].id)
        assertEquals(9, items[3].mode)
    }

    @Test
    fun rejectsMalformedLengthDelimitedFields() {
        val malformed = byteArrayOf(0x0A, 0x08, 0x01)
        assertTrue(runCatching { BiliDanmakuProto.parseSegment(malformed) }.isFailure)
    }

    private fun message(vararg fields: ByteArray): ByteArray =
        ByteArrayOutputStream().apply { fields.forEach(::write) }.toByteArray()

    private fun varintField(field: Int, value: Long): ByteArray =
        message(varint((field shl 3).toLong()), varint(value))

    private fun bytesField(field: Int, value: ByteArray): ByteArray =
        message(varint(((field shl 3) or 2).toLong()), varint(value.size.toLong()), value)

    private fun stringField(field: Int, value: String): ByteArray =
        bytesField(field, value.toByteArray(Charsets.UTF_8))

    private fun varint(value: Long): ByteArray {
        var remaining = value
        return ByteArrayOutputStream().apply {
            while (true) {
                if (remaining and 0x7FL.inv() == 0L) {
                    write(remaining.toInt())
                    break
                }
                write(((remaining and 0x7F) or 0x80).toInt())
                remaining = remaining ushr 7
            }
        }.toByteArray()
    }
}
