package com.bili.tv.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source-structure regression test: the sidebar avatar must be a focusable, clickable item that
 * opens the account picker ("谁在观看"), and selecting/adding accounts must route through the
 * multi-account store instead of clearing it.
 */
class SideNavigationAvatarWiringTest {

    @Test
    fun sidebarAvatar_isClickableAndOpensAccountPicker() {
        val sideNavigation = sourceFile(
            "SideNavigation.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
                "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
            ),
        )
        assertTrue(
            "SideNavigation must accept an onAvatarClick callback",
            sideNavigation.contains("onAvatarClick: () -> Unit = {}"),
        )
        val avatarCallStart = sideNavigation.indexOf("ProfileAvatar(")
        val avatarCallEnd = sideNavigation.indexOf("Spacer(Modifier.height(9.dp))", avatarCallStart)
        val avatarCallRegion = sideNavigation.substring(avatarCallStart, avatarCallEnd)
        assertTrue(
            "SideNavigation must forward onAvatarClick, guest state, the avatar focus requester and the suspend-focus gate to the profile avatar",
            avatarCallRegion.contains("avatarUrl = avatarUrl") &&
                avatarCallRegion.contains("isGuest = isGuest") &&
                avatarCallRegion.contains("onClick = onAvatarClick") &&
                avatarCallRegion.contains("focusRequester = avatarFocusRequester") &&
                avatarCallRegion.contains("focusEnabled = !suspendFocus"),
        )
        val profileAvatarRegion = braceRegion(sideNavigation, sideNavigation.indexOf("private fun ProfileAvatar"))
        assertTrue(
            "profile avatar must be focusable (onFocusChanged) and clickable",
            profileAvatarRegion.contains("onFocusChanged") && profileAvatarRegion.contains(".clickable(onClick = onClick)"),
        )

        val biliApp = sourceFile(
            "BiliApp.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/BiliApp.kt",
                "app/src/main/java/com/bili/tv/ui/BiliApp.kt",
            ),
        )
        assertTrue(
            "BiliApp must render the account picker",
            biliApp.contains("AccountPickerDialog("),
        )
        assertTrue(
            "picking an account must switch the current account and refresh the session",
            biliApp.contains("authStore.switchAccount(mid)") &&
                biliApp.contains("markSessionChanged()") &&
                biliApp.contains("showAccountPicker = false"),
        )
        assertTrue(
            "adding an account must route to the existing QR login flow without clearing accounts",
            biliApp.contains("pendingAddAccount = true") &&
                biliApp.contains("switchRoot(Route.Mine)"),
        )
        val startupSnapshotStart = biliApp.indexOf("val startupSelectAccountOnStartup")
        val startupPromptStart = biliApp.indexOf("LaunchedEffect(showFirstRunNotice)")
        assertTrue(
            "startup snapshot must exist before the prompt effect",
            startupSnapshotStart in 0 until startupPromptStart,
        )
        val startupSnapshotRegion = biliApp.substring(startupSnapshotStart, startupPromptStart)
        assertTrue(
            "startup snapshot must be captured once from the initial settings (remember without keys)",
            startupSnapshotRegion.contains("remember") &&
                startupSnapshotRegion.contains("loadedSettings.selectAccountOnStartup"),
        )
        val startupPromptRegion = braceRegion(biliApp, startupPromptStart)
        assertTrue(
            "startup account prompt must mark handled after the disclaimer regardless of the switch",
            startupPromptRegion.contains("!showFirstRunNotice") &&
                startupPromptRegion.contains("startupAccountPromptHandled = true") &&
                startupPromptRegion.contains("startupSelectAccountOnStartup") &&
                startupPromptRegion.contains("showAccountPicker = true"),
        )
        assertTrue(
            "startup prompt must open even without saved accounts (guest and add-account rows always exist)",
            !startupPromptRegion.contains("accounts.isNotEmpty()"),
        )
        assertTrue(
            "the prompt effect must not re-read live settings (runtime toggles only affect the next cold start)",
            !startupPromptRegion.contains("loadedSettings.selectAccountOnStartup"),
        )
        assertTrue(
            "first-run disclaimer must take priority over the account picker",
            biliApp.indexOf("if (showFirstRunNotice)") in 0 until biliApp.indexOf("else if (showAccountPicker)"),
        )
    }

    @Test
    fun avatarFocusMustJoinNavigationFocusTrackingAndSemanticGate() {
        val sideNavigation = sourceFile(
            "SideNavigation.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
                "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
            ),
        )
        val profileAvatarRegion = braceRegion(sideNavigation, sideNavigation.indexOf("private fun ProfileAvatar"))
        assertTrue(
            "ProfileAvatar must accept an onFocusedChange callback so the sidebar can track avatar focus",
            profileAvatarRegion.contains("onFocusedChange"),
        )
        assertTrue(
            "ProfileAvatar must report focus transitions through onFocusedChange",
            profileAvatarRegion.contains("onFocusedChange(focused)"),
        )

        val avatarCallStart = sideNavigation.indexOf("ProfileAvatar(")
        val avatarCallEnd = sideNavigation.indexOf("Spacer(Modifier.height(9.dp))", avatarCallStart)
        val avatarCallRegion = sideNavigation.substring(avatarCallStart, avatarCallEnd)
        assertTrue(
            "SideNavigation must wire avatar focus into its own focus tracking (avatarFocused) and navigation-focus reporting",
            avatarCallRegion.contains("{ focused ->") &&
                avatarCallRegion.contains("avatarFocused") &&
                avatarCallRegion.contains("onNavigationFocusChanged"),
        )

        // While the avatar holds focus there is no focusedDestination, so the
        // semantic gate must stay open explicitly (otherwise Settings is unfocusable
        // and the fourth D-pad down from the avatar gets stuck).
        val focusEnabledStart = sideNavigation.indexOf("fun focusEnabled")
        val focusEnabledRegion = braceRegion(sideNavigation, focusEnabledStart)
        assertTrue(
            "avatar focus must keep the navigation semantic gate open so Settings stays focusable",
            focusEnabledRegion.contains("avatarFocused"),
        )

        // A stale unfocus from the previously focused nav item (deferred to the next
        // frame) must not clear focus while the avatar now owns it.
        val updateFocusStart = sideNavigation.indexOf("fun updateNavigationFocus")
        val updateFocusRegion = braceRegion(sideNavigation, updateFocusStart)
        assertTrue(
            "stale nav-item unfocus must not clear navigation focus while the avatar is focused",
            updateFocusRegion.contains("!avatarFocused"),
        )
    }

    @Test
    fun guestModeIsWiredThroughAppPickerAndSidebarAvatar() {
        val biliApp = sourceFile(
            "BiliApp.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/BiliApp.kt",
                "app/src/main/java/com/bili/tv/ui/BiliApp.kt",
            ),
        )
        assertTrue(
            "BiliApp must forward guest state into the picker and the sidebar avatar",
            biliApp.contains("isGuest = authStore.isGuest"),
        )
        assertTrue(
            "picking guest must persist through the store, refresh the session and close the picker",
            biliApp.contains("onSelectGuest = {") &&
                biliApp.contains("authStore.selectGuest()") &&
                biliApp.contains("markSessionChanged()") &&
                biliApp.contains("showAccountPicker = false"),
        )
        assertTrue(
            "TvShell must forward isGuest into SideNavigation",
            biliApp.contains("isGuest = isGuest,"),
        )
    }

    @Test
    fun avatarFocusContainerUsesProminentAnimationAndGuestMarker() {
        val sideNavigation = sourceFile(
            "SideNavigation.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
                "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
            ),
        )
        val profileAvatarRegion = braceRegion(sideNavigation, sideNavigation.indexOf("private fun ProfileAvatar"))
        assertTrue(
            "ProfileAvatar must accept the guest flag in its signature",
            sideNavigation.contains("private fun ProfileAvatar(\n    avatarUrl: String,\n    isGuest: Boolean,"),
        )
        assertTrue(
            "avatar focus must scale to the normalized 1.08 token through the shared high-damping focus spring",
            sideNavigation.contains("import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState") &&
                sideNavigation.contains("import com.bili.tv.ui.components.TV_FOCUS_AVATAR_SCALE") &&
                profileAvatarRegion.contains("val avatarFocusScale = TV_FOCUS_AVATAR_SCALE") &&
                profileAvatarRegion.contains("animateFloatAsState(if (focused) avatarFocusScale else 1f, label = \"avatarFocusScale\")"),
        )
        assertTrue(
            "the avatar focus container must scale through a graphicsLayer; the BiliPink halo and white stroke keep their ~140ms tween",
            profileAvatarRegion.contains("graphicsLayer") &&
                profileAvatarRegion.contains("durationMillis = 140") &&
                profileAvatarRegion.contains("BiliPink") &&
                profileAvatarRegion.contains("Color.White"),
        )
        assertTrue(
            "the inner avatar must stay circular and guest must show a clear 访 marker",
            profileAvatarRegion.contains("CircleShape") &&
                profileAvatarRegion.contains("\"访\""),
        )
        assertTrue(
            "focus/click semantics must be preserved on the avatar",
            profileAvatarRegion.contains("onFocusChanged") &&
                profileAvatarRegion.contains(".clickable(onClick = onClick)"),
        )
    }

    @Test
    fun accountPickerPlacesGuestRowAfterAccountsBeforeAddAccount() {
        val pickerSource = sourceFile(
            "AccountAuthPanels.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/screens/AccountAuthPanels.kt",
                "app/src/main/java/com/bili/tv/ui/screens/AccountAuthPanels.kt",
            ),
        )
        val pickerStart = pickerSource.indexOf("internal fun AccountPickerDialog")
        assertTrue("AccountPickerDialog must exist", pickerStart >= 0)
        val pickerRegion = braceRegion(pickerSource, pickerStart)
        assertTrue(
            "guest row must be indexed after all saved accounts and before 添加账号",
            pickerRegion.contains("guestIndex = accounts.size") &&
                pickerRegion.contains("addAccountIndex = accounts.size + 1"),
        )
        assertTrue(
            "DPAD down must stop at the last (add-account) row so guest stays reachable",
            pickerRegion.contains("coerceAtMost(addAccountIndex)"),
        )
        assertTrue(
            "Enter/DPAD-center on the guest index must select guest mode",
            pickerRegion.contains("guestIndex -> onSelectGuest()"),
        )
        assertTrue(
            "guest row copy must be explicit and the row clickable for mouse/touch",
            pickerSource.contains("\"不登录账号，仅使用公开内容\"") &&
                pickerRegion.contains("onClick = onSelectGuest"),
        )
        assertTrue(
            "guest row must show 当前账号 when guest mode is active",
            pickerRegion.contains("current = isGuest"),
        )
    }

    @Test
    fun logoutOnlyRemovesCurrentAccountWhileClearRemovesAll() {
        val source = sourceFile(
            "MineScreen.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/screens/MineScreen.kt",
                "app/src/main/java/com/bili/tv/ui/screens/MineScreen.kt",
            ),
        ) + "\n" + sourceFile(
            "AccountAuthPanels.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/screens/AccountAuthPanels.kt",
                "app/src/main/java/com/bili/tv/ui/screens/AccountAuthPanels.kt",
            ),
        )
        assertTrue(
            "退出登录 must remove only the current account",
            source.contains("authStore.removeCurrentAccount()"),
        )
        assertTrue(
            "QR login must save only after resolving AccountInfo (mid/name/avatar)",
            source.contains("authStore.saveAccount(") &&
                source.contains("SavedAccount(") &&
                source.contains("accountInfo != null"),
        )
        assertFalse(
            "QR save path must never fall back to a mid=0 placeholder",
            source.contains("accountInfo?.mid ?: 0L"),
        )
        assertTrue(
            "QR account-info failure must surface an error and allow regenerating the QR code",
            source.contains("账号信息获取失败") &&
                source.contains("refreshKey++"),
        )
    }

    @Test
    fun accountAndGuestSelectionClearAccountStateBeforeSessionRefresh() {
        val biliApp = sourceFile(
            "BiliApp.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/BiliApp.kt",
                "app/src/main/java/com/bili/tv/ui/BiliApp.kt",
            ),
        )

        // Switching between family accounts must never flash the previously logged-in
        // account's avatar/AccountInfo: the displayed account must be cleared (and any
        // pending add-account lock released) before the session revision is bumped.
        val selectAccountStart = biliApp.indexOf("onSelectAccount = {")
        assertTrue("onSelectAccount callback must exist", selectAccountStart >= 0)
        val selectAccountRegion = braceRegion(biliApp, selectAccountStart)
        assertTrue(
            "onSelectAccount must clear account and pendingAddAccount before markSessionChanged()",
            selectAccountRegion.indexOf("account = null") in 0 until selectAccountRegion.indexOf("markSessionChanged()") &&
                selectAccountRegion.contains("pendingAddAccount = false"),
        )

        // Guest mode promises "不登录任何账号": the sidebar/account private pages must not
        // keep the previous account's avatar for the frame between the click and the
        // LaunchedEffect(sessionRevision) refresh, so account must be cleared synchronously
        // before markSessionChanged().
        val selectGuestStart = biliApp.indexOf("onSelectGuest = {")
        assertTrue("onSelectGuest callback must exist", selectGuestStart >= 0)
        val selectGuestRegion = braceRegion(biliApp, selectGuestStart)
        assertTrue(
            "onSelectGuest must clear account and pendingAddAccount before markSessionChanged()",
            selectGuestRegion.indexOf("account = null") in 0 until selectGuestRegion.indexOf("markSessionChanged()") &&
                selectGuestRegion.contains("pendingAddAccount = false"),
        )
    }

    @Test
    fun accountPickerCloseTokenRestoresSidebarAvatarFocus() {
        val biliApp = sourceFile(
            "BiliApp.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/BiliApp.kt",
                "app/src/main/java/com/bili/tv/ui/BiliApp.kt",
            ),
        )
        // A close token must be declared in BiliApp and bumped by every picker close path
        // that must return focus to the sidebar avatar.
        assertTrue(
            "BiliApp must declare a picker close token",
            biliApp.contains("var accountPickerCloseToken by remember { mutableIntStateOf(0) }"),
        )

        val pickerStart = biliApp.indexOf("AccountPickerDialog(")
        assertTrue("AccountPickerDialog call must exist", pickerStart >= 0)
        braceRegion(biliApp, pickerStart)

        // Closing via Back (onDismiss), selecting a saved account, or selecting Guest must
        // close the picker first, then bump the token so the sidebar avatar regains focus.
        val selectAccountStart = biliApp.indexOf("onSelectAccount = {")
        assertTrue("onSelectAccount callback must exist", selectAccountStart >= 0)
        val selectAccountRegion = braceRegion(biliApp, selectAccountStart)
        assertTrue(
            "onSelectAccount must close the picker then bump the close token",
            selectAccountRegion.contains("showAccountPicker = false") &&
                selectAccountRegion.indexOf("showAccountPicker = false") <
                selectAccountRegion.indexOf("accountPickerCloseToken++") &&
                selectAccountRegion.contains("accountPickerCloseToken++"),
        )

        val selectGuestStart = biliApp.indexOf("onSelectGuest = {")
        assertTrue("onSelectGuest callback must exist", selectGuestStart >= 0)
        val selectGuestRegion = braceRegion(biliApp, selectGuestStart)
        assertTrue(
            "onSelectGuest must close the picker then bump the close token",
            selectGuestRegion.contains("showAccountPicker = false") &&
                selectGuestRegion.indexOf("showAccountPicker = false") <
                selectGuestRegion.indexOf("accountPickerCloseToken++") &&
                selectGuestRegion.contains("accountPickerCloseToken++"),
        )

        val dismissStart = biliApp.indexOf("onDismiss = {")
        assertTrue("onDismiss callback must exist", dismissStart >= 0)
        val dismissRegion = braceRegion(biliApp, dismissStart)
        assertTrue(
            "onDismiss must close the picker then bump the close token",
            dismissRegion.contains("showAccountPicker = false") &&
                dismissRegion.indexOf("showAccountPicker = false") <
                dismissRegion.indexOf("accountPickerCloseToken++") &&
                dismissRegion.contains("accountPickerCloseToken++"),
        )

        val addAccountStart = biliApp.indexOf("onAddAccount = {")
        assertTrue("onAddAccount callback must exist", addAccountStart >= 0)
        val addAccountRegion = braceRegion(biliApp, addAccountStart)
        assertFalse(
            "onAddAccount must NOT bump the close token (it routes to Mine login)",
            addAccountRegion.contains("accountPickerCloseToken++"),
        )

        // RootShell forwards the close token to TvShell for all 6 root routes.
        assertTrue(
            "RootShell hosting the sidebar must forward the close token to TvShell",
            biliApp.contains("avatarFocusRequestToken = accountPickerCloseToken") &&
                Regex("RootShell\\(").findAll(biliApp).count() >= 6,
        )
        val tvShellStart = biliApp.indexOf("private fun TvShell(")
        assertTrue("TvShell must exist", tvShellStart >= 0)
        assertTrue(
            "TvShell must accept the close token parameter",
            biliApp.contains("avatarFocusRequestToken: Int = 0"),
        )
        assertTrue(
            "TvShell must forward the close token to SideNavigation",
            biliApp.contains("avatarFocusRequestToken = avatarFocusRequestToken"),
        )

        val sideNavigation = sourceFile(
            "SideNavigation.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
                "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
            ),
        )
        assertTrue(
            "SideNavigation must accept the close token parameter",
            sideNavigation.contains("avatarFocusRequestToken: Int = 0"),
        )
        assertTrue(
            "SideNavigation must own a FocusRequester for the avatar",
            sideNavigation.contains("val avatarFocusRequester = remember { FocusRequester() }"),
        )

        val avatarCallStart = sideNavigation.indexOf("ProfileAvatar(")
        val avatarCallEnd = sideNavigation.indexOf("Spacer(Modifier.height(9.dp))", avatarCallStart)
        val avatarCallRegion = sideNavigation.substring(avatarCallStart, avatarCallEnd)
        assertTrue(
            "SideNavigation must attach the FocusRequester to the profile avatar",
            avatarCallRegion.contains("focusRequester = avatarFocusRequester"),
        )

        val profileAvatarStart = sideNavigation.indexOf("private fun ProfileAvatar(")
        assertTrue("ProfileAvatar composable must exist", profileAvatarStart >= 0)
        assertTrue(
            "ProfileAvatar must accept a FocusRequester parameter",
            sideNavigation.contains("focusRequester: FocusRequester"),
        )
        val profileAvatarRegion = braceRegion(sideNavigation, profileAvatarStart)
        assertTrue(
            "ProfileAvatar must apply the FocusRequester to its focus container",
            profileAvatarRegion.contains("focusRequester(focusRequester)"),
        )

        // The token effect must skip the initial value (and any token already handled) so
        // it never steals initial focus, then request avatar focus immediately. It must not
        // wait a frame first: that wait lets the current root (Mine) render its focus before
        // the avatar regains it, producing the one-frame avatar flash on picker close.
        val tokenEffectStart = sideNavigation.indexOf("LaunchedEffect(avatarFocusRequestToken)")
        assertTrue("SideNavigation must run an effect keyed on the close token", tokenEffectStart >= 0)
        val tokenEffectRegion = braceRegion(sideNavigation, tokenEffectStart)
        assertTrue(
            "the token effect must skip the initial/handled token and request avatar focus immediately",
            tokenEffectRegion.contains("avatarFocusRequestToken == 0") &&
                tokenEffectRegion.contains("avatarFocusRequestedForToken == avatarFocusRequestToken") &&
                tokenEffectRegion.contains("avatarFocusRequester.requestFocus()"),
        )
        assertFalse(
            "the token effect must not wait a frame before requesting avatar focus (the wait lets the current root render focus first, flashing it for one frame)",
            tokenEffectRegion.contains("withFrameNanos"),
        )
    }

    @Test
    fun searchAndMineRestoreFocusSuspendTheSidebarIncludingAvatar() {
        val biliApp = sourceFile(
            "BiliApp.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/BiliApp.kt",
                "app/src/main/java/com/bili/tv/ui/BiliApp.kt",
            ),
        )

        // Search: while a result restore (video return) or initial-results focus is pending, the
        // sidebar navigation focus must be suspended.
        val searchStart = biliApp.indexOf("Route.Search -> RootShell(")
        assertTrue("Search RootShell wiring must exist", searchStart >= 0)
        val searchEnd = biliApp.indexOf("Route.Dynamic -> RootShell(", searchStart)
        assertTrue("Search RootShell must be followed by the Dynamic RootShell", searchEnd > searchStart)
        val searchRegion = biliApp.substring(searchStart, searchEnd)
        assertTrue(
            "Search must pass suspendNavigationFocus while restoreResultFocus is pending",
            searchRegion.contains("suspendNavigationFocus = searchScreenState.restoreResultFocus ||") &&
                searchRegion.contains("searchScreenState.focusInitialResults"),
        )

        // Mine: while a video return (restoreVideoFocus) or pending tab switch is pending, the
        // sidebar navigation focus must be suspended.
        val mineStart = biliApp.indexOf("Route.Mine -> RootShell(")
        assertTrue("Mine RootShell wiring must exist", mineStart >= 0)
        val mineEnd = biliApp.indexOf("Route.Settings ->", mineStart)
        assertTrue("Mine TvShell must be followed by the Settings route", mineEnd > mineStart)
        val mineRegion = biliApp.substring(mineStart, mineEnd)
        assertTrue(
            "Mine must pass suspendNavigationFocus while restoreVideoFocus is pending",
            mineRegion.contains("suspendNavigationFocus =") &&
                mineRegion.contains("mineScreenState.focusState(mineSection).restoreVideoFocus"),
        )

        // The avatar must be gated by the same suspendFocus so it can never catch the
        // intermediate focus frame between the video pop and the content's own restore.
        val sideNavigation = sourceFile(
            "SideNavigation.kt",
            listOf(
                "src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
                "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
            ),
        )
        val avatarCallStart = sideNavigation.indexOf("ProfileAvatar(")
        val avatarCallEnd = sideNavigation.indexOf("Spacer(Modifier.height(9.dp))", avatarCallStart)
        val avatarCallRegion = sideNavigation.substring(avatarCallStart, avatarCallEnd)
        assertTrue(
            "SideNavigation must disable the avatar while suspendFocus is active",
            avatarCallRegion.contains("focusEnabled = !suspendFocus"),
        )
        val profileAvatarStart = sideNavigation.indexOf("private fun ProfileAvatar(")
        assertTrue("ProfileAvatar composable must exist", profileAvatarStart >= 0)
        assertTrue(
            "ProfileAvatar must accept a focusEnabled gate parameter",
            sideNavigation.contains(
                "private fun ProfileAvatar(\n" +
                    "    avatarUrl: String,\n" +
                    "    isGuest: Boolean,\n" +
                    "    focusRequester: FocusRequester,\n" +
                    "    upFocusRequester: FocusRequester,\n" +
                    "    downFocusRequester: FocusRequester,\n" +
                    "    onClick: () -> Unit,\n" +
                    "    focusEnabled: Boolean = true,",
            ),
        )
        val profileAvatarRegion = braceRegion(sideNavigation, profileAvatarStart)
        assertTrue(
            "the avatar focus container must honor the gate through focusProperties canFocus",
            profileAvatarRegion.contains(".focusProperties {") &&
                profileAvatarRegion.contains("canFocus = focusEnabled"),
        )
    }

    private fun braceRegion(source: String, openBrace: Int): String {
        val start = source.indexOf('{', openBrace)
        assertTrue("expected an opening brace", start >= 0)
        var depth = 0
        for (index in start until source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, index + 1)
                }
            }
        }
        return source.substring(start)
    }

    private fun sourceFile(name: String, candidates: List<String>): String {
        val file = candidates.firstOrNull { File(it).isFile }
            ?: error("Cannot locate $name from ${File(".").absolutePath}")
        return File(file).readText()
    }
}
