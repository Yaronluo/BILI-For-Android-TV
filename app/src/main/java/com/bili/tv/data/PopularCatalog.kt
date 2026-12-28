package com.bili.tv.data

import com.bili.tv.model.VideoItem

enum class PopularSection(val title: String) {
    All("综合热门"), Weekly("每周必看"), Precious("入站必刷"), Ranking("排行榜"),
}

data class PopularSeries(val number: Int, val name: String)
data class PopularRankingCategory(val title: String, val rid: Int = 0, val seasonType: Int = 0)
data class PopularPage(
    val videos: List<VideoItem>,
    val hasMore: Boolean = false,
    val note: String = "",
    val label: String = "",
)

/** PGC ranks use their own official endpoint, never a filtered archive rank. */
val popularRankingCategories = listOf(
    PopularRankingCategory("全站"),
    PopularRankingCategory("番剧", seasonType = 1),
    PopularRankingCategory("国创", seasonType = 4),
    PopularRankingCategory("纪录片", seasonType = 3),
    PopularRankingCategory("电影", seasonType = 2),
    PopularRankingCategory("电视剧", seasonType = 5),
    PopularRankingCategory("综艺", seasonType = 7),
    PopularRankingCategory("动画", 1005), PopularRankingCategory("游戏", 1008),
    PopularRankingCategory("鬼畜", 1007), PopularRankingCategory("音乐", 1003),
    PopularRankingCategory("舞蹈", 1004), PopularRankingCategory("影视", 1001),
    PopularRankingCategory("娱乐", 1002), PopularRankingCategory("知识", 1010),
    PopularRankingCategory("科技数码", 1012), PopularRankingCategory("美食", 1020),
    PopularRankingCategory("汽车", 1013), PopularRankingCategory("时尚美妆", 1014),
    PopularRankingCategory("体育运动", 1018), PopularRankingCategory("动物", 1024),
)
