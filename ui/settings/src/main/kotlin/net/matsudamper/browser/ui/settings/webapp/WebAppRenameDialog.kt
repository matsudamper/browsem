package net.matsudamper.browser.ui.settings.webapp

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
internal fun WebAppRenameDialog(
    renameDialog: WebAppRenameDialogUiState,
    confirmButtonTestTag: String,
) {
    var text by remember(renameDialog.currentTitle) { mutableStateOf(renameDialog.currentTitle) }
    AlertDialog(
        onDismissRequest = renameDialog.listener::onDismiss,
        title = { Text("名前を変更") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("名前") },
                supportingText = { Text("ホームのアイコンの名前も変わります") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { renameDialog.listener.onConfirm(text.trim()) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag(confirmButtonTestTag),
            ) {
                Text("変更")
            }
        },
        dismissButton = {
            TextButton(onClick = renameDialog.listener::onDismiss) {
                Text("キャンセル")
            }
        },
    )
}
