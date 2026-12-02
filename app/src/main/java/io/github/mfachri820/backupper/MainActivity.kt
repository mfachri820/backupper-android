package io.github.mfachri820.backupper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.github.mfachri820.backupper.ui.BackupperAppRoot
import io.github.mfachri820.backupper.ui.theme.BackupperTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            BackupperTheme {
                BackupperAppRoot()
            }
        }
    }
}
