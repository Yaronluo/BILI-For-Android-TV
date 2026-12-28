package com.bili.tv.data

import com.bili.tv.model.FavoriteResource
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritePaginationTest {
    @Test fun officialFolderCoverIsPreservedSeparatelyFromVideoCovers() = runBlocking {
        val page = BiliApiClient.decodeFavoriteFolderListPage("""{"code":0,"data":{"list":[
            {"id":1,"title":"收藏","media_count":1,"cover":"http://example.com/folder.jpg"}]}}""", 1, 20)
        assertEquals("https://example.com/folder.jpg", page.items.single().coverUrl)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"cover":"http://example.com/custom.jpg"}}"""))
            server.start()
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                assertEquals("https://example.com/custom.jpg", BiliApiClient.favoriteFolderCover("fixture", 1))
                assertEquals("/x/v3/fav/folder/info?media_id=1", server.takeRequest().path)
            } finally { BiliApiClient.apiBaseOverride = previous }
        }
    }

    @Test
    fun `empty favorite folder accepts a null medias payload`() {
        val page = BiliApiClient.decodeFavoriteFolderPage(
            """{"code":0,"data":{"info":{"media_count":0},"medias":null,"has_more":false}}""",
        )

        assertTrue(page.items.isEmpty())
        assertEquals(0, page.total)
        assertFalse(page.hasMore)
    }

    @Test
    fun `favorite folder list follows server pages instead of stopping at first response`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody(folderPage(1, true, 1)))
            server.enqueue(MockResponse().setResponseCode(200).setBody(folderPage(2, false, 2)))
            server.start()

            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val folders = BiliApiClient.favoriteFolders(
                    cookie = "SESSDATA=test",
                    mid = 42L,
                )

                assertEquals(listOf(1L, 2L), folders.map { it.id })
                assertEquals("1", server.takeRequest().requestUrl?.queryParameter("pn"))
                assertEquals("2", server.takeRequest().requestUrl?.queryParameter("pn"))
                assertEquals(2, server.requestCount)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    @Test
    fun `favorite resource page reconciles a short final page from the authoritative ids`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":{"info":{"media_count":2},"medias":[{"id":101,"type":2,"bvid":"BVfirst","title":"第一条"}],"has_more":false}}""",
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":[{"id":101,"type":2,"bvid":"BVfirst"},{"id":202,"type":2,"bvid":"BVsecond"}]}""",
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":[{"id":202,"type":2,"bvid":"BVsecond","title":"补齐的第二条"}]}""",
                ),
            )
            server.start()

            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val page = BiliApiClient.favoriteFolderPage(
                    cookie = "SESSDATA=test",
                    folderId = 7L,
                )

                assertEquals(2, page.items.size)
                assertEquals(listOf("media:101", "media:202"), page.items.map(FavoriteResource::key))
                assertEquals("补齐的第二条", page.items[1].title)
                assertEquals("/x/v3/fav/resource/list", server.takeRequest().requestUrl?.encodedPath)
                assertEquals("/x/v3/fav/resource/ids", server.takeRequest().requestUrl?.encodedPath)
                val infosRequest = server.takeRequest().requestUrl
                assertEquals("/x/v3/fav/resource/infos", infosRequest?.encodedPath)
                assertEquals("202:2", infosRequest?.queryParameter("resources"))
                assertEquals(3, server.requestCount)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    @Test
    fun `favorite resource page uses folder count when detail endpoint omits its total`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":{"medias":[{"id":101,"type":2,"bvid":"BVfirst","title":"第一条"}],"has_more":false}}""",
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":[{"id":101,"type":2,"bvid":"BVfirst"},{"id":202,"type":2,"bvid":"BVsecond"}]}""",
                ),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":[{"id":202,"type":2,"bvid":"BVsecond","title":"补齐的第二条"}]}""",
                ),
            )
            server.start()

            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val page = BiliApiClient.favoriteFolderPage(
                    cookie = "SESSDATA=test",
                    folderId = 7L,
                    knownTotal = 80,
                )

                assertEquals(80, page.total)
                assertFalse("详情总数异常时应一次性按权威索引补齐，而不是继续猜分页", page.hasMore)
                assertEquals(2, page.items.size)
                assertEquals("补齐的第二条", page.items[1].title)
                assertEquals(3, server.requestCount)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    @Test
    fun `favorite resource page uses requested size when server reports an oversized page size`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":{"pn":1,"ps":100,"info":{"media_count":80},"medias":[{"id":101,"type":2,"bvid":"BVfirst","title":"第一条"}],"has_more":false}}""",
                ),
            )
            server.start()

            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val page = BiliApiClient.favoriteFolderPage(
                    cookie = "SESSDATA=test",
                    folderId = 7L,
                    pageSize = 20,
                    knownTotal = 80,
                )

                assertTrue("服务端 ps 异常偏大时，第一页仍必须继续加载", page.hasMore)
                assertEquals(1, server.requestCount)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    @Test
    fun `favorite folder decoder accepts count used by the current endpoint`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":{"pn":1,"ps":50,"count":2,"has_more":false,"list":[{"id":1,"title":"收藏夹1","media_count":80},{"id":2,"title":"收藏夹2","media_count":3}]}}""",
                ),
            )
            server.start()

            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val page = BiliApiClient.favoriteFoldersPage("SESSDATA=test", 42L)

                assertEquals(2, page.total)
                assertEquals(listOf(1L, 2L), page.items.map { it.id })
                assertFalse("收藏夹接口使用 count 字段时仍应正确解析分页结束状态", page.hasMore)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    @Test
    fun `malformed favorite folder response fails instead of becoming a valid empty list`() {
        val error = assertThrows(BiliApiException::class.java) {
            BiliApiClient.decodeFavoriteFolderListPage("""{"code":0}""")
        }

        assertEquals("收藏夹接口返回数据异常，请稍后重试", error.message)
    }

    @Test
    fun `nonzero folder count with an empty first page fails instead of hiding folders`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"code":0,"data":{"pn":1,"ps":50,"count":6,"has_more":false,"list":[]}}""",
                ),
            )
            server.start()

            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val error = assertThrows(BiliApiException::class.java) {
                    runBlocking { BiliApiClient.favoriteFolders("SESSDATA=test", 42L) }
                }

                assertEquals("收藏夹接口返回内容不完整，请稍后重试", error.message)
            } finally {
                BiliApiClient.apiBaseOverride = previous
            }
        }
    }

    private fun folderPage(page: Int, hasMore: Boolean, id: Int): String =
        """{"code":0,"data":{"pn":$page,"ps":50,"total":2,"has_more":$hasMore,"list":[{"id":$id,"title":"收藏夹$id","media_count":80}]}}"""
}
