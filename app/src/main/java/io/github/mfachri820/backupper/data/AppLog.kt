package io.github.mfachri820.backupper.data

import android.content.Context
import android.util.Log
import io.github.mfachri820.backupper.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Local rolling log the user can export (brief section 8): 2 files × 512 KB in app storage.
 * Rules: never log the Jev key; full paths only in debug builds (use [path]).
 */
object AppLog {
    private const val MAX_BYTES = 512 * 1024
    private val writer = Executors.newSingleThreadExecutor()
    private val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var dir: File? = null

    fun init(context: Context) {
        dir = File(context.filesDir, "logs").apply { mkdirs() }
    }

    fun i(tag: String, msg: String) = write("I", tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = write("W", tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = write("E", tag, msg, t)

    /** Paths are personal data: full in debug builds, file name only in release builds. */
    fun path(p: String): String = if (BuildConfig.DEBUG) p else "…/" + p.substringAfterLast('/')

    /** Current log + previous rotation, oldest first. */
    fun files(): List<File> {
        val d = dir ?: return emptyList()
        return listOf(File(d, "app.1.log"), File(d, "app.log")).filter { it.exists() }
    }

    /** Concatenates the logs into one file for sharing. */
    fun exportTo(target: File): File {
        target.outputStream().use { out -> files().forEach { f -> f.inputStream().use { it.copyTo(out) } } }
        return target
    }

    private fun write(level: String, tag: String, msg: String, t: Throwable?) {
        when (level) {
            "E" -> Log.e(tag, msg, t)
            "W" -> Log.w(tag, msg, t)
            else -> Log.i(tag, msg)
        }
        val d = dir ?: return
        val line = "${time.format(Date())} $level/$tag: $msg" + (t?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: "") + "\n"
        writer.execute {
            try {
                val current = File(d, "app.log")
                if (current.length() > MAX_BYTES) {
                    val old = File(d, "app.1.log")
                    old.delete()
                    current.renameTo(old)
                }
                current.appendText(line)
            } catch (_: Exception) {
                // Logging must never crash the app.
            }
        }
    }
}
