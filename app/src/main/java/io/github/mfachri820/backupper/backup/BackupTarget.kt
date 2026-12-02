package io.github.mfachri820.backupper.backup

import java.io.Closeable
import java.io.IOException
import java.io.InputStream

/**
 * A backup drive as the engine sees it (brief 10: "put a BackupTarget abstraction in front of
 * the engine"). Paths are '/'-separated and relative to the drive root. Implementations:
 * [FileSystemTarget] (fast java.io/NIO path, also used by tests), SafTarget (Storage Access
 * Framework fallback) and test fakes (flaky, FAT32-like, full disk).
 */
interface BackupTarget {
    /** Largest single file the filesystem accepts (FAT32: 4 GiB − 1), or null if unlimited. */
    val maxFileSize: Long?

    /** False once the drive has been unplugged. */
    fun isAvailable(): Boolean

    fun freeBytes(): Long

    fun exists(path: String): Boolean

    /** Size of a file, or null if it doesn't exist (or is a directory). */
    fun sizeOf(path: String): Long?

    fun mkdirs(dir: String)

    /** Creates (or truncates) a file for writing. */
    @Throws(IOException::class)
    fun openOutput(path: String): TargetOutput

    @Throws(IOException::class)
    fun openInput(path: String): InputStream

    /** Renames [from] to [to]. MUST fail instead of replacing an existing [to]. */
    @Throws(IOException::class)
    fun rename(from: String, to: String)

    fun delete(path: String): Boolean

    /** Best effort; returns false if the filesystem/API can't set it. */
    fun setLastModified(path: String, millis: Long): Boolean

    /** Every leftover "*.part" file under [dir] (recursive). */
    fun listPartFiles(dir: String): List<String>

    /** Files directly inside [dir] (for browsing and restore). */
    fun list(dir: String): List<TargetEntry>
}

data class TargetEntry(val name: String, val isDirectory: Boolean, val sizeBytes: Long, val modifiedAt: Long)

interface TargetOutput : Closeable {
    @Throws(IOException::class)
    fun write(buffer: ByteArray, offset: Int, length: Int)

    /** Forces data to the device (fsync) so it survives unplugging (brief 7.3 step 2.3). */
    @Throws(IOException::class)
    fun sync()
}

/**
 * Defence in depth for brief section 9: the engine can never create, change or delete anything
 * on the drive outside `/Backupper/`, nor escape it with "..".
 */
class GuardedTarget(private val inner: BackupTarget, private val root: String = BACKUP_ROOT) : BackupTarget by inner {

    private fun check(path: String): String {
        val segments = path.split('/')
        if (path.startsWith("/") || segments.any { it == ".." || it == "." } || segments.firstOrNull() != root || segments.size < 2) {
            throw SecurityException("Refusing to touch a path outside /$root/: $path")
        }
        return path
    }

    override fun mkdirs(dir: String) = inner.mkdirs(check(dir))
    override fun openOutput(path: String): TargetOutput = inner.openOutput(check(path))
    override fun rename(from: String, to: String) = inner.rename(check(from), check(to))
    override fun delete(path: String): Boolean = inner.delete(check(path))
    override fun setLastModified(path: String, millis: Long): Boolean = inner.setLastModified(check(path), millis)

    companion object {
        const val BACKUP_ROOT = "Backupper"
    }
}
