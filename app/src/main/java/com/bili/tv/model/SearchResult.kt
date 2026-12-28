package com.bili.tv.model

data class SearchUserItem(
    val mid: Long,
    val name: String,
    val avatarUrl: String,
    val signature: String,
    val fans: Long,
    val videos: Int,
)

data class SearchMediaItem(
    val video: VideoItem,
    val typeLabel: String,
    val areas: String,
    val styles: String,
    val releaseText: String,
    val episodeCount: Int,
    val cast: String,
    val score: Double,
    val scoreUserCount: Long,
    val episodes: List<VideoItem>,
)

data class SearchOverview(
    val users: List<SearchUserItem> = emptyList(),
    val bangumi: List<SearchMediaItem> = emptyList(),
    val films: List<SearchMediaItem> = emptyList(),
    val usersError: String? = null,
    val bangumiError: String? = null,
    val filmsError: String? = null,
    val bangumiPage: Int = 1,
    val bangumiTotal: Int = 0,
    val bangumiHasMore: Boolean = false,
    val filmsPage: Int = 1,
    val filmsTotal: Int = 0,
    val filmsHasMore: Boolean = false,
)
