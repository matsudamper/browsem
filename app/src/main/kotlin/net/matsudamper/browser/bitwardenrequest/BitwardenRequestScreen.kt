package net.matsudamper.browser.bitwardenrequest

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.compose.LifecycleStartEffect
import net.matsudamper.browser.data.ThemeMode
import net.matsudamper.browser.resources.R as ResourcesR
import net.matsudamper.browser.ui.common.BrowserTheme

@Composable
internal fun BitwardenRequestScreen(
    uiState: BitwardenRequestUiState,
    modifier: Modifier = Modifier,
) {
    var usernameField by remember { mutableStateOf<View?>(null) }
    LaunchedEffect(usernameField) {
        usernameField?.requestFocus()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = uiState.callbacks::onClose,
            )
            .safeDrawingPadding()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                // 背景のタップで閉じる処理へ、カード内のタップを渡さない
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Bitwarden から選択",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = uiState.siteOrigin,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (uiState.autofillDisabledMessageVisible) {
                    Text(
                        text = "端末の設定で自動入力サービスが有効になっていません",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (uiState.fillFailedMessageVisible) {
                    Text(
                        text = "ページに入力できませんでした。コピーして貼り付けてください",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                CredentialField(
                    label = "ID",
                    value = uiState.username,
                    siteOrigin = uiState.siteOrigin,
                    autofillHint = View.AUTOFILL_HINT_USERNAME,
                    inputType = USERNAME_INPUT_TYPE,
                    copyButtonEnabled = uiState.usernameCopyButtonEnabled,
                    onValueChange = uiState.callbacks::onUsernameChange,
                    onClickCopy = uiState.callbacks::onClickCopyUsername,
                    onViewCreate = { usernameField = it },
                )
                CredentialField(
                    label = "パスワード",
                    value = uiState.password,
                    siteOrigin = uiState.siteOrigin,
                    autofillHint = View.AUTOFILL_HINT_PASSWORD,
                    inputType = PASSWORD_INPUT_TYPE,
                    copyButtonEnabled = uiState.passwordCopyButtonEnabled,
                    onValueChange = uiState.callbacks::onPasswordChange,
                    onClickCopy = uiState.callbacks::onClickCopyPassword,
                    onViewCreate = {},
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            usernameField?.let { field ->
                                field.requestFocus()
                                field.context.getSystemService(AutofillManager::class.java)?.requestAutofill(field)
                            }
                        },
                    ) {
                        Text(text = "候補を表示")
                    }
                    Button(
                        modifier = Modifier.padding(start = 8.dp),
                        enabled = uiState.fillButtonEnabled,
                        onClick = uiState.callbacks::onClickFill,
                    ) {
                        Text(text = "ページに入力")
                    }
                }
            }
        }
    }
}

@Composable
private fun CredentialField(
    label: String,
    value: String,
    siteOrigin: String,
    autofillHint: String,
    inputType: Int,
    copyButtonEnabled: Boolean,
    onValueChange: (String) -> Unit,
    onClickCopy: () -> Unit,
    onViewCreate: (View) -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    var field by remember { mutableStateOf<SiteCredentialEditText?>(null) }
    val composedField = field
    // 画面が見えない間は再コンポーズが止まり、状態を空にしても入力欄には反映されない
    LifecycleStartEffect(composedField) {
        onStopOrDispose { composedField?.text?.clear() }
    }
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val lineColor = MaterialTheme.colorScheme.primary.toArgb()
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            AndroidView(
                modifier = Modifier.weight(1f),
                factory = { context ->
                    SiteCredentialEditText(
                        context = context,
                        siteOrigin = siteOrigin,
                        autofillHint = autofillHint,
                        inputType = inputType,
                    ).also { editText ->
                        editText.contentDescription = label
                        editText.doAfterTextChanged { text -> latestOnValueChange(text?.toString().orEmpty()) }
                        field = editText
                        onViewCreate(editText)
                    }
                },
                update = { editText ->
                    editText.setTextColor(textColor)
                    editText.backgroundTintList = ColorStateList.valueOf(lineColor)
                    if (editText.text.toString() != value) {
                        editText.setText(value)
                        editText.setSelection(editText.length())
                    }
                },
            )
            IconButton(
                enabled = copyButtonEnabled,
                onClick = onClickCopy,
            ) {
                Icon(
                    painter = painterResource(ResourcesR.drawable.ic_content_copy_24dp),
                    contentDescription = "${label}をコピー",
                )
            }
        }
    }
}

private const val SCRIM_ALPHA = 0.5f

private const val USERNAME_INPUT_TYPE = InputType.TYPE_CLASS_TEXT or
    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or
    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

private const val PASSWORD_INPUT_TYPE = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

@Preview(name = "BitwardenRequestScreenLight")
@Preview(name = "BitwardenRequestScreenDark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun BitwardenRequestScreenPreview() {
    BrowserTheme(themeMode = ThemeMode.THEME_SYSTEM) {
        BitwardenRequestScreen(
            uiState = BitwardenRequestUiState(
                themeMode = ThemeMode.THEME_SYSTEM,
                siteOrigin = "https://account.example.com",
                username = "user@example.com",
                password = "password",
                autofillDisabledMessageVisible = false,
                fillFailedMessageVisible = false,
                fillButtonEnabled = true,
                usernameCopyButtonEnabled = true,
                passwordCopyButtonEnabled = true,
                callbacks = PreviewCallbacks,
            ),
        )
    }
}

@Preview(name = "BitwardenRequestScreenAutofillDisabled")
@Composable
private fun BitwardenRequestScreenAutofillDisabledPreview() {
    BrowserTheme(themeMode = ThemeMode.THEME_SYSTEM) {
        BitwardenRequestScreen(
            uiState = BitwardenRequestUiState(
                themeMode = ThemeMode.THEME_SYSTEM,
                siteOrigin = "https://account.example.com",
                username = "",
                password = "",
                autofillDisabledMessageVisible = true,
                fillFailedMessageVisible = false,
                fillButtonEnabled = false,
                usernameCopyButtonEnabled = false,
                passwordCopyButtonEnabled = false,
                callbacks = PreviewCallbacks,
            ),
        )
    }
}

@Preview(name = "BitwardenRequestScreenFillFailed")
@Composable
private fun BitwardenRequestScreenFillFailedPreview() {
    BrowserTheme(themeMode = ThemeMode.THEME_SYSTEM) {
        BitwardenRequestScreen(
            uiState = BitwardenRequestUiState(
                themeMode = ThemeMode.THEME_SYSTEM,
                siteOrigin = "https://account.example.com",
                username = "user@example.com",
                password = "password",
                autofillDisabledMessageVisible = false,
                fillFailedMessageVisible = true,
                fillButtonEnabled = false,
                usernameCopyButtonEnabled = true,
                passwordCopyButtonEnabled = true,
                callbacks = PreviewCallbacks,
            ),
        )
    }
}

private object PreviewCallbacks : BitwardenRequestUiState.Callbacks {
    override fun onStart(autofillServiceEnabled: Boolean) = Unit

    override fun onStop() = Unit

    override fun onUsernameChange(username: String) = Unit

    override fun onPasswordChange(password: String) = Unit

    override fun onClickCopyUsername() = Unit

    override fun onClickCopyPassword() = Unit

    override fun onClickFill() = Unit

    override fun onClose() = Unit
}
