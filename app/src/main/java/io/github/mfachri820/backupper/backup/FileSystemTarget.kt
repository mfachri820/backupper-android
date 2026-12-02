package io.github.mfachri820.backupper.backup

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/**
 * The fast path (brief 3): plain java.io/NIO on a mounted volume directory. Also the
 * "local temp directory" target used by the engine tests and the emulator.
 */
open class FileSystemTarget(
    private val root: File,
    override val maxFileSize: Long? = null,
) : BackupTarget {

    protected fun file(path: String) = File(root, path)

    override fun isAvailable(): Boolean = root.isDirectory

    override fun freeBytes(): Long = root.usableSpace

    override fun exists(path: String): Boolean = file(path).exists()

    override fun sizeOf(path: String): Long? = file(path).takeIf { it.isFile }?.length()

    override fun mkdirs(dir: String) {
        val d = file(dir)
        if (!d.isDirectory && !d.mkdirs() && !d.isDirectory) throw IOException("Can't create folder $dir")
    }

    override fun openOutput(path: String): TargetOutput {
        val out = FileOutputStream(file(path))
        val channel = out.channel
        return object : TargetOutput {
            override fun write(buffer: ByteArray, offset: Int, length: Int) = out.write(buffer, offset, length)
            override fun sync() {
                out.flush()
                channel.force(true)
                out.fd.sync()
            }
            override fun close() = out.close()
        }
    }

    override fun openInput(path: String): InputStream = file(path).inputStream()

    override fun rename(from: String, to: String) {
        // Files.move without REPLACE_EXISTING throws FileAlreadyExistsException: never overwrite.
        Files.move(file(from).toPath(), file(to).toPath())
    }

    override fun delete(path: String): Boolean = file(path).let { !it.exists() || it.delete() }

    override fun setLastModified(path: String, millis: Long): Boolean = file(path).setLastModified(millis)

    override fun listPartFiles(dir: String): List<String> {
        val base = file(dir)
        if (!base.isDirectory) return emptyList()
        val rootPath = root.absolutePath.trimEnd('/') + "/"
        return base.walkTopDown()
            .filter { it.isFile && it.name.startsWith(".") && it.name.endsWith(".part") }
            .map { it.absolutePath.removePrefix(rootPath).replace(File.separatorChar, '/') }
            .toList()
    }

    override fun list(dir: String): List<TargetEntry> =
        file(dir).listFiles()?.map { TargetEntry(it.name, it.isDirectory, if (it.isFile) it.length() else 0, it.lastModified()) }.orEmpty()
}
