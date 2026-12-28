package com.bili.tv.diagnostics

import java.net.Socket
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticDownloadServerTest {
    @get:Rule val temp = TemporaryFolder()
    private fun request(port: Int, path: String): ByteArray = Socket("127.0.0.1", port).use {
        it.soTimeout = 5000
        it.getOutputStream().write("GET $path HTTP/1.1\r\nHost: localhost\r\n\r\n".toByteArray())
        it.getInputStream().readBytes()
    }
    @Test fun onlyTokenPathCanReadExactArchiveAndCloseRevokesAccess() {
        val file = temp.newFile("report.zip").apply { writeBytes(ByteArray(10000) { (it % 256).toByte() }) }
        val server = DiagnosticDownloadServer(file)
        val port = server.port
        try {
            assertTrue(String(request(port, "/")).startsWith("HTTP/1.1 404"))
            assertTrue(String(request(port, "/../report.zip")).startsWith("HTTP/1.1 404"))
            val result = request(port, server.path)
            val marker = "\r\n\r\n".toByteArray()
            val offset = (0..result.size - 4).first { i -> marker.indices.all { result[i + it] == marker[it] } } + 4
            assertArrayEquals(file.readBytes(), result.copyOfRange(offset, result.size))
        } finally { server.close() }
        assertFalse(server.running)
        assertTrue(runCatching { request(port, server.path) }.isFailure)
    }
}
