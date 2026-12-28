package com.bili.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BiliJsonDecoderTest {
    @Test
    fun recommendedDecodesArchiveFieldsAndFiltersNonVideos() {
        val body = """
            {
              "code": 0,
              "data": {
                "item": [
                  {
                    "goto": "av",
                    "bvid": "BV1TEST",
                    "aid": "123",
                    "cid": 456,
                    "title": "A &amp; B",
                    "desc": "description",
                    "duration": "125",
                    "tname": "科技",
                    "pic": "//i0.hdslb.com/test.jpg",
                    "owner": {"name": "UP主", "mid": "42", "face": "http://i0.hdslb.com/up.jpg"},
                    "stat": {"view": "12034", "danmaku": 56},
                    "pubdate": "1720000000"
                  },
                  {
                    "goto": "bangumi",
                    "bvid": "BVIGNORED",
                    "title": "ignored"
                  }
                ]
              }
            }
        """.trimIndent()

        val videos = BiliApiClient.decodeRecommended(body)

        assertEquals(1, videos.size)
        assertEquals("BV1TEST", videos.single().id)
        assertEquals("A & B", videos.single().title)
        assertEquals("UP主", videos.single().subtitle)
        assertEquals("02:05", videos.single().duration)
        assertEquals("https://i0.hdslb.com/test.jpg", videos.single().coverUrl)
        assertEquals(123L, videos.single().aid)
        assertEquals(456L, videos.single().cid)
        assertEquals(42L, videos.single().authorId)
        assertEquals("https://i0.hdslb.com/up.jpg", videos.single().authorAvatarUrl)
    }

    @Test
    fun popularDecodesLegacyFlatArchiveFields() {
        val body = """
            {
              "code": 0,
              "data": {
                "list": [
                  {
                    "bvid": "BV2TEST",
                    "aid": 321,
                    "title": "Popular",
                    "duration": 65,
                    "author": "Legacy UP",
                    "mid": "24",
                    "upic": "//i0.hdslb.com/legacy.jpg",
                    "play": "99",
                    "video_review": "7",
                    "created": "1710000000"
                  }
                ]
              }
            }
        """.trimIndent()

        val video = BiliApiClient.decodePopular(body).single()

        assertEquals("BV2TEST", video.id)
        assertEquals("Legacy UP", video.subtitle)
        assertEquals("01:05", video.duration)
        assertEquals(24L, video.authorId)
        assertEquals("https://i0.hdslb.com/legacy.jpg", video.authorAvatarUrl)
        assertEquals(1710000000L, video.publishedAt)
    }

    @Test
    fun apiErrorsRemainApiErrors() {
        val body = """{"code":-352,"message":"risk control"}"""

        val error = assertThrows(BiliApiException::class.java) {
            BiliApiClient.decodeRecommended(body)
        }

        assertEquals("risk control（-352）", error.message)
    }
}
