package net.matsudamper.browser.ui.settings.backup

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.matsudamper.browser.resources.R as ResourcesR
import net.matsudamper.browser.ui.common.BrowserTheme
import net.matsudamper.browser.ui.common.StatusBarAppearanceEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupProgressScreen(
    uiState: BackupProgressUiState,
    modifier: Modifier = Modifier,
) {
    StatusBarAppearanceEffect(MaterialTheme.colorScheme.surface)
    BackHandler(enabled = uiState.phase is BackupProgressUiState.Phase.InProgress) {}

    val title = if (uiState.isImport) "インポート" else "エクスポート"

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (uiState.phase !is BackupProgressUiState.Phase.InProgress) {
                        IconButton(onClick = uiState.callbacks::onDismiss) {
                            Icon(
                                painter = painterResource(ResourcesR.drawable.ic_arrow_back_24dp),
                                contentDescription = "戻る",
                            )
                        }
                    }
                },
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            when (val phase = uiState.phase) {
                is BackupProgressUiState.Phase.WaitingForFile -> {
                    CircularProgressIndicator()
                }

                is BackupProgressUiState.Phase.InProgress -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.widthIn(max = 320.dp),
                    ) {
                        if (phase.fraction != null) {
                            LinearProgressIndicator(
                                progress = { phase.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(phase.message)
                        if (phase.fraction != null) {
                            Spacer(Modifier.height(8.dp))
                            Text("${(phase.fraction * 100).toInt()}%")
                        }
                    }
                }

                is BackupProgressUiState.Phase.Completed -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(phase.successMessage)
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = uiState.callbacks::onDismiss) {
                            Text("閉じる")
                        }
                    }
                }

                is BackupProgressUiState.Phase.PendingRestart -> {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text("インポートが完了しました") },
                        text = {
                            if (phase.errorMessage != null) {
                                Text(phase.errorMessage)
                            } else {
                                Text("変更を反映するためアプリを終了してください。")
                            }
                        },
                        confirmButton = {
                            Button(onClick = uiState.callbacks::onRestart) {
                                Text("アプリを終了")
                            }
                        },
                    )
                }

                is BackupProgressUiState.Phase.Error -> {
                    AlertDialog(
                        onDismissRequest = uiState.callbacks::onDismiss,
                        title = { Text("エラーが発生しました") },
                        text = { Text(phase.message) },
                        confirmButton = {
                            TextButton(onClick = uiState.callbacks::onDismiss) {
                                Text("閉じる")
                            }
                        },
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BackupProgressScreenWaitingPreview() {
    BrowserTheme(darkTheme = false) {
        BackupProgressScreen(
            uiState = BackupProgressUiState(
                isImport = false,
                phase = BackupProgressUiState.Phase.WaitingForFile,
                callbacks = object : BackupProgressUiState.Callbacks {
                    override fun onDismiss() = Unit
                    override fun onRestart() = Unit
                    override fun onFileSelected(uri: Uri?) = Unit
                },
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun BackupProgressScreenInProgressPreview() {
    BrowserTheme(darkTheme = false) {
        BackupProgressScreen(
            uiState = BackupProgressUiState(
                isImport = true,
                phase = BackupProgressUiState.Phase.InProgress(
                    message = "タブデータを書き出し中…",
                    fraction = 0.42f,
                ),
                callbacks = object : BackupProgressUiState.Callbacks {
                    override fun onDismiss() = Unit
                    override fun onRestart() = Unit
                    override fun onFileSelected(uri: Uri?) = Unit
                },
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun BackupProgressScreenCompletedPreview() {
    BrowserTheme(darkTheme = false) {
        BackupProgressScreen(
            uiState = BackupProgressUiState(
                isImport = false,
                phase = BackupProgressUiState.Phase.Completed("バックアップを書き出しました"),
                callbacks = object : BackupProgressUiState.Callbacks {
                    override fun onDismiss() = Unit
                    override fun onRestart() = Unit
                    override fun onFileSelected(uri: Uri?) = Unit
                },
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun BackupProgressScreenPendingRestartPreview() {
    BrowserTheme(darkTheme = false) {
        BackupProgressScreen(
            uiState = BackupProgressUiState(
                isImport = true,
                phase = BackupProgressUiState.Phase.PendingRestart(errorMessage = null),
                callbacks = object : BackupProgressUiState.Callbacks {
                    override fun onDismiss() = Unit
                    override fun onRestart() = Unit
                    override fun onFileSelected(uri: Uri?) = Unit
                },
            ),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun BackupProgressScreenErrorPreview() {
    BrowserTheme(darkTheme = false) {
        BackupProgressScreen(
            uiState = BackupProgressUiState(
                isImport = false,
                phase = BackupProgressUiState.Phase.Error(
                    message = "復元に失敗しました: ファイルが見つかりません",
                    pendingRestart = false,
                ),
                callbacks = object : BackupProgressUiState.Callbacks {
                    override fun onDismiss() = Unit
                    override fun onRestart() = Unit
                    override fun onFileSelected(uri: Uri?) = Unit
                },
            ),
        )
    }
}
