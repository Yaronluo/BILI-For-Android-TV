package com.bili.tv.data

import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import okhttp3.Dns

/**
 * Android's native resolver can block for tens of seconds and OkHttp's call timeout does not
 * reliably interrupt it. Bound every lookup, and negatively cache failures so the home screen's
 * parallel requests fail fast instead of each waiting for its own dead resolver call.
 */
internal class TimeoutDns(
    private val delegate: Dns = Dns.SYSTEM,
    private val timeoutMs: Long = 4_000L,
    private val negativeTtlMs: Long = 5_000L,
    private val nowNanos: () -> Long = System::nanoTime,
    private val executor: ExecutorService = defaultExecutor(),
) : Dns {
    private val negativeUntilNanos = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap<String, Future<List<InetAddress>>>()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = nowNanos()
        negativeUntilNanos[hostname]?.let { until ->
            if (now < until) throw dnsFailure("temporary DNS failure")
            negativeUntilNanos.remove(hostname)
        }
        // One lookup per hostname: the home screen fans out many requests at once. API 23
        // predates ConcurrentHashMap.computeIfAbsent, so keep the short critical section explicit.
        val future = synchronized(inFlight) {
            inFlight[hostname] ?: executor.submit(Callable { delegate.lookup(hostname) }).also {
                inFlight[hostname] = it
            }
        }
        return try {
            val addresses = future.get(timeoutMs, TimeUnit.MILLISECONDS)
            negativeUntilNanos.remove(hostname)
            addresses
        } catch (timeout: TimeoutException) {
            negativeUntilNanos[hostname] = nowNanos() + TimeUnit.MILLISECONDS.toNanos(negativeTtlMs)
            removeInFlight(hostname, future)
            throw dnsFailure("DNS timed out", timeout)
        } catch (execution: ExecutionException) {
            val cause = execution.cause
            negativeUntilNanos[hostname] = nowNanos() + TimeUnit.MILLISECONDS.toNanos(negativeTtlMs)
            throw when (cause) {
                is UnknownHostException -> cause
                is IOException -> dnsFailure("DNS lookup failed", cause)
                else -> dnsFailure("DNS lookup failed", execution)
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw dnsFailure("DNS lookup interrupted", interrupted)
        } finally {
            if (future.isDone || future.isCancelled) removeInFlight(hostname, future)
        }
    }

    private fun removeInFlight(hostname: String, future: Future<*>) {
        synchronized(inFlight) {
            if (inFlight[hostname] === future) inFlight.remove(hostname)
        }
    }

    private fun dnsFailure(detail: String, cause: Throwable? = null): UnknownHostException =
        UnknownHostException("Unable to resolve host: $detail").apply {
            cause?.let(::initCause)
        }

    private companion object {
        fun defaultExecutor(): ExecutorService =
            Executors.newFixedThreadPool(2) { runnable ->
                Thread(runnable, "bili-dns").apply { isDaemon = true }
            }
    }
}
