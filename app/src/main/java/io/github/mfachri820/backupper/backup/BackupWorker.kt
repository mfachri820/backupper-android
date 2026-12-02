package io.github.mfachri820.backupper.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import io.github.mfachri820.backupper.MainActivity
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.ByteFormat
import javax.inject.Inject

/**
 * Runs a backup as a WorkManager worker promoted to a `dataSync` foreground service (brief 7.3
 * step 7). The notification shows progress, MB/s, ETA and the current file, with Pause and
 * Cancel. Every file is checkpointed, so if Android stops the service (e.g. the Android 15+
 * dataSync time limit), WorkManager retries and the engine resumes where it left off.
 */
@HiltWorker
class BackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val coordinator: BackupCoordinator,
) : CoroutineWorker(appContext, params) {

    private var lastNotify = 0L

    override suspend fun getForegroundInfo(): ForegroundInfo =
        BackupNotifications.foregroundInfo(applicationContext, id, null, null)

    override suspend fun doWork(): Result {
        BackupNotifications.ensureChannels(applicationContext)
        try {
            setForeground(getForegroundInfo())
        } catch (_: Exception) {
            // Starting a foreground service from the background can be refused; keep going quietly.
        }
        val driveId = inputData.getString(KEY_DRIVE) ?: return Result.failure()
        val job = inputData.getString(KEY_JOB)?.let { name -> BackupJob.entries.firstOrNull { it.name == name } } ?: BackupJob.PLAN

        val report = coordinator.execute(driveId, job) { label, progress ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastNotify > 1_000) {
                lastNotify = now
                runCatching { setForegroundAsync(BackupNotifications.foregroundInfo(applicationContext, id, label, progress)) }
            }
        }
        BackupNotifications.postResult(applicationContext, report)
        return when {
            isStopped -> Result.retry()
            else -> Result.success()
        }
    }

    companion object {
        const val KEY_DRIVE = "drive"
        const val KEY_JOB = "job"
        const val TAG = "backup"
        const val UNIQUE = "backup-run"
    }
}

object BackupNotifications {
    private const val CHANNEL_PROGRESS = "backup_progress"
    const val CHANNEL_EVENTS = "backup_events"
    private const val ID_PROGRESS = 41
    private const val ID_RESULT = 42
    const val ID_DRIVE = 43

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, context.getString(R.string.channel_backup_progress), NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_EVENTS, context.getString(R.string.channel_backup_events), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun foregroundInfo(context: Context, workId: java.util.UUID, label: String?, p: BackupProgress?): ForegroundInfo {
        val cancel = WorkManager.getInstance(context).createCancelPendingIntent(workId)
        val pause = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, BackupActionReceiver::class.java).setAction(BackupActionReceiver.ACTION_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = label?.let { context.getString(R.string.notif_backing_up_to, it) } ?: context.getString(R.string.notif_backing_up)
        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_nav_backup)
            .setContentTitle(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(context, null))
            .addAction(0, context.getString(R.string.action_pause), pause)
            .addAction(0, context.getString(R.string.action_cancel), cancel)
        if (p != null && p.totalBytes > 0) {
            val pct = (p.doneBytes * 1000 / p.totalBytes).toInt()
            val etaSec = if (p.bytesPerSecond > 0) (p.totalBytes - p.doneBytes) / p.bytesPerSecond else -1
            builder.setProgress(1000, pct, false)
                .setContentText(
                    context.getString(
                        R.string.notif_progress,
                        p.doneItems,
                        p.totalItems,
                        ByteFormat.format(p.bytesPerSecond) + "/s",
                        if (etaSec >= 0) formatDuration(etaSec) else "…",
                    ),
                )
                .setSubText(p.currentPath?.substringAfterLast('/'))
        } else {
            builder.setProgress(0, 0, true)
        }
        val n = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(ID_PROGRESS, n)
        }
    }

    fun postResult(context: Context, report: BackupReport?) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        val text = when (report?.outcome) {
            null -> context.getString(R.string.notif_backup_paused_reconnect)
            RunOutcome.COMPLETED -> context.getString(
                R.string.notif_backup_done,
                report.copied,
                ByteFormat.format(report.copiedBytes),
                report.failures.size,
            )
            RunOutcome.INTERRUPTED -> context.getString(R.string.notif_backup_paused_reconnect)
            RunOutcome.PAUSED, RunOutcome.CANCELLED -> context.getString(R.string.notif_backup_paused)
            RunOutcome.DISK_FULL -> context.getString(R.string.notif_backup_disk_full)
        }
        val n = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_nav_backup)
            .setContentTitle(context.getString(R.string.notif_backup_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, null))
            .build()
        nm.notify(ID_RESULT, n)
    }

    /** Opens the app; with [startDriveId] the app starts a backup right away (user tapped "Back up now"). */
    fun openAppIntent(context: Context, startDriveId: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_BACKUP, true)
        if (startDriveId != null) intent.putExtra(MainActivity.EXTRA_START_BACKUP_DRIVE, startDriveId)
        return PendingIntent.getActivity(
            context,
            if (startDriveId != null) 3 else 2,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun formatDuration(seconds: Long): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60} min"
        else -> "${seconds / 3600} h ${(seconds % 3600) / 60} min"
    }
}

/** Pause from the notification. */
@AndroidEntryPoint
class BackupActionReceiver : BroadcastReceiver() {
    @Inject lateinit var coordinator: BackupCoordinator

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PAUSE) coordinator.requestPause()
    }

    companion object {
        const val ACTION_PAUSE = "io.github.mfachri820.backupper.PAUSE_BACKUP"
    }
}
