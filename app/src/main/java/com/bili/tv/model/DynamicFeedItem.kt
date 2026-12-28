package com.bili.tv.model

data class DynamicFeedItem(
    val id: String,
    val typeLabel: String,
    val title: String,
    val description: String,
    val coverUrls: List<String>,
    val authorId: Long,
    val authorName: String,
    val authorAvatarUrl: String,
    val publishedText: String,
    val statsText: String,
    val targetUrl: String,
    val playableVideo: VideoItem? = null,
) {
    val coverUrl: String
        get() = coverUrls.firstOrNull().orEmpty()
}
