package com.bili.tv.data

import org.json.JSONObject

data class DeviceNetworkInfo(
    val publicIp: String,
    val location: String,
)

object DeviceNetworkInfoProvider {
    private const val ZONE_URL = "https://api.bilibili.com/x/web-interface/zone"

    fun fetch(): DeviceNetworkInfo {
        val response = BiliHttpClient.get(
            url = ZONE_URL,
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to "BILI-For-Android-TV",
            ),
            callTimeoutMillis = 8_000L,
        )
        if (response.status !in 200..299) {
            error("Network information request failed: HTTP ${response.status}")
        }
        val root = JSONObject(response.body)
        if (root.optInt("code", -1) != 0) {
            error(root.optString("message", "Network information request failed"))
        }

        val data = root.getJSONObject("data")
        val location = listOf(
            data.optString("country"),
            data.optString("province"),
            data.optString("city"),
        ).map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString(" · ")

        return DeviceNetworkInfo(
            publicIp = data.optString("addr").ifBlank { "未知 IP" },
            location = location.ifBlank { "地区未知" },
        )
    }
}
