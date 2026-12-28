package com.bili.tv.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * 每账号独立保存的播放与弹幕默认偏好。
 *
 * 字段与旧版全局 `BiliSettings` 的播放/弹幕部分一一对应，不新增产品功能；
 * 默认值与程序默认值相同，profile 从未配置时读到的就是 [PlaybackPreferences] 默认值。
 */
data class PlaybackPreferences(
    val defaultQuality: DefaultQuality = DefaultQuality.HIGHEST,
    val defaultPlaybackSpeed: DefaultPlaybackSpeed = DefaultPlaybackSpeed.P1_0,
    val playbackEndBehavior: PlaybackEndBehavior = PlaybackEndBehavior.PLAY_NEXT,
    val audioTrackMode: AudioTrackMode = AudioTrackMode.COMPATIBLE,
    val skipOpeningEnding: Boolean = true,
    val subtitleDefaultEnabled: Boolean = false,
    val subtitleFontSize: SubtitleFontSize = SubtitleFontSize.NORMAL,
    val subtitleBackgroundEnabled: Boolean = false,
    val danmakuEnabled: Boolean = true,
    val danmakuSpecialEnabled: Boolean = true,
    val danmakuOpacity: Int = 75,
    val danmakuFontSize: DanmakuFontSize = DanmakuFontSize.NORMAL,
    val danmakuArea: Int = 100,
    val danmakuSpeed: DanmakuSpeed = DanmakuSpeed.STANDARD,
    val danmakuFilterScroll: Boolean = false,
    val danmakuFilterTop: Boolean = false,
    val danmakuFilterBottom: Boolean = false,
    val danmakuFilterColor: Boolean = false,
)

enum class SubtitleFontSize(val label: String, val textSp: Int) {
    SMALL("小", 20),
    NORMAL("标准", 24),
    LARGE("大", 30),
}

/**
 * 设备全局设置：缓存限制、启动页、页面入口、视频编码、启动账号选择器。
 * 这些字段反映电视硬件/设备本身，不随账号变化。
 */
data class DeviceSettings(
    val cacheLimit: CacheLimit = CacheLimit.TWO_HUNDRED_FIFTY_SIX_MB,
    val startupPage: StartupPage = StartupPage.HOME,
    val showHomeTab: Boolean = true,
    val showPgcBanners: Boolean = true,
    val videoCodec: VideoCodec = VideoCodec.AUTO,
    val selectAccountOnStartup: Boolean = false,
    val uiScale: TvUiScale = TvUiScale.AUTO,
)

/**
 * 播放偏好的稳定身份。只使用 B 站稳定正 [mid]；昵称、头像、Cookie 永不参与身份与 key。
 *
 * - [Account]：已登录且 mid > 0，storageId 为 `account:<mid>`。
 * - [Guest]：游客模式，独立且持久的 `guest`。
 * - [LegacyPending]：仅用于旧单 Cookie 迁移阶段 mid 尚未解析（mid == 0）的过渡身份，
 *   取得真实 mid 后经 [migratePendingPlaybackPreferences] 原子迁走并停止读取。
 */
sealed interface PlaybackProfile {
    val storageId: String

    data class Account(val mid: Long) : PlaybackProfile {
        init {
            require(mid > 0) { "account mid must be positive, was $mid" }
        }

        override val storageId: String = "account:$mid"
    }

    data object Guest : PlaybackProfile {
        override val storageId: String = "guest"
    }

    data object LegacyPending : PlaybackProfile {
        override val storageId: String = "legacy-pending"
    }
}

/**
 * 从认证状态解析当前播放偏好 profile：
 * - 游客 → [PlaybackProfile.Guest]；
 * - 已登录且 mid > 0 → [PlaybackProfile.Account]；
 * - 已登录但 mid == 0（旧单 Cookie 过渡）→ [PlaybackProfile.LegacyPending]；
 * - 无登录会话 → [PlaybackProfile.Guest]。
 */
internal fun resolvePlaybackProfile(
    currentMid: Long,
    isGuest: Boolean,
    isLoggedIn: Boolean,
): PlaybackProfile = when {
    isGuest -> PlaybackProfile.Guest
    isLoggedIn && currentMid > 0 -> PlaybackProfile.Account(currentMid)
    isLoggedIn -> PlaybackProfile.LegacyPending
    else -> PlaybackProfile.Guest
}

/** 播放偏好 DataStore schema 版本，置 1 后旧无前缀播放键永不再重复迁移。 */
internal const val PLAYBACK_SCHEMA_VERSION = 1

internal const val PLAYBACK_SCHEMA_KEY = "account_playback_preferences_schema"

/**
 * 动态 profile key 唯一入口：禁止在其他文件直接拼接 key。
 * 键名只由 profile storageId 与固定字段名组成。
 */
internal fun playbackPreferenceKey(profile: PlaybackProfile, field: String): String =
    "playback.${profile.storageId}.$field"

internal fun playbackInitializedKey(profile: PlaybackProfile): String =
    playbackPreferenceKey(profile, "initialized")

internal fun Preferences.isPlaybackInitialized(profile: PlaybackProfile): Boolean =
    this[booleanPreferencesKey(playbackInitializedKey(profile))] == true

internal fun MutablePreferences.markPlaybackInitialized(profile: PlaybackProfile) {
    this[booleanPreferencesKey(playbackInitializedKey(profile))] = true
}

/** 账号级字段清单及类型，供解码、编码、复制与清理复用。 */
internal enum class PlaybackFieldType { STRING, INT, BOOLEAN }

internal val PLAYBACK_FIELDS: List<Pair<String, PlaybackFieldType>> = listOf(
    "default_quality" to PlaybackFieldType.STRING,
    "default_playback_speed" to PlaybackFieldType.STRING,
    "playback_end_behavior" to PlaybackFieldType.STRING,
    "audio_track_mode" to PlaybackFieldType.STRING,
    "skip_opening_ending" to PlaybackFieldType.BOOLEAN,
    "subtitle_default_enabled" to PlaybackFieldType.BOOLEAN,
    "subtitle_font_size" to PlaybackFieldType.STRING,
    "subtitle_background_enabled" to PlaybackFieldType.BOOLEAN,
    "danmaku_enabled" to PlaybackFieldType.BOOLEAN,
    "danmaku_special_enabled" to PlaybackFieldType.BOOLEAN,
    "danmaku_opacity" to PlaybackFieldType.INT,
    "danmaku_font_size" to PlaybackFieldType.STRING,
    "danmaku_area" to PlaybackFieldType.INT,
    "danmaku_speed" to PlaybackFieldType.STRING,
    "danmaku_filter_scroll" to PlaybackFieldType.BOOLEAN,
    "danmaku_filter_top" to PlaybackFieldType.BOOLEAN,
    "danmaku_filter_bottom" to PlaybackFieldType.BOOLEAN,
    "danmaku_filter_color" to PlaybackFieldType.BOOLEAN,
)

private fun stringKey(profile: PlaybackProfile, field: String) =
    stringPreferencesKey(playbackPreferenceKey(profile, field))

private fun intKey(profile: PlaybackProfile, field: String) =
    intPreferencesKey(playbackPreferenceKey(profile, field))

private fun booleanKey(profile: PlaybackProfile, field: String) =
    booleanPreferencesKey(playbackPreferenceKey(profile, field))

/** 解码某 profile 的完整偏好快照；缺失字段回退程序默认值，非法枚举只回退当前字段。 */
internal fun Preferences.toPlaybackPreferences(profile: PlaybackProfile): PlaybackPreferences =
    PlaybackPreferences(
        defaultQuality = enumValue(stringKey(profile, "default_quality"), DefaultQuality.HIGHEST),
        defaultPlaybackSpeed = enumValue(
            stringKey(profile, "default_playback_speed"),
            DefaultPlaybackSpeed.P1_0,
        ),
        playbackEndBehavior = enumValue(
            stringKey(profile, "playback_end_behavior"),
            PlaybackEndBehavior.PLAY_NEXT,
        ),
        audioTrackMode = enumValue(stringKey(profile, "audio_track_mode"), AudioTrackMode.COMPATIBLE),
        skipOpeningEnding = this[booleanKey(profile, "skip_opening_ending")] ?: true,
        subtitleDefaultEnabled = this[booleanKey(profile, "subtitle_default_enabled")] ?: false,
        subtitleFontSize = enumValue(stringKey(profile, "subtitle_font_size"), SubtitleFontSize.NORMAL),
        subtitleBackgroundEnabled = this[booleanKey(profile, "subtitle_background_enabled")] ?: false,
        danmakuEnabled = this[booleanKey(profile, "danmaku_enabled")] ?: true,
        danmakuSpecialEnabled = this[booleanKey(profile, "danmaku_special_enabled")] ?: true,
        danmakuOpacity = (this[intKey(profile, "danmaku_opacity")] ?: 75).coerceIn(10, 100),
        danmakuFontSize = enumValue(stringKey(profile, "danmaku_font_size"), DanmakuFontSize.NORMAL),
        danmakuArea = (this[intKey(profile, "danmaku_area")] ?: 100).coerceIn(10, 100),
        danmakuSpeed = enumValue(stringKey(profile, "danmaku_speed"), DanmakuSpeed.STANDARD),
        danmakuFilterScroll = this[booleanKey(profile, "danmaku_filter_scroll")] ?: false,
        danmakuFilterTop = this[booleanKey(profile, "danmaku_filter_top")] ?: false,
        danmakuFilterBottom = this[booleanKey(profile, "danmaku_filter_bottom")] ?: false,
        danmakuFilterColor = this[booleanKey(profile, "danmaku_filter_color")] ?: false,
    )

/** 原子写入某 profile 的完整偏好快照并标记已初始化，一次性覆盖全部账号级字段。 */
internal fun MutablePreferences.writePlaybackPreferences(
    profile: PlaybackProfile,
    preferences: PlaybackPreferences,
) {
    this[stringKey(profile, "default_quality")] = preferences.defaultQuality.name
    this[stringKey(profile, "default_playback_speed")] = preferences.defaultPlaybackSpeed.name
    this[stringKey(profile, "playback_end_behavior")] = preferences.playbackEndBehavior.name
    this[stringKey(profile, "audio_track_mode")] = preferences.audioTrackMode.name
    this[booleanKey(profile, "skip_opening_ending")] = preferences.skipOpeningEnding
    this[booleanKey(profile, "subtitle_default_enabled")] = preferences.subtitleDefaultEnabled
    this[stringKey(profile, "subtitle_font_size")] = preferences.subtitleFontSize.name
    this[booleanKey(profile, "subtitle_background_enabled")] = preferences.subtitleBackgroundEnabled
    this[booleanKey(profile, "danmaku_enabled")] = preferences.danmakuEnabled
    this[booleanKey(profile, "danmaku_special_enabled")] = preferences.danmakuSpecialEnabled
    this[intKey(profile, "danmaku_opacity")] = preferences.danmakuOpacity.coerceIn(10, 100)
    this[stringKey(profile, "danmaku_font_size")] = preferences.danmakuFontSize.name
    this[intKey(profile, "danmaku_area")] = preferences.danmakuArea.coerceIn(10, 100)
    this[stringKey(profile, "danmaku_speed")] = preferences.danmakuSpeed.name
    this[booleanKey(profile, "danmaku_filter_scroll")] = preferences.danmakuFilterScroll
    this[booleanKey(profile, "danmaku_filter_top")] = preferences.danmakuFilterTop
    this[booleanKey(profile, "danmaku_filter_bottom")] = preferences.danmakuFilterBottom
    this[booleanKey(profile, "danmaku_filter_color")] = preferences.danmakuFilterColor
    markPlaybackInitialized(profile)
}

/**
 * 旧版无前缀播放键一次性迁移（在同一个 DataStore edit 中完成复制与 schema 标记）：
 * - schema 已是 [PLAYBACK_SCHEMA_VERSION] 时完全不动任何 profile；
 * - 只复制给升级时的活动 [activeProfile]；
 * - 活动 profile 已初始化（用户改过值）时绝不覆盖；
 * - 设备全局键不受影响；旧无前缀键保留供降级兼容，新代码不再写入。
 */
internal fun MutablePreferences.migrateLegacyPlaybackPreferences(activeProfile: PlaybackProfile) {
    if ((this[intPreferencesKey(PLAYBACK_SCHEMA_KEY)] ?: 0) >= PLAYBACK_SCHEMA_VERSION) return
    if (!isPlaybackInitialized(activeProfile)) {
        PLAYBACK_FIELDS.forEach { (field, type) ->
            copyLegacyPlaybackValue(activeProfile, field, type)
        }
        markPlaybackInitialized(activeProfile)
    }
    this[intPreferencesKey(PLAYBACK_SCHEMA_KEY)] = PLAYBACK_SCHEMA_VERSION
}

/**
 * 把 [PlaybackProfile.LegacyPending] 的偏好原子迁移到真实账号 [accountMid]：
 * - pending 无值 → 无操作（幂等）；
 * - 真实账号已初始化 → 不得被 pending 覆盖，只清除 pending；
 * - 成功后移除 pending 的全部值与初始化标记，不再读取过渡 profile。
 */
internal fun MutablePreferences.migratePendingPlaybackPreferences(accountMid: Long) {
    require(accountMid > 0) { "pending migration requires a positive mid, was $accountMid" }
    val pending = PlaybackProfile.LegacyPending
    val target = PlaybackProfile.Account(accountMid)
    if (!isPlaybackInitialized(pending)) return
    if (!isPlaybackInitialized(target)) {
        PLAYBACK_FIELDS.forEach { (field, type) ->
            copyPlaybackValue(pending, target, field, type)
        }
        markPlaybackInitialized(target)
    }
    removePlaybackProfile(pending)
}

internal fun MutablePreferences.removePlaybackProfile(profile: PlaybackProfile) {
    PLAYBACK_FIELDS.forEach { (field, type) ->
        when (type) {
            PlaybackFieldType.STRING -> remove(stringPreferencesKey(playbackPreferenceKey(profile, field)))
            PlaybackFieldType.INT -> remove(intPreferencesKey(playbackPreferenceKey(profile, field)))
            PlaybackFieldType.BOOLEAN -> remove(booleanPreferencesKey(playbackPreferenceKey(profile, field)))
        }
    }
    remove(booleanPreferencesKey(playbackInitializedKey(profile)))
}

/** 从无前缀旧键复制一个播放字段到目标 profile。 */
private fun MutablePreferences.copyLegacyPlaybackValue(
    target: PlaybackProfile,
    field: String,
    type: PlaybackFieldType,
) {
    when (type) {
        PlaybackFieldType.STRING -> {
            val sourceKey = stringPreferencesKey(field)
            val value = this[sourceKey] ?: return
            this[stringKey(target, field)] = value
        }
        PlaybackFieldType.INT -> {
            val sourceKey = intPreferencesKey(field)
            val value = this[sourceKey] ?: return
            this[intKey(target, field)] = value
        }
        PlaybackFieldType.BOOLEAN -> {
            val sourceKey = booleanPreferencesKey(field)
            val value = this[sourceKey] ?: return
            this[booleanKey(target, field)] = value
        }
    }
}

/** 把一个 profile 的播放字段复制到另一个 profile（源键缺失则跳过该字段）。 */
private fun MutablePreferences.copyPlaybackValue(
    from: PlaybackProfile,
    to: PlaybackProfile,
    field: String,
    type: PlaybackFieldType,
) {
    when (type) {
        PlaybackFieldType.STRING -> {
            val sourceKey = stringPreferencesKey(playbackPreferenceKey(from, field))
            val value = this[sourceKey] ?: return
            this[stringPreferencesKey(playbackPreferenceKey(to, field))] = value
        }
        PlaybackFieldType.INT -> {
            val sourceKey = intPreferencesKey(playbackPreferenceKey(from, field))
            val value = this[sourceKey] ?: return
            this[intPreferencesKey(playbackPreferenceKey(to, field))] = value
        }
        PlaybackFieldType.BOOLEAN -> {
            val sourceKey = booleanPreferencesKey(playbackPreferenceKey(from, field))
            val value = this[sourceKey] ?: return
            this[booleanPreferencesKey(playbackPreferenceKey(to, field))] = value
        }
    }
}
