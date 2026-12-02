package io.github.mfachri820.backupper.importance

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.backup.BackupNotifications
import io.github.mfachri820.backupper.data.SmartGroupRepository
import io.github.mfachri820.backupper.domain.ByteFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/** Optional weekly reminder (brief 6.5): "1.2 GB is waiting for your decision." */
@HiltWorker
class InboxReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val groups: SmartGroupRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val total = groups.observeInboxTotal().first()
        if (total.itemCount == 0) return Result.success()
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return Result.success()
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, applicationContext.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_LOW),
        )
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_later)
            .setContentTitle(applicationContext.getString(R.string.inbox_title))
            .setContentText(applicationContext.getString(R.string.reminder_text, ByteFormat.format(total.totalBytes)))
            .setAutoCancel(true)
            .setContentIntent(BackupNotifications.openAppIntent(applicationContext, null))
            .build()
        nm.notify(ID, n)
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "reminders"
        private const val ID = 51
        private const val UNIQUE = "inbox-reminder"

        fun setEnabled(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (enabled) {
                wm.enqueueUniquePeriodicWork(
                    UNIQUE,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<InboxReminderWorker>(7, TimeUnit.DAYS).build(),
                )
            } else {
                wm.cancelUniqueWork(UNIQUE)
            }
        }
    }
}
