package com.bili.tv.diagnostics

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DiagnosticUploadSessionTest {
    @Test fun cooldownPreservesConfirmedReceiptAndFinishesWithoutAnUploadFailure() {
        val session = DiagnosticUploadSession()
        val task = session.begin()!!
        session.defer(task, 599, "confirmed-report")
        assertFalse(session.state.value.active)
        assertEquals("confirmed-report", session.state.value.receipt)
        assertTrue(session.state.value.message.contains("上次已提交成功"))
        assertTrue(session.state.value.message.contains("10 分钟"))
        assertFalse(session.state.value.message.contains("上传失败"))
        session.update(task, "late progress")
        assertTrue(session.state.value.message.contains("提交间隔限制"))
    }

    @Test fun cooldownWithoutReceiptDoesNotClaimAPreviousUploadSucceeded() {
        val session = DiagnosticUploadSession()
        session.defer(session.begin()!!, 1, null)
        assertNull(session.state.value.receipt)
        assertTrue(session.state.value.message.contains("1 分钟"))
        assertFalse(session.state.value.message.contains("成功"))
    }

    @Test fun sessionSurvivesNewObserversAndRefusesDuplicateStarts() {
        val session = DiagnosticUploadSession()
        val task = session.begin()!!
        session.update(task, "上传50%")
        assertNull(session.begin())
        assertTrue(session.state.value.active)
        assertEquals("上传50%", session.state.value.message)
        session.update(task, "已接收", finished = true, receipt = "receipt")
        assertFalse(session.state.value.active)
        assertEquals("receipt", session.state.value.receipt)
    }

    @Test fun stoppingPreventsLateProgressOrReceiptAndReturnDoesNotResume() {
        val session = DiagnosticUploadSession()
        val old = session.begin()!!
        session.stop()
        session.update(old, "晚到的回执", finished = true, receipt = "old")
        assertFalse(session.state.value.active)
        assertNull(session.state.value.receipt)
        assertTrue(session.state.value.message.contains("已停止"))
        val next = session.begin()!!
        session.update(old, "过期回调")
        assertEquals(next, session.state.value.task)
        assertTrue(session.state.value.active)
    }

    @Test fun completedStateIsClearedWithoutResettingAnActiveTask() {
        val session = DiagnosticUploadSession()
        val task = session.begin()!!
        session.resetFinished()
        assertTrue(session.state.value.active)
        session.update(task, "成功", finished = true, receipt = "receipt")
        session.resetFinished()
        assertEquals(DiagnosticUploadState(),session.state.value)
    }

    @Test fun stopClosesAnActuallyBlockedNetworkCall() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val call = OkHttpClient().newCall(Request.Builder().url(server.url("/upload")).build())
            val control = DiagnosticUploadCancellation()
            control.attach(call)
            val done = CountDownLatch(1)
            val failed = java.util.concurrent.atomic.AtomicBoolean(false)
            val worker = Thread {
                try { call.execute().close() } catch (_: java.io.IOException) { failed.set(true) }
                finally { done.countDown() }
            }
            worker.start()
            try {
                assertNotNull(server.takeRequest(3,TimeUnit.SECONDS))
                control.cancel()
                assertTrue(done.await(3,TimeUnit.SECONDS))
                assertTrue(failed.get())
                assertTrue(call.isCanceled())
            } finally { call.cancel(); worker.join(3000) }
        }
    }

    @Test fun stopBeforeConnectingPreventsTheLaterCall() {
        val control = DiagnosticUploadCancellation()
        control.cancel()
        val call = OkHttpClient().newCall(Request.Builder().url("https://example.invalid/").build())
        control.attach(call)
        assertTrue(call.isCanceled())
        try { control.check(); fail("Cancellation must abort") } catch (_: java.io.InterruptedIOException) { }
    }
}
