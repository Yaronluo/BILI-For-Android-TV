package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.rememberDiagnosticLazyListState as rememberLazyListState
import com.bili.tv.diagnostics.diagnosticFocus
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.BuildConfig
import com.bili.tv.R
import com.bili.tv.data.AudioTrackMode
import com.bili.tv.data.AppUpdateCheckResult
import com.bili.tv.data.AppUpdateChecker
import com.bili.tv.data.AppUpdateInstaller
import com.bili.tv.data.AppUpdateStore
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliSettings
import com.bili.tv.data.BiliSettingsStore
import com.bili.tv.data.CacheLimit
import com.bili.tv.data.DanmakuFontSize
import com.bili.tv.data.DanmakuSpeed
import com.bili.tv.data.DefaultPlaybackSpeed
import com.bili.tv.data.DefaultQuality
import com.bili.tv.data.DeviceNetworkInfo
import com.bili.tv.data.DeviceNetworkInfoProvider
import com.bili.tv.data.PlaybackEndBehavior
import com.bili.tv.data.PlaybackProfile
import com.bili.tv.data.StartupPage
import com.bili.tv.data.SubtitleFontSize
import com.bili.tv.data.TvUiScale
import com.bili.tv.data.VideoCodec
import com.bili.tv.data.toBiliSettings
import com.bili.tv.data.planSettingsSave
import com.bili.tv.ui.APP_AUTHOR
import com.bili.tv.ui.APP_COPYRIGHT
import com.bili.tv.ui.APP_DISCLAIMER
import com.bili.tv.ui.APP_MAINTENANCE
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.APP_RELEASES_URL
import com.bili.tv.ui.components.AppUpdateDialog
import com.bili.tv.ui.components.AppUpdateDialogState
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.SectionTitle
import com.bili.tv.ui.components.SettingRow
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class SettingsTab(val title: String, val subtitle: String) {
    GENERAL("通用设置", "缓存、页面入口与账号数据"),
    PLAYBACK("播放设置", "所有视频默认使用这些播放参数"),
    DANMAKU("弹幕设置", "所有视频默认使用这些弹幕参数"),
    DIAGNOSTICS("问题反馈", "完整诊断包、手机扫码下载与问题复现"),
    ABOUT("关于应用", "版本、能力与项目说明"),
    DEVICE("设备信息", "当前 Android TV 设备与运行环境"),
}

internal enum class ChoiceSetting(val title: String, val hint: String) {
    CACHE_LIMIT("缓存限制", "选择应用自动清理临时缓存的上限，超出后优先清理较早的文件"),
    STARTUP_PAGE("默认启动页面", "选择下次打开应用时首先进入的页面"),
    UI_SCALE("界面大小", "自动适配电视分辨率和显示密度，也可按观看距离微调"),
    DEFAULT_QUALITY("默认画质", "选择进入播放器时优先请求的画质"),
    DEFAULT_PLAYBACK_SPEED("默认倍速", "选择进入播放器时的默认倍速；播放中仍可临时切换"),
    PLAYBACK_END("播放完成后", "选择视频自然播放结束后的动作"),
    VIDEO_CODEC("视频编码", "选择取流时优先使用的视频编码"),
    AUDIO_TRACK("音轨模式", "选择播放视频时优先使用的音轨类型"),
    SUBTITLE_FONT_SIZE("字幕大小", "选择当前账号播放视频时的默认字幕字号"),
    DANMAKU_OPACITY("弹幕不透明度", "选择弹幕文字的不透明程度"),
    DANMAKU_FONT_SIZE("弹幕字体大小", "选择适合电视观看距离的字号"),
    DANMAKU_AREA("弹幕显示区域", "选择弹幕在画面上方占用的区域"),
    DANMAKU_SPEED("弹幕速度", "选择滚动弹幕的默认速度；顶部/底部固定弹幕时长不受影响"),
}

private val DANMAKU_PERCENT_VALUES = intArrayOf(10, 25, 50, 75, 100)

internal data class SettingsChoiceOption(
    val label: String,
    val selected: Boolean,
    val updatedSettings: BiliSettings,
)

/**
 * 设置页加载状态：设置值与其所属 profile 绑定（纯逻辑，供组合与聚焦测试共用）。
 * settings 为 null 表示该 profile 尚未加载完成（loading）。
 */
internal data class ProfileSettingsLoad(
    val profile: PlaybackProfile,
    val settings: BiliSettings?,
) {
    companion object {
        fun loading(profile: PlaybackProfile) = ProfileSettingsLoad(profile, null)

        fun loaded(profile: PlaybackProfile, settings: BiliSettings) =
            ProfileSettingsLoad(profile, settings)
    }
}

/**
 * 组合加载状态决策（纯逻辑，供 SettingsScreen 组合与聚焦测试共用）：
 * - 缓存值属于同一 storageId → 复用；
 * - 否则（首次组合或 profile 切换）→ 同步返回 loading（null）。
 *
 * 由此保证：新 profile 参与组合的第一帧即显示“正在读取设置…”，绝不等异步 effect
 * 清空；effect 回写也经本函数校验，旧 profile 的异步结果在切换后无法回写新 profile。
 */
internal fun profileSettingsLoadFor(
    profile: PlaybackProfile,
    cached: ProfileSettingsLoad?,
): ProfileSettingsLoad =
    if (cached != null && cached.profile.storageId == profile.storageId) cached
    else ProfileSettingsLoad.loading(profile)

@Composable
fun SettingsScreen(
    initialSettings: BiliSettings? = null,
    profile: PlaybackProfile = PlaybackProfile.Guest,
    onSessionChanged: () -> Unit = {},
    onSettingsChanged: (BiliSettings) -> Unit = {},
    onStartupPageChanged: (StartupPage) -> Unit = {},
    selectedTabFocusRequester: FocusRequester? = null,
) {
    val context = LocalContext.current
    val settingsStore = remember(context) { BiliSettingsStore(context) }
    val authStore = remember(context) { BiliAuthStore(context) }
    val updateStore = remember(context) { AppUpdateStore(context) }
    val scope = rememberCoroutineScope()
    val cacheLimitFocus = remember { FocusRequester() }
    val startupPageFocus = remember { FocusRequester() }
    val uiScaleFocus = remember { FocusRequester() }
    val updateFocus = remember { FocusRequester() }
    val defaultQualityFocus = remember { FocusRequester() }
    val defaultPlaybackSpeedFocus = remember { FocusRequester() }
    val playbackEndFocus = remember { FocusRequester() }
    val videoCodecFocus = remember { FocusRequester() }
    val audioTrackFocus = remember { FocusRequester() }
    val subtitleFontSizeFocus = remember { FocusRequester() }
    val danmakuOpacityFocus = remember { FocusRequester() }
    val danmakuFontSizeFocus = remember { FocusRequester() }
    val danmakuAreaFocus = remember { FocusRequester() }
    val danmakuSpeedFocus = remember { FocusRequester() }
    val fallbackSelectedTabFocusRequester = remember { FocusRequester() }
    val activeTabFocusRequester = selectedTabFocusRequester ?: fallbackSelectedTabFocusRequester
    var selectedTab by rememberSaveable { mutableStateOf(SettingsTab.GENERAL) }
    // 组合模型 = 设备全局设置 + 当前 profile 播放/弹幕偏好。loadedSettings 状态本身以
    // profile.storageId 为 remember key：profile 切换时同步重建为 loading（null），
    // 新 profile 参与组合的第一帧就显示“正在读取设置…”，绝不等待 effect 后再清空；
    // effect 只负责读取该 profile，异步结果经 profileSettingsLoadFor 校验后回写，
    // 旧 profile 的结果永远无法污染新 profile 的状态。
    var loadedSettings by remember(profile.storageId) {
        mutableStateOf(ProfileSettingsLoad.loading(profile))
    }
    var cacheSize by remember { mutableLongStateOf(0L) }
    var cacheBusy by remember { mutableStateOf(false) }
    var accountClearLabel by rememberSaveable { mutableStateOf("清除账号") }
    var activeChoice by remember { mutableStateOf<ChoiceSetting?>(null) }
    var returnFocusRequester by remember { mutableStateOf<FocusRequester?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateValue by rememberSaveable { mutableStateOf("立即检查") }
    var updateDialogState by remember { mutableStateOf<AppUpdateDialogState?>(null) }
    var restoreUpdateFocus by remember { mutableStateOf(false) }
    var updateInstalling by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var updateInstallError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settingsStore, profile.storageId) {
        val device = settingsStore.readDeviceSettings()
        val playback = settingsStore.readPlaybackPreferences(profile)
        val result = ProfileSettingsLoad.loaded(profile, device.toBiliSettings(playback))
        loadedSettings = profileSettingsLoadFor(profile, result)
    }
    val settings = loadedSettings.settings
    if (settings == null) {
        BiliLoadingIndicator(message = "正在读取设置…")
        return
    }

    fun save(updated: BiliSettings) {
        if (updated.startupPage != settings.startupPage) {
            onStartupPageChanged(updated.startupPage)
        }
        loadedSettings = ProfileSettingsLoad.loaded(profile, updated)
        onSettingsChanged(updated)
        scope.launch {
            // 按字段作用域分开保存：通用设备字段（缓存限制/启动页/页面入口/视频编码/启动选号）只写
            // 设备全局，账号字段（画质/播放完成/音轨/跳片头片尾及全部弹幕）只写当前 profile。
            // 设备选择绝不初始化或重写 profile，播放选择绝不重写设备。
            val plan = planSettingsSave(settings, updated)
            plan.device?.let { settingsStore.writeDeviceSettings(it) }
            plan.playback?.let { settingsStore.writePlaybackPreferences(profile, it) }
        }
    }

    fun openChoice(setting: ChoiceSetting, focusRequester: FocusRequester) {
        returnFocusRequester = focusRequester
        activeChoice = setting
    }

    fun closeChoice() {
        // The overlay consumes the closing KeyUp, so focus can safely return to
        // the original row before the overlay is removed. This avoids Compose
        // briefly falling back to the first settings tab.
        // The previous row can disappear while the choice overlay is open (for example
        // after a settings change); a detached FocusRequester must not crash the TV app.
        runCatching { returnFocusRequester?.requestFocus() }
        returnFocusRequester = null
        activeChoice = null
    }

    fun checkForUpdates() {
        if (updateChecking) return
        updateChecking = true
        updateValue = "检查中…"
        scope.launch {
            runCatching { AppUpdateChecker.check(BuildConfig.VERSION_NAME) }
                .onSuccess { result ->
                    updateStore.record(result)
                    updateDialogState = when (result) {
                        is AppUpdateCheckResult.Available -> {
                            updateValue = "发现 ${result.update.versionName}"
                            AppUpdateDialogState.Available(
                                update = result.update,
                                currentVersion = BuildConfig.VERSION_NAME,
                            )
                        }
                        AppUpdateCheckResult.UpToDate -> {
                            updateValue = "已是最新"
                            AppUpdateDialogState.Message(
                                title = "已是最新版本",
                                message = "当前版本 ${BuildConfig.VERSION_NAME} 已是 GitHub 最新正式版本。",
                            )
                        }
                        AppUpdateCheckResult.NoPublishedRelease -> {
                            updateValue = "暂无线上版本"
                            AppUpdateDialogState.Message(
                                title = "暂无线上版本",
                                message = "项目尚未在 GitHub Releases 发布正式版本，当前无法取得线上版本信息。",
                            )
                        }
                        AppUpdateCheckResult.ChannelUnavailable -> {
                            updateValue = "Beta 不检查正式版"
                            AppUpdateDialogState.Message(
                                title = "Beta 版本不检查正式版更新",
                                message = "当前是 Beta 测试版本，正式版 APK 与 Beta 包名不同，已跳过正式版更新检查。",
                            )
                        }
                    }
                }
                .onFailure { error ->
                    updateValue = "检查失败"
                    updateDialogState = AppUpdateDialogState.Message(
                        title = "检查更新失败",
                        message = error.message ?: "请检查网络连接后稍后重试。",
                    )
                }
            updateChecking = false
        }
    }

    fun installUpdate(update: com.bili.tv.data.AppUpdateInfo) {
        com.bili.tv.ui.components.launchAppUpdateInstall(
            context = context,
            scope = scope,
            update = update,
            isInstalling = { updateInstalling },
            onStateChanged = { installing, progress, error ->
                updateInstalling = installing
                updateProgress = progress
                updateInstallError = error
            },
        )
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == SettingsTab.GENERAL) {
            cacheSize = withContext(Dispatchers.IO) { settingsStore.cacheSizeBytes() }
        }
    }

    LaunchedEffect(updateDialogState, restoreUpdateFocus) {
        if (updateDialogState == null && restoreUpdateFocus) {
            withFrameNanos { }
            runCatching { updateFocus.requestFocus() }
            restoreUpdateFocus = false
        }
    }

    val compactUi = LocalCompactUi.current
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (compactUi) 20.dp else 42.dp,
                    top = if (compactUi) 20.dp else 30.dp,
                    end = if (compactUi) 20.dp else 64.dp,
                    bottom = if (compactUi) 20.dp else 34.dp,
                ),
        ) {
            SectionTitle(title = "设置", subtitle = selectedTab.subtitle)
            Spacer(Modifier.height(17.dp))
            SettingsTabBar(
                selected = selectedTab,
                onSelected = { selectedTab = it },
                selectedTabFocusRequester = activeTabFocusRequester,
            )
            Spacer(Modifier.height(18.dp))

            when (selectedTab) {
            SettingsTab.GENERAL -> SettingsList {
                item {
                    SettingRow(
                        title = "清除缓存",
                        description = "删除封面图片与接口产生的临时缓存，不影响账号与观看记录",
                        value = if (cacheBusy) "清理中…" else formatBytes(cacheSize),
                        upFocusRequester = activeTabFocusRequester,
                        onClick = {
                            if (!cacheBusy) {
                                cacheBusy = true
                                scope.launch {
                                    cacheSize = withContext(Dispatchers.IO) {
                                        settingsStore.clearCache()
                                        settingsStore.cacheSizeBytes()
                                    }
                                    cacheBusy = false
                                }
                            }
                        },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "缓存限制",
                        description = "超过限制时自动优先清理较早的临时文件，支持 128 MB 至 1 GB",
                        value = settings.cacheLimit.label,
                        onClick = { openChoice(ChoiceSetting.CACHE_LIMIT, cacheLimitFocus) },
                        focusRequester = cacheLimitFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "默认启动页面",
                        description = "下次打开应用时首先进入的页面",
                        value = settings.startupPage.label,
                        onClick = { openChoice(ChoiceSetting.STARTUP_PAGE, startupPageFocus) },
                        focusRequester = startupPageFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "主页入口",
                        description = "关闭后隐藏主页 Tab，打开首页时直接进入推荐",
                        value = if (settings.showHomeTab) "显示" else "关闭",
                        onClick = { save(settings.copy(showHomeTab = !settings.showHomeTab)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "番剧/影视横幅",
                        description = "关闭后不再请求或显示番剧、影视页面的顶部大横幅",
                        value = if (settings.showPgcBanners) "显示" else "关闭",
                        onClick = { save(settings.copy(showPgcBanners = !settings.showPgcBanners)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "界面大小",
                        description = "自动适配电视显示密度；需要时可微调文字和卡片大小",
                        value = settings.uiScale.label,
                        onClick = { openChoice(ChoiceSetting.UI_SCALE, uiScaleFocus) },
                        focusRequester = uiScaleFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "检查更新",
                        description = "检查 GitHub 是否发布了新的 BILI 正式版本",
                        value = if (updateChecking) "检查中…" else updateValue,
                        onClick = ::checkForUpdates,
                        focusRequester = updateFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "启动时选择账号",
                        description = "每次打开应用时先显示账号选择器；关闭则直接使用上次登录的账号",
                        value = if (settings.selectAccountOnStartup) "开启" else "关闭",
                        onClick = {
                            save(settings.copy(selectAccountOnStartup = !settings.selectAccountOnStartup))
                        },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "清除账号数据",
                        description = "删除保存在本机的全部 B 站登录 Cookie 与账号",
                        value = accountClearLabel,
                        onClick = {
                            authStore.clear()
                            accountClearLabel = "已清除"
                            onSessionChanged()
                        },
                    )
                }
            }

            SettingsTab.PLAYBACK -> SettingsList {
                item {
                    SettingRow(
                        title = "默认画质",
                        description = "进入播放器时优先请求的画质，仍受账号和视频权限限制",
                        value = settings.defaultQuality.label,
                        upFocusRequester = activeTabFocusRequester,
                        onClick = { openChoice(ChoiceSetting.DEFAULT_QUALITY, defaultQualityFocus) },
                        focusRequester = defaultQualityFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "默认倍速",
                        description = "进入播放器时的默认倍速，播放中仍可临时切换且不写回设置",
                        value = settings.defaultPlaybackSpeed.label,
                        onClick = { openChoice(ChoiceSetting.DEFAULT_PLAYBACK_SPEED, defaultPlaybackSpeedFocus) },
                        focusRequester = defaultPlaybackSpeedFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "播放完成后",
                        description = "视频自然播放结束后的默认动作",
                        value = settings.playbackEndBehavior.label,
                        onClick = { openChoice(ChoiceSetting.PLAYBACK_END, playbackEndFocus) },
                        focusRequester = playbackEndFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "视频编码",
                        description = "优先使用指定编码；不可用或设备解码失败时会自动回退",
                        value = settings.videoCodec.label,
                        onClick = { openChoice(ChoiceSetting.VIDEO_CODEC, videoCodecFocus) },
                        focusRequester = videoCodecFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "音轨模式",
                        description = "兼容优先使用标准 AAC；自动按内容选择；高品质优先尝试无损音轨",
                        value = settings.audioTrackMode.label,
                        onClick = { openChoice(ChoiceSetting.AUDIO_TRACK, audioTrackFocus) },
                        focusRequester = audioTrackFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "字幕默认状态",
                        description = "开启后有官方字幕的视频自动显示字幕；关闭时仅在本次播放手动开启",
                        value = if (settings.subtitleDefaultEnabled) "开启" else "关闭",
                        onClick = { save(settings.copy(subtitleDefaultEnabled = !settings.subtitleDefaultEnabled)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "字幕黑底",
                        description = "当前账号的默认字幕背景；播放器内调整仅对当前视频生效",
                        value = if (settings.subtitleBackgroundEnabled) "开启" else "关闭",
                        onClick = {
                            save(settings.copy(subtitleBackgroundEnabled = !settings.subtitleBackgroundEnabled))
                        },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "字幕大小",
                        description = "当前账号的默认字幕字号；播放器内调整仅对当前视频生效",
                        value = settings.subtitleFontSize.label,
                        onClick = { openChoice(ChoiceSetting.SUBTITLE_FONT_SIZE, subtitleFontSizeFocus) },
                        focusRequester = subtitleFontSizeFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "自动跳过片头片尾",
                        description = "按 B 站提供的官方片头片尾范围自动跳过",
                        value = if (settings.skipOpeningEnding) "开启" else "关闭",
                        onClick = { save(settings.copy(skipOpeningEnding = !settings.skipOpeningEnding)) },
                    )
                }
            }

            SettingsTab.DANMAKU -> SettingsList {
                item {
                    SettingRow(
                        title = "弹幕开关",
                        description = "进入播放器后默认显示或隐藏弹幕",
                        value = if (settings.danmakuEnabled) "开启" else "关闭",
                        upFocusRequester = activeTabFocusRequester,
                        onClick = { save(settings.copy(danmakuEnabled = !settings.danmakuEnabled)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "特效弹幕",
                        description = "显示高级定位/BAS 动画、火焰拖尾、关键词彩蛋与渐变彩色弹幕",
                        value = if (settings.danmakuSpecialEnabled) "开启" else "关闭",
                        onClick = {
                            save(settings.copy(danmakuSpecialEnabled = !settings.danmakuSpecialEnabled))
                        },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "弹幕速度",
                        description = "滚动弹幕的默认速度；固定弹幕不受影响",
                        value = settings.danmakuSpeed.label,
                        onClick = { openChoice(ChoiceSetting.DANMAKU_SPEED, danmakuSpeedFocus) },
                        focusRequester = danmakuSpeedFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "屏蔽滚动弹幕",
                        description = "开启后完全隐藏横向滚动弹幕（含逆向滚动）",
                        value = if (settings.danmakuFilterScroll) "开启" else "关闭",
                        onClick = { save(settings.copy(danmakuFilterScroll = !settings.danmakuFilterScroll)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "屏蔽顶部弹幕",
                        description = "开启后完全隐藏顶部固定弹幕",
                        value = if (settings.danmakuFilterTop) "开启" else "关闭",
                        onClick = { save(settings.copy(danmakuFilterTop = !settings.danmakuFilterTop)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "屏蔽底部弹幕",
                        description = "开启后完全隐藏底部固定弹幕",
                        value = if (settings.danmakuFilterBottom) "开启" else "关闭",
                        onClick = { save(settings.copy(danmakuFilterBottom = !settings.danmakuFilterBottom)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "屏蔽彩色弹幕",
                        description = "开启后完全隐藏非白色弹幕",
                        value = if (settings.danmakuFilterColor) "开启" else "关闭",
                        onClick = { save(settings.copy(danmakuFilterColor = !settings.danmakuFilterColor)) },
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "弹幕不透明度",
                        description = "调整弹幕文字的不透明程度",
                        value = "${settings.danmakuOpacity}%",
                        onClick = { openChoice(ChoiceSetting.DANMAKU_OPACITY, danmakuOpacityFocus) },
                        focusRequester = danmakuOpacityFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "弹幕字体大小",
                        description = "设置适合电视观看距离的默认字号",
                        value = settings.danmakuFontSize.label,
                        onClick = { openChoice(ChoiceSetting.DANMAKU_FONT_SIZE, danmakuFontSizeFocus) },
                        focusRequester = danmakuFontSizeFocus,
                    )
                }
                settingSpacer()
                item {
                    SettingRow(
                        title = "弹幕显示区域",
                        description = "限制弹幕在画面上方占用的垂直区域",
                        value = "${settings.danmakuArea}%",
                        onClick = { openChoice(ChoiceSetting.DANMAKU_AREA, danmakuAreaFocus) },
                        focusRequester = danmakuAreaFocus,
                    )
                }
            }

            SettingsTab.DIAGNOSTICS -> DiagnosticLogContent(upFocusRequester = activeTabFocusRequester)
            SettingsTab.ABOUT -> AboutContent(
                modifier = Modifier.weight(1f),
                upFocusRequester = activeTabFocusRequester,
            )
            SettingsTab.DEVICE -> DeviceContent()
            }
        }

        activeChoice?.let { choice ->
            SettingsChoiceOverlay(
                setting = choice,
                settings = settings,
                onDismiss = ::closeChoice,
                onSelect = { updated ->
                    save(updated)
                    closeChoice()
                    if (choice == ChoiceSetting.CACHE_LIMIT) {
                        scope.launch {
                            cacheSize = withContext(Dispatchers.IO) {
                                settingsStore.trimCache(updated.cacheLimit).remainingBytes
                            }
                        }
                    }
                },
            )
        }

        updateDialogState?.let { dialogState ->
            AppUpdateDialog(
                state = dialogState,
                onDismiss = {
                    restoreUpdateFocus = true
                    updateDialogState = null
                },
                onInstall = {
                    (dialogState as? AppUpdateDialogState.Available)?.let { installUpdate(it.update) }
                },
                installing = updateInstalling,
                downloadProgress = updateProgress,
                installError = updateInstallError,
            )
        }
    }
}

@Composable
private fun SettingsChoiceOverlay(
    setting: ChoiceSetting,
    settings: BiliSettings,
    onSelect: (BiliSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = remember(setting, settings) { settingsChoiceOptions(setting, settings) }
    val overlayFocusRequester = remember(setting) { FocusRequester() }
    val selectedIndex = options.indexOfFirst(SettingsChoiceOption::selected).coerceAtLeast(0)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focusedIndex by remember(setting) { mutableIntStateOf(selectedIndex) }

    fun moveFocus(delta: Int) {
        val target = (focusedIndex + delta).coerceIn(0, options.lastIndex)
        focusedIndex = target
        scope.launch {
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == target }
            val fullyVisible = item != null && isChoiceItemFullyVisible(
                viewportStartOffset = info.viewportStartOffset,
                viewportEndOffset = info.viewportEndOffset,
                itemOffset = item.offset,
                itemSize = item.size,
            )
            // visibleItemsInfo 会把只露出顶部/底部一条的 item 也列为 visible；只有
            // 目标项不完整可见时才滚动，保证顶部/底部聚焦白卡完整不被实体电视裁切。
            if (!fullyVisible) listState.scrollToItem(target)
        }
    }

    LaunchedEffect(setting, selectedIndex) {
        listState.scrollToItem(selectedIndex)
        withFrameNanos { }
        runCatching { overlayFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(overlayFocusRequester)
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.Back -> {
                        if (event.type == KeyEventType.KeyUp) onDismiss()
                        true
                    }

                    Key.DirectionUp -> {
                        if (event.type == KeyEventType.KeyDown) moveFocus(-1)
                        true
                    }

                    Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) moveFocus(1)
                        true
                    }

                    Key.DirectionLeft, Key.DirectionRight -> true

                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                        if (event.type == KeyEventType.KeyUp) {
                            options.getOrNull(focusedIndex)?.let { onSelect(it.updatedSettings) }
                        }
                        true
                    }

                    else -> false
                }
            }
            .focusable()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(620.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF171D29))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                .padding(horizontal = 26.dp, vertical = 24.dp),
        ) {
            Text(
                text = setting.title,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = setting.hint,
                color = BiliTextSecondary,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(20.dp))
            LazyColumn(
                modifier = Modifier.height((options.size * 59).coerceAtMost(310).dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                itemsIndexed(options) { index, option ->
                    SettingsChoiceRow(
                        label = option.label,
                        selected = option.selected,
                        focused = index == focusedIndex,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "按确认键选择 · 按返回键取消",
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun SettingsChoiceRow(
    label: String,
    selected: Boolean,
    focused: Boolean,
) {
    val background = when {
        focused -> Color.White
        selected -> BiliPink.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.065f)
    }
    val foreground = if (focused) Color(0xFF141924) else Color.White
    val secondary = if (focused) Color(0xFF4F596B) else BiliTextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(background)
            .border(
                width = if (selected && !focused) 1.dp else 0.dp,
                color = if (selected && !focused) BiliPink.copy(alpha = 0.5f) else Color.Transparent,
                shape = RoundedCornerShape(13.dp),
            )
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = foreground,
            fontSize = 17.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
        )
        if (selected) {
            Text(
                text = "当前",
                color = if (focused) Color(0xFF141924) else BiliPink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Text(text = "选择", color = secondary, fontSize = 14.sp)
        }
    }
}

/**
 * 判定选择弹窗中的目标 item 是否完整处于 viewport 内（纯逻辑，供 moveFocus 与聚焦测试共用）。
 * visibleItemsInfo 会把仅露出一条的 item 也列为 visible；本函数要求 item 的完整区间
 * [itemOffset, itemOffset + itemSize] 都落在 [viewportStartOffset, viewportEndOffset] 内，
 * 任一端越界（顶部/底部被裁切）都判为不完整可见，从而触发 scrollToItem。
 */
internal fun isChoiceItemFullyVisible(
    viewportStartOffset: Int,
    viewportEndOffset: Int,
    itemOffset: Int,
    itemSize: Int,
): Boolean = itemOffset >= viewportStartOffset && itemOffset + itemSize <= viewportEndOffset

internal fun settingsChoiceOptions(
    setting: ChoiceSetting,
    settings: BiliSettings,
): List<SettingsChoiceOption> = when (setting) {
    ChoiceSetting.CACHE_LIMIT -> CacheLimit.entries
        .filter { it != CacheLimit.TWO_GB }
        .map { value ->
            SettingsChoiceOption(
                value.label,
                value == settings.cacheLimit,
                settings.copy(cacheLimit = value),
            )
        }

    ChoiceSetting.STARTUP_PAGE -> StartupPage.entries.map { value ->
        SettingsChoiceOption(value.label, value == settings.startupPage, settings.copy(startupPage = value))
    }

    ChoiceSetting.UI_SCALE -> TvUiScale.entries.map { value ->
        SettingsChoiceOption(value.label, value == settings.uiScale, settings.copy(uiScale = value))
    }

    ChoiceSetting.DEFAULT_QUALITY -> DefaultQuality.entries.map { value ->
        SettingsChoiceOption(value.label, value == settings.defaultQuality, settings.copy(defaultQuality = value))
    }

    ChoiceSetting.DEFAULT_PLAYBACK_SPEED -> DefaultPlaybackSpeed.entries.map { value ->
        SettingsChoiceOption(
            value.label,
            value == settings.defaultPlaybackSpeed,
            settings.copy(defaultPlaybackSpeed = value),
        )
    }

    ChoiceSetting.PLAYBACK_END -> PlaybackEndBehavior.entries.map { value ->
        SettingsChoiceOption(
            value.label,
            value == settings.playbackEndBehavior,
            settings.copy(playbackEndBehavior = value),
        )
    }

    ChoiceSetting.VIDEO_CODEC -> VideoCodec.entries.map { value ->
        SettingsChoiceOption(value.label, value == settings.videoCodec, settings.copy(videoCodec = value))
    }

    ChoiceSetting.AUDIO_TRACK -> AudioTrackMode.entries.map { value ->
        SettingsChoiceOption(
            value.label,
            value == settings.audioTrackMode,
            settings.copy(audioTrackMode = value),
        )
    }

    ChoiceSetting.SUBTITLE_FONT_SIZE -> SubtitleFontSize.entries.map { value ->
        SettingsChoiceOption(
            value.label,
            value == settings.subtitleFontSize,
            settings.copy(subtitleFontSize = value),
        )
    }

    ChoiceSetting.DANMAKU_OPACITY -> DANMAKU_PERCENT_VALUES.map { value ->
        SettingsChoiceOption("$value%", value == settings.danmakuOpacity, settings.copy(danmakuOpacity = value))
    }

    ChoiceSetting.DANMAKU_FONT_SIZE -> DanmakuFontSize.entries.map { value ->
        SettingsChoiceOption(
            value.label,
            value == settings.danmakuFontSize,
            settings.copy(danmakuFontSize = value),
        )
    }

    ChoiceSetting.DANMAKU_AREA -> DANMAKU_PERCENT_VALUES.map { value ->
        SettingsChoiceOption("$value%", value == settings.danmakuArea, settings.copy(danmakuArea = value))
    }

    ChoiceSetting.DANMAKU_SPEED -> DanmakuSpeed.entries.map { value ->
        SettingsChoiceOption(
            value.label,
            value == settings.danmakuSpeed,
            settings.copy(danmakuSpeed = value),
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SettingsTabBar(
    selected: SettingsTab,
    onSelected: (SettingsTab) -> Unit,
    selectedTabFocusRequester: FocusRequester,
) {
    val windowInfo = LocalWindowInfo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .focusProperties {
                enter = {
                    if (windowInfo.isWindowFocused) FocusRequester.Default
                    else FocusRequester.Cancel
                }
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SettingsTab.entries.forEach { tab ->
            SettingsTabItem(
                tab = tab,
                selected = tab == selected,
                onClick = { onSelected(tab) },
                focusRequester = selectedTabFocusRequester.takeIf { tab == selected },
            )
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SettingsTabItem(
    tab: SettingsTab,
    selected: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
) {
    var focused by remember { mutableStateOf(false) }
    val foreground = when {
        focused -> Color.White
        selected -> BiliPink
        else -> BiliTextSecondary
    }

    Column(
        modifier = Modifier
            .testTag("settings-tab-${tab.name.lowercase()}")
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White.copy(alpha = 0.12f) else Color.Transparent)
            .focusProperties { up = FocusRequester.Cancel }
            .diagnosticFocus("SettingsScreen:2").onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = tab.title,
            color = foreground,
            fontSize = 15.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(if (selected) 25.dp else 0.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (focused) Color.White else BiliPink),
        )
    }
}

@Composable
private fun SettingsList(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val compactUi = LocalCompactUi.current
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth(if (compactUi) 1f else 0.82f)
            .fillMaxHeight(),
        content = content,
    )
}

private fun androidx.compose.foundation.lazy.LazyListScope.settingSpacer() {
    item { Spacer(Modifier.height(11.dp)) }
}

@Composable
private fun AboutContent(
    modifier: Modifier = Modifier,
    upFocusRequester: FocusRequester,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(0.82f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Image(
                painter = painterResource(R.drawable.app_banner),
                contentDescription = "BILI for Android TV 横向图标",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .width(240.dp)
                    .height(135.dp)
                    .clip(RoundedCornerShape(18.dp)),
            )
        }
        item {
            AboutMetadataCard()
        }
        item {
            var disclaimerFocused by remember { mutableStateOf(false) }
            DisclaimerCard(
                modifier = Modifier
                    .focusProperties { up = upFocusRequester }
                    .border(
                        width = if (disclaimerFocused) 2.dp else 0.dp,
                        color = if (disclaimerFocused) Color.White.copy(alpha = 0.45f) else Color.Transparent,
                        shape = RoundedCornerShape(15.dp),
                    )
                    .diagnosticFocus("SettingsScreen:3").onFocusChanged { disclaimerFocused = it.isFocused }
                    .focusable(),
            )
        }
    }
}

@Composable
private fun DeviceContent() {
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val deviceName = listOf(Build.MANUFACTURER, Build.MODEL)
        .filter(String::isNotBlank)
        .joinToString(" ")
    val supportedAbis = Build.SUPPORTED_ABIS.filter(String::isNotBlank)
    var networkInfo by remember { mutableStateOf<DeviceNetworkInfo?>(null) }
    var networkFailed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        networkFailed = false
        val result = withContext(Dispatchers.IO) {
            runCatching(DeviceNetworkInfoProvider::fetch)
        }
        networkInfo = result.getOrNull()
        networkFailed = result.isFailure
    }

    LazyColumn(modifier = Modifier.fillMaxWidth(0.82f)) {
        item {
            InformationCard(
                title = "设备",
                value = deviceName.ifBlank { "未知设备" },
                description = "${Build.BRAND} · ${Build.DEVICE}",
            )
        }
        settingSpacer()
        item {
            InformationCard(
                title = "Android 系统",
                value = "Android ${Build.VERSION.RELEASE}",
                description = "API ${Build.VERSION.SDK_INT} · ${Build.VERSION.SECURITY_PATCH.ifBlank { "未知安全补丁" }}",
            )
        }
        settingSpacer()
        item {
            InformationCard(
                title = "架构",
                value = supportedAbis.firstOrNull() ?: "未知架构",
                description = supportedAbis.joinToString(" · ").ifBlank { "未知 CPU 架构" },
            )
        }
        settingSpacer()
        item {
            InformationCard(
                title = "分辨率",
                value = "${metrics.widthPixels} × ${metrics.heightPixels}",
                description = "${metrics.densityDpi} dpi",
            )
        }
        settingSpacer()
        item {
            InformationCard(
                title = "网络",
                value = when {
                    networkInfo != null -> networkInfo?.publicIp.orEmpty()
                    networkFailed -> "获取失败"
                    else -> "查询中…"
                },
                description = when {
                    networkInfo != null -> networkInfo?.location.orEmpty()
                    networkFailed -> "请检查网络连接后重新进入本页面"
                    else -> "正在获取公网 IP 与地区"
                },
            )
        }
    }
}

@Composable
private fun AboutMetadataCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(BiliSurface.copy(alpha = 0.82f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(15.dp))
            .padding(horizontal = 22.dp, vertical = 14.dp),
    ) {
        AboutDetailRow(label = "软件版本", value = BuildConfig.VERSION_NAME, accent = true)
        AboutDetailDivider()
        AboutDetailRow(label = "作者", value = APP_AUTHOR)
        AboutDetailDivider()
        AboutDetailRow(label = "版权", value = APP_COPYRIGHT)
        AboutDetailDivider()
        AboutDetailRow(
            label = "源码维护",
            value = APP_MAINTENANCE,
        )
        AboutDetailDivider()
        AboutDetailRow(
            label = "项目地址",
            value = APP_RELEASES_URL,
            accent = true,
        )
    }
}

@Composable
private fun AboutDetailRow(label: String, value: String, accent: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = BiliTextSecondary,
            fontSize = 14.sp,
            modifier = Modifier.width(138.dp),
        )
        Text(
            text = value,
            color = if (accent) BiliPink else Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AboutDetailDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color.White.copy(alpha = 0.06f)),
    )
}

@Composable
private fun DisclaimerCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(BiliSurface.copy(alpha = 0.82f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(15.dp))
            .padding(horizontal = 22.dp, vertical = 17.dp),
    ) {
        Text(
            text = "免责声明",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = APP_DISCLAIMER,
            color = BiliTextSecondary,
            fontSize = 14.sp,
            lineHeight = 21.sp,
        )
    }
}

@Composable
private fun InformationCard(
    title: String,
    value: String,
    description: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(BiliSurface.copy(alpha = 0.82f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(15.dp))
            .padding(horizontal = 22.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(description, color = BiliTextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.width(20.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun formatBytes(bytes: Long): String = com.bili.tv.ui.components.formatByteSize(bytes)
