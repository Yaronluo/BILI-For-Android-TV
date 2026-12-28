package com.bili.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchVideoPageDecodeTest {
    @Test
    fun `pagination metadata keeps loading when a page contains fewer usable videos`() {
        val page = BiliApiClient.decodeSearchVideoPage(
            body = response(
                page = 2,
                pageSize = 20,
                total = 85,
                totalPages = 5,
                results = """[{"bvid":"BV1page2","title":"第二页"}]""",
            ),
            requestedPage = 2,
        )

        assertEquals(1, page.items.size)
        assertEquals(2, page.page)
        assertEquals(85, page.total)
        assertEquals(5, page.totalPages)
        assertTrue(page.hasMore)
    }

    @Test
    fun `reported final page stops loading even when it is full`() {
        val page = BiliApiClient.decodeSearchVideoPage(
            body = response(
                page = 5,
                pageSize = 1,
                total = 5,
                totalPages = 5,
                results = """[{"bvid":"BV1final","title":"最后一页"}]""",
            ),
            requestedPage = 5,
            requestedPageSize = 1,
        )

        assertFalse(page.hasMore)
    }

    @Test
    fun `legacy response without metadata falls back to page size`() {
        val page = BiliApiClient.decodeSearchVideoPage(
            body = """{"code":0,"data":{"result":[{"bvid":"BV1only","title":"一条"}]}}""",
            requestedPage = 1,
            requestedPageSize = 20,
        )

        assertFalse(page.hasMore)
    }

    private fun response(
        page: Int,
        pageSize: Int,
        total: Int,
        totalPages: Int,
        results: String,
    ): String =
        """{"code":0,"data":{"page":$page,"pagesize":$pageSize,"numResults":$total,"numPages":$totalPages,"result":$results}}"""
}
