package com.bili.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TvErrorMessageTest {
    @Test fun explainsNetworkFailuresWithoutExposingHostDetails() {
        val message = tvErrorMessage("Unable to resolve host api.bilibili.com: No address associated with hostname")
        assertEquals("无法连接 B 站，请检查网络连接和 DNS 设置后重试。", message)
        assertFalse(message.contains("api.bilibili.com"))
        assertEquals("连接超时，请检查网络或稍后重试。", tvErrorMessage("timeout"))
        assertEquals("网络连接失败，请确认设备已联网后重试。", tvErrorMessage("Failed to connect to /1.2.3.4"))
    }

    @Test fun distinguishesServerFailureFromLoginExpiryAndPreservesBusinessMessage() {
        assertEquals("B 站服务暂时异常，请稍后重试。", tvErrorMessage("B站接口请求失败（HTTP 503）"))
        assertEquals("登录状态已失效，请重新登录后重试。", tvErrorMessage("请求失败 -101"))
        assertEquals("该视频已被删除", tvErrorMessage("该视频已被删除"))
        assertEquals("暂时无法加载内容，请稍后重试。", tvErrorMessage(""))
    }
}
