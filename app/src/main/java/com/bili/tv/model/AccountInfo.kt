package com.bili.tv.model

data class AccountInfo(
    val mid: Long,
    val name: String,
    val avatarUrl: String,
    val level: Int,
    val vipLabel: String,
    val coins: Double,
    val dynamicCount: Int,
    val following: Int,
    val followers: Int,
)

data class FavoriteFolder(
    val id: Long,
    val title: String,
    val mediaCount: Int,
    val coverUrl: String = "",
) : java.io.Serializable

data class FollowedCreator(
    val mid: Long,
    val name: String,
    val avatarUrl: String,
    val signature: String = "",
) : java.io.Serializable

data class QrLoginInfo(
    val url: String,
    val key: String,
)

sealed interface QrPollResult {
    data object Waiting : QrPollResult
    data object Scanned : QrPollResult
    data object Expired : QrPollResult
    data class Success(val cookie: String) : QrPollResult
}
