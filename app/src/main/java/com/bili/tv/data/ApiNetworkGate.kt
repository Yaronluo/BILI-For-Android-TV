package com.bili.tv.data

import java.net.UnknownHostException

/**
 * A short-lived circuit breaker for the shared Bilibili API host. When DNS fails, the home screen
 * can have nineteen requests in flight; without this gate each one waits for its own resolver
 * timeout. Media requests use a separate OkHttp client and are not short-circuited here.
 */
internal class ApiNetworkGate(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    @Volatile private var blockedUntilMs = 0L

    fun isBlocked(): Boolean = nowMs() < blockedUntilMs

    fun recordDnsFailure() {
        val until = nowMs() + BLOCK_MS
        if (until > blockedUntilMs) blockedUntilMs = until
    }

    fun clear() {
        blockedUntilMs = 0L
    }

    fun blockedException(): UnknownHostException =
        UnknownHostException("Unable to resolve host: network unavailable")

    private companion object {
        const val BLOCK_MS = 5_000L
    }
}

internal val apiNetworkGate = ApiNetworkGate()
