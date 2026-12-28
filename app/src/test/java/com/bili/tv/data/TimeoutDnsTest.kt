package com.bili.tv.data

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.Executors
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TimeoutDnsTest {
    @Test
    fun `slow lookup fails fast and the failure is negatively cached`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val dns = TimeoutDns(
                delegate = object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> {
                        Thread.sleep(2_000)
                        return listOf(InetAddress.getLoopbackAddress())
                    }
                },
                timeoutMs = 50,
                negativeTtlMs = 60_000,
                executor = executor,
            )

            val firstStart = System.nanoTime()
            try {
                dns.lookup("slow.example")
                fail("expected UnknownHostException")
            } catch (_: UnknownHostException) {
            }
            val firstMs = (System.nanoTime() - firstStart) / 1_000_000
            assertTrue("first lookup should be bounded, was ${firstMs}ms", firstMs < 1_000)

            val secondStart = System.nanoTime()
            try {
                dns.lookup("slow.example")
                fail("expected UnknownHostException")
            } catch (_: UnknownHostException) {
            }
            val secondMs = (System.nanoTime() - secondStart) / 1_000_000
            assertTrue("cached failure should be immediate, was ${secondMs}ms", secondMs < 200)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `successful lookup returns delegate addresses`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val expected = listOf(InetAddress.getLoopbackAddress())
            val dns = TimeoutDns(
                delegate = object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> = expected
                },
                executor = executor,
            )
            assertEquals(expected, dns.lookup("ok.example"))
        } finally {
            executor.shutdownNow()
        }
    }
}
