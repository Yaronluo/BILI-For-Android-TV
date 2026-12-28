package com.bili.tv.ui.components

/** Translate transport failures without exposing host names or raw exception details. */
internal fun tvErrorMessage(message: String): String {
    val text = message.trim()
    val lower = text.lowercase()
    return when {
        text.isBlank() -> "暂时无法加载内容，请稍后重试。"
        lower.contains("unable to resolve host") || lower.contains("unknownhost") ||
            lower.contains("no address associated") -> "无法连接 B 站，请检查网络连接和 DNS 设置后重试。"
        lower.contains("timeout") || lower.contains("timed out") -> "连接超时，请检查网络或稍后重试。"
        lower.contains("failed to connect") || lower.contains("network is unreachable") ||
            lower.contains("connection refused") || lower.contains("no route to host") ->
            "网络连接失败，请确认设备已联网后重试。"
        lower.contains("ssl") || lower.contains("certificate") ->
            "安全连接失败，请检查设备时间和网络设置后重试。"
        lower.contains("http 412") || text.contains("-352") || text.contains("-412") ||
            text.contains("风控") ->
            "请求被 B 站暂时限制，请稍后重试，或登录账号后再试。"
        Regex("HTTP\\s+5\\d{2}", RegexOption.IGNORE_CASE).containsMatchIn(text) ->
            "B 站服务暂时异常，请稍后重试。"
        lower.contains("http 401") || text.contains("-101") ->
            "登录状态已失效，请重新登录后重试。"
        else -> text
    }
}
