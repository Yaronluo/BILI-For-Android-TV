package com.bili.tv.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class AccountIdentityPublicationTest {
    @Test fun identityIsAvailableBeforeAncillaryStatisticsRequests() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"isLogin":true,"mid":42,"uname":"用户","face":"http://example.com/avatar.jpg"}}"""))
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"following":2,"follower":3}}"""))
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"opus":4}}"""))
            server.start()
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            var published = false
            try {
                val info = BiliApiClient.account("fixture") {
                    assertEquals(1, server.requestCount)
                    assertEquals("https://example.com/avatar.jpg", it.avatarUrl)
                    published = true
                }
                assertTrue(published)
                assertEquals(2, info!!.following)
                assertEquals(4, info.dynamicCount)
            } finally { BiliApiClient.apiBaseOverride = previous }
        }
    }
}
