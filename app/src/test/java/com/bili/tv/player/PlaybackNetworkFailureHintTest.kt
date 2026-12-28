package com.bili.tv.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackNetworkFailureHintTest {
    @Test fun expiredCertificateIsActionableWithoutSuggestingVerificationBypass() {
        val error = java.io.IOException("PRIVATE", javax.net.ssl.SSLHandshakeException("PRIVATE").apply {
            initCause(java.security.cert.CertificateExpiredException("PRIVATE"))
        })
        val hint = playbackNetworkFailureHint(error)
        assertTrue(hint.contains("证书")); assertTrue(hint.contains("日期和时间"))
        assertFalse(hint.contains("PRIVATE")); assertFalse(hint.contains("关闭"))
    }

    @Test fun socketDisconnectIsActionableAndDoesNotExposeRawMessages() {
        val error = java.io.IOException("PRIVATE", java.net.SocketException("reset https://PRIVATE"))
        val hint = playbackNetworkFailureHint(error)
        assertTrue(hint.contains("连接中断"))
        assertFalse(hint.contains("PRIVATE"))
        // ConnectException is also a SocketException: preserve the more specific hint.
        assertTrue(playbackNetworkFailureHint(java.net.ConnectException("PRIVATE")).contains("连接失败或超时"))
    }

    @Test fun transportTypesGetDistinctHintsAndCyclicCausesStayBounded() {
        assertTrue(playbackNetworkFailureHint(java.net.UnknownHostException()).contains("DNS"))
        assertTrue(playbackNetworkFailureHint(java.net.SocketTimeoutException()).contains("超时"))
        assertTrue(playbackNetworkFailureHint(java.util.concurrent.TimeoutException()).contains("超时"))
        assertTrue(playbackNetworkFailureHint(javax.net.ssl.SSLProtocolException("fixture")).contains("安全连接"))
        val first = Exception(); val second = Exception(); first.initCause(second); second.initCause(first)
        assertTrue(playbackNetworkFailureHint(first).contains("重试"))
    }
}
