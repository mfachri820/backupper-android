package io.github.mfachri820.backupper.backup

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.data.di.ApplicationScope
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A paired drive was plugged in while the app was in the background (brief 7.2). Android
 * doesn't let us start a foreground backup from here, so we post a notification whose
 * "Back up now" action opens the app, which then starts the backup in the foreground.
 */
@AndroidEntryPoint
class DriveMountedReceiver : BroadcastReceiver() {
    @Inject lateinit var dao: BackupDao
    @Inject @field:ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_MOUNTED) return
        val uuid = intent.data?.lastPathSegment ?: return
        val pending = goAsync()
        scope.launch {
            try {
                val drive = dao.drives().firstOrNull { it.volumeUuid == uuid } ?: return@launch
                BackupNotifications.ensureChannels(context)
                val nm = context.getSystemService(NotificationManager::class.java)
                if (!nm.areNotificationsEnabled()) return@launch
                val n = NotificationCompat.Builder(context, BackupNotifications.CHANNEL_EVENTS)
                    .setSmallIcon(R.drawable.ic_nav_backup)
                    .setContentTitle(context.getString(R.string.notif_drive_connected, drive.label))
                    .setContentText(context.getString(R.string.notif_drive_connected_text))
                    .setAutoCancel(true)
                    .setContentIntent(BackupNotifications.openAppIntent(context, null))
                    .addAction(0, context.getString(R.string.home_backup_now), BackupNotifications.openAppIntent(context, drive.driveId))
                    .build()
                nm.notify(BackupNotifications.ID_DRIVE, n)
            } finally {
                pending.finish()
            }
        }
    }
}
