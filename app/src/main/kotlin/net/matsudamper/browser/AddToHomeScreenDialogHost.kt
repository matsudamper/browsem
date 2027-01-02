package net.matsudamper.browser

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.feature.webapk.WebApkInstallResult

@Composable
internal fun AddToHomeScreenDialogHost(
    controller: AddToHomeScreenDialogController,
    onPinWebAppToHome: suspend (
        target: AddToHomeScreenTarget,
        label: String,
        favicon: Bitmap?,
        onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
    ) -> Boolean,
    onInstallWebApk: suspend (
        target: AddToHomeScreenTarget,
        label: String,
        favicon: Bitmap?,
        onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
    ) -> WebApkInstallResult,
    pinWebAppScope: CoroutineScope,
    onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
) {
    val context = LocalContext.current
    val dialogState = controller.state ?: return
    val target = dialogState.target
    val showShortcutOption = target is AddToHomeScreenTarget.NewPage
    AddToHomeScreenDialog(
        url = target.url,
        title = target.title,
        favicon = dialogState.favicon,
        isIconLoading = dialogState.isIconLoading,
        showShortcutOption = showShortcutOption,
        onAddWebApp = { title ->
            pinWebAppScope.launch {
                val isPinned = onPinWebAppToHome(target, title, dialogState.favicon, onRegisterWebApp)
                if (!isPinned) {
                    Toast.makeText(context, "ランチャーがショートカット追加に対応していません", Toast.LENGTH_SHORT).show()
                }
            }
            controller.dismiss()
        },
        onInstallWebApk = { title ->
            pinWebAppScope.launch {
                val message = onInstallWebApk(target, title, dialogState.favicon, onRegisterWebApp).toUserMessage()
                if (message != null) {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
            controller.dismiss()
        },
        onAddShortcut = { title ->
            pinUrlShortcutToHome(
                context = context,
                url = target.url,
                title = title,
                favicon = dialogState.favicon,
            )
            controller.dismiss()
        },
        onDismiss = controller::dismiss,
    )
}

internal fun AddToHomeScreenDialogController.requestFromPage(
    pageUrl: String,
    pageTitle: String,
    profileId: ProfileId,
    webAppManifestJson: String?,
    fallbackFavicon: android.graphics.Bitmap?,
    onIconLoaded: ((android.graphics.Bitmap?) -> Unit)? = null,
) {
    request(
        target = AddToHomeScreenTarget.NewPage(
            url = pageUrl,
            title = pageTitle,
            profileId = profileId,
        ),
        webAppManifestJson = webAppManifestJson,
        fallbackFavicon = fallbackFavicon,
        onIconLoaded = onIconLoaded,
    )
}

internal fun AddToHomeScreenDialogController.requestFromRegisteredWebApp(
    webAppId: WebAppId,
    startUrl: String,
    title: String,
    profileId: ProfileId,
) {
    request(
        target = AddToHomeScreenTarget.RegisteredWebApp(
            webAppId = webAppId,
            url = startUrl,
            title = title,
            profileId = profileId,
        ),
    )
}
