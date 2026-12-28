package com.bili.tv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeTextTest {
    @Test
    fun noticeKeepsManualDiagnosticsWithoutAdvertisingAutomaticUpload() {
        val notice = APP_DISCLAIMER
        assertTrue(notice.contains("使用统计与质量报告"))
        assertTrue(notice.contains("主动确认后上传"))
        assertTrue(notice.contains("诊断日志不包含 Cookie"))
        assertTrue(notice.contains("Apache License 2.0"))
        assertFalse(notice.contains("私有闭源"))
        assertFalse(notice.contains("自动上传"))
        assertTrue(APP_MAINTENANCE.contains("Apache-2.0"))
        assertFalse(APP_MAINTENANCE.contains("闭源"))
    }
}
