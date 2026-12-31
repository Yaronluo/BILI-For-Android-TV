package com.bili.tv.diagnostics

import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoPage

/** Only counts and pagination state, never titles, account objects or cursor contents. */
internal fun diagnosticResultFields(result: Any?): Map<String, Any?> = when (result) {
    is Collection<*> -> mapOf("items" to result.size)
    is Map<*, *> -> mapOf("items" to result.size)
    is VideoPage -> mapOf("items" to result.items.size, "hasMore" to result.hasMore)
    is BiliApiClient.LiveRoomPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "hasMore" to result.hasMore)
    is BiliApiClient.DynamicFeedPage -> mapOf("items" to result.items.size, "hasMore" to result.hasMore)
    is BiliApiClient.SearchVideoPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.SearchMediaPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.FavoriteFolderListPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.FavoriteResourcePage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.FollowedCreatorsPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.CreatorVideosPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.CreatorCollectionVideosPage -> mapOf("items" to result.items.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.PgcIndexResultPage -> mapOf("items" to result.videos.size, "pageNum" to result.page, "total" to result.total, "hasMore" to result.hasMore)
    is BiliApiClient.PgcTabPage -> mapOf("items" to result.modules.sumOf { it.videos.size }, "sections" to result.modules.size, "hasMore" to result.hasMore)
    else -> emptyMap()
}
