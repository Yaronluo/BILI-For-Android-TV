package com.bili.tv.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticPrivacyTest {
    @Test
    fun `credential and installation headers are redacted`() {
        assertEquals("<redacted>", DiagnosticPrivacy.header("Cookie", "SESSDATA=private"))
        assertEquals("<redacted>", DiagnosticPrivacy.header("Set-Cookie", "bili_jct=private"))
        assertEquals("<redacted>", DiagnosticPrivacy.header("Authorization", "Bearer private"))
        assertEquals("<redacted>", DiagnosticPrivacy.header("X-Bili-Install", "install-id"))
    }

    @Test
    fun `technical headers remain readable while embedded URLs are redacted`() {
        assertEquals("openresty", DiagnosticPrivacy.header("Server", "openresty"))
        assertEquals("text/html; charset=UTF-8", DiagnosticPrivacy.header("Content-Type", "text/html; charset=UTF-8"))
        val referer = DiagnosticPrivacy.header("Referer", "https://www.bilibili.com/video/BV1fixture")
        assertFalse(referer.contains("BV1fixture"))
        assertTrue(referer.contains("<url>"))
    }

    @Test
    fun `query parameter names are retained while their values are never logged`() {
        assertEquals("keyword,page", DiagnosticPrivacy.field("paramNames", "keyword,page"))
    }
}
