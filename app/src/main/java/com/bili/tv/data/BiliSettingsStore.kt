package com.bili.tv.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class BiliSettings(
    val cacheLimit: CacheLimit = CacheLimit.TWO_HUNDRED_FIFTY_SIX_MB,
    val startupPage: StartupPage = StartupPage.HOME,
    val showHomeTab: Boolean = true,
    val showPgcBanners: Boolean = true,
    val defaultQuality: DefaultQuality = DefaultQuality.HIGHEST,
    val defaultPlaybackSpeed: DefaultPlaybackSpeed = DefaultPlaybackSpeed.P1_0,
    val playbackEndBehavior: PlaybackEndBehavior = PlaybackEndBehavior.PLAY_NEXT,
    val videoCodec: VideoCodec = VideoCodec.AUTO,
    val audioTrackMode: AudioTrackMode = AudioTrackMode.COMPATIBLE,
    val skipOpeningEnding: Boolean = true,
    val subtitleDefaultEnabled: Boolean = false,
    val subtitleFontSize: SubtitleFontSize = SubtitleFontSize.NORMAL,
    val subtitleBackgroundEnabled: Boolean = false,
    val danmakuEnabled: Boolean = true,
    val danmakuSpecialEnabled: Boolean = true,
    val selectAccountOnStartup: Boolean = false,
    val uiScale: TvUiScale = TvUiScale.AUTO,
    val danmakuOpacity: Int = 75,
    val danmakuFontSize: DanmakuFontSize = DanmakuFontSize.NORMAL,
    val danmakuArea: Int = 100,
    val danmakuSpeed: DanmakuSpeed = DanmakuSpeed.STANDARD,
    val danmakuFilterScroll: Boolean = false,
    val danmakuFilterTop: Boolean = false,
    val danmakuFilterBottom: Boolean = false,
    val danmakuFilterColor: Boolean = false,
)

enum class CacheLimit(val label: String, val maxBytes: Long) {
    ONE_HUNDRED_TWENTY_EIGHT_MB("128 MB", 128L * 1024L * 1024L),
    TWO_HUNDRED_FIFTY_SIX_MB("256 MB", 256L * 1024L * 1024L),
    FIVE_HUNDRED_TWELVE_MB("512 MB", 512L * 1024L * 1024L),
    ONE_GB("1 GB", 1024L * 1024L * 1024L),
    // 保留以兼容读取旧配置（2 GB），不在设置页展示。
    TWO_GB("2 GB", 2L * 1024L * 1024L * 1024L),
}

enum class TvUiScale(val label: String, val multiplier: Float) {
    SMALL("较小", 0.9f),
    AUTO("自动（推荐）", 1f),
    LARGE("较大", 1.1f),
    EXTRA_LARGE("特大", 1.2f),
}

enum class StartupPage(val label: String) {
    HOME("首页"),
    LIVE("直播"),
    SEARCH("搜索"),
    DYNAMIC("动态"),
    MINE("我的"),
}

enum class DefaultQuality(val label: String, val qualityId: Int) {
    HIGHEST("自动（最高可用）", 127),
    P8K("8K 超高清", 127),
    DOLBY_VISION("杜比视界", 126),
    HDR("HDR 真彩", 125),
    P4K("4K 超清", 120),
    P1080_60("1080P 60帧", 116),
    P1080_HIGH_BITRATE("1080P 高码率", 112),
    P1080("1080P 高清", 80),
    P720_60("720P 60帧", 74),
    P720("720P 高清", 64),
    P480("480P 清晰", 32),
    P360("360P 流畅", 16),
    P240("240P 极速", 6),
}

/**
 * 进入播放器时的默认倍速，严格限定为 B 站官方常规档位
 * （0.5x/0.75x/1.0x/1.25x/1.5x/2.0x），默认 1.0x；非法持久值回退 [P1_0]。
 */
enum class DefaultPlaybackSpeed(val label: String, val speed: Float) {
    P0_5("0.5x", 0.5f),
    P0_75("0.75x", 0.75f),
    P1_0("1.0x", 1.0f),
    P1_25("1.25x", 1.25f),
    P1_5("1.5x", 1.5f),
    P2_0("2.0x", 2.0f),
}

enum class PlaybackEndBehavior(val label: String) {
    PLAY_NEXT("播放下一个"),
    REPLAY("重新播放"),
    STOP("停止播放"),
}

enum class VideoCodec(val label: String) {
    AUTO("自动"),
    AVC("H.264 / AVC"),
    HEVC("H.265 / HEVC"),
    AV1("AV1"),
}

enum class AudioTrackMode(val label: String) {
    COMPATIBLE("兼容优先"),
    AUTO("自动"),
    HIGH_QUALITY("高品质优先"),
}

enum class DanmakuFontSize(val label: String) {
    SMALL("小"),
    NORMAL("标准"),
    LARGE("大"),
}

/**
 * 全局默认弹幕速度。仅影响滚动弹幕（mode 1/2/3/6）的横向滚动时长；
 * 固定弹幕（mode 4/5）使用独立且稳定的生存时间，不受此枚举影响。
 */
enum class DanmakuSpeed(val label: String, val scrollDurationMs: Long) {
    SLOW("慢", 12_000L),
    STANDARD("标准", 9_000L),
    FAST("快", 6_000L),
}

private const val SETTINGS_DATASTORE_NAME = "bili_global_settings_datastore"
private const val LEGACY_PREFERENCES_NAME = "bili_global_settings"
private const val CACHE_LIMIT_KEY = "cache_limit"
private const val STARTUP_PAGE_KEY = "startup_page"
private const val SHOW_HOME_TAB_KEY = "show_home_tab"
private const val SHOW_PGC_BANNERS_KEY = "show_pgc_banners"
private const val DEFAULT_QUALITY_KEY = "default_quality"
private const val DEFAULT_PLAYBACK_SPEED_KEY = "default_playback_speed"
private const val SUBTITLE_DEFAULT_ENABLED_KEY = "subtitle_default_enabled"
private const val PLAYBACK_END_BEHAVIOR_KEY = "playback_end_behavior"
private const val VIDEO_CODEC_KEY = "video_codec"
private const val AUDIO_TRACK_MODE_KEY = "audio_track_mode"
private const val SKIP_OPENING_ENDING_KEY = "skip_opening_ending"
private const val DANMAKU_ENABLED_KEY = "danmaku_enabled"
private const val DANMAKU_SPECIAL_ENABLED_KEY = "danmaku_special_enabled"
private const val SELECT_ACCOUNT_ON_STARTUP_KEY = "select_account_on_startup"
private const val UI_SCALE_KEY = "ui_scale"
private const val DANMAKU_OPACITY_KEY = "danmaku_opacity"
private const val DANMAKU_FONT_SIZE_KEY = "danmaku_font_size"
private const val DANMAKU_AREA_KEY = "danmaku_area"
private const val DANMAKU_SPEED_KEY = "danmaku_speed"
private const val DANMAKU_FILTER_SCROLL_KEY = "danmaku_filter_scroll"
private const val DANMAKU_FILTER_TOP_KEY = "danmaku_filter_top"
private const val DANMAKU_FILTER_BOTTOM_KEY = "danmaku_filter_bottom"
private const val DANMAKU_FILTER_COLOR_KEY = "danmaku_filter_color"

private val cacheLimitPreference = stringPreferencesKey(CACHE_LIMIT_KEY)
private val startupPagePreference = stringPreferencesKey(STARTUP_PAGE_KEY)
private val showHomeTabPreference = booleanPreferencesKey(SHOW_HOME_TAB_KEY)
private val showPgcBannersPreference = booleanPreferencesKey(SHOW_PGC_BANNERS_KEY)
private val defaultQualityPreference = stringPreferencesKey(DEFAULT_QUALITY_KEY)
private val defaultPlaybackSpeedPreference = stringPreferencesKey(DEFAULT_PLAYBACK_SPEED_KEY)
private val subtitleDefaultEnabledPreference = booleanPreferencesKey(SUBTITLE_DEFAULT_ENABLED_KEY)
private val playbackEndBehaviorPreference = stringPreferencesKey(PLAYBACK_END_BEHAVIOR_KEY)
private val videoCodecPreference = stringPreferencesKey(VIDEO_CODEC_KEY)
private val audioTrackModePreference = stringPreferencesKey(AUDIO_TRACK_MODE_KEY)
private val skipOpeningEndingPreference = booleanPreferencesKey(SKIP_OPENING_ENDING_KEY)
private val danmakuEnabledPreference = booleanPreferencesKey(DANMAKU_ENABLED_KEY)
private val danmakuSpecialEnabledPreference = booleanPreferencesKey(DANMAKU_SPECIAL_ENABLED_KEY)
private val selectAccountOnStartupPreference = booleanPreferencesKey(SELECT_ACCOUNT_ON_STARTUP_KEY)
private val uiScalePreference = stringPreferencesKey(UI_SCALE_KEY)
private val danmakuOpacityPreference = intPreferencesKey(DANMAKU_OPACITY_KEY)
private val danmakuFontSizePreference = stringPreferencesKey(DANMAKU_FONT_SIZE_KEY)
private val danmakuAreaPreference = intPreferencesKey(DANMAKU_AREA_KEY)
private val danmakuSpeedPreference = stringPreferencesKey(DANMAKU_SPEED_KEY)
private val danmakuFilterScrollPreference = booleanPreferencesKey(DANMAKU_FILTER_SCROLL_KEY)
private val danmakuFilterTopPreference = booleanPreferencesKey(DANMAKU_FILTER_TOP_KEY)
private val danmakuFilterBottomPreference = booleanPreferencesKey(DANMAKU_FILTER_BOTTOM_KEY)
private val danmakuFilterColorPreference = booleanPreferencesKey(DANMAKU_FILTER_COLOR_KEY)
private val legacyMigrationCompletePreference = booleanPreferencesKey("legacy_settings_migrated")

private val Context.biliSettingsDataStore by preferencesDataStore(
    name = SETTINGS_DATASTORE_NAME,
    produceMigrations = { context -> listOf(LegacySettingsMigration(context)) },
)

class BiliSettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.biliSettingsDataStore
    private val safeData: Flow<Preferences> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                com.bili.tv.diagnostics.DiagnosticLogger.warning("storage", "settings_read_failed", mapOf("exception" to error.javaClass.simpleName, "fallback" to "defaults"))
                emit(emptyPreferences())
            } else throw error
        }

    val settings: Flow<BiliSettings> = safeData.map(Preferences::toBiliSettings)

    suspend fun read(): BiliSettings = settings.first()

    // ---- 设备全局设置：缓存限制 / 启动页 / 页面入口 / 视频编码 / 启动账号选择器 ----

    suspend fun readDeviceSettings(): DeviceSettings = safeData.first().toDeviceSettings()

    suspend fun writeDeviceSettings(settings: DeviceSettings) {
        com.bili.tv.diagnostics.DiagnosticTrace.operation("settings", "writeDeviceSettings") {
            dataStore.edit { preferences ->
                preferences[cacheLimitPreference] = settings.cacheLimit.name
                preferences[startupPagePreference] = settings.startupPage.name
                preferences[showHomeTabPreference] = settings.showHomeTab
                preferences[showPgcBannersPreference] = settings.showPgcBanners
                preferences[videoCodecPreference] = settings.videoCodec.name
                preferences[selectAccountOnStartupPreference] = settings.selectAccountOnStartup
                preferences[uiScalePreference] = settings.uiScale.name
            }
        }
    }

    // ---- 账号播放偏好：每次 edit 原子写完整 profile 快照 ----

    suspend fun readPlaybackPreferences(profile: PlaybackProfile): PlaybackPreferences =
        safeData.first().toPlaybackPreferences(profile)

    suspend fun writePlaybackPreferences(
        profile: PlaybackProfile,
        preferences: PlaybackPreferences,
    ) {
        com.bili.tv.diagnostics.DiagnosticTrace.operation("settings", "writePlaybackPreferences") {
            dataStore.edit { mutable -> mutable.writePlaybackPreferences(profile, preferences) }
        }
    }

    /** 旧无前缀播放键一次性迁移给当前活动 profile（幂等，不覆盖已初始化 profile）。 */
    suspend fun migrateLegacyPlaybackPreferences(activeProfile: PlaybackProfile) {
        com.bili.tv.diagnostics.DiagnosticTrace.operation("settings", "migrateLegacyPlaybackPreferences") {
            dataStore.edit { mutable -> mutable.migrateLegacyPlaybackPreferences(activeProfile) }
        }
    }

    /** legacy-pending 过渡偏好迁到真实 mid（幂等；真实账号已初始化时只清 pending）。 */
    suspend fun migratePendingPlaybackPreferences(accountMid: Long) {
        com.bili.tv.diagnostics.DiagnosticTrace.operation("settings", "migratePendingPlaybackPreferences") {
            dataStore.edit { mutable -> mutable.migratePendingPlaybackPreferences(accountMid) }
        }
    }

    fun cacheSizeBytes(): Long = appContext.cacheDir.totalSizeBytes()

    fun clearCache(): Long {
        val bytes = cacheSizeBytes()
        val at = System.nanoTime()
        val protectedDirs = setOf(CacheMaintenance.APP_UPDATES_DIR_NAME, "diagnostic-upload-active")
        appContext.cacheDir.listFiles().orEmpty()
            .filterNot { it.name in protectedDirs }
            .forEach(File::deleteRecursively)
        com.bili.tv.diagnostics.DiagnosticLogger.event("cache", "clear_completed", mapOf("beforeBytes" to bytes,
            "afterBytes" to cacheSizeBytes(), "elapsedMs" to (System.nanoTime() - at) / 1_000_000))
        return bytes
    }

    fun trimCache(limit: CacheLimit): CacheTrimResult = com.bili.tv.diagnostics.DiagnosticTrace.measure("cache", "trim",
        mapOf("limitBytes" to limit.maxBytes)) {
        CacheMaintenance.trimToLimit(appContext.cacheDir, limit.maxBytes).also {
            com.bili.tv.diagnostics.DiagnosticLogger.event("cache", "trim_result", mapOf("result" to it.toString()))
        }
    }

    private fun File.totalSizeBytes(): Long = walkBottomUp()
        .filter(File::isFile)
        .sumOf(File::length)
}

/**
 * 缓存清理结果。[deletedBytes] 为本次实际删除的字节数；[remainingBytes] 为
 * 清理完成后重新扫描磁盘得到的真实剩余字节数（包含受保护的 app-updates
 * 更新文件，失败的删除不计入）。
 */
data class CacheTrimResult(
    val deletedBytes: Long,
    val remainingBytes: Long,
)

/**
 * 纯文件系统缓存维护逻辑（不依赖 Android），供启动、后台与设置页共用：
 * 按最旧文件优先安全清理至 [limitBytes] 以内，跳过无法删除的文件，
 * 最后清理因此变空的目录。
 *
 * app-updates 目录中的更新文件（刚交给系统安装的当前 APK、下载中的 .part）
 * 始终受保护、不参与淘汰，也不计入超限判断；旧更新文件由 AppUpdateInstaller
 * 在下次应用启动或新下载前专项清理。
 */
object CacheMaintenance {
    internal const val APP_UPDATES_DIR_NAME = "app-updates"

    fun trimToLimit(
        root: File,
        limitBytes: Long,
        deleteFile: (File) -> Boolean = File::delete,
    ): CacheTrimResult {
        // 候选淘汰文件：排除 app-updates 内的更新文件，剩余部分按最旧优先清理。
        val files = root.walkBottomUp()
            .filter(File::isFile)
            .filterNot { it.isUnderAppUpdates() }
            .toList()
        var totalBytes = files.sumOf(File::length)
        if (totalBytes <= limitBytes) return CacheTrimResult(0L, realRemainingBytes(root))

        var deletedBytes = 0L
        files.sortedBy(File::lastModified).forEach { file ->
            if (totalBytes <= limitBytes) return@forEach
            val fileBytes = file.length()
            if (deleteFile(file)) {
                totalBytes -= fileBytes
                deletedBytes += fileBytes
            }
        }
        root.walkBottomUp()
            .filter { it.isDirectory && it != root && it.name != APP_UPDATES_DIR_NAME }
            .forEach { directory ->
                if (directory.listFiles().orEmpty().isEmpty()) directory.delete()
            }
        // 清理完成后重新扫描磁盘，得到包含受保护更新文件在内的真实剩余大小。
        return CacheTrimResult(deletedBytes, realRemainingBytes(root))
    }

    private fun File.isUnderAppUpdates(): Boolean {
        var parent = parentFile
        while (parent != null) {
            if (parent.name == APP_UPDATES_DIR_NAME) return true
            parent = parent.parentFile
        }
        return false
    }

    private fun realRemainingBytes(root: File): Long = root.walkBottomUp()
        .filter(File::isFile)
        .sumOf(File::length)
}

internal fun Preferences.toBiliSettings(): BiliSettings = BiliSettings(
    cacheLimit = enumValue(cacheLimitPreference, CacheLimit.TWO_HUNDRED_FIFTY_SIX_MB),
    startupPage = enumValue(startupPagePreference, StartupPage.HOME),
    showHomeTab = this[showHomeTabPreference] ?: true,
    showPgcBanners = this[showPgcBannersPreference] ?: true,
    defaultQuality = enumValue(defaultQualityPreference, DefaultQuality.HIGHEST),
    defaultPlaybackSpeed = enumValue(defaultPlaybackSpeedPreference, DefaultPlaybackSpeed.P1_0),
    playbackEndBehavior = enumValue(playbackEndBehaviorPreference, PlaybackEndBehavior.PLAY_NEXT),
    videoCodec = enumValue(videoCodecPreference, VideoCodec.AUTO),
    audioTrackMode = enumValue(audioTrackModePreference, AudioTrackMode.COMPATIBLE),
    skipOpeningEnding = this[skipOpeningEndingPreference] ?: true,
    subtitleDefaultEnabled = this[subtitleDefaultEnabledPreference] ?: false,
    danmakuEnabled = this[danmakuEnabledPreference] ?: true,
    danmakuSpecialEnabled = this[danmakuSpecialEnabledPreference] ?: true,
    selectAccountOnStartup = this[selectAccountOnStartupPreference] ?: false,
    uiScale = enumValue(uiScalePreference, TvUiScale.AUTO),
    danmakuOpacity = (this[danmakuOpacityPreference] ?: 75).coerceIn(10, 100),
    danmakuFontSize = enumValue(danmakuFontSizePreference, DanmakuFontSize.NORMAL),
    danmakuArea = (this[danmakuAreaPreference] ?: 100).coerceIn(10, 100),
    danmakuSpeed = enumValue(danmakuSpeedPreference, DanmakuSpeed.STANDARD),
    danmakuFilterScroll = this[danmakuFilterScrollPreference] ?: false,
    danmakuFilterTop = this[danmakuFilterTopPreference] ?: false,
    danmakuFilterBottom = this[danmakuFilterBottomPreference] ?: false,
    danmakuFilterColor = this[danmakuFilterColorPreference] ?: false,
)

internal fun Preferences.toDeviceSettings(): DeviceSettings = DeviceSettings(
    cacheLimit = enumValue(cacheLimitPreference, CacheLimit.TWO_HUNDRED_FIFTY_SIX_MB),
    startupPage = enumValue(startupPagePreference, StartupPage.HOME),
    showHomeTab = this[showHomeTabPreference] ?: true,
    showPgcBanners = this[showPgcBannersPreference] ?: true,
    videoCodec = enumValue(videoCodecPreference, VideoCodec.AUTO),
    selectAccountOnStartup = this[selectAccountOnStartupPreference] ?: false,
    uiScale = enumValue(uiScalePreference, TvUiScale.AUTO),
)

/** 组合视图模型：设备设置 + 某账号播放偏好，供设置页与播放器读取。 */
internal fun DeviceSettings.toBiliSettings(playback: PlaybackPreferences): BiliSettings = BiliSettings(
    cacheLimit = cacheLimit,
    startupPage = startupPage,
    showHomeTab = showHomeTab,
    showPgcBanners = showPgcBanners,
    defaultQuality = playback.defaultQuality,
    defaultPlaybackSpeed = playback.defaultPlaybackSpeed,
    playbackEndBehavior = playback.playbackEndBehavior,
    videoCodec = videoCodec,
    audioTrackMode = playback.audioTrackMode,
    skipOpeningEnding = playback.skipOpeningEnding,
    subtitleDefaultEnabled = playback.subtitleDefaultEnabled,
    subtitleFontSize = playback.subtitleFontSize,
    subtitleBackgroundEnabled = playback.subtitleBackgroundEnabled,
    danmakuEnabled = playback.danmakuEnabled,
    danmakuSpecialEnabled = playback.danmakuSpecialEnabled,
    selectAccountOnStartup = selectAccountOnStartup,
    uiScale = uiScale,
    danmakuOpacity = playback.danmakuOpacity,
    danmakuFontSize = playback.danmakuFontSize,
    danmakuArea = playback.danmakuArea,
    danmakuSpeed = playback.danmakuSpeed,
    danmakuFilterScroll = playback.danmakuFilterScroll,
    danmakuFilterTop = playback.danmakuFilterTop,
    danmakuFilterBottom = playback.danmakuFilterBottom,
    danmakuFilterColor = playback.danmakuFilterColor,
)

internal fun BiliSettings.toDeviceSettings(): DeviceSettings = DeviceSettings(
    cacheLimit = cacheLimit,
    startupPage = startupPage,
    showHomeTab = showHomeTab,
    showPgcBanners = showPgcBanners,
    videoCodec = videoCodec,
    selectAccountOnStartup = selectAccountOnStartup,
    uiScale = uiScale,
)

internal fun BiliSettings.toPlaybackPreferences(): PlaybackPreferences = PlaybackPreferences(
    defaultQuality = defaultQuality,
    defaultPlaybackSpeed = defaultPlaybackSpeed,
    playbackEndBehavior = playbackEndBehavior,
    audioTrackMode = audioTrackMode,
    skipOpeningEnding = skipOpeningEnding,
    subtitleDefaultEnabled = subtitleDefaultEnabled,
    subtitleFontSize = subtitleFontSize,
    subtitleBackgroundEnabled = subtitleBackgroundEnabled,
    danmakuEnabled = danmakuEnabled,
    danmakuSpecialEnabled = danmakuSpecialEnabled,
    danmakuOpacity = danmakuOpacity,
    danmakuFontSize = danmakuFontSize,
    danmakuArea = danmakuArea,
    danmakuSpeed = danmakuSpeed,
    danmakuFilterScroll = danmakuFilterScroll,
    danmakuFilterTop = danmakuFilterTop,
    danmakuFilterBottom = danmakuFilterBottom,
    danmakuFilterColor = danmakuFilterColor,
)

/**
 * 一次设置保存的写入计划：按字段作用域拆分，SettingsScreen.save() 据此分别落盘。
 * - [device] 非空：本次保存改了通用设备字段（cacheLimit/startupPage/showHomeTab/showPgcBanners/videoCodec/
 *   selectAccountOnStartup），只写设备全局，绝不初始化或重写任何 profile；
 * - [playback] 非空：本次保存改了账号字段（defaultQuality/playbackEndBehavior/
 *   audioTrackMode/skipOpeningEnding 及全部现有弹幕字段），只写当前 profile，绝不重写设备；
 * - 两者皆空：无字段变化，不落盘。
 */
internal data class SettingsWritePlan(
    val device: DeviceSettings? = null,
    val playback: PlaybackPreferences? = null,
)

internal fun planSettingsSave(previous: BiliSettings, updated: BiliSettings): SettingsWritePlan =
    SettingsWritePlan(
        device = updated.toDeviceSettings().takeIf { it != previous.toDeviceSettings() },
        playback = updated.toPlaybackPreferences().takeIf { it != previous.toPlaybackPreferences() },
    )

internal inline fun <reified T : Enum<T>> Preferences.enumValue(
    key: Preferences.Key<String>,
    fallback: T,
): T = runCatching { enumValueOf<T>(this[key] ?: fallback.name) }.getOrDefault(fallback)

private class LegacySettingsMigration(context: Context) : DataMigration<Preferences> {
    private val legacyPreferences = context.applicationContext.getSharedPreferences(
        LEGACY_PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[legacyMigrationCompletePreference] != true

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            copyString(legacyPreferences, CACHE_LIMIT_KEY, cacheLimitPreference)
            copyString(legacyPreferences, STARTUP_PAGE_KEY, startupPagePreference)
            copyString(legacyPreferences, DEFAULT_QUALITY_KEY, defaultQualityPreference)
            copyString(
                legacyPreferences,
                PLAYBACK_END_BEHAVIOR_KEY,
                playbackEndBehaviorPreference,
            )
            copyString(legacyPreferences, VIDEO_CODEC_KEY, videoCodecPreference)
            copyString(legacyPreferences, AUDIO_TRACK_MODE_KEY, audioTrackModePreference)
            copyBoolean(legacyPreferences, SKIP_OPENING_ENDING_KEY, skipOpeningEndingPreference)
            copyBoolean(legacyPreferences, DANMAKU_ENABLED_KEY, danmakuEnabledPreference)
            copyInt(legacyPreferences, DANMAKU_OPACITY_KEY, danmakuOpacityPreference)
            copyString(legacyPreferences, DANMAKU_FONT_SIZE_KEY, danmakuFontSizePreference)
            copyInt(legacyPreferences, DANMAKU_AREA_KEY, danmakuAreaPreference)
            this[legacyMigrationCompletePreference] = true
        }

    override suspend fun cleanUp() = Unit
}

private fun MutablePreferences.copyString(
    legacy: SharedPreferences,
    legacyKey: String,
    key: Preferences.Key<String>,
) {
    if (legacy.contains(legacyKey)) legacy.getString(legacyKey, null)?.let { this[key] = it }
}

private fun MutablePreferences.copyBoolean(
    legacy: SharedPreferences,
    legacyKey: String,
    key: Preferences.Key<Boolean>,
) {
    if (legacy.contains(legacyKey)) this[key] = legacy.getBoolean(legacyKey, false)
}

private fun MutablePreferences.copyInt(
    legacy: SharedPreferences,
    legacyKey: String,
    key: Preferences.Key<Int>,
) {
    if (legacy.contains(legacyKey)) this[key] = legacy.getInt(legacyKey, 0)
}
