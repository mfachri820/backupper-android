package io.github.mfachri820.backupper.backup

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A file on the drive and where it belongs on the phone (volume-relative). */
data class RestoreItem(val drivePath: String, val phonePath: String, val sizeBytes: Long)

data class RestoreReport(val restored: Int, val skippedIdentical: Int, val renamed: Int, val failures: List<ItemFailure>, val restoredPaths: List<String>)

/**
 * Restores files from the drive to the phone (brief 7.4) with the same rules as backups:
 * `.part` + hash while reading + fsync + verify + rename, never overwriting — identical files are
 * skipped and different ones are kept as "name (1)". Reads only from the drive; never modifies it.
 */
class RestoreEngine(
    private val drive: BackupTarget,
    private val phoneRoot: File,
    private val bufferSize: Int = 2 * 1024 * 1024,
) {
    suspend fun restore(items: List<RestoreItem>, onProgress: (Int, Int) -> Unit = { _, _ -> }): RestoreReport = withContext(Dispatchers.IO) {
        var restored = 0
        var identical = 0
        var renamed = 0
        val failures = ArrayList<ItemFailure>()
        val paths = ArrayList<String>()
        for ((i, item) in items.withIndex()) {
            coroutineContext.ensureActive()
            onProgress(i, items.size)
            try {
                var dest = File(phoneRoot, item.phonePath)
                if (!dest.canonicalPath.startsWith(phoneRoot.canonicalPath + File.separator)) {
                    failures += ItemFailure(item.phonePath, FailureReason.WRITE_FAILED, "outside storage")
                    continue
                }
                dest.parentFile?.mkdirs()
                if (dest.exists()) {
                    if (dest.length() == item.sizeBytes && hashOf(dest) == hashOfDrive(item.drivePath)) {
                        identical++
                        continue
                    }
                    var n = 1
                    while (File(phoneRoot, FatNames.numbered(item.phonePath, n)).exists()) n++
                    dest = File(phoneRoot, FatNames.numbered(item.phonePath, n))
                    renamed++
                }
                val part = File(dest.parentFile, ".${dest.name}.part")
                part.delete()
                val md = MessageDigest.getInstance("SHA-256")
                drive.openInput(item.drivePath).use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(bufferSize)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
                val readHash = md.digest().toHex()
                if (part.length() != item.sizeBytes || hashOf(part) != readHash) {
                    part.delete()
                    failures += ItemFailure(item.phonePath, FailureReason.VERIFY_FAILED)
                    continue
                }
                if (!part.renameTo(dest)) {
                    part.delete()
                    failures += ItemFailure(item.phonePath, FailureReason.WRITE_FAILED, "rename failed")
                    continue
                }
                restored++
                paths += dest.absolutePath
            } catch (e: IOException) {
                failures += ItemFailure(item.phonePath, FailureReason.WRITE_FAILED, e.message)
                if (!drive.isAvailable()) break
            }
        }
        onProgress(items.size, items.size)
        RestoreReport(restored, identical, renamed, failures, paths)
    }

    private fun hashOf(f: File): String = f.inputStream().use { digest(it) }
    private fun hashOfDrive(path: String): String? = try {
        drive.openInput(path).use { digest(it) }
    } catch (_: IOException) {
        null
    }

    private fun digest(input: java.io.InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(bufferSize)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        /**
         * Where a drive file goes on the phone: its original path from the manifest if known,
         * otherwise its path under this phone's backup folder, otherwise a "Restored" folder.
         */
        fun phonePathFor(drivePath: String, manifestSourcePath: String?, deviceFolder: String): String {
            if (manifestSourcePath != null) return manifestSourcePath
            val own = "${GuardedTarget.BACKUP_ROOT}/$deviceFolder/"
            return if (drivePath.startsWith(own)) {
                drivePath.removePrefix(own)
            } else {
                "Download/Backupper restore/" + drivePath.removePrefix("${GuardedTarget.BACKUP_ROOT}/")
            }
        }
    }
}
