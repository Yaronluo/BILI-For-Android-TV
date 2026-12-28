package com.bili.tv.ui.screens

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.SavedAccount
import com.bili.tv.model.AccountInfo
import com.bili.tv.model.QrLoginInfo
import com.bili.tv.model.QrPollResult
import com.bili.tv.ui.components.BiliLogo
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.createQrCode
import com.bili.tv.ui.theme.BiliBlue
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliSurface
import com.bili.tv.ui.theme.BiliTextSecondary
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun QrLoginPanel(
    modifier: Modifier = Modifier,
    onLoggedIn: () -> Unit,
) {
    val context = LocalContext.current
    val authStore = remember(context) { BiliAuthStore(context) }
    var qrInfo by remember { mutableStateOf<QrLoginInfo?>(null) }
    var status by remember { mutableStateOf("正在生成登录二维码…") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey) {
        qrInfo = null
        errorMessage = null
        status = "正在生成登录二维码…"
        runCatching { BiliApiClient.generateQrLogin() }
            .onFailure {
                errorMessage = it.message ?: "二维码生成失败"
            }
            .onSuccess { info ->
                qrInfo = info
                status = "请使用哔哩哔哩手机客户端扫码"
                while (currentCoroutineContext().isActive) {
                    delay(2_000)
                    val pollResult = runCatching { BiliApiClient.pollQrLogin(info.key) }
                    if (pollResult.isFailure) {
                        errorMessage = pollResult.exceptionOrNull()?.message ?: "登录状态检查失败"
                        break
                    }
                    when (val result = pollResult.getOrThrow()) {
                        QrPollResult.Waiting -> status = "等待扫码…"
                        QrPollResult.Scanned -> status = "扫码成功，请在手机上确认"
                        QrPollResult.Expired -> {
                            status = "二维码已过期"
                            break
                        }
                        is QrPollResult.Success -> {
                            status = "登录成功，正在同步账号…"
                            // 只有成功解析出 AccountInfo 后才保存账号；解析失败绝不写入 mid=0
                            // 占位账号（多个 mid=0 无法被 currentMid 唯一选择），也不覆盖/新增任何
                            // 现有账号，而是显示错误并允许重新生成二维码。
                            val accountInfo = runCatching {
                                BiliApiClient.account(result.cookie)
                            }.getOrNull()
                            if (accountInfo != null) {
                                authStore.saveAccount(
                                    SavedAccount(
                                        mid = accountInfo.mid,
                                        name = accountInfo.name,
                                        avatarUrl = accountInfo.avatarUrl,
                                        cookie = result.cookie,
                                    ),
                                )
                                onLoggedIn()
                            } else {
                                errorMessage = "账号信息获取失败，请重新扫码登录"
                                status = "登录失败"
                            }
                            break
                        }
                    }
                }
            }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 34.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(0.74f)
                .clip(RoundedCornerShape(24.dp))
                .background(BiliSurface.copy(alpha = 0.96f))
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(24.dp),
                )
                .padding(28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(34.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(232.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.045f))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(18.dp),
                    )
                    .padding(15.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(202.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    if (qrInfo != null) {
                        val qrBitmap = remember(qrInfo!!.url) { createQrCode(qrInfo!!.url, 420) }
                        Image(
                            bitmap = qrBitmap,
                            contentDescription = "哔哩哔哩登录二维码",
                            modifier = Modifier.fillMaxSize().padding(9.dp),
                        )
                    } else {
                        Text("BILI", color = BiliPink, fontSize = 27.sp, fontWeight = FontWeight.Black)
                    }
                }
                Spacer(Modifier.height(13.dp))
                Text(
                    text = "使用手机客户端扫码",
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    BiliLogo(compact = true)
                    Column {
                        Text(
                            text = "登录哔哩哔哩",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "手机端确认后，电视端将自动登录",
                            color = BiliTextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (errorMessage == null && status != "二维码已过期") {
                                BiliPink.copy(alpha = 0.10f)
                            } else {
                                Color(0xFFFF5C78).copy(alpha = 0.12f)
                            },
                        )
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (errorMessage == null) BiliPink else Color(0xFFFF5C78)),
                    )
                    Text(
                        text = errorMessage ?: status,
                        color = if (errorMessage == null) Color.White.copy(alpha = 0.88f) else Color(0xFFFF8BA0),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Spacer(Modifier.height(18.dp))
                QrLoginStep(number = "1", text = "打开哔哩哔哩手机客户端")
                Spacer(Modifier.height(10.dp))
                QrLoginStep(number = "2", text = "点击首页右上角的“扫一扫”")
                Spacer(Modifier.height(10.dp))
                QrLoginStep(number = "3", text = "扫描左侧二维码并在手机上确认")

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "登录凭证仅保存在本机应用数据中",
                    color = BiliTextSecondary.copy(alpha = 0.72f),
                    fontSize = 12.sp,
                )
                if (errorMessage != null || status == "二维码已过期") {
                    Spacer(Modifier.height(16.dp))
                    FocusButton(text = "刷新二维码", onClick = { refreshKey++ })
                }
            }
        }
    }
}

@Composable
private fun QrLoginStep(number: String, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number,
                color = BiliPink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.82f),
            fontSize = 14.sp,
        )
    }
}

/**
 * TV account picker (“谁在观看”): DPAD up/down moves between the saved accounts, the fixed
 * guest row and the “添加账号” entry, Enter/DPAD-center selects, Back dismisses. The full-screen
 * overlay takes focus on open so the underlying sidebar can never steal it, mirroring
 * [SettingsScreen]'s choice overlay pattern. Guest sits after every saved account and before
 * 添加账号 so the picker always offers a mode even with zero saved accounts.
 */
@Composable
internal fun AccountPickerDialog(
    accounts: List<SavedAccount>,
    currentMid: Long,
    isGuest: Boolean = false,
    onSelectAccount: (Long) -> Unit,
    onSelectGuest: () -> Unit,
    onAddAccount: () -> Unit,
    onDismiss: () -> Unit,
) {
    val overlayFocusRequester = remember { FocusRequester() }
    val guestIndex = accounts.size
    val addAccountIndex = accounts.size + 1
    val initialFocusedIndex = when {
        isGuest -> guestIndex
        else -> accounts.indexOfFirst { it.mid == currentMid }.takeIf { it >= 0 } ?: 0
    }
    var focusedIndex by remember(initialFocusedIndex) {
        mutableIntStateOf(initialFocusedIndex)
    }

    LaunchedEffect(Unit) {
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
                        if (event.type == KeyEventType.KeyDown) {
                            focusedIndex = (focusedIndex - 1).coerceAtLeast(0)
                        }
                        true
                    }

                    Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) {
                            focusedIndex = (focusedIndex + 1).coerceAtMost(addAccountIndex)
                        }
                        true
                    }

                    Key.DirectionLeft, Key.DirectionRight -> true

                    Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                        if (event.type == KeyEventType.KeyUp) {
                            when (focusedIndex) {
                                in 0 until accounts.size -> onSelectAccount(accounts[focusedIndex].mid)
                                guestIndex -> onSelectGuest()
                                else -> onAddAccount()
                            }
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
                .width(560.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF171D29))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                .padding(horizontal = 26.dp, vertical = 24.dp),
        ) {
            Text(
                text = "谁在观看",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = "选择要使用的账号，或添加新账号",
                color = BiliTextSecondary,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(20.dp))
            if (accounts.isEmpty()) {
                Text(
                    text = "尚未保存登录账号，可先以访客模式使用公开内容",
                    color = BiliTextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                Spacer(Modifier.height(8.dp))
            } else {
                accounts.forEachIndexed { index, account ->
                    AccountPickerRow(
                        account = account,
                        current = account.mid == currentMid,
                        focused = index == focusedIndex,
                        onClick = { onSelectAccount(account.mid) },
                    )
                    Spacer(Modifier.height(9.dp))
                }
            }
            AccountPickerRow(
                guest = true,
                current = isGuest,
                focused = focusedIndex == guestIndex,
                onClick = onSelectGuest,
            )
            Spacer(Modifier.height(9.dp))
            AccountPickerRow(
                addAccount = true,
                focused = focusedIndex == addAccountIndex,
                onClick = onAddAccount,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "按确认键选择 · 按返回键关闭",
                color = BiliTextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun AccountPickerRow(
    addAccount: Boolean = false,
    guest: Boolean = false,
    account: SavedAccount? = null,
    current: Boolean = false,
    focused: Boolean = false,
    onClick: () -> Unit,
) {
    val background = when {
        focused -> Color.White
        current -> BiliPink.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.065f)
    }
    val foreground = if (focused) Color(0xFF141924) else Color.White
    val secondary = if (focused) Color(0xFF4F596B) else BiliTextSecondary
    val displayName = when {
        addAccount -> "添加账号"
        guest -> "访客"
        else -> account?.name?.takeIf { it.isNotBlank() } ?: "B站用户"
    }
    val subtitle = when {
        addAccount -> null
        guest -> "不登录账号，仅使用公开内容"
        else -> if (account != null && account.mid > 0) "UID ${account.mid}" else "已登录，等待同步账号信息"
    }
    val saved = account

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(background)
            .border(
                width = if (current && !focused) 1.dp else 0.dp,
                color = if (current && !focused) BiliPink.copy(alpha = 0.5f) else Color.Transparent,
                shape = RoundedCornerShape(13.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .then(
                    when {
                        addAccount -> Modifier.background(Brush.linearGradient(listOf(BiliPink, BiliBlue)))
                        guest -> Modifier.background(Color(0xFF232B3E))
                        else -> Modifier.background(Color(0xFF20263A))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                addAccount -> Text(
                    text = "+",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )

                guest -> Text(
                    text = "访",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )

                saved != null && saved.avatarUrl.isNotBlank() -> AsyncImage(
                    model = saved.avatarUrl,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )

                else -> Text(
                    text = displayName.take(1),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayName,
                color = foreground,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = secondary,
                    fontSize = 13.sp,
                )
            }
        }
        if (addAccount) {
            Text(text = "扫码登录", color = secondary, fontSize = 14.sp)
        } else if (current) {
            Text(
                text = "当前账号",
                color = if (focused) Color(0xFF141924) else BiliPink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}


@Composable
internal fun AccountRequiredPanel(message: String, action: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .heightIn(min = 330.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF171E2D), Color(0xFF101622)),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(28.dp))
                .padding(horizontal = 40.dp, vertical = 34.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BiliLogo(compact = true)
                    Text(
                        text = "关注动态",
                        color = BiliPink,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(17.dp))
                Text(
                    text = "不错过每一次更新",
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "$message，按 UP 主快速查看最新投稿。",
                    color = BiliTextSecondary,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    DynamicFeaturePill("关注更新")
                    DynamicFeaturePill("最新投稿")
                    DynamicFeaturePill("按 UP 主浏览")
                }
                Spacer(Modifier.height(24.dp))
                FocusButton(text = "扫码登录", onClick = action)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "登录仅用于同步 B 站关注关系与动态内容",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                )
            }

            Spacer(Modifier.width(28.dp))
            DynamicLoginIllustration(
                modifier = Modifier
                    .width(310.dp)
                    .height(280.dp),
            )
        }
    }
}

@Composable
private fun DynamicFeaturePill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.055f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(text = text, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
    }
}

@Composable
private fun DynamicLoginIllustration(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(236.dp)
                .background(
                    Brush.radialGradient(
                        listOf(BiliPink.copy(alpha = 0.16f), Color.Transparent),
                    ),
                    CircleShape,
                ),
        )
        DynamicPreviewCard(
            title = "最新投稿",
            subtitle = "关注的 UP 主刚刚更新",
            accent = BiliPink,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .graphicsLayer { rotationZ = -2.5f },
        )
        DynamicPreviewCard(
            title = "关注更新",
            subtitle = "新视频已同步到动态",
            accent = BiliBlue,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 8.dp)
                .zIndex(2f),
        )
        DynamicPreviewCard(
            title = "按 UP 主浏览",
            subtitle = "快速找到想看的内容",
            accent = Color(0xFFA78BFA),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .graphicsLayer { rotationZ = 2.5f },
        )
    }
}

@Composable
private fun DynamicPreviewCard(
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .width(238.dp)
            .height(76.dp)
            .shadow(14.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF202838))
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(accent, accent.copy(alpha = 0.52f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.9f)),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = BiliTextSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
