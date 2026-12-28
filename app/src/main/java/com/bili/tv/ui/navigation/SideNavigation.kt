package com.bili.tv.ui.navigation

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.ui.theme.BiliBlue
import com.bili.tv.ui.LocalCompactUi
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.ui.components.PROFILE_AVATAR_CACHE_KEY_PREFIX
import com.bili.tv.ui.components.TV_FOCUS_AVATAR_SCALE
import com.bili.tv.ui.components.TV_FOCUS_BUTTON_SCALE
import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState
import com.bili.tv.ui.components.requestAsyncContentFrames
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class RootDestination(val label: String) {
    Search("搜索"),
    Home("首页"),
    Live("直播"),
    Dynamic("动态"),
    Mine("我的"),
    Settings("设置"),
}

val LocalNavigationFocusRequester = staticCompositionLocalOf<FocusRequester?> { null }

private val RootDestination.materialIcon: ImageVector?
    get() = when (this) {
        RootDestination.Search -> Icons.Rounded.Search
        RootDestination.Settings -> Icons.Rounded.Settings
        else -> null
    }

private val mainDestinations = listOf(
    RootDestination.Search,
    RootDestination.Home,
    RootDestination.Live,
    RootDestination.Dynamic,
    RootDestination.Mine,
)

@Composable
fun SideNavigation(
    current: RootDestination,
    onDestination: (RootDestination) -> Unit,
    selectedFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    avatarUrl: String = "",
    isGuest: Boolean = false,
    onAvatarClick: () -> Unit = {},
    requestInitialFocus: Boolean = true,
    suspendFocus: Boolean = false,
    avatarFocusRequestToken: Int = 0,
    onReturnToContent: (suspend () -> Boolean)? = null,
    rightContentFocusRequester: FocusRequester? = null,
    onNavigationFocusChanged: (Boolean) -> Unit = {},
) {
    val shouldRequestInitialFocus = remember(current) { requestInitialFocus }
    var navigationFocusReady by remember(current) { mutableStateOf(false) }
    var focusedDestination by remember(current) { mutableStateOf<RootDestination?>(null) }
    var avatarFocused by remember(current) { mutableStateOf(false) }
    val focusScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    // The avatar gets its own FocusRequester so closing the full-screen account picker
    // (Back, saved account, Guest) can explicitly hand focus back to the sidebar avatar.
    val avatarFocusRequester = remember { FocusRequester() }
    // Every sidebar entry needs a stable requester, not just the currently selected route.
    // Otherwise Compose falls back to geometric focus search at the large Mine/avatar gap and
    // can send Down into the page content instead of continuing to the account controls.
    val destinationFocusRequesters = remember(current, selectedFocusRequester) {
        RootDestination.values().associateWith { destination ->
            if (destination == current) selectedFocusRequester else FocusRequester()
        }
    }
    var avatarFocusRequestedForToken by remember { mutableIntStateOf(avatarFocusRequestToken) }
    LaunchedEffect(avatarFocusRequestToken) {
        // Skip the initial value (and any token this composition already handled, e.g. on
        // route entry) so the token never steals the initial navigation focus.
        if (avatarFocusRequestToken == 0 ||
            avatarFocusRequestedForToken == avatarFocusRequestToken
        ) {
            return@LaunchedEffect
        }
        avatarFocusRequestedForToken = avatarFocusRequestToken
        // Request immediately, without waiting a frame: a frame wait lets the current
        // root (e.g. Mine) render its implicit focus first, so the avatar visibly
        // receives focus one frame late after closing the account picker.
        runCatching { avatarFocusRequester.requestFocus() }
    }

    fun updateNavigationFocus(destination: RootDestination, focused: Boolean) {
        if (focused) {
            if (focusedDestination == null) onNavigationFocusChanged(true)
            focusedDestination = destination
        } else if (focusedDestination == destination) {
            focusScope.launch {
                withFrameNanos { }
                if (focusedDestination == destination && !avatarFocused) {
                    focusedDestination = null
                    onNavigationFocusChanged(false)
                }
            }
        }
    }

    fun focusEnabled(destination: RootDestination): Boolean {
        if (suspendFocus) return false
        val initialGateOpen = navigationFocusReady ||
            (shouldRequestInitialFocus && destination == current)
        val semanticGateOpen = destination == current || focusedDestination != null || avatarFocused
        return initialGateOpen && semanticGateOpen
    }

    fun focusRightContent() {
        val requester = rightContentFocusRequester ?: return
        val requested = runCatching { requester.requestFocus() }.isSuccess
        if (!requested) focusManager.moveFocus(FocusDirection.Right)
        DiagnosticLogger.event(
            category = "focus",
            name = "navigation_right_content",
            fields = mapOf("requested" to requested),
        )
    }

    LaunchedEffect(current) {
        if (shouldRequestInitialFocus) {
            DiagnosticLogger.event(
                category = "focus",
                name = "navigation_initial_request",
                fields = mapOf("destination" to current.name.lowercase()),
            )
            for (attempt in 0 until 60) {
                runCatching { selectedFocusRequester.requestFocus() }
                withFrameNanos { }
                if (focusedDestination == current) break
                delay(16)
            }
        } else {
            delay(600)
        }
        navigationFocusReady = true
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(
                // 星夜电波: opaque layered midnight gradient keeps the sidebar high-contrast.
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0A0F1F),
                        Color(0xFF0D111B),
                        Color(0xFF090C15),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 8.dp, vertical = if (LocalCompactUi.current) 8.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(if (LocalCompactUi.current) 6.dp else 9.dp)) {
            mainDestinations.forEachIndexed { index, destination ->
                val destinationFocusRequester = destinationFocusRequesters.getValue(destination)
                NavigationItem(
                    destination = destination,
                    selected = destination == current,
                    onClick = { onDestination(destination) },
                    focusRequester = destinationFocusRequester,
                    focusEnabled = focusEnabled(destination),
                    upFocusRequester = if (index == 0) {
                        destinationFocusRequester
                    } else {
                        destinationFocusRequesters.getValue(mainDestinations[index - 1])
                    },
                    downFocusRequester = if (index == mainDestinations.lastIndex) {
                        avatarFocusRequester
                    } else {
                        destinationFocusRequesters.getValue(mainDestinations[index + 1])
                    },
                    onRight = when {
                        rightContentFocusRequester != null -> {
                            { focusRightContent() }
                        }
                        destination == current && onReturnToContent != null -> {
                            {
                                focusScope.launch {
                                    val restored = onReturnToContent()
                                    if (!restored) focusManager.moveFocus(FocusDirection.Right)
                                    DiagnosticLogger.event(
                                        category = "focus",
                                        name = "navigation_return_to_content",
                                        fields = mapOf("restored" to restored),
                                    )
                                }
                            }
                        }
                        else -> null
                    },
                    onFocusedChange = { focused ->
                        updateNavigationFocus(destination, focused)
                    }
                )
            }
        }

        Spacer(Modifier.weight(1f))
        ProfileAvatar(
            avatarUrl = avatarUrl,
            isGuest = isGuest,
            onClick = onAvatarClick,
            focusRequester = avatarFocusRequester,
            upFocusRequester = destinationFocusRequesters.getValue(RootDestination.Mine),
            downFocusRequester = destinationFocusRequesters.getValue(RootDestination.Settings),
            focusEnabled = !suspendFocus,
            onRight = if (rightContentFocusRequester != null) {
                { focusRightContent() }
            } else {
                null
            },
        ) { focused ->
            if (focused) {
                // The avatar is not a RootDestination, but it must participate in
                // navigation focus tracking: while it holds focus no destination is
                // focused, so leave focusedDestination null and open the semantic
                // gate via avatarFocused instead.
                if (focusedDestination == null) onNavigationFocusChanged(true)
                focusedDestination = null
                avatarFocused = true
            } else {
                // Defer like updateNavigationFocus so a same-frame focus move to a
                // nav item (which sets focusedDestination) isn't cleared by this
                // stale unfocus callback.
                focusScope.launch {
                    withFrameNanos { }
                    if (avatarFocused) {
                        avatarFocused = false
                        if (focusedDestination == null) onNavigationFocusChanged(false)
                    }
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        NavigationItem(
            destination = RootDestination.Settings,
            selected = current == RootDestination.Settings,
            onClick = { onDestination(RootDestination.Settings) },
            focusRequester = destinationFocusRequesters.getValue(RootDestination.Settings),
            focusEnabled = focusEnabled(RootDestination.Settings),
            upFocusRequester = avatarFocusRequester,
            downFocusRequester = destinationFocusRequesters.getValue(RootDestination.Settings),
            onRight = if (rightContentFocusRequester != null) {
                { focusRightContent() }
            } else {
                null
            },
            onFocusedChange = { focused ->
                updateNavigationFocus(RootDestination.Settings, focused)
            },
        )
    }
}

@Composable
private fun ProfileAvatar(
    avatarUrl: String,
    isGuest: Boolean,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onClick: () -> Unit,
    focusEnabled: Boolean = true,
    onRight: (() -> Unit)? = null,
    onFocusedChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    var focused by remember { mutableStateOf(false) }
    val avatarRequest = remember(context, avatarUrl) {
        val cacheKey = PROFILE_AVATAR_CACHE_KEY_PREFIX + avatarUrl
        ImageRequest.Builder(context)
            .data(avatarUrl)
            // Like the home covers, start independently of a deferred TV layout pass.
            .size(96, 96)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .crossfade(false)
            .build()
    }
    // The focus animation lives on the outer 44dp focus container (the same footprint as the nav
    // items): a restrained scale pop to avatarFocusScale (normalized 1.08) through the shared
    // high-damping focus spring, with a BiliPink halo and a white stroke. The inner circular
    // avatar stays round and unscaled.
    val avatarFocusScale = TV_FOCUS_AVATAR_SCALE
    val focusScale by animateFloatAsState(if (focused) avatarFocusScale else 1f, label = "avatarFocusScale")
    val focusHalo by animateColorAsState(
        targetValue = if (focused) BiliPink else Color.Transparent,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "avatarFocusHalo",
    )
    val focusStroke by animateColorAsState(
        targetValue = if (focused) Color.White else Color.Transparent,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "avatarFocusStroke",
    )
    Box(
        modifier = Modifier
            .size(44.dp)
            .testTag("side-navigation-avatar")
            .focusRequester(focusRequester)
            .graphicsLayer {
                scaleX = focusScale
                scaleY = focusScale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(focusHalo)
            .border(1.dp, focusStroke, RoundedCornerShape(14.dp))
            // While the destination focus is suspended (suspendFocus, e.g. a video return is
            // pending), the avatar must be just as unfocusable as the nav items: an always-focusable
            // avatar is the one sidebar element that can catch the intermediate focus frame between
            // the player/Detail pop and the content's own restore, flashing the highlight on the
            // avatar before it jumps back to the video.
            .focusProperties {
                canFocus = focusEnabled
                up = upFocusRequester
                down = downFocusRequester
            }
            .onPreviewKeyEvent { event ->
                when {
                    event.key == Key.DirectionLeft -> true
                    event.key == Key.DirectionRight && onRight != null -> {
                        if (event.type == KeyEventType.KeyDown) onRight()
                        true
                    }
                    else -> false
                }
            }
            .diagnosticFocus("SideNavigation:2").onFocusChanged { focusState ->
                if (focused != focusState.isFocused) {
                    focused = focusState.isFocused
                    onFocusedChange(focused)
                }
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .then(
                    if (isGuest) {
                        // Guest mode gets a neutral gray disc instead of the account gradient so
                        // it is never mistaken for a logged-in profile.
                        Modifier.background(Color(0xFF232B3E))
                    } else {
                        Modifier.background(Brush.linearGradient(listOf(BiliPink, BiliBlue)))
                    },
                )
                .border(
                    2.dp,
                    if (focused) Color.White else Color.White.copy(alpha = 0.72f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                avatarUrl.isNotBlank() -> AsyncImage(
                    model = avatarRequest,
                    contentDescription = "账号头像，按确认键切换账号",
                    contentScale = ContentScale.Crop,
                    onSuccess = { hostView.requestAsyncContentFrames() },
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                )

                isGuest -> Text(
                    text = "访",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                )

                else -> Text(
                    text = "B",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

@Composable
private fun NavigationItem(
    destination: RootDestination,
    selected: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    focusEnabled: Boolean = true,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onRight: (() -> Unit)? = null,
    onFocusedChange: (Boolean) -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val background by animateColorAsState(
        when {
            focused -> BiliPink
            selected -> BiliPink.copy(alpha = 0.18f)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "navItemBackground",
    )
    val foreground by animateColorAsState(
        when {
            focused -> Color.White
            selected -> BiliPink
            else -> BiliTextSecondary
        },
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "navItemForeground",
    )
    val scale by animateFloatAsState(if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = "navItemScale")

    val focusModifier = if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester)

    Box(
        modifier = Modifier
            .then(focusModifier)
            .testTag("side-navigation-${destination.name.lowercase()}")
            .size(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(
                width = 1.dp,
                color = when {
                    focused -> Color.White.copy(alpha = 0.9f)
                    selected -> BiliPink.copy(alpha = 0.35f)
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(14.dp),
            )
            .focusProperties {
                canFocus = focusEnabled
                if (upFocusRequester != null) up = upFocusRequester
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onPreviewKeyEvent { event ->
                when {
                    // The sidebar is the left-most focus boundary. Letting Compose perform a
                    // spatial search past it can clear focus entirely when the current page has
                    // no mounted content target yet (most visible on an empty Search page).
                    event.key == Key.DirectionLeft -> true

                    event.key == Key.DirectionRight && onRight != null -> {
                        if (event.type == KeyEventType.KeyDown) onRight()
                        true
                    }

                    else -> false
                }
            }
            .diagnosticFocus("SideNavigation:3").onFocusChanged { focusState ->
                if (focused != focusState.isFocused) {
                    focused = focusState.isFocused
                    onFocusedChange(focused)
                    DiagnosticLogger.event(
                        category = "focus",
                        name = "navigation_item_changed",
                        fields = mapOf(
                            "destination" to destination.name.lowercase(),
                            "focused" to focused,
                        ),
                    )
                }
            }
            .clickable(onClick = onClick)
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        DestinationIcon(destination = destination, tint = foreground)
    }
}

@Composable
private fun DestinationIcon(destination: RootDestination, tint: Color) {
    val materialIcon = destination.materialIcon
    if (materialIcon != null) {
        Icon(
            imageVector = materialIcon,
            contentDescription = destination.label,
            tint = tint,
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    when (destination) {
        RootDestination.Home -> OfficialHomeIcon(tint)
        RootDestination.Live -> OfficialLiveIcon(tint)
        RootDestination.Dynamic -> OfficialDynamicIcon(tint)
        RootDestination.Mine -> OfficialMineIcon(tint)
        else -> Unit
    }
}

@Composable
private fun OfficialLiveIcon(tint: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val unit = size.minDimension / 24f
        val screen = Path().apply {
            moveTo(4.5f * unit, 7f * unit)
            quadraticTo(4.5f * unit, 5.5f * unit, 6f * unit, 5.5f * unit)
            lineTo(18f * unit, 5.5f * unit)
            quadraticTo(19.5f * unit, 5.5f * unit, 19.5f * unit, 7f * unit)
            lineTo(19.5f * unit, 16.5f * unit)
            quadraticTo(19.5f * unit, 18f * unit, 18f * unit, 18f * unit)
            lineTo(6f * unit, 18f * unit)
            quadraticTo(4.5f * unit, 18f * unit, 4.5f * unit, 16.5f * unit)
            close()
        }
        drawPath(screen, color = tint)
        val cutout = Color(0xFF0D111B)
        val play = Path().apply {
            moveTo(10f * unit, 9f * unit)
            lineTo(15f * unit, 11.75f * unit)
            lineTo(10f * unit, 14.5f * unit)
            close()
        }
        drawPath(play, color = cutout)
        drawLine(
            color = tint,
            start = androidx.compose.ui.geometry.Offset(9f * unit, 20.5f * unit),
            end = androidx.compose.ui.geometry.Offset(15f * unit, 20.5f * unit),
            strokeWidth = 1.8f * unit,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun OfficialHomeIcon(tint: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val unit = size.minDimension / 24f
        val path = Path().apply {
            moveTo(3.5f * unit, 10.8f * unit)
            lineTo(12f * unit, 4.2f * unit)
            lineTo(20.5f * unit, 10.8f * unit)
            lineTo(18.8f * unit, 12.8f * unit)
            lineTo(18.8f * unit, 19.2f * unit)
            quadraticTo(18.8f * unit, 20.5f * unit, 17.4f * unit, 20.5f * unit)
            lineTo(6.6f * unit, 20.5f * unit)
            quadraticTo(5.2f * unit, 20.5f * unit, 5.2f * unit, 19.2f * unit)
            lineTo(5.2f * unit, 12.8f * unit)
            close()
        }
        drawPath(path, color = tint)
        drawLine(
            color = Color(0xFF0D111B),
            start = androidx.compose.ui.geometry.Offset(9f * unit, 15.5f * unit),
            end = androidx.compose.ui.geometry.Offset(15f * unit, 15.5f * unit),
            strokeWidth = 1.8f * unit,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun OfficialDynamicIcon(tint: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val unit = size.minDimension / 24f
        val middleCard = Path().apply {
            moveTo(7f * unit, 8f * unit)
            cubicTo(6.45f * unit, 8f * unit, 6f * unit, 8.45f * unit, 6f * unit, 9f * unit)
            lineTo(6f * unit, 15f * unit)
            cubicTo(6f * unit, 16.1f * unit, 6.9f * unit, 17f * unit, 8f * unit, 17f * unit)
            lineTo(16f * unit, 17f * unit)
            cubicTo(16.55f * unit, 17f * unit, 17f * unit, 16.55f * unit, 17f * unit, 16f * unit)
            cubicTo(17f * unit, 15.45f * unit, 16.55f * unit, 15f * unit, 16f * unit, 15f * unit)
            lineTo(8f * unit, 15f * unit)
            lineTo(8f * unit, 9f * unit)
            cubicTo(8f * unit, 8.45f * unit, 7.55f * unit, 8f * unit, 7f * unit, 8f * unit)
            close()
        }
        val topCard = Path().apply {
            fillType = PathFillType.EvenOdd
            moveTo(12f * unit, 3f * unit)
            cubicTo(10.9f * unit, 3f * unit, 10f * unit, 3.9f * unit, 10f * unit, 5f * unit)
            lineTo(10f * unit, 11f * unit)
            cubicTo(10f * unit, 12.1f * unit, 10.9f * unit, 13f * unit, 12f * unit, 13f * unit)
            lineTo(20f * unit, 13f * unit)
            cubicTo(21.1f * unit, 13f * unit, 22f * unit, 12.1f * unit, 22f * unit, 11f * unit)
            lineTo(22f * unit, 5f * unit)
            cubicTo(22f * unit, 3.9f * unit, 21.1f * unit, 3f * unit, 20f * unit, 3f * unit)
            close()
            moveTo(12f * unit, 7f * unit)
            lineTo(20f * unit, 7f * unit)
            lineTo(20f * unit, 11f * unit)
            lineTo(12f * unit, 11f * unit)
            close()
        }
        val frontCard = Path().apply {
            moveTo(3f * unit, 12f * unit)
            cubicTo(2.45f * unit, 12f * unit, 2f * unit, 12.45f * unit, 2f * unit, 13f * unit)
            lineTo(2f * unit, 19f * unit)
            cubicTo(2f * unit, 20.1f * unit, 2.9f * unit, 21f * unit, 4f * unit, 21f * unit)
            lineTo(12f * unit, 21f * unit)
            cubicTo(12.55f * unit, 21f * unit, 13f * unit, 20.55f * unit, 13f * unit, 20f * unit)
            cubicTo(13f * unit, 19.45f * unit, 12.55f * unit, 19f * unit, 12f * unit, 19f * unit)
            lineTo(4f * unit, 19f * unit)
            lineTo(4f * unit, 13f * unit)
            cubicTo(4f * unit, 12.45f * unit, 3.55f * unit, 12f * unit, 3f * unit, 12f * unit)
            close()
        }
        drawPath(middleCard, color = tint)
        drawPath(topCard, color = tint)
        drawPath(frontCard, color = tint)
    }
}

@Composable
private fun OfficialMineIcon(tint: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val unit = size.minDimension / 24f
        val stroke = Stroke(
            width = 2.1f * unit,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        drawLine(
            color = tint,
            start = androidx.compose.ui.geometry.Offset(8.5f * unit, 5.8f * unit),
            end = androidx.compose.ui.geometry.Offset(6.2f * unit, 3.5f * unit),
            strokeWidth = 2f * unit,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = androidx.compose.ui.geometry.Offset(15.5f * unit, 5.8f * unit),
            end = androidx.compose.ui.geometry.Offset(17.8f * unit, 3.5f * unit),
            strokeWidth = 2f * unit,
            cap = StrokeCap.Round,
        )
        drawRoundRect(
            color = tint,
            topLeft = androidx.compose.ui.geometry.Offset(3.5f * unit, 6f * unit),
            size = androidx.compose.ui.geometry.Size(17f * unit, 14.5f * unit),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f * unit, 4f * unit),
            style = stroke,
        )
        drawCircle(tint, radius = 1.25f * unit, center = androidx.compose.ui.geometry.Offset(9f * unit, 13f * unit))
        drawCircle(tint, radius = 1.25f * unit, center = androidx.compose.ui.geometry.Offset(15f * unit, 13f * unit))
    }
}
