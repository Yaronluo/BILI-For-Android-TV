package com.bili.tv.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.bili.tv.model.VideoItem

internal enum class AccountDataKind { Favorites, Bangumi, Drama, Later, Creators }

// Transient notifications only. The requesting session must still match before applying them.
internal class AccountDataChange(val cookie: String, val kind: AccountDataKind,
    val video: VideoItem? = null, val included: Boolean? = null)
internal object AccountDataChanges {
    private val mutableChanges = MutableSharedFlow<AccountDataChange>(extraBufferCapacity = 64)
    val changes = mutableChanges.asSharedFlow()
    fun changed(cookie: String, kind: AccountDataKind, video: VideoItem? = null, included: Boolean? = null) {
        mutableChanges.tryEmit(AccountDataChange(cookie, kind, video, included))
    }
}
