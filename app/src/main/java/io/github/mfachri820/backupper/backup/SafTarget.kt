package io.github.mfachri820.backupper.backup

import android.content.ContentResolver
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/**
 * Storage Access Framework fallback (brief 3), used when the volume directory isn't writable
 * with java.io. Uses DocumentsContract with explicit projections and a path → document-id
 * cache; never DocumentFile.listFiles() in loops.
 */
class SafTarget(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
    /** The mounted directory if readable (for free-space numbers), else null. */
    private val volumeDir: File?,
    override val maxFileSize: Long?,
) : BackupTarget {

    private val rootId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val cache = HashMap<String, String>() // relative path → document id

    private data class Doc(val id: String, val name: String, val mime: String, val size: Long, val modified: Long) {
        val isDir: Boolean get() = mime == Document.MIME_TYPE_DIR
    }

    private val projection = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
    )

    private fun docUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    private fun children(parentId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val out = ArrayList<Doc>()
        resolver.query(uri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                out += Doc(
                    id = c.getString(0),
                    name = c.getString(1) ?: "",
                    mime = c.getString(2) ?: "",
                    size = if (c.isNull(3)) 0 else c.getLong(3),
                    modified = if (c.isNull(4)) 0 else c.getLong(4),
                )
            }
        }
        return out
    }

    private fun stat(id: String): Doc? =
        resolver.query(docUri(id), projection, null, null, null)?.use { c ->
            if (!c.moveToFirst()) null else Doc(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4))
        }

    /** Resolves a relative path to a document id, or null if any segment is missing. */
    private fun resolve(path: String): String? {
        if (path.isEmpty()) return rootId
        cache[path]?.let { return it }
        val parentPath = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parentId = resolve(parentPath) ?: return null
        val child = children(parentId).firstOrNull { it.name == name } ?: return null
        cache[path] = child.id
        return child.id
    }

    override fun isAvailable(): Boolean = try {
        stat(rootId) != null
    } catch (_: Exception) {
        false
    }

    override fun freeBytes(): Long = try {
        volumeDir?.let { StatFs(it.path).availableBytes } ?: Long.MAX_VALUE / 4
    } catch (_: Exception) {
        Long.MAX_VALUE / 4
    }

    override fun exists(path: String): Boolean = resolve(path) != null

    override fun sizeOf(path: String): Long? {
        val id = resolve(path) ?: return null
        val d = stat(id) ?: return null
        return if (d.isDir) null else d.size
    }

    override fun mkdirs(dir: String) {
        if (dir.isEmpty() || resolve(dir) != null) return
        val parent = dir.substringBeforeLast('/', "")
        mkdirs(parent)
        val parentId = resolve(parent) ?: throw IOException("Can't create $parent")
        val created = DocumentsContract.createDocument(resolver, docUri(parentId), Document.MIME_TYPE_DIR, dir.substringAfterLast('/'))
            ?: throw IOException("Can't create folder $dir")
        cache[dir] = DocumentsContract.getDocumentId(created)
    }

    override fun openOutput(path: String): TargetOutput {
        val parent = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val parentId = resolve(parent) ?: throw IOException("Missing folder $parent")
        val id = resolve(path) ?: run {
            val uri = DocumentsContract.createDocument(resolver, docUri(parentId), "application/octet-stream", name)
                ?: throw IOException("Can't create $path")
            val newId = DocumentsContract.getDocumentId(uri)
            // Providers may rename on conflict; we only ever create names that didn't exist.
            cache[path] = newId
            newId
        }
        val pfd = resolver.openFileDescriptor(docUri(id), "wt") ?: throw FileNotFoundException(path)
        val out = FileOutputStream(pfd.fileDescriptor)
        return object : TargetOutput {
            override fun write(buffer: ByteArray, offset: Int, length: Int) = out.write(buffer, offset, length)
            override fun sync() {
                out.flush()
                pfd.fileDescriptor.sync()
            }
            override fun close() {
                try {
                    out.close()
                } finally {
                    pfd.close()
                }
            }
        }
    }

    override fun openInput(path: String): InputStream {
        val id = resolve(path) ?: throw FileNotFoundException(path)
        return resolver.openInputStream(docUri(id)) ?: throw FileNotFoundException(path)
    }

    override fun rename(from: String, to: String) {
        require(from.substringBeforeLast('/', "") == to.substringBeforeLast('/', "")) { "SAF renames stay in one folder" }
        if (exists(to)) throw IOException("$to already exists")
        val id = resolve(from) ?: throw FileNotFoundException(from)
        val renamed = DocumentsContract.renameDocument(resolver, docUri(id), to.substringAfterLast('/'))
            ?: throw IOException("Rename failed: $from")
        cache.remove(from)
        cache[to] = DocumentsContract.getDocumentId(renamed)
    }

    override fun delete(path: String): Boolean {
        val id = resolve(path) ?: return true
        val ok = try {
            DocumentsContract.deleteDocument(resolver, docUri(id))
        } catch (_: Exception) {
            false
        }
        if (ok) cache.keys.removeAll { it == path || it.startsWith("$path/") }
        return ok
    }

    /** Not possible through SAF; the original time stays in the manifest (brief 7.3 step 6). */
    override fun setLastModified(path: String, millis: Long): Boolean = false

    override fun listPartFiles(dir: String): List<String> {
        val id = resolve(dir) ?: return emptyList()
        val out = ArrayList<String>()
        fun walk(prefix: String, docId: String) {
            for (c in children(docId)) {
                val p = "$prefix/${c.name}"
                if (c.isDir) walk(p, c.id) else if (c.name.startsWith(".") && c.name.endsWith(".part")) out += p
            }
        }
        walk(dir, id)
        return out
    }

    override fun list(dir: String): List<TargetEntry> {
        val id = resolve(dir) ?: return emptyList()
        return children(id).map { TargetEntry(it.name, it.isDir, it.size, it.modified) }
    }
}
