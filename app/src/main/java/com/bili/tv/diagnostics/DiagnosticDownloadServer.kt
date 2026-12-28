package com.bili.tv.diagnostics

import java.io.Closeable
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Serves exactly one immutable archive, only while its dialog is open (at most ten minutes). */
internal class DiagnosticDownloadServer(private val file: File) : Closeable {
    private val socket = ServerSocket(0).apply { soTimeout = 1000 }
    private val active = AtomicBoolean(true)
    private val requests = java.util.concurrent.atomic.AtomicInteger()
    private val clients = Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Socket, Boolean>())
    private val token = UUID.randomUUID().toString().replace("-", "")
    private val workers = Executors.newFixedThreadPool(2) { Thread(it, "diagnostic-download").apply { isDaemon = true } }
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "diagnostic-expiry").apply { isDaemon = true } }
    val port: Int get() = socket.localPort
    val path: String get() = "/$token/${file.name}"
    val expiresAt: Long = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)
    val running: Boolean get() = active.get()
    val urls: List<String> = Collections.list(NetworkInterface.getNetworkInterfaces())
        .filter { it.isUp && !it.isLoopback }
        .flatMap { Collections.list(it.inetAddresses) }
        .filter { it is Inet4Address && it.isSiteLocalAddress }
        .map { "http://${it.hostAddress}:$port$path" }.distinct()

    init {
        DiagnosticLogger.event("diagnostics", "download_opened", mapOf("bytes" to file.length(), "ttlMs" to TimeUnit.MINUTES.toMillis(10), "interfaces" to urls.size))
        timer.schedule({ DiagnosticLogger.event("diagnostics", "download_expired"); close() }, 10, TimeUnit.MINUTES)
        Thread({
            while (active.get()) {
                try {
                    val client = socket.accept()
                    // No unbounded worker queue: at most one transfer plus one request.
                    if (requests.incrementAndGet() > 2) { requests.decrementAndGet(); client.close() }
                    else { clients.add(client); workers.execute { try { serve(client) } finally { clients.remove(client); requests.decrementAndGet() } } }
                } catch (_: java.net.SocketTimeoutException) { /* expiry check */ }
                catch (_: Exception) { close() }
            }
        }, "diagnostic-listener").apply { isDaemon = true; start() }
    }

    private fun serve(client: Socket) {
        val at = System.nanoTime()
        var bytes = 0L
        client.use {
            runCatching {
                it.soTimeout = 5000
                val input = it.getInputStream()
                val header = StringBuilder()
                while (header.length < 8192) {
                    val byte = input.read()
                    if (byte < 0) break
                    header.append(byte.toChar())
                    if (header.endsWith("\r\n\r\n")) break
                }
                val request = header.toString().substringBefore("\r\n").split(' ')
                val valid = active.get() && header.endsWith("\r\n\r\n") && request.size == 3 && request[0] in listOf("GET", "HEAD") && request[1] == path
                val output = it.getOutputStream()
                if (!valid) {
                    DiagnosticLogger.event("diagnostics", "download_rejected", mapOf("reason" to "invalid_or_revoked_request"))
                    output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                } else {
                    output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: ${file.length()}\r\n" +
                        "Content-Disposition: attachment; filename=\"${file.name}\"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").toByteArray())
                    DiagnosticLogger.event("diagnostics", "download_started", mapOf("method" to request[0], "bytes" to file.length()))
                    if (request[0] == "GET") file.inputStream().use { stream ->
                        val buffer = ByteArray(8192)
                        while (true) { val n = stream.read(buffer); if (n < 0) break; output.write(buffer, 0, n); bytes += n }
                    }
                }
                output.flush()
                if (valid) DiagnosticLogger.event("diagnostics", "download_completed", mapOf("sentBytes" to bytes,
                    "elapsedMs" to (System.nanoTime() - at) / 1_000_000))
            }.onFailure { error -> DiagnosticLogger.warning("diagnostics", "download_failed", mapOf("sentBytes" to bytes,
                "revoked" to !active.get(), "exception" to error.javaClass.simpleName)) }
        }
    }

    override fun close() {
        if (active.compareAndSet(true, false)) {
            DiagnosticLogger.event("diagnostics", "download_closed", mapOf("activeTransfers" to clients.size))
            socket.close()
            clients.forEach { runCatching { it.close() } }
            workers.shutdownNow()
            timer.shutdownNow()
        }
    }
}
