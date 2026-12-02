package io.github.mfachri820.backupper

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.mfachri820.backupper.ui.AppViewModel
import io.github.mfachri820.backupper.ui.BackupperAppRoot
import io.github.mfachri820.backupper.ui.theme.BackupperTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val appViewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) appViewModel.handleIntent(intent)
        setContent {
            BackupperTheme {
                BackupperAppRoot(appViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        appViewModel.handleIntent(intent)
    }

    companion object {
        const val EXTRA_OPEN_BACKUP = "open_backup"
        /** Set by the "Back up now" notification action: start a backup to this drive. */
        const val EXTRA_START_BACKUP_DRIVE = "start_backup_drive"
        /** Set by the home-screen widget / Quick Settings tile (Phase 6). */
        const val EXTRA_START_BACKUP_ANY = "start_backup_any"
    }
}
