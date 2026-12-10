package io.github.mfachri820.backupper.storage

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Listens for MediaStore changes while the app is running and triggers a debounced incremental
 * rescan, so photos taken or files downloaded in the meantime show up without a manual refresh.
 */
@Singleton
class MediaChangeWatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val scanner: FileScanner,
) {
    private val handler = Handler(Looper.getMainLooper())
    // MediaStore changes are about the phone's storage.
    private val trigger = Runnable { scanner.requestScan(Volumes.PRIMARY) }
    private var registered = false

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(trigger)
            handler.postDelayed(trigger, DEBOUNCE_MS)
        }
    }

    fun start() {
        if (registered) return
        context.contentResolver.registerContentObserver(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
            true,
            observer,
        )
        registered = true
    }

    fun stop() {
        if (!registered) return
        context.contentResolver.unregisterContentObserver(observer)
        handler.removeCallbacks(trigger)
        registered = false
    }

    private companion object {
        const val DEBOUNCE_MS = 4_000L
    }
}
