package com.bili.tv.data

import org.junit.Assert.*
import org.junit.Test

class DanmakuResponseTest {
    private fun failure(body: String, type: String? = null): DanmakuResponseException =
        runCatching { checkedDanmakuResponse(200, body.toByteArray(), type) }.exceptionOrNull() as DanmakuResponseException

    @Test fun businessErrorNeverReachesProtoOrEchoesServerMessage() {
        val error = failure("""{"code":-403,"message":"PRIVATE cookie=secret"}""")
        assertFalse(error.retryable)
        assertTrue(error.message.orEmpty().contains("-403"))
        assertFalse(error.message.orEmpty().contains("PRIVATE"))
        assertFalse(error.message.orEmpty().contains("secret"))
        assertEquals(error.message, danmakuFailureHint(error, false))
    }

    @Test fun emptyProtoAndNormalSegmentRemainValidEvenWithIncorrectJsonMime() {
        assertTrue(checkedDanmakuResponse(200, byteArrayOf(), null).isEmpty())
        val body = byteArrayOf(0x0a, 0x03, 0x38, 0x01, 0x00)
        assertSame(body, checkedDanmakuResponse(200, body, "application/json"))
        // A segment's first tag is LF, and its length may be the byte '{'.
        val length123 = byteArrayOf(0x0a, 0x7b, 0x08, 0x01) + ByteArray(121)
        assertSame(length123, checkedDanmakuResponse(200, length123, "application/octet-stream"))
    }

    @Test fun malformedJsonAndJsonSuccessAreFailuresInsteadOfEmptyDanmaku() {
        for (body in listOf("{bad", "{\"code\":0,\"data\":[]}", "\uFEFF  {\"code\":-352}")) {
            assertFalse(failure(body).retryable)
        }
        assertFalse(failure("<html>PRIVATE</html>", "text/html; charset=utf-8").message.orEmpty().contains("PRIVATE"))
    }

    @Test fun transientServerFailuresRetryButAccessLimitsDoNotBurst() {
        assertTrue(failure("{\"code\":-503}").retryable)
        for (status in listOf(403, 412, 429)) {
            val e = runCatching { checkedDanmakuResponse(status, byteArrayOf(), null) }.exceptionOrNull() as DanmakuResponseException
            assertFalse(e.retryable)
        }
        val e = runCatching { checkedDanmakuResponse(503, byteArrayOf(), null) }.exceptionOrNull() as DanmakuResponseException
        assertTrue(e.retryable)
    }

    @Test fun partialFailurePreservesSafeReasonThroughWrapper() {
        val cause = failure("{\"code\":-101}")
        assertTrue(danmakuFailureHint(Exception("PRIVATE", cause), true).contains("需要登录"))
        assertTrue(danmakuFailureHint(Exception("PRIVATE", cause), true).startsWith("部分弹幕未加载"))
    }
}
