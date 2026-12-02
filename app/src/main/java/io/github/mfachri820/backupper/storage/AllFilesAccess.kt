package io.github.mfachri820.backupper.storage

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings

/** "All files access" (MANAGE_EXTERNAL_STORAGE), re-checked on every resume. */
object AllFilesAccess {

    fun isGranted(): Boolean = Environment.isExternalStorageManager()

    /**
     * Opens this app's "All files access" toggle. Some OEM builds lack the per-app screen,
     * so fall back to the list of all apps.
     */
    fun openSettings(context: Context) {
        val perApp = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        try {
            context.startActivity(perApp)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}
