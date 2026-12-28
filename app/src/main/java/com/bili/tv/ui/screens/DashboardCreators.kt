package com.bili.tv.ui.screens

import com.bili.tv.ui.components.rememberRequestCoverFrame
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.bili.tv.model.FollowedCreator
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.FocusButton
import com.bili.tv.ui.components.requestFocusConfirmed
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary

internal fun dashboardCreatorIds(value: String): List<Long> = value.split(',').mapNotNull { it.toLongOrNull()?.takeIf { id -> id > 0 } }.distinct().take(5)
internal fun dashboardChosenCreators(followed: List<FollowedCreator>, ids: List<Long>?): List<FollowedCreator> {
    val byMid = followed.filter { it.mid > 0 }.associateBy { it.mid }
    return if (ids == null) byMid.values.take(5) else ids.distinct().take(5).mapNotNull(byMid::get)
}
internal fun dashboardCreatorBaseline(latest: Long, nowSeconds: Long): Long =
    if (latest > 0 && latest >= nowSeconds - 7 * 86400L) 0 else latest.coerceAtLeast(0)
internal fun dashboardCreatorVideo(creator: FollowedCreator) = VideoItem(
    "up:${creator.mid}", creator.name, "", "", "", "UP主", "", 0, 0, "",
    coverUrl = creator.avatarUrl, authorId = creator.mid, authorAvatarUrl = creator.avatarUrl)
internal fun dashboardCreatorPickerVideo() = VideoItem("pick", "选择 UP 主", "", "", "", "", "", 0, 0, "")

@Composable
internal fun DashboardCreatorSelectButton(
    onClick: () -> Unit, focusRequester: FocusRequester,
    onFocusStateChanged: (Boolean) -> Unit, modifier: Modifier = Modifier, label: String = "选择 UP 主",
) {
    var focused by remember { mutableStateOf(false) }
    val frame = rememberRequestCoverFrame()
    Row(modifier.focusRequester(focusRequester).onFocusChanged {
        focused = it.isFocused; onFocusStateChanged(it.isFocused); frame()
    }.clip(RoundedCornerShape(18.dp))
        .background(if (focused) Color(0xFF392439) else Color(0xFF1B2230))
        .border(1.dp, if (focused) BiliPink else Color(0xFF394154), RoundedCornerShape(18.dp))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("＋", color = if (focused) BiliPink else Color(0xFFAB9ECA), fontSize = 14.sp)
        Text(label, color = if (focused) Color.White else Color(0xFFB9C0D0), fontSize = 12.sp)
    }
}

@Composable
internal fun DashboardCreatorAvatar(video: VideoItem, hasUpdate: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val requestFrame = rememberRequestCoverFrame()
    LaunchedEffect(hasUpdate, focused) { requestFrame() }
    Column(modifier.onFocusChanged { focused = it.isFocused; requestFrame() }
        .semantics { contentDescription = "${video.title}${if (hasUpdate) "，有新视频" else ""}，确认进入 UP 个人页" }
        .clickable(onClick = onClick).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(94.dp)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF222A3C))
                .border(if (focused) 3.dp else 1.dp, if (focused) BiliPink else Color(0xFF49516A), CircleShape),
                contentAlignment = Alignment.Center) {
                Text(video.title.take(1), color = Color.White, fontSize = 28.sp)
                AsyncImage(video.coverUrl, null, contentScale = ContentScale.Crop, onSuccess = { requestFrame() },
                    modifier = Modifier.fillMaxSize().padding(4.dp).clip(CircleShape))
            }
            if (hasUpdate) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(15.dp)
                .testTag("creator-update:${video.authorId}").clip(CircleShape).background(BiliPink)
                .border(3.dp, Color(0xFF0D1424), CircleShape))
        }
        Text(video.title, color = if (focused) BiliPink else Color(0xFFE8EAF3), fontSize = 14.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DashboardCreatorPicker(
    creators: List<FollowedCreator>, selected: List<Long>, loading: Boolean,
    onRetry: () -> Unit, onDismiss: () -> Unit, onSave: (List<Long>) -> Unit,
    title: String = "选择关注的 UP 主", folderMode: Boolean = false,
) {
    var draft by remember { mutableStateOf(selected) }
    var notice by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    var firstFocused by remember { mutableStateOf(false) }
    var cancelFocused by remember { mutableStateOf(false) }
    // Keep positions stable while selecting; regroup the saved choices on the next opening.
    val ordered = remember(creators, selected) {
        val chosen = dashboardChosenCreators(creators, selected)
        val ids = chosen.map { it.mid }.toSet()
        chosen + (if (chosen.isNotEmpty()) List<FollowedCreator?>(5 - chosen.size) { null } else emptyList()) +
            creators.filterNot { it.mid in ids }
    }
    val parentFrame = rememberRequestCoverFrame()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val frame = rememberRequestCoverFrame()
        LaunchedEffect(creators, loading, draft, notice) { frame(); parentFrame() }
        Column(Modifier.width(640.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF141B29)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("已选 ${draft.size} / 5 · 确认键选择或取消", color = BiliTextSecondary, fontSize = 13.sp)
            if (notice.isNotBlank()) Text(notice, color = BiliPink, fontSize = 13.sp)
            if (creators.isEmpty()) {
                Text(if (loading) "正在加载关注列表…" else if (folderMode) "暂无收藏夹，请先创建收藏夹或重试。" else "还没有可选择的 UP 主，请先关注或重试。", color = BiliTextSecondary)
                if (!loading) FocusButton(if (folderMode) "重试收藏夹" else "重试关注列表", onRetry, primary = false)
            }
            LazyVerticalGrid(columns = GridCells.Fixed(5), modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                itemsIndexed(ordered, key = { index, creator -> creator?.mid ?: "gap:$index" }) { index, creator ->
                    if (creator == null) { Spacer(Modifier.height(1.dp)); return@itemsIndexed }
                    var focused by remember { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                        .onFocusChanged { focused = it.isFocused; if (index == 0) firstFocused = it.isFocused; frame(); parentFrame() }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            when {
                                creator.mid in draft -> { draft = draft - creator.mid; notice = "" }
                                draft.size < 5 -> { draft = draft + creator.mid; notice = "" }
                                else -> notice = if (folderMode) "最多选择 5 个，请先取消一个" else "最多选择 5 位，请先取消一位"
                            }
                            frame(); parentFrame()
                        }.padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(68.dp)) {
                            Box(Modifier.fillMaxSize().border(if (focused) 3.dp else 1.dp,
                                if (focused) BiliPink else Color(0xFF49516A), CircleShape)
                                .padding(4.dp).clip(CircleShape).background(Color(0xFF303A50)), contentAlignment = Alignment.Center) {
                                Text(if (folderMode) "☆" else creator.name.take(1), color = BiliTextSecondary, fontSize = 20.sp)
                                AsyncImage(creator.avatarUrl, null, contentScale = ContentScale.Crop,
                                    onSuccess = { frame() }, modifier = Modifier.fillMaxSize().clip(CircleShape))
                            }
                            if (creator.mid in draft) Box(Modifier.align(Alignment.BottomEnd).size(19.dp)
                                .clip(CircleShape).background(BiliPink).border(2.dp, Color(0xFF141B29), CircleShape),
                                contentAlignment = Alignment.Center) {
                                Text("✓", color = Color.White, fontSize = 11.sp)
                            }
                        }
                        Text(creator.name, color = if (focused) BiliPink else Color.White, fontSize = 12.sp, maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.height(34.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                FocusButton("取消", onDismiss, primary = false, focusRequester = cancel,
                    onFocusStateChanged = { cancelFocused = it; frame(); parentFrame() })
                FocusButton("保存选择", { onSave(draft) })
            }
        }
        LaunchedEffect(ordered.firstOrNull()?.mid) {
            withFrameNanos { }
            if (ordered.firstOrNull() != null) requestFocusConfirmed(first, { firstFocused })
            else requestFocusConfirmed(cancel, { cancelFocused })
        }
    }
}
