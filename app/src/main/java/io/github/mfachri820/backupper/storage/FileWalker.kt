package io.github.mfachri820.backupper.storage

import io.github.mfachri820.backupper.domain.FolderPaths
import java.io.File
import java.io.IOException
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

data class WalkEntry(
    val relativePath: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
)

/**
 * Iterative depth-first walk using NIO (one stat call per entry), skipping Android/data,
 * Android/obb, the trash folder and symlinks. Unreadable folders are skipped, never fatal.
 */
object FileWalker {

    /**
     * [skipDir] decides which directories (relative path) are not entered; [onEmptyDir] receives
     * every directory that has no entries at all.
     */
    fun walk(
        root: File,
        skipDir: (String) -> Boolean = FolderPaths::shouldSkipDir,
        onEmptyDir: (String) -> Unit = {},
    ): Sequence<WalkEntry> = sequence {
        val rootPath = root.toPath()
        val pending = ArrayDeque<Pair<Path, String>>() // (absolute dir, relative dir)
        pending.addLast(rootPath to "")
        while (pending.isNotEmpty()) {
            val (dir, relDir) = pending.removeLast()
            val stream: DirectoryStream<Path> = openOrNull(dir) ?: continue
            var children = 0
            try {
                for (child in stream) {
                    children++
                    val attrs = readAttributesOrNull(child) ?: continue
                    val name = child.fileName.toString()
                    val rel = FolderPaths.join(relDir, name)
                    when {
                        attrs.isDirectory -> if (!skipDir(rel)) pending.addLast(child to rel)
                        attrs.isRegularFile -> yield(
                            WalkEntry(
                                relativePath = rel,
                                name = name,
                                sizeBytes = attrs.size(),
                                modifiedAt = attrs.lastModifiedTime().toMillis(),
                            ),
                        )
                    }
                }
            } finally {
                runCatching { stream.close() }
            }
            if (children == 0 && relDir.isNotEmpty()) onEmptyDir(relDir)
        }
    }

    private fun openOrNull(dir: Path): DirectoryStream<Path>? = try {
        Files.newDirectoryStream(dir)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun readAttributesOrNull(path: Path): BasicFileAttributes? = try {
        Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}
