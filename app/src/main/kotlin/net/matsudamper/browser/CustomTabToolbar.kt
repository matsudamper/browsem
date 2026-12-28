package net.matsudamper.browser

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.ThemeMode
import net.matsudamper.browser.resources.R as ResourcesR
import net.matsudamper.browser.ui.common.BrowserTheme
import net.matsudamper.browser.ui.common.defaultBrowserToolbarColor
import net.matsudamper.browser.ui.tabs.ProfileSwitcherUiState

internal sealed interface CustomTabToolbarTestTags {
    val id: String
    val testTag get() = "${CustomTabToolbarTestTags::class.java.name}#$id"

    object Toolbar : CustomTabToolbarTestTags {
        override val id = "custom_tab_toolbar"
    }
    object PageInfo : CustomTabToolbarTestTags {
        override val id = "custom_tab_page_info"
    }
    object TranslateButton : CustomTabToolbarTestTags {
        override val id = "custom_tab_translate_button"
    }
    object MenuButton : CustomTabToolbarTestTags {
        override val id = "custom_tab_menu_button"
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun CustomTabToolbar(
    title: String,
    url: String,
    onClose: () -> Unit,
    toolbarColor: Color?,
    onRefresh: () -> Unit,
    onSuperRefresh: () -> Unit,
    onHome: () -> Unit,
    onForward: () -> Unit,
    canGoForward: Boolean,
    onBack: () -> Unit,
    canGoBack: Boolean,
    onLongPressHistory: () -> Unit,
    isPcMode: Boolean,
    onPcModeToggle: () -> Unit,
    showInstallExtensionItem: Boolean,
    onInstallExtension: () -> Unit,
    onTranslatePage: () -> Unit,
    onShare: () -> Unit,
    onFindInPage: () -> Unit,
    onSemanticFindInPage: () -> Unit,
    onAddToHomeScreen: () -> Unit,
    showAddToHomeScreen: Boolean,
    onOpenInBrowser: (() -> Unit)?,
    // null の場合はメニューに「サイトの設定」を表示しない（設定画面のナビゲーションスタックを持たないカスタムタブ用）
    onOpenSiteSettings: (() -> Unit)?,
    pageZoomPercent: Int,
    onPageZoomIn: () -> Unit,
    onPageZoomOut: () -> Unit,
    onResetPageZoom: () -> Unit,
    cameraControl: CameraControlUiState?,
    profileSwitcher: ProfileSwitcherUiState?,
    currentTabProfileId: ProfileId?,
    onMoveTabToProfile: ((ProfileId) -> Unit)?,
    isPageLoading: Boolean = false,
    onStopLoading: () -> Unit = {},
    showCloseButton: Boolean = true,
    showHome: Boolean = false,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var menuAnchorBottomPx by remember { mutableIntStateOf(0) }
    val resolvedToolbarColor = toolbarColor ?: defaultBrowserToolbarColor()
    val toolbarContentColor = if (resolvedToolbarColor.luminance() >= 0.5f) {
        Color.Black
    } else {
        Color.White
    }
    val toolbarSecondaryContentColor = toolbarContentColor.copy(alpha = 0.72f)
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val onLongClickUrl: () -> Unit = {
        if (url.isNotBlank()) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            copyUrlToClipboard(context, url)
        }
    }

    Surface(
        color = resolvedToolbarColor,
        contentColor = toolbarContentColor,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(CustomTabToolbarTestTags.Toolbar.testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // ステータスバー領域はSurfaceの背景色で塗りつぶし、コンテンツをその下に押し出す
                .windowInsetsPadding(
                    WindowInsets.statusBarsIgnoringVisibility.only(WindowInsetsSides.Top),
                )
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showCloseButton) {
                IconButton(onClick = onClose) {
                    Icon(
                        painter = painterResource(ResourcesR.drawable.close_24dp),
                        contentDescription = "閉じる",
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .testTag(CustomTabToolbarTestTags.PageInfo.testTag)
                    .pointerInput(url) {
                        detectTapGestures(
                            onLongPress = { onLongClickUrl() },
                        )
                    }
                    .semantics {
                        onLongClick(label = "URLをコピー") {
                            onLongClickUrl()
                            true
                        }
                    }
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = url,
                    style = MaterialTheme.typography.labelSmall,
                    color = toolbarSecondaryContentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                modifier = Modifier.testTag(CustomTabToolbarTestTags.TranslateButton.testTag),
                onClick = onTranslatePage,
            ) {
                Icon(
                    painter = painterResource(ResourcesR.drawable.ic_translate_24dp),
                    contentDescription = "翻訳",
                )
            }
            Box(
                modifier = Modifier.onGloballyPositioned { coordinates ->
                    menuAnchorBottomPx = coordinates.boundsInWindow().bottom.roundToInt()
                },
            ) {
                IconButton(
                    modifier = Modifier.testTag(CustomTabToolbarTestTags.MenuButton.testTag),
                    onClick = { menuExpanded = true },
                ) {
                    Icon(
                        painter = painterResource(ResourcesR.drawable.ic_more_vert_24dp),
                        contentDescription = "メニュー",
                    )
                }
                ToolbarMenu(
                    visibleMenu = menuExpanded,
                    menuAnchorBottomPx = menuAnchorBottomPx,
                    onDismissRequest = { menuExpanded = false },
                    onRefresh = onRefresh,
                    onSuperRefresh = onSuperRefresh,
                    isPageLoading = isPageLoading,
                    onStopLoading = onStopLoading,
                    onHome = onHome,
                    onForward = onForward,
                    canGoForward = canGoForward,
                    onBack = onBack,
                    canGoBack = canGoBack,
                    onLongPressHistory = onLongPressHistory,
                    isPcMode = isPcMode,
                    onPcModeToggle = onPcModeToggle,
                    showInstallExtensionItem = showInstallExtensionItem,
                    onInstallExtension = onInstallExtension,
                    onTranslatePage = onTranslatePage,
                    onShare = onShare,
                    onFindInPage = onFindInPage,
                    onSemanticFindInPage = onSemanticFindInPage,
                    onOpenSettings = {},
                    onAddToHomeScreen = onAddToHomeScreen,
                    pageZoomPercent = pageZoomPercent,
                    onPageZoomIn = onPageZoomIn,
                    onPageZoomOut = onPageZoomOut,
                    onResetPageZoom = onResetPageZoom,
                    cameraControl = cameraControl,
                    extensionActions = listOf(),
                    extensionActionScrollState = null,
                    onExtensionActionMove = { _, _ -> },
                    onExtensionActionMoveEnd = {},
                    onExtensionActionMoveCancel = {},
                    showOpenSettings = false,
                    showAddToHomeScreen = showAddToHomeScreen,
                    showHome = showHome,
                    onOpenInBrowser = onOpenInBrowser,
                    onOpenSiteSettings = onOpenSiteSettings,
                    onOpenDownloads = null,
                    onOpenDevTools = null,
                    // Web アプリは起動時のプロファイルに固定する。カスタムタブだけ切り替える
                    profileSwitcher = profileSwitcher,
                    currentTabProfileId = currentTabProfileId,
                    onMoveTabToProfile = onMoveTabToProfile,
                )
            }
        }
    }
}

@Preview(name = "CustomTabToolbarUrlLongPress", widthDp = 412)
@Composable
private fun PreviewCustomTabToolbarUrlLongPress() {
    PreviewCustomTabToolbar(
        showCloseButton = true,
        showHome = false,
    )
}

@Preview(name = "WebAppToolbarUrlLongPress", widthDp = 412)
@Composable
private fun PreviewWebAppToolbarUrlLongPress() {
    PreviewCustomTabToolbar(
        showCloseButton = false,
        showHome = true,
    )
}

@Composable
private fun PreviewCustomTabToolbar(
    showCloseButton: Boolean,
    showHome: Boolean,
) {
    BrowserTheme(themeMode = ThemeMode.THEME_SYSTEM) {
        CustomTabToolbar(
            title = "example.com",
            url = "https://example.com/page",
            onClose = {},
            toolbarColor = null,
            onRefresh = {},
            onSuperRefresh = {},
            onHome = {},
            onForward = {},
            canGoForward = false,
            onBack = {},
            canGoBack = true,
            onLongPressHistory = {},
            isPcMode = false,
            onPcModeToggle = {},
            showInstallExtensionItem = false,
            onInstallExtension = {},
            onTranslatePage = {},
            onShare = {},
            onFindInPage = {},
            onSemanticFindInPage = {},
            onAddToHomeScreen = {},
            showAddToHomeScreen = true,
            onOpenInBrowser = {},
            onOpenSiteSettings = {},
            pageZoomPercent = 100,
            onPageZoomIn = {},
            onPageZoomOut = {},
            onResetPageZoom = {},
            cameraControl = null,
            profileSwitcher = null,
            currentTabProfileId = null,
            onMoveTabToProfile = null,
            showCloseButton = showCloseButton,
            showHome = showHome,
        )
    }
}
