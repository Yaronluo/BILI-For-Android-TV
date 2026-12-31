package com.bili.tv.ui

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import android.os.SystemClock
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bili.tv.BuildConfig
import com.bili.tv.R
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.AppUpdateCheckResult
import com.bili.tv.data.AppUpdateChecker
import com.bili.tv.data.AppUpdateInfo
import com.bili.tv.data.AppUpdateInstaller
import com.bili.tv.data.AppUpdateStore
import com.bili.tv.data.FirstRunNoticeStore
import com.bili.tv.data.BiliSettingsStore
import com.bili.tv.data.toBiliSettings
import com.bili.tv.data.BiliSettings
import com.bili.tv.data.BiliPlaybackProgressStore
import com.bili.tv.data.PlaybackSyncRepository
import com.bili.tv.data.StartupPage
import com.bili.tv.data.TvUiScale
import com.bili.tv.data.resolvePlaybackProfile
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.AccountInfo
import com.bili.tv.model.VideoItem
import com.bili.tv.player.PlayerScreen
import com.bili.tv.ui.components.AppUpdateDialog
import com.bili.tv.ui.components.AppUpdateDialogState
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.components.TimeCapsule
import com.bili.tv.ui.navigation.RootDestination
import com.bili.tv.ui.navigation.SideNavigation
import com.bili.tv.ui.navigation.LocalNavigationFocusRequester
import com.bili.tv.ui.components.LocalTvErrorFocusRegistry
import com.bili.tv.ui.components.TvErrorFocusRegistry
import com.bili.tv.ui.screens.AccountPickerDialog
import com.bili.tv.ui.screens.DetailScreen
import com.bili.tv.ui.screens.DynamicScreen
import com.bili.tv.ui.screens.DynamicScreenState
import com.bili.tv.ui.screens.FollowedCreatorsScreen
import com.bili.tv.ui.screens.FollowedCreatorsScreenState
import com.bili.tv.ui.screens.CreatorProfileScreen
import com.bili.tv.ui.screens.CreatorProfileScreenState
import com.bili.tv.ui.screens.FavoriteCollectionState
import com.bili.tv.ui.screens.FavoriteCollectionScreen
import com.bili.tv.ui.screens.HomeScreen
import com.bili.tv.ui.screens.HomeScreenState
import com.bili.tv.ui.screens.HomeTab
import com.bili.tv.ui.screens.initialHomeTab
import com.bili.tv.ui.screens.refreshDashboardCreatorUploads
import com.bili.tv.ui.screens.LiveScreen
import com.bili.tv.ui.screens.LiveScreenState
import com.bili.tv.ui.screens.DetailScreenState
import com.bili.tv.ui.screens.MineSection
import com.bili.tv.ui.screens.MineScreen
import com.bili.tv.ui.screens.MineScreenState
import com.bili.tv.ui.screens.PgcIndexCategory
import com.bili.tv.ui.screens.PgcIndexScreen
import com.bili.tv.ui.screens.PgcIndexScreenState
import com.bili.tv.ui.screens.PgcPlaybackState
import com.bili.tv.ui.screens.SearchScreen
import com.bili.tv.ui.screens.rememberSearchScreenState
import com.bili.tv.ui.screens.SettingsScreen
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.ui.theme.StarNightBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface Route {
    data object Home : Route
    data object Live : Route
    data object Search : Route
    data object Dynamic : Route
    data object Mine : Route
    data object Settings : Route
    data object FollowedCreators : Route
    data class PgcIndex(val category: PgcIndexCategory) : Route
    data class FavoriteCollection(val folder: com.bili.tv.model.FavoriteFolder) : Route
    data class Creator(val mid: Long, val name: String, val avatarUrl: String) : Route
    data class Detail(val video: VideoItem) : Route
    data class Player(
        val video: VideoItem,
        val explicitPart: Boolean = false,
        val startFromBeginning: Boolean = false,
        val authoritativePositionMs: Long? = null,
    ) : Route
}

/**
 * Builds the player route used to replace the current player on the back stack. The
 * [explicitPart] flag is decided at the PlayerScreen call site: playlist/collection/Next
 * selections pin the exact part the user requested (true) so a remote resume can never override
 * it, while recommendation-like entries stay unpinned (false) so the resume lookup may still
 * pick the exact part.
 */
internal fun playerReplacementRoute(
    video: VideoItem,
    explicitPart: Boolean,
    startFromBeginning: Boolean = false,
    authoritativePositionMs: Long? = null,
): Route.Player = Route.Player(
    video = video,
    explicitPart = explicitPart,
    startFromBeginning = startFromBeginning,
    authoritativePositionMs = authoritativePositionMs,
)

@Composable
fun BiliApp(
    onExitApp: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        delay(2000)
        if (withContext(Dispatchers.IO) { DiagnosticLogger.consumeRecoveryNotice() }) {
            Toast.makeText(context, "发现异常退出报告，已保存现场。请到设置 → 问题反馈导出诊断包。", Toast.LENGTH_LONG).show()
        }
    }
    val authStore = remember(context) { BiliAuthStore(context) }
    val settingsStore = remember(context) { BiliSettingsStore(context) }
    val playbackSyncRepository = remember(context) {
        (context.applicationContext as? com.bili.tv.BiliApplication)?.playbackSyncRepository
            ?: PlaybackSyncRepository(context)
    }
    val firstRunNoticeStore = remember(context) { FirstRunNoticeStore(context) }
    val updateStore = remember(context) { AppUpdateStore(context) }
    val searchScreenState = rememberSearchScreenState()
    val homeScreenState = remember { HomeScreenState() }
    val liveScreenState = remember { LiveScreenState() }
    val dynamicScreenState = remember { DynamicScreenState() }
    val followedCreatorsScreenState = remember { FollowedCreatorsScreenState() }
    val accountLibrary = remember { com.bili.tv.data.AccountLibraryRepository() }
    val mineScreenState = remember { MineScreenState(accountLibrary.watchLater) }
    val pgcPlaybackState = remember { PgcPlaybackState(scope, accountLibrary.bangumi, accountLibrary.drama) }
    val pgcIndexScreenStates = remember { mutableMapOf<PgcIndexCategory, PgcIndexScreenState>() }
    val creatorProfileScreenStates = remember {
        ProtectedLruCache<Long, CreatorProfileScreenState>(maxSize = 5)
    }
    var initialSettings by remember(settingsStore) { mutableStateOf<BiliSettings?>(null) }
    LaunchedEffect(settingsStore) {
        val startupProfile = resolvePlaybackProfile(
            currentMid = authStore.currentMid,
            isGuest = authStore.isGuest,
            isLoggedIn = authStore.isLoggedIn,
        )
        val device = settingsStore.readDeviceSettings()
        // 严格顺序：先完成启动维护（清理遗留更新文件、超限 trim），再设置
        // initialSettings 进入应用，避免界面提前渲染与清理并发。
        withContext(Dispatchers.IO) {
            AppUpdateInstaller.cleanupStaleUpdates(context)
            settingsStore.trimCache(device.cacheLimit)
            BiliPlaybackProgressStore.migrateLegacy(
                context = context,
                activeProfile = startupProfile,
            )
        }
        // 旧版无前缀播放偏好只迁移给升级时的活动 profile 一次（原子、幂等），
        // 先于 UI 进入完成，避免设置页/播放器读到未迁移的旧全局值。
        settingsStore.migrateLegacyPlaybackPreferences(startupProfile)
        val loaded = device.toBiliSettings(settingsStore.readPlaybackPreferences(startupProfile))
        com.bili.tv.diagnostics.DiagnosticLogger.event("settings", "startup_configuration", com.bili.tv.diagnostics.diagnosticSettingsFields(loaded))
        initialSettings = loaded
    }
    val loadedSettings = initialSettings
    if (loadedSettings == null) {
        TvUiDensity(TvUiScale.AUTO) {
            BiliLoadingIndicator(message = "正在读取设置…")
        }
        return
    }
    var startupPage by remember(settingsStore) { mutableStateOf(loadedSettings.startupPage) }
    val startupRoute = remember(startupPage) { startupPage.toRoute() }
    val backStack = remember { mutableStateListOf<Route>(startupRoute) }
    val current = backStack.last()
    val retainedCreatorIds = backStack.mapNotNullTo(linkedSetOf()) { route ->
        (route as? Route.Creator)?.mid
    }
    SideEffect {
        creatorProfileScreenStates.trim(retainedCreatorIds)
    }
    var navigationMotionDirection by remember { mutableIntStateOf(0) }
    var routeActivation by remember { mutableStateOf(RouteActivation()) }
    var sessionRevision by remember { mutableIntStateOf(0) }
    SideEffect {
        accountLibrary.startSession(sessionRevision, authStore.cookie)
        pgcPlaybackState.startSession(sessionRevision)
    }
    val favoriteStates = remember(sessionRevision) { mutableMapOf<Long, FavoriteCollectionState>() }
    var account by remember { mutableStateOf<AccountInfo?>(authStore.currentAccount?.let {
        AccountInfo(it.mid, it.name, it.avatarUrl, 0, "", 0.0, 0, 0, 0)
    }) }
    // 当前账号/游客的播放偏好 profile：稳定 mid 命名空间，昵称/头像/Cookie 不参与。
    val playbackProfile = resolvePlaybackProfile(
        currentMid = authStore.currentMid,
        isGuest = authStore.isGuest,
        isLoggedIn = authStore.isLoggedIn,
    )
    // Distinct entries can visit the same season. Identity also survives stack depth trimming;
    // profiles never share UI state and popped entries are released immediately.
    val detailScreenStates = remember(playbackProfile.storageId) {
        java.util.IdentityHashMap<Route.Detail, DetailScreenState>()
    }
    SideEffect { detailScreenStates.keys.removeAll { entry -> backStack.none { it === entry } } }

    fun markRouteActivation(reason: RouteActivationReason) {
        routeActivation = RouteActivation(
            sequence = routeActivation.sequence + 1,
            reason = reason,
        )
    }

    fun markSessionChanged() {
        DiagnosticLogger.event("account", "session_changed", mapOf("revision" to sessionRevision + 1))
        sessionRevision++
        markRouteActivation(RouteActivationReason.SESSION_CHANGE)
    }

    LaunchedEffect(sessionRevision, playbackProfile.storageId) {
        playbackSyncRepository.updateSession(playbackProfile, authStore.cookie)
        playbackSyncRepository.flush()
    }

    LaunchedEffect(playbackSyncRepository, sessionRevision, playbackProfile.storageId) {
        playbackSyncRepository.acknowledged.collect { event ->
            if (event.profileId != playbackProfile.storageId) return@collect
            pgcPlaybackState.acknowledgeReport(
                checkpointId = event.checkpointId,
                sessionRevision = sessionRevision,
            )
            detailScreenStates.values.forEach { detailState ->
                detailState.acknowledgePlaybackReport(event.checkpointId)
            }
            mineScreenState.requestHistoryRefresh(event.checkpointId)
            accountLibrary.history.invalidate()
            if (homeScreenState.dashboard.session == sessionRevision) {
                homeScreenState.dashboard.invalidate(com.bili.tv.ui.screens.DashboardRail.Continue)
            }
            if (event.target.isPgc) {
                mineScreenState.requestBangumiRefresh(event.checkpointId)
            }
        }
    }
    var homeTab by remember {
        mutableStateOf(initialHomeTab(loadedSettings.showHomeTab))
    }
    LaunchedEffect(loadedSettings.showHomeTab) {
        if (!loadedSettings.showHomeTab && homeTab == HomeTab.Main) {
            homeTab = HomeTab.Recommended
        }
    }
    LaunchedEffect(authStore, homeScreenState, sessionRevision) {
        com.bili.tv.data.AccountDataChanges.changes.collect { change ->
            if (change.cookie != authStore.cookie) return@collect
            accountLibrary.invalidate(change.kind)
            val rail = when (change.kind) {
                com.bili.tv.data.AccountDataKind.Favorites -> com.bili.tv.ui.screens.DashboardRail.Favorites
                com.bili.tv.data.AccountDataKind.Bangumi -> com.bili.tv.ui.screens.DashboardRail.Bangumi
                com.bili.tv.data.AccountDataKind.Drama -> com.bili.tv.ui.screens.DashboardRail.Drama
                com.bili.tv.data.AccountDataKind.Later -> com.bili.tv.ui.screens.DashboardRail.Later
                com.bili.tv.data.AccountDataKind.Creators -> com.bili.tv.ui.screens.DashboardRail.Creators
            }
            if (change.kind == com.bili.tv.data.AccountDataKind.Later && change.video != null && change.included != null) {
                homeScreenState.dashboard.localMembership(rail, change.video, change.included, sessionRevision)
            }
            homeScreenState.dashboard.invalidate(rail)
        }
    }
    var mineSection by remember { mutableStateOf(MineSection.HISTORY) }
    var showFirstRunNotice by remember { mutableStateOf(!firstRunNoticeStore.isAcknowledged()) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var accountPickerCloseToken by remember { mutableIntStateOf(0) }
    var pendingAddAccount by remember { mutableStateOf(false) }
    var startupAccountPromptHandled by remember { mutableStateOf(false) }
    var pendingUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var updateInstalling by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableIntStateOf(-1) }
    var updateInstallError by remember { mutableStateOf<String?>(null) }
    val exitConfirmationGate = remember { TvExitConfirmationGate(BACK_CONFIRM_WINDOW_MS) }

    LaunchedEffect(current) {
        com.bili.tv.diagnostics.DiagnosticTrace.pageEntered(current.diagnosticName())
        DiagnosticLogger.event(
            category = "navigation",
            name = "route_visible",
            fields = current.diagnosticFields() + ("depth" to backStack.size),
        )
    }

    LaunchedEffect(Unit) {
        pendingUpdate = updateStore.cachedAvailable(BuildConfig.VERSION_NAME)
        if (updateStore.shouldCheckAutomatically()) {
            runCatching { AppUpdateChecker.check(BuildConfig.VERSION_NAME) }
                .onSuccess { result ->
                    updateStore.record(result)
                    pendingUpdate = (result as? AppUpdateCheckResult.Available)?.update
                }
        }
    }

    fun installUpdate(update: AppUpdateInfo) {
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

    LaunchedEffect(sessionRevision) {
        homeScreenState.startBangumiSession(sessionRevision)
        if (homeScreenState.dashboard.session != sessionRevision) homeScreenState.dashboard.reset(sessionRevision)
        account = authStore.currentAccount?.let {
            AccountInfo(it.mid, it.name, it.avatarUrl, 0, "", 0.0, 0, 0, 0)
        }
        pgcPlaybackState.startSession(sessionRevision)
        mineScreenState.watchLaterRepository.startSession(sessionRevision, authStore.cookie)
        account = if (authStore.isLoggedIn) {
            val info = runCatching { BiliApiClient.account(authStore.cookie) {
                if (authStore.currentMid > 0 && authStore.currentMid == it.mid) account = it
            } }.getOrNull()
            if (info != null) {
                val previousMid = authStore.currentMid
                authStore.updateAccountMetadata(info.mid, info.name, info.avatarUrl)
                if (previousMid <= 0) {
                    // 旧单 Cookie 会话的 mid 刚解析：先原子迁移 legacy-pending 播放偏好
                    // 到真实 mid，再发布 account 状态，避免 UI 一帧读到空的 account 偏好。
                    withContext(Dispatchers.IO) {
                        BiliPlaybackProgressStore.migratePending(context, info.mid)
                    }
                    settingsStore.migratePendingPlaybackPreferences(info.mid)
                    playbackSyncRepository.migratePendingProfile(info.mid)
                }
            }
            info ?: account
        } else {
            null
        }
    }

    // 启动时选择账号：只在一次冷启动里评估一次，且必须排在首次运行免责声明之后。
    // 开关快照在设置首次加载时定格（remember 无 key，本次运行内设置页切换不会更新它）；
    // 无论开关是否开启都在免责声明结束后标记 handled，启动快照为开启时始终弹窗——
    // 即使没有已保存账号也要显示选择器，因为访客与添加账号入口始终存在。
    val startupSelectAccountOnStartup = remember { loadedSettings.selectAccountOnStartup }
    LaunchedEffect(showFirstRunNotice) {
        if (!showFirstRunNotice) com.bili.tv.telemetry.Telemetry.noticeRead()
        if (!startupAccountPromptHandled && !showFirstRunNotice) {
            startupAccountPromptHandled = true
            if (startupSelectAccountOnStartup) {
                showAccountPicker = true
            }
        }
    }

    fun navigate(route: Route) {
        if (backStack.lastOrNull() == route) {
            return
        }
        val replacingPlayer = backStack.lastOrNull() is Route.Player && route is Route.Player
        markRouteActivation(RouteActivationReason.FORWARD_NAVIGATION)
        navigationMotionDirection = 1
        DiagnosticLogger.event(
            category = "navigation",
            name = "navigate",
            fields = mapOf(
                "from" to current.diagnosticName(),
                "to" to route.diagnosticName(),
                "depthBefore" to backStack.size,
                "replacing" to replacingPlayer,
            ) + route.diagnosticFields(),
        )
        // While the player is already on top, playing another video replaces it instead of
        // stacking up, so returning to the previous screen never walks through a chain of videos.
        navigateStack(
            stack = backStack,
            route = route,
            shouldReplaceTop = { top -> top is Route.Player && route is Route.Player },
            maxDepth = MAX_NAVIGATION_DEPTH,
        )
        exitConfirmationGate.reset()
    }

    fun openVideoRoute(video: VideoItem, target: Route) {
        DiagnosticLogger.event(
            category = "video",
            name = "open_requested",
            fields = mapOf(
                "videoId" to video.id,
                "bvid" to video.bvid,
                "cid" to video.cid,
                "target" to target.diagnosticName(),
            ),
        )
        navigate(target)
    }

    fun openVideo(video: VideoItem) {
        val target = if (video.opensDetailPage()) Route.Detail(video) else Route.Player(video)
        openVideoRoute(video, target)
    }

    fun applyPgcFollowChange(video: VideoItem, following: Boolean) {
        val card = com.bili.tv.ui.screens.asFollowedBangumiCard(video)
        homeScreenState.dashboard.localMembership(
            if (video.seasonType in setOf(1, 4)) com.bili.tv.ui.screens.DashboardRail.Bangumi else com.bili.tv.ui.screens.DashboardRail.Drama,
            card, following, sessionRevision)
        if (video.seasonType in setOf(1, 4)) {
            pgcPlaybackState.followedBangumiRepository.applyFollowChange(card, following)
            mineScreenState.applyLocalBangumiFollowChange(video, following)
            homeScreenState.applyLocalBangumiFollowChange(video, following)
        } else {
            pgcPlaybackState.followedDramaRepository.applyFollowChange(card, following)
            mineScreenState.applyLocalDramaFollowChange(video, following)
        }
    }
    fun applyFavoriteChange(video: VideoItem, previous: Set<Long>, selected: Set<Long>) {
        homeScreenState.dashboard.localFavorite(video, previous, selected, sessionRevision)
        mineScreenState.applyLocalFavoriteChange(video, previous, selected)
        ((previous - selected) + (selected - previous)).forEach { id ->
            favoriteStates[id]?.applyFavoriteChange(video, id in selected)
        }
    }

    fun playVideo(video: VideoItem) {
        // History entries pin the exact part the user watched: the player must keep that cid even
        // when the remote resume lookup is missing or timed out.
        openVideoRoute(video, Route.Player(video, explicitPart = true))
    }

    fun switchRoot(route: Route) {
        if (!route.isRootRoute()) {
            navigate(route)
            return
        }
        if (route != Route.Mine) pendingAddAccount = false
        val from = backStack.lastOrNull()?.diagnosticName().orEmpty()
        navigationMotionDirection = 0
        if (!replaceWithRootRoute(backStack, route)) return
        markRouteActivation(RouteActivationReason.ROOT_SWITCH)
        DiagnosticLogger.event(
            category = "navigation",
            name = "switch_root",
            fields = mapOf(
                "from" to from,
                "to" to route.diagnosticName(),
                "depthAfter" to backStack.size,
            ),
        )
        exitConfirmationGate.reset()
    }

    fun openRoot(destination: RootDestination) {
        if (destination == RootDestination.Mine) mineSection = MineSection.HISTORY
        if (
            destination == RootDestination.Home &&
            backStack.lastOrNull()?.diagnosticName() != Route.Home.diagnosticName()
        ) {
            // Reset only when entering Home from another root page. Doing this while leaving Home
            // lets the outgoing lazy list save its old viewport again during disposal, producing
            // the stale-frame-then-jump behavior when the user later presses Right.
            homeScreenState.resetFocusForRootEntry(homeTab)
        }
        if (
            destination == RootDestination.Mine &&
            backStack.lastOrNull()?.diagnosticName() != Route.Mine.diagnosticName()
        ) {
            // Same pattern for Mine: entering from another root page must compose its first frame
            // at the top instead of replaying the previous section viewport.
            mineScreenState.resetFocusForRootEntry(mineSection)
        }
        if (
            destination == RootDestination.Live &&
            backStack.lastOrNull()?.diagnosticName() != Route.Live.diagnosticName()
        ) {
            liveScreenState.resetFocusForRootEntry()
        }
        switchRoot(destination.toRoute())
    }

    fun goBack() {
        val from = backStack.lastOrNull()?.diagnosticName().orEmpty()
        val canRestoreParent = backStack.size > 1
        if (canRestoreParent) {
            val leaving = backStack.lastOrNull()
            if (leaving is Route.Player) {
                val parent = backStack.getOrNull(backStack.lastIndex - 1)
                if (parent is Route.Detail) {
                    detailScreenStates[parent]?.markReturningFromPlayback()
                }
            }
            markRouteActivation(RouteActivationReason.BACK_RESTORE)
            navigationMotionDirection = -1
            backStack.removeAt(backStack.lastIndex)
        }
        DiagnosticLogger.event(
            category = "navigation",
            name = "back",
            fields = mapOf(
                "from" to from,
                "to" to backStack.lastOrNull()?.diagnosticName().orEmpty(),
                "depthAfter" to backStack.size,
                "activationReason" to if (canRestoreParent) {
                    RouteActivationReason.BACK_RESTORE.name
                } else {
                    "NO_PARENT"
                },
            ),
        )
        exitConfirmationGate.reset()
    }

    fun requestAppExit() {
        val now = SystemClock.elapsedRealtime()
        if (exitConfirmationGate.shouldExit(now)) {
            onExitApp()
        } else {
            Toast.makeText(context, "再按一次返回键退出应用", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(enabled = true) {
        DiagnosticLogger.event(
            category = "input",
            name = "compose_back",
            fields = mapOf(
                "route" to current.diagnosticName(),
                "depth" to backStack.size,
                "firstRunDialog" to showFirstRunNotice,
                "accountPicker" to showAccountPicker,
                "updateDialog" to (pendingUpdate != null),
            ),
        )
        when {
            showFirstRunNotice -> Unit
            showAccountPicker -> showAccountPicker = false
            pendingUpdate != null -> pendingUpdate = null
            backStack.size > 1 -> goBack()
            current.isRootRoute() -> requestAppExit()
            else -> goBack()
        }
    }

    TvUiDensity(loadedSettings.uiScale) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BiliBackground),
        ) {
            // Global 星夜电波 backdrop: static Canvas, no blur/remote assets/continuous animation,
            // and no pointer/key handlers so it never intercepts input. Root pages keep their
            // content surfaces opaque; the backdrop fills the blank space between them.
            StarNightBackdrop(modifier = Modifier.matchParentSize())
            // The startup notice is a hard modal gate. TV routes register their own focus
            // requests and BackHandlers, so keep them uncomposed until the user acknowledges it.
            if (!showFirstRunNotice) {
                val sessionLocalHistory = if (mineScreenState.playbackHistorySessionRevision == sessionRevision ||
                    mineScreenState.loadedContentKey?.startsWith("$sessionRevision:") == true)
                    mineScreenState.historyState.value else emptyList()
                @Composable
                fun RootShell(
                    destination: RootDestination,
                    requestNavigationFocus: Boolean = true,
                    suspendNavigationFocus: Boolean = false,
                    rightContentFocusRequester: FocusRequester? = null,
                    onReturnToContent: (suspend () -> Boolean)? = null,
                    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
                ) {
                    TvShell(
                        destination = destination,
                        avatarUrl = account?.avatarUrl.orEmpty(),
                        isGuest = authStore.isGuest,
                        onAvatarClick = { showAccountPicker = true },
                        avatarFocusRequestToken = accountPickerCloseToken,
                        onDestination = ::openRoot,
                        onExitConfirmationReset = exitConfirmationGate::reset,
                        onBackAtNavigation = ::requestAppExit,
                        requestNavigationFocus = requestNavigationFocus,
                        suspendNavigationFocus = suspendNavigationFocus,
                        rightContentFocusRequester = rightContentFocusRequester,
                        onReturnToContent = onReturnToContent,
                        content = content,
                    )
                }
                com.bili.tv.ui.screens.DashboardBannerPreloader(
                    homeScreenState.dashboard, authStore, sessionRevision, accountLibrary,
                    localHistory = sessionLocalHistory,
                    sidebarInset = if (LocalCompactUi.current) 60 else 68,
                    enabled = loadedSettings.showHomeTab,
                )
                SingleRouteMotion(
                    route = current,
                    direction = navigationMotionDirection,
                    // Keep navigation clear of a phone's camera cutout; the backdrop and video
                    // still cover the entire window instead of introducing system black bars.
                    modifier = Modifier.fillMaxSize().then(
                        if (current is Route.Player) Modifier
                        else Modifier.windowInsetsPadding(WindowInsets.displayCutout),
                    ),
                ) { route ->
            CompositionLocalProvider(
                LocalRouteActive provides (route == current),
                LocalRouteActivation provides routeActivation,
                com.bili.tv.ui.screens.LocalAccountLibrary provides accountLibrary,
                com.bili.tv.ui.screens.LocalDashboardBannerPreloaded provides true,
            ) {
            when (route) {
            Route.Home -> RootShell(
            destination = RootDestination.Home,
            requestNavigationFocus =
                !homeScreenState.focusState(homeTab).restoreVideoFocus &&
                    homeScreenState.focusState(homeTab).restoreSectionActionTitle == null,
            suspendNavigationFocus =
                homeScreenState.focusState(homeTab).restoreVideoFocus ||
                    homeScreenState.focusState(homeTab).restoreSectionActionTitle != null,
            onReturnToContent = {
                val homeFocusState = homeScreenState.focusState(homeTab)
                // Recommended/Popular store a selected video id, while Bangumi/Cinema store their
                // destination inside StableFocusRowState. Always ask the active feed first.
                val restored = homeFocusState.requestSelectedVideoFocus()
                if (!restored && homeTab in setOf(HomeTab.Recommended, HomeTab.Popular)) {
                    homeFocusState.focusFirstVideoAfterRefresh = true
                } else if (restored || homeTab !in setOf(HomeTab.Recommended, HomeTab.Popular)) {
                    // Section feeds do not consume the grid-only fallback marker. Never leave it
                    // armed after a failed section restore, or a later Recommended/Popular
                    // visit could steal focus onto its first card unexpectedly.
                    homeFocusState.focusFirstVideoAfterRefresh = false
                }
                restored || homeFocusState.focusFirstVideoAfterRefresh
            },
        ) {
            HomeScreen(
                state = homeScreenState,
                onOpenVideo = ::openVideo,
                onPlayVideo = ::playVideo,
                onViewDetail = { video -> openVideoRoute(video, Route.Detail(video)) },
                onOpenCreator = { creator -> navigate(Route.Creator(creator.mid, creator.name, creator.avatarUrl)) },
                onOpenFavorites = { folder -> navigate(Route.FavoriteCollection(folder)) },
                localHistory = sessionLocalHistory,
                onOpenMyBangumi = {
                    mineSection = MineSection.BANGUMI
                    mineScreenState.resetFocusForRootEntry(MineSection.BANGUMI)
                    switchRoot(Route.Mine)
                },
                onOpenPgcIndex = { navigate(Route.PgcIndex(it)) },
                selectedTab = homeTab,
                onSelectedTab = { homeTab = it },
                sessionRevision = sessionRevision,
                showPgcBanners = loadedSettings.showPgcBanners,
                showHomeTab = loadedSettings.showHomeTab,
                pgcPlaybackState = pgcPlaybackState,
                onLoginClick = { showAccountPicker = true },
            )
        }

            Route.Search -> RootShell(
            destination = RootDestination.Search,
            requestNavigationFocus = !searchScreenState.restoreResultFocus &&
                !searchScreenState.focusInitialResults,
            suspendNavigationFocus = searchScreenState.restoreResultFocus ||
                searchScreenState.focusInitialResults,
            onReturnToContent = searchScreenState::requestReturnContentFocus,
        ) {
            SearchScreen(
                state = searchScreenState,
                onOpenVideo = ::openVideo,
                sessionRevision = sessionRevision,
                onOpenCreator = { user ->
                    navigate(
                        Route.Creator(
                            mid = user.mid,
                            name = user.name,
                            avatarUrl = user.avatarUrl,
                        ),
                    )
                },
            )
        }

            Route.Live -> RootShell(
            destination = RootDestination.Live,
            requestNavigationFocus = !liveScreenState.focusState.restoreVideoFocus,
            suspendNavigationFocus = liveScreenState.focusState.restoreVideoFocus,
            onReturnToContent = {
                val restored = liveScreenState.focusState.requestSelectedVideoFocus()
                if (!restored) {
                    liveScreenState.focusState.focusFirstVideoAfterRefresh = true
                }
                restored || liveScreenState.focusState.focusFirstVideoAfterRefresh
            },
        ) {
            LiveScreen(
                state = liveScreenState,
                cookie = authStore.cookie,
                sessionRevision = sessionRevision,
                onPlayRoom = ::openVideo,
            )
        }

            Route.Dynamic -> RootShell(
            destination = RootDestination.Dynamic,
            requestNavigationFocus = !dynamicScreenState.restoreVideoFocus &&
                !dynamicScreenState.pendingViewAllReturnFocus,
            suspendNavigationFocus = dynamicScreenState.restoreVideoFocus ||
                dynamicScreenState.pendingViewAllReturnFocus,
            onReturnToContent = {
                // Deterministic right-from-nav target: always the spatially adjacent creator
                // rail — the selected UP's item, or 全部动态 when none is selected. Never the
                // video grid: selectedVideoId persists after grid browsing and would make the
                // target depend on history. Detail/Player returns keep their own grid restore
                // path (DynamicFeedGrid) and are not routed through here.
                dynamicScreenState.restoreCreatorRailFocusFromNav()
            },
        ) {
            DynamicScreen(
                state = dynamicScreenState,
                onSuccessfulRefresh = {
                    homeScreenState.dashboard.requestUploadCheck()
                    scope.launch { refreshDashboardCreatorUploads(homeScreenState.dashboard, context, authStore, sessionRevision) }
                },
                onOpenVideo = ::openVideo,
                onOpenAllCreators = { navigate(Route.FollowedCreators) },
                onOpenMine = {
                    mineSection = MineSection.HISTORY
                    mineScreenState.resetFocusForRootEntry(MineSection.HISTORY)
                    switchRoot(Route.Mine)
                },
                sessionRevision = sessionRevision,
            )
        }

            Route.Mine -> RootShell(
            destination = RootDestination.Mine,
            requestNavigationFocus =
                !mineScreenState.focusState(mineSection).restoreVideoFocus &&
                    mineScreenState.pendingTabFocusState.value == null,
            suspendNavigationFocus =
                mineScreenState.focusState(mineSection).restoreVideoFocus ||
                    mineScreenState.pendingTabFocusState.value != null,
            onReturnToContent = {
                mineScreenState.focusState(mineSection).requestSelectedVideoFocus()
            },
        ) {
            MineScreen(
                state = mineScreenState,
                onOpenVideo = { video ->
                    if (mineSection == MineSection.WATCH_LATER) openVideoRoute(video, Route.Detail(video))
                    else openVideo(video)
                },
                onOpenFavorites = { folder -> navigate(Route.FavoriteCollection(folder)) },
                onPlayHistoryVideo = ::playVideo,
                onSessionChanged = {
                    pendingAddAccount = false
                    markSessionChanged()
                },
                onSectionChanged = { mineSection = it },
                sessionRevision = sessionRevision,
                initialSection = mineSection,
                forceLogin = pendingAddAccount,
                pgcPlaybackState = pgcPlaybackState,
            )
        }

            Route.Settings -> {
                val settingsTabFocusRequester = remember { FocusRequester() }
                RootShell(
                    destination = RootDestination.Settings,
                    rightContentFocusRequester = settingsTabFocusRequester,
                ) {
                    SettingsScreen(
                        initialSettings = loadedSettings,
                        profile = playbackProfile,
                        onSessionChanged = ::markSessionChanged,
                        onSettingsChanged = { updated ->
                            initialSettings = updated
                        },
                        onStartupPageChanged = { page ->
                            startupPage = page
                        },
                        selectedTabFocusRequester = settingsTabFocusRequester,
                    )
                }
            }

            Route.FollowedCreators -> FollowedCreatorsScreen(
                state = followedCreatorsScreenState,
                onBack = {
                    // Returning to Dynamic must restore focus to the "查看全部已关注 UP" button
                    // instead of letting TvShell hand it to the sidebar's Dynamic item. The flag
                    // is set here (right before the pop, covering both the page button and the
                    // remote Back), never while leaving Dynamic — an active Dynamic would
                    // consume a flag set at entry time immediately.
                    dynamicScreenState.pendingViewAllReturnFocus = true
                    goBack()
                },
                onOpenCreator = { creator ->
                    navigate(
                        Route.Creator(
                            mid = creator.mid,
                            name = creator.name,
                            avatarUrl = creator.avatarUrl,
                        ),
                    )
                },
                sessionRevision = sessionRevision,
            )

            is Route.PgcIndex -> {
                val screenState = remember(route.category) {
                    pgcIndexScreenStates.getOrPut(route.category) {
                        PgcIndexScreenState(route.category)
                    }
                }
                PgcIndexScreen(
                    state = screenState,
                    onBack = ::goBack,
                    onOpenVideo = ::openVideo,
                )
            }

            is Route.FavoriteCollection -> FavoriteCollectionScreen(route.folder, authStore.cookie, sessionRevision, ::goBack, ::openVideo, favoriteStates.getOrPut(route.folder.id) { FavoriteCollectionState() })
            is Route.Creator -> {
                val screenState = remember(route.mid) {
                    creatorProfileScreenStates.getOrPut(route.mid, retainedCreatorIds) {
                        CreatorProfileScreenState(
                            mid = route.mid,
                            initialName = route.name,
                            initialAvatarUrl = route.avatarUrl,
                        )
                    }
                }
                CreatorProfileScreen(
                    state = screenState,
                    mid = route.mid,
                    initialName = route.name,
                    initialAvatarUrl = route.avatarUrl,
                    onBack = ::goBack,
                    onOpenVideo = ::openVideo,
                    sessionRevision = sessionRevision,
                    onFollowChanged = { mid, following ->
                        followedCreatorsScreenState.applyLocalFollowChange(mid, following)
                        if (homeScreenState.dashboard.session == sessionRevision) {
                            homeScreenState.dashboard.creatorFollowsChanged(mid, following,
                                com.bili.tv.model.FollowedCreator(mid, screenState.profileState.value.name,
                                    screenState.profileState.value.avatarUrl))
                        }
                        dynamicScreenState.followRelationsDirty = true
                    },
                )
            }

            is Route.Detail -> {
            val detailState = detailScreenStates.getOrPut(route) { DetailScreenState() }
            // Root motion is keyed by page kind. Nested details need a separate composition
            // identity so recycled episode/focus nodes cannot inherit another season's pins.
            key(detailState) {
            DetailScreen(
            video = route.video,
            state = detailState,
            profile = playbackProfile,
            onBack = ::goBack,
            onPlay = { item, authoritativePositionMs ->
                navigate(
                    Route.Player(
                        video = item,
                        explicitPart = true,
                        authoritativePositionMs = authoritativePositionMs,
                    ),
                )
            },
            onOpenVideo = ::openVideo,
            onFollowChanged = ::applyPgcFollowChange,
            onFavoriteChanged = ::applyFavoriteChange,
            watchLaterRepository = mineScreenState.watchLaterRepository,
            sessionRevision = sessionRevision,
        )
            }
            }

            is Route.Player -> PlayerScreen(
            video = route.video,
            explicitPart = route.explicitPart,
            startFromBeginning = route.startFromBeginning,
            authoritativePositionMs = route.authoritativePositionMs,
            profile = playbackProfile,
            playbackSyncRepository = playbackSyncRepository,
            onFavoriteChanged = ::applyFavoriteChange,
            onFollowChanged = ::applyPgcFollowChange,
            watchLaterRepository = mineScreenState.watchLaterRepository,
            sessionRevision = sessionRevision,
            onBack = ::goBack,
            onPlayVideo = { nextVideo, explicitPart, startFromBeginning, authoritativePositionMs ->
                // Playlist/collection/Next selections pin the part the user requested; the flag
                // rides along so a remote resume can never override an explicitly requested next
                // part. Recommendation entries arrive with explicitPart = false and stay unpinned.
                backStack[backStack.lastIndex] = playerReplacementRoute(
                    video = nextVideo,
                    explicitPart = explicitPart,
                    startFromBeginning = startFromBeginning,
                    authoritativePositionMs = authoritativePositionMs,
                )
            },
            onPlayVideoFromDetail = { nextVideo, explicitPart, startFromBeginning, authoritativePositionMs ->
                // A recommendation detail is rendered inside the current player. Once an episode
                // starts, make that detail the new player's parent in the app stack so Back from
                // the new player returns to the title the user just selected.
                markRouteActivation(RouteActivationReason.FORWARD_NAVIGATION)
                navigationMotionDirection = 1
                DiagnosticLogger.event(
                    category = "navigation",
                    name = "player_recommendation_detail_play",
                    fields = mapOf(
                        "from" to current.diagnosticName(),
                        "to" to "detail",
                        "videoId" to nextVideo.id,
                        "seasonId" to nextVideo.seasonId,
                        "depthBefore" to backStack.size,
                    ),
                )
                replaceTopAndPushRoutes(
                    stack = backStack,
                    routes = listOf(
                        Route.Detail(nextVideo),
                        playerReplacementRoute(
                            video = nextVideo,
                            explicitPart = explicitPart,
                            startFromBeginning = startFromBeginning,
                            authoritativePositionMs = authoritativePositionMs,
                        ),
                    ),
                    maxDepth = MAX_NAVIGATION_DEPTH,
                )
                exitConfirmationGate.reset()
            },
            onOpenVideo = ::openVideo,
            onOpenCreator = { mid, name, avatarUrl ->
                navigate(Route.Creator(mid = mid, name = name, avatarUrl = avatarUrl))
            },
            onPlaybackCheckpoint = { playedVideo, positionMs, durationMs, finished, checkpointId ->
                homeScreenState.recordBangumiPlayback(playedVideo, positionMs, sessionRevision)
                homeScreenState.dashboard.recordLocalPlayback(playedVideo, positionMs, durationMs, finished, sessionRevision)
                pgcPlaybackState.recordPlayback(
                    video = playedVideo,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    sessionRevision = sessionRevision,
                    checkpointId = checkpointId,
                )
                mineScreenState.recordPlayback(
                    video = playedVideo,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    finished = finished,
                    sessionRevision = sessionRevision,
                    checkpointId = checkpointId,
                )
                detailScreenStates.forEach { (detailRoute, detailState) ->
                    val matchesRoute = (playedVideo.seasonId > 0L && playedVideo.seasonId == detailRoute.video.seasonId) ||
                        (playedVideo.bvid.isNotBlank() && playedVideo.bvid == detailRoute.video.bvid) ||
                        (playedVideo.aid > 0L && playedVideo.aid == detailRoute.video.aid) ||
                        detailState.page?.episodes?.any { ep ->
                            (playedVideo.epId > 0L && ep.epId == playedVideo.epId) ||
                                (playedVideo.cid > 0L && ep.cid == playedVideo.cid) ||
                                ep.id == playedVideo.id
                        } == true
                    if (matchesRoute) {
                        detailState.recordPlaybackCheckpoint(
                            playedVideo = playedVideo,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            finished = finished,
                            checkpointId = checkpointId,
                            authenticated = authStore.isLoggedIn,
                        )
                    }
                }
            },
            )
            }
            }
            }

                if (current.showsGlobalClock()) {
                    // Only routes with a genuinely empty top-end corner render the global clock.
                    // Live/Dynamic/PGC index use that space for categories, cards or filters.
                    TimeCapsule(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 22.dp, end = 26.dp),
                    )
                }
            }

            if (showFirstRunNotice) {
                FirstRunNoticeDialog(
                    onAcknowledge = {
                        firstRunNoticeStore.acknowledge()
                        showFirstRunNotice = false
                    },
                )
            } else if (showAccountPicker) {
                AccountPickerDialog(
                    accounts = authStore.accounts,
                    currentMid = authStore.currentMid,
                    isGuest = authStore.isGuest,
                    onSelectAccount = { mid ->
                        // Clear the previously displayed AccountInfo and the add-account lock
                        // before the session refresh so switching accounts never flashes the
                        // previous account's avatar/AccountInfo, even for one frame.
                        account = null
                        pendingAddAccount = false
                        authStore.switchAccount(mid)
                        markSessionChanged()
                        showAccountPicker = false
                        accountPickerCloseToken++
                    },
                    onSelectGuest = {
                        // Guest promises "不登录任何账号": clear the displayed AccountInfo
                        // synchronously before the session revision bump so the sidebar and
                        // account private pages never keep the previous account's
                        // avatar/AccountInfo until LaunchedEffect(sessionRevision) runs on
                        // the next frame.
                        account = null
                        pendingAddAccount = false
                        authStore.selectGuest()
                        markSessionChanged()
                        showAccountPicker = false
                        accountPickerCloseToken++
                    },
                    onAddAccount = {
                        showAccountPicker = false
                        pendingAddAccount = true
                        switchRoot(Route.Mine)
                    },
                    onDismiss = {
                        showAccountPicker = false
                        accountPickerCloseToken++
                    },
                )
            } else {
                pendingUpdate?.let { update ->
                    AppUpdateDialog(
                        state = AppUpdateDialogState.Available(
                            update = update,
                            currentVersion = BuildConfig.VERSION_NAME,
                        ),
                        onDismiss = { pendingUpdate = null },
                        onInstall = { installUpdate(update) },
                        installing = updateInstalling,
                        downloadProgress = updateProgress,
                        installError = updateInstallError,
                    )
                }
            }
        }
    }
}

/** Whether the route leaves a dedicated, non-overlapping top-end slot for the wall clock. */
internal fun Route.showsGlobalClock(): Boolean = when (this) {
    Route.Home,
    Route.Search,
    Route.Mine,
    Route.Settings,
    Route.FollowedCreators,
    is Route.FavoriteCollection,
    is Route.Creator,
    is Route.Detail,
    -> true

    Route.Live,
    Route.Dynamic,
    is Route.PgcIndex,
    is Route.Player,
    -> false
}

private fun Route.motionKey(): String = diagnosticName()

@Composable
private fun SingleRouteMotion(
    route: Route,
    direction: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Route) -> Unit,
) {
    if (direction == 0) {
        Box(modifier = modifier) {
            content(route)
        }
        return
    }

    key(route.motionKey()) {
        val reveal = remember { Animatable(0f) }
        var motionFinished by remember { mutableStateOf(false) }
        val density = LocalDensity.current
        val offsetPx = with(density) { 20.dp.toPx() }
        val routeDirection = direction
        LaunchedEffect(Unit) {
            if (routeDirection < 0) delay(55)
            reveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (route is Route.Player) 110 else 155,
                    easing = FastOutSlowInEasing,
                ),
            )
            // Keeping the whole route in a hardware layer after the animation has finished makes
            // async image updates stay visually stale on the physical Xiaomi TV until a DPAD
            // event invalidates the layer. Remove the layer once it is no longer needed.
            motionFinished = true
        }
        val motionModifier = if (motionFinished) {
            modifier
        } else {
            modifier.graphicsLayer {
                alpha = reveal.value
                translationX = when {
                    route is Route.Player || routeDirection == 0 -> 0f
                    routeDirection > 0 -> offsetPx * (1f - reveal.value)
                    else -> -offsetPx * (1f - reveal.value)
                }
            }
        }
        Box(
            modifier = motionModifier,
        ) {
            content(route)
        }
    }
}

private const val MAX_NAVIGATION_DEPTH = 5
private const val BACK_CONFIRM_WINDOW_MS = 2_000L

private fun Route.diagnosticName(): String = when (this) {
    Route.Home -> "home"
    Route.Live -> "live"
    Route.Search -> "search"
    Route.Dynamic -> "dynamic"
    Route.Mine -> "mine"
    Route.Settings -> "settings"
    Route.FollowedCreators -> "followed_creators"
    is Route.PgcIndex -> "pgc_index"
    is Route.FavoriteCollection -> "favorite_collection"
    is Route.Creator -> "creator"
    is Route.Detail -> "detail"
    is Route.Player -> "player"
}

private fun Route.diagnosticFields(): Map<String, Any?> = when (this) {
    is Route.PgcIndex -> mapOf("route" to diagnosticName(), "category" to category.name)
    is Route.Creator -> mapOf("route" to diagnosticName(), "mid" to mid)
    is Route.Detail -> mapOf(
        "route" to diagnosticName(),
        "videoId" to video.id,
        "bvid" to video.bvid,
        "cid" to video.cid,
    )
    is Route.Player -> mapOf(
        "route" to diagnosticName(),
        "videoId" to video.id,
        "bvid" to video.bvid,
        "cid" to video.cid,
        "explicitPart" to explicitPart,
    )
    else -> mapOf("route" to diagnosticName())
}

private fun Route.isRootRoute(): Boolean = when (this) {
    Route.Home,
    Route.Live,
    Route.Search,
    Route.Dynamic,
    Route.Mine,
    Route.Settings -> true

    else -> false
}

@Composable
private fun FirstRunNoticeDialog(onAcknowledge: () -> Unit) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        // Keep focus state and initial request inside the dialog's composition, after its own
        // host window owns focus, so the requester is attached and touch launches do not spin.
        val acknowledgeFocus = remember { FocusRequester() }
        var acknowledgeFocused by remember { mutableStateOf(false) }
        val scrollState = rememberScrollState()
        val noticeScope = rememberCoroutineScope()
        val dialogView = LocalView.current
        val inputModeManager = LocalInputModeManager.current
        var windowFocused by remember(dialogView) { mutableStateOf(dialogView.hasWindowFocus()) }
        DisposableEffect(dialogView) {
            val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { windowFocused = it }
            dialogView.viewTreeObserver.addOnWindowFocusChangeListener(listener)
            windowFocused = dialogView.hasWindowFocus()
            onDispose {
                if (dialogView.viewTreeObserver.isAlive) {
                    dialogView.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
                }
            }
        }
        LaunchedEffect(dialogView, windowFocused) {
            if (windowFocused && inputModeManager.inputMode != InputMode.Touch) {
                requestFocusConfirmed(
                    requester = acknowledgeFocus,
                    isFocused = { acknowledgeFocused },
                    attempts = 24,
                )
            }
        }
        com.bili.tv.diagnostics.DiagnosticDialogWindow("BiliApp:dialog1")
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.82f))
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            val compactHeight = maxHeight < 560.dp
            val dialogWidth = (maxWidth - 24.dp).coerceAtMost(860.dp)
            val dialogHeight = (maxHeight - 16.dp).coerceAtMost(640.dp)
            val horizontalPadding = if (compactHeight) 18.dp else 30.dp
            val verticalPadding = if (compactHeight) 14.dp else 28.dp
            val bannerWidth = if (compactHeight) 150.dp else 210.dp
            val bannerHeight = if (compactHeight) 84.dp else 118.dp

            Column(
                modifier = Modifier
                    .width(dialogWidth)
                    .height(dialogHeight)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key in setOf(Key.DirectionUp, Key.DirectionDown)) {
                            if (!acknowledgeFocused) runCatching { acknowledgeFocus.requestFocus() }
                            noticeScope.launch {
                                scrollState.scrollTo((scrollState.value + if (event.key == Key.DirectionDown) 140 else -140)
                                    .coerceIn(0, scrollState.maxValue))
                            }
                        } else if (event.type == KeyEventType.KeyDown && event.key in setOf(Key.DirectionLeft, Key.DirectionRight) && !acknowledgeFocused) {
                            runCatching { acknowledgeFocus.requestFocus() }
                        }
                        event.type == KeyEventType.KeyDown && event.key in setOf(
                            Key.DirectionUp,
                            Key.DirectionDown,
                            Key.DirectionLeft,
                            Key.DirectionRight,
                        )
                    }
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xFF171D29))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(26.dp))
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(scrollState),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.app_banner),
                            contentDescription = "BILI for Android TV",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .width(bannerWidth)
                                .height(bannerHeight)
                                .clip(RoundedCornerShape(16.dp)),
                        )
                        Spacer(Modifier.width(if (compactHeight) 16.dp else 24.dp))
                        Column {
                            Text(
                                text = "使用须知",
                                color = Color.White,
                                fontSize = if (compactHeight) 23.sp else 27.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = "请阅读以下免责声明与数据上报说明",
                                color = BiliTextSecondary,
                                fontSize = 15.sp,
                            )
                        }
                    }

                    Spacer(Modifier.height(if (compactHeight) 12.dp else 20.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(Color.White.copy(alpha = 0.055f))
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                    ) {
                        FirstRunInfoRow(label = "作者", value = APP_AUTHOR)
                        FirstRunDivider()
                        FirstRunInfoRow(label = "源码维护", value = APP_MAINTENANCE)
                        FirstRunDivider()
                        FirstRunInfoRow(label = "项目地址", value = APP_RELEASES_URL, accent = true)
                    }

                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(15.dp))
                            .background(Color.White.copy(alpha = 0.055f))
                            .padding(horizontal = 20.dp, vertical = 16.dp),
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

                Spacer(Modifier.height(if (compactHeight) 10.dp else 20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    FocusButton(
                        text = "我已熟知",
                        onClick = onAcknowledge,
                        focusRequester = acknowledgeFocus,
                        onFocusStateChanged = { acknowledgeFocused = it },
                        modifier = if (compactHeight) Modifier.fillMaxWidth() else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun FirstRunInfoRow(label: String, value: String, accent: Boolean = false) {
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
            modifier = Modifier.width(145.dp),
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
private fun FirstRunDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color.White.copy(alpha = 0.07f)),
    )
}

internal fun VideoItem.opensDetailPage(): Boolean = isPgc || seasonId > 0

private fun RootDestination.toRoute(): Route = when (this) {
    RootDestination.Home -> Route.Home
    RootDestination.Live -> Route.Live
    RootDestination.Search -> Route.Search
    RootDestination.Dynamic -> Route.Dynamic
    RootDestination.Mine -> Route.Mine
    RootDestination.Settings -> Route.Settings
}

private fun StartupPage.toRoute(): Route = when (this) {
    StartupPage.HOME -> Route.Home
    StartupPage.LIVE -> Route.Live
    StartupPage.SEARCH -> Route.Search
    StartupPage.DYNAMIC -> Route.Dynamic
    StartupPage.MINE -> Route.Mine
}

@Composable
private fun TvShell(
    destination: RootDestination,
    avatarUrl: String,
    isGuest: Boolean = false,
    onAvatarClick: () -> Unit = {},
    onDestination: (RootDestination) -> Unit,
    onExitConfirmationReset: () -> Unit,
    onBackAtNavigation: () -> Unit,
    requestNavigationFocus: Boolean = true,
    suspendNavigationFocus: Boolean = false,
    avatarFocusRequestToken: Int = 0,
    onReturnToContent: (suspend () -> Boolean)? = null,
    rightContentFocusRequester: FocusRequester? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val navigationFocusRequester = remember(destination) { FocusRequester() }
    val errorFocusRegistry = remember(destination) { TvErrorFocusRegistry() }
    val focusScope = rememberCoroutineScope()
    var navigationFocused by remember(destination) { mutableStateOf(false) }

    BackHandler {
        if (navigationFocused) {
            onBackAtNavigation()
        } else {
            onExitConfirmationReset()
            focusScope.launch {
                requestFocusConfirmed(
                    requester = navigationFocusRequester,
                    isFocused = { navigationFocused },
                    attempts = 4,
                    retryDelayMs = 25L,
                )
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key != Key.Back) {
                    onExitConfirmationReset()
                }
                false
            },
    ) {
        SideNavigation(
            current = destination,
            onDestination = onDestination,
            selectedFocusRequester = navigationFocusRequester,
            avatarUrl = avatarUrl,
            isGuest = isGuest,
            onAvatarClick = onAvatarClick,
            requestInitialFocus = requestNavigationFocus,
            suspendFocus = suspendNavigationFocus,
            avatarFocusRequestToken = avatarFocusRequestToken,
            onReturnToContent = {
                errorFocusRegistry.requestFocus() || (onReturnToContent?.invoke() ?: false)
            },
            rightContentFocusRequester = rightContentFocusRequester,
            onNavigationFocusChanged = { navigationFocused = it },
            modifier = Modifier.width(if (LocalCompactUi.current) 60.dp else 68.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize(),
        ) {
            CompositionLocalProvider(
                LocalNavigationFocusRequester provides navigationFocusRequester,
                LocalTvErrorFocusRegistry provides errorFocusRegistry,
            ) {
                content()
            }
        }
    }
}
