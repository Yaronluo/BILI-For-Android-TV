package com.bili.tv.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticIncidentTest {
    @Test
    fun `no incident keeps the generic problem label`() {
        assertEquals("问题反馈", diagnosticProblemLabel(null))
        assertEquals("问题反馈", diagnosticProblemLabel(""))
    }

    @Test
    fun `playback incident label includes its http status`() {
        assertEquals(
            "问题反馈 · 最近：播放失败（HTTP 403）",
            diagnosticProblemLabel("kind=playback_error\nhttpStatus=403\n"),
        )
    }

    @Test
    fun `image incident gets its own label`() {
        assertEquals(
            "问题反馈 · 最近：图片加载失败",
            diagnosticProblemLabel("kind=image_load_failed\nexception=java.lang.IllegalStateException\n"),
        )
    }

    @Test
    fun `recent incident blocks keep the newest label`() {
        val text = """
            kind=playback_error
            httpStatus=567
            ---
            kind=image_load_failed
            exception=java.lang.IllegalStateException
        """.trimIndent()
        assertEquals("问题反馈 · 最近：播放失败（HTTP 567）", diagnosticProblemLabel(text))
    }
}
