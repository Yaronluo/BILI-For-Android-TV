package com.bili.tv.model

/**
 * One entry returned by a Bilibili favorite folder. A folder's media count includes more than
 * playable archives, so unsupported and invalid entries stay in the list instead of disappearing
 * during JSON decoding.
 */
data class FavoriteResource(
    val key: String,
    val title: String,
    val coverUrl: String,
    val kind: Kind,
    val status: Status,
    val statusText: String,
    val video: VideoItem? = null,
) {
    enum class Kind(val label: String) {
        VIDEO("视频"),
        AUDIO("音频"),
        COLLECTION("合集"),
        OTHER("内容"),
    }

    enum class Status {
        PLAYABLE,
        INVALID,
        UNSUPPORTED,
    }

    val isPlayable: Boolean
        get() = status == Status.PLAYABLE && video != null
}
