package com.bili.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class BiliAuthCookieTest {
    @Test
    fun guestCookiesAreNotTreatedAsLoggedIn() {
        assertFalse(hasBiliLoginSession("buvid3=guest; b_nut=123; sid=visitor"))
    }

    @Test
    fun sessdataCookieIsTreatedAsLoggedIn() {
        assertTrue(hasBiliLoginSession("buvid3=guest; SESSDATA=account-session; bili_jct=csrf"))
    }

    @Test
    fun emptySessdataCookieIsNotTreatedAsLoggedIn() {
        assertFalse(hasBiliLoginSession("SESSDATA=; bili_jct=csrf"))
    }

    @Test
    fun responseAndCallbackCookiesAreMergedForQrLogin() {
        assertEquals(
            "buvid3=guest; sid=new; SESSDATA=account-session; bili_jct=csrf",
            BiliApiClient.mergeCookies(
                existing = "buvid3=guest; sid=old",
                incoming = "SESSDATA=account-session; bili_jct=csrf; sid=new",
            ),
        )
    }

    @Test
    fun loginCookiesAreReadFromQrCallbackUrl() {
        assertEquals(
            "SESSDATA=account%2Csession; bili_jct=csrf; DedeUserID=42",
            BiliApiClient.cookiesFromCallbackUrl(
                "https://passport.bilibili.com/login?" +
                    "SESSDATA=account%2Csession&bili_jct=csrf&DedeUserID=42&ignored=value",
            ),
        )
    }

    @Test
    fun rawSessdataCommaIsEncodedForCookieRequests() {
        assertEquals(
            "SESSDATA=account%2Csession; bili_jct=csrf",
            BiliApiClient.normalizeCookieForRequest(
                "SESSDATA=account,session; bili_jct=csrf",
            ),
        )
        assertEquals(
            "SESSDATA=account%2Csession; bili_jct=csrf",
            BiliApiClient.cookiesFromCallbackUrl(
                "https://passport.bilibili.com/login?" +
                    "SESSDATA=account,session&bili_jct=csrf",
            ),
        )
    }

    @Test
    fun anonymousNavResponseStillProvidesWbiKey() {
        val root = JSONObject()
            .put("code", -101)
            .put("message", "账号未登录")
            .put(
                "data",
                JSONObject().put(
                    "wbi_img",
                    JSONObject()
                        .put("img_url", "https://i0.hdslb.com/bfs/wbi/${"a".repeat(32)}.png")
                        .put("sub_url", "https://i0.hdslb.com/bfs/wbi/${"b".repeat(32)}.png"),
                ),
            )

        assertEquals(32, BiliApiClient.wbiMixinKey(root).length)
    }
}
