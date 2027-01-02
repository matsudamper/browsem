package net.matsudamper.browser.ui.settings.webapp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import net.matsudamper.browser.resources.R as ResourcesR
import net.matsudamper.browser.ui.common.BrowserTheme
import net.matsudamper.browser.ui.common.StatusBarAppearanceEffect

sealed interface WebAppSettingsScreenTestTags {
    val id: String

    val testTag get() = "${WebAppSettingsScreenTestTags::class.java.name}#$id"

    data object Root : WebAppSettingsScreenTestTags {
        override val id = "root"
    }

    data object TitleItem : WebAppSettingsScreenTestTags {
        override val id = "title_item"
    }

    data object ToolbarItem : WebAppSettingsScreenTestTags {
        override val id = "toolbar_item"
    }

    data object RenameConfirmButton : WebAppSettingsScreenTestTags {
        override val id = "rename_confirm_button"
    }
}

/** ウェブアプリのアイコンの長押しメニューから開く、アプリごとの設定画面 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebAppSettingsScreen(
    uiState: WebAppSettingsScreenUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StatusBarAppearanceEffect(MaterialTheme.colorScheme.surface)
    Scaffold(
        modifier = modifier.testTag(WebAppSettingsScreenTestTags.Root.testTag),
        topBar = {
            TopAppBar(
                title = { Text("アプリの設定") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(ResourcesR.drawable.ic_arrow_back_24dp),
                            contentDescription = "戻る",
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues),
        ) {
            ListItem(
                headlineContent = { Text("名前") },
                supportingContent = { Text(uiState.title) },
                modifier = Modifier
                    .testTag(WebAppSettingsScreenTestTags.TitleItem.testTag)
                    .clickable(onClick = uiState.callbacks::onClickTitle),
            )
            ListItem(
                headlineContent = { Text("開始URL") },
                supportingContent = { Text(uiState.startUrl) },
            )
            ListItem(
                headlineContent = { Text("アドレスバーを表示") },
                supportingContent = { Text("オフにしても、アプリの範囲外のページでは表示します") },
                trailingContent = {
                    Switch(
                        checked = uiState.toolbarSwitchChecked,
                        onCheckedChange = null,
                    )
                },
                modifier = Modifier
                    .testTag(WebAppSettingsScreenTestTags.ToolbarItem.testTag)
                    .toggleable(
                        value = uiState.toolbarSwitchChecked,
                        role = Role.Switch,
                        onValueChange = uiState.callbacks::onChangeToolbarSwitch,
                    ),
            )
        }
    }

    val renameDialog = uiState.renameDialog
    if (renameDialog != null) {
        WebAppRenameDialog(
            renameDialog = renameDialog,
            confirmButtonTestTag = WebAppSettingsScreenTestTags.RenameConfirmButton.testTag,
        )
    }
}

private object PreviewCallbacks : WebAppSettingsScreenUiState.Callbacks {
    override fun onClickTitle() = Unit
    override fun onChangeToolbarSwitch(checked: Boolean) = Unit
}

@Preview(showBackground = true)
@Composable
private fun PreviewWebAppSettingsScreen() {
    BrowserTheme(darkTheme = false) {
        WebAppSettingsScreen(
            uiState = WebAppSettingsScreenUiState(
                title = "Example",
                startUrl = "https://example.com/very/long/path/to/start?query=value&another=value",
                toolbarSwitchChecked = true,
                renameDialog = null,
                callbacks = PreviewCallbacks,
            ),
            onBack = {},
        )
    }
}
