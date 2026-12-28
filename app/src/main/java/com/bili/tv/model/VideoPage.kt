package com.bili.tv.model

data class VideoPage(
    val items: List<VideoItem>,
    val nextCursor: String = "",
    val hasMore: Boolean = items.isNotEmpty(),
)
