package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DashboardSeasonMetadataTest {
    @Test fun seasonArtworkStaysSeparateFromEpisodeArtworkAndMatchesCurrentSeason() {
        val source = VideoItem("ss1", "", "", "", "", "番剧", "", 0, 0, "", seasonId = 1)
        val result = JSONObject("""{"season_id":1,"episodes":[{"id":10,"cover":"https://example.com/episode.jpg"}],
            "seasons":[{"season_id":2,"horizontal_cover_169":"https://example.com/other.jpg"},
            {"season_id":1,"horizontal_cover_169":"http://example.com/season.jpg"}]}""")
        val detail = BiliApiClient.pgcDetailFromResult(source, result)
        assertEquals("https://example.com/episode.jpg", detail.landscapeCoverUrl)
        assertEquals("https://example.com/season.jpg", detail.seasonLandscapeCoverUrl)
        result.getJSONArray("seasons").remove(1)
        assertEquals("", BiliApiClient.pgcDetailFromResult(source, result).seasonLandscapeCoverUrl)
        assertEquals("https://example.com/known.jpg", BiliApiClient.pgcDetailFromResult(
            source.copy(seasonLandscapeCoverUrl = "https://example.com/known.jpg"), result).seasonLandscapeCoverUrl)
    }

    @Test fun rankingArtworkIsWholeSeasonAndNeverUsesEpisodeFallback() {
        val page = BiliApiClient.decodePopularCatalog("""{"code":0,"data":{"list":[
            {"season_id":1,"title":"宣传封面","ss_horizontal_cover":"https://example.com/season.jpg",
             "new_ep":{"cover":"https://example.com/episode.jpg"}},
            {"season_id":2,"title":"只有单集","big_cover":"https://example.com/banner.jpg",
             "bkg_cover":"https://example.com/background.jpg","new_ep":{"cover":"https://example.com/episode.jpg"}}
        ]}}""", PopularSection.Ranking, 1)
        assertEquals("https://example.com/season.jpg", page.videos[0].seasonLandscapeCoverUrl)
        assertEquals("", page.videos[1].seasonLandscapeCoverUrl)
        assertEquals("https://example.com/episode.jpg", page.videos[1].landscapeCoverUrl)
    }

    @Test fun officialSeasonDetailProvidesBannerMetadataWithoutUsingVipBadgeAsDescription() {
        val source = VideoItem("ss1", "旧标题", "", "", "", "番剧", "", 0, 0, "", seasonId = 1)
        val detail = BiliApiClient.pgcDetailFromResult(source, JSONObject("""
            {"season_id":1,"type":1,"title":"音乐番剧","evaluate":"乐队少女的故事",
             "rating":{"score":9.2},"publish":{"pub_time_show":"2026年7月"},"series":{"series_id":42},
             "styles":["音乐",{"name":"青春"}],"ep_size":12,"index_show":"全12话","episodes":[]}
        """))
        assertEquals("音乐番剧", detail.title)
        assertEquals("乐队少女的故事", detail.description)
        assertEquals("9.2", detail.rating)
        assertEquals("2026年7月", detail.publishedText)
        assertEquals(listOf("音乐", "青春"), detail.genreTags)
        assertEquals(12, detail.episodeCount)
        assertEquals("全12话", detail.seasonEpisodeText)
        assertEquals(42L, detail.pgcSeriesId)
    }
}
