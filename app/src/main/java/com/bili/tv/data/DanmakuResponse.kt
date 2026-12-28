package com.bili.tv.data

import org.json.JSONObject

/** HTTP 200 may still contain a JSON business error instead of protobuf. Never echo its body. */
internal class DanmakuResponseException(message: String, val retryable: Boolean) : Exception(message)

internal fun checkedDanmakuResponse(status: Int, body: ByteArray, contentType: String?): ByteArray {
    if (status !in 200..299) {
        throw DanmakuResponseException("弹幕请求失败（HTTP $status）", status >= 500 || status == 408)
    }
    // Empty protobuf is a valid empty segment. A JSON success envelope is not.
    if (body.isEmpty()) return body
    val prefix = body.take(64).toByteArray().toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    val root = if (prefix.startsWith("{") && body.size <= 65_536)
        runCatching { JSONObject(body.toString(Charsets.UTF_8).trimStart('\uFEFF')) }.getOrNull() else null
    // 0x0a is both a valid protobuf tag and JSON whitespace. Do not mistake a
    // segment with length 123 ('{') for text merely because trimming exposes it.
    if (prefix.startsWith("{") && (root != null || body.first() != 0x0a.toByte())) {
        val code = root?.takeIf { it.has("code") }?.optInt("code", 0)
        if (code != null && code != 0) {
            val hint = when (code) {
                -101 -> "弹幕需要登录，请登录后重试"
                -352, -412 -> "弹幕请求受到访问限制，请稍后重试"
                -403 -> "暂时没有权限读取弹幕，请稍后重试"
                -404 -> "当前弹幕不可用，请稍后重试"
                else -> "弹幕接口返回错误"
            }
            throw DanmakuResponseException("$hint（$code）", code in setOf(-500, -503))
        }
        throw DanmakuResponseException("弹幕接口返回了异常数据，请稍后重试", false)
    }
    if (contentType?.substringBefore(';')?.trim()?.lowercase() in setOf("application/json", "text/html") &&
        (prefix.startsWith("[") || prefix.startsWith("<"))) {
        throw DanmakuResponseException("弹幕接口返回了异常数据，请稍后重试", false)
    }
    return body
}

internal fun danmakuFailureHint(error: Throwable, partial: Boolean): String {
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    val response = generateSequence(error) { it.cause }.takeWhile { seen.add(it) }.take(9)
        .filterIsInstance<DanmakuResponseException>().firstOrNull()
    return (if (partial) "部分弹幕未加载。" else "") +
        (response?.message ?: "弹幕加载失败，请重试")
}
