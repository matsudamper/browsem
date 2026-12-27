package net.matsudamper.browser.navigation

import android.os.Process
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.receiveAsFlow
import net.matsudamper.browser.OuterNavActions
import net.matsudamper.browser.buildBackupFileName
import net.matsudamper.browser.data.BackupRepository
import net.matsudamper.browser.screen.backup.BackupProgressViewModel
import net.matsudamper.browser.ui.settings.backup.BackupProgressScreen
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun BackupProgressNavContent(
    key: AppDestination.BackupProgress,
    navActions: OuterNavActions,
) {
    val backupViewModel: BackupProgressViewModel = koinViewModel { parametersOf(key.isImport) }
    val backupUiState by backupViewModel.uiState.collectAsState()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupRepository.MIME_TYPE),
    ) { uri ->
        backupUiState.callbacks.onFileSelected(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        backupUiState.callbacks.onFileSelected(uri)
    }

    LaunchedEffect(backupViewModel) {
        backupViewModel.eventHandler.receiveAsFlow().collect { handler ->
            handler(object : BackupProgressViewModel.Event {
                override fun onRequestFilePicker() {
                    if (key.isImport) {
                        importLauncher.launch(
                            arrayOf(BackupRepository.MIME_TYPE, "application/octet-stream", "*/*"),
                        )
                    } else {
                        exportLauncher.launch(buildBackupFileName())
                    }
                }

                override fun onRestartApp() {
                    Process.killProcess(Process.myPid())
                }

                override fun onNavigateBack() {
                    navActions.pop()
                }
            })
        }
    }

    BackupProgressScreen(
        uiState = backupUiState,
    )
}
