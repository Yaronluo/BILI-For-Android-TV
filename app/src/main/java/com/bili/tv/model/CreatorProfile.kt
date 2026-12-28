package com.bili.tv.model

data class CreatorProfile(
    val mid: Long,
    val name: String,
    val avatarUrl: String,
    val bannerUrl: String,
    val signature: String,
    val officialTitle: String,
    val level: Int,
    val vipLabel: String,
    val followingCount: Long,
    val followerCount: Long,
    val likeCount: Long,
    val videoCount: Int,
    val isFollowing: Boolean,
)

data class CreatorCollection(
    val id: Long,
    val title: String,
    val description: String,
    val coverUrl: String,
    val videoCount: Int,
    val kind: String,
)
