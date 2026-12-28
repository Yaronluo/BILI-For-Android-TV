package com.bili.tv.diagnostics

internal object DiagnosticPrivacy {
    private val profilePattern = Regex("(?i)(\\b(?:profile|profileId)\\s*[:=]\\s*)(?:account:\\d+|legacy[-_]pending|mid:\\d+)")
    private val identifierPattern = Regex("(?i)(\\b(?:accountId|userId|uid|searchText|keyword|query)\\s*[:=]\\s*)([^;\\s,}]+)")
    private val bearerPattern = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val credentialPattern = Regex("(?i)([\\\"']?(?:SESSDATA|bili_jct|DedeUserID|access[_-]?token|refresh[_-]?token|token|cookie|authorization|password)[\\\"']?\\s*[:=]\\s*)(?:\\\"[^\\\"]*\\\"|'[^']*'|[^;\\s,}]+)")
    private val urlPattern = Regex("https?://[^\\s\\\"'<>]+", RegexOption.IGNORE_CASE)

    private val privateKey = Regex("(?i).*(cookie|token|authorization|sessdata|bili_jct|dedeuserid|password|search.?text|query|keyword|account.?id|user.?id|uid|url).*" )
    fun field(key: String, value: String): String = if (privateKey.matches(key)) "<redacted>" else if (key.equals("profile", true) || key.equals("profileId", true)) DiagnosticTrace.anonymousProfile(value) else text(value)
    fun header(name: String, value: String): String = if (
        privateKey.matches(name) ||
        name.equals("x-bili-install", ignoreCase = true) ||
        name.equals("proxy-authorization", ignoreCase = true) ||
        name.equals("www-authenticate", ignoreCase = true)
    ) "<redacted>" else text(value)
    fun text(value: String): String = value
        .replace(profilePattern, "$1<redacted>")
        .replace(identifierPattern, "$1<redacted>")
        .replace(bearerPattern, "$1<redacted>")
        .replace(credentialPattern, "$1<redacted>")
        .replace(urlPattern, "<url>")
}
