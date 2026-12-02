package io.github.mfachri820.backupper.backup

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import io.github.mfachri820.backupper.MainActivity
import io.github.mfachri820.backupper.R

/** Opens the app and starts "Back up now" to the connected paired drive (brief Phase 6). */
internal fun backupNowIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra(MainActivity.EXTRA_START_BACKUP_ANY, true)
    return PendingIntent.getActivity(context, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Home-screen widget with a single "Back up now" button. */
class BackupWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_backup).apply {
            setOnClickPendingIntent(R.id.widget_root, backupNowIntent(context))
        }
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

/** Quick Settings tile: "Back up now". */
class BackupTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = getString(R.string.home_backup_now)
            updateTile()
        }
    }

    // The Intent overload is only used below Android 14, where it is the supported API.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(backupNowIntent(this))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_START_BACKUP_ANY, true),
            )
        }
    }
}
