package io.github.mfachri820.backupper.domain

/** Pure naming rules for the app's Trash and for restore collisions. */
object TrashNaming {
    /** Max bytes for a file name on ext4/f2fs/FAT (255), with headroom for the prefix. */
    private const val MAX_NAME_BYTES = 255

    /**
     * Flat name inside `.backupper-trash/`: "<trashedAt>-<fileId>-<original name>".
     * The unique prefix prevents collisions; the original name is kept for humans and is
     * truncated (preserving the extension) if the result would exceed the filesystem limit.
     */
    fun trashFileName(fileId: Long, trashedAt: Long, originalName: String): String {
        val prefix = "$trashedAt-$fileId-"
        val budget = MAX_NAME_BYTES - prefix.toByteArray().size
        return prefix + truncateUtf8(originalName, budget)
    }

    /**
     * Candidate names when restoring onto an occupied path:
     * "a.jpg" → "a (restored).jpg", "a (restored 2).jpg", …
     */
    fun restoredName(originalName: String, attempt: Int): String {
        val dot = originalName.lastIndexOf('.')
        val (base, ext) = if (dot > 0) originalName.substring(0, dot) to originalName.substring(dot) else originalName to ""
        val suffix = if (attempt <= 1) " (restored)" else " (restored $attempt)"
        return base + suffix + ext
    }

    internal fun truncateUtf8(name: String, maxBytes: Int): String {
        if (name.toByteArray().size <= maxBytes) return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot <= 16) name.substring(dot) else ""
        val base = name.substring(0, name.length - ext.length)
        val extBytes = ext.toByteArray().size
        val sb = StringBuilder()
        var used = 0
        var i = 0
        while (i < base.length) {
            val cp = base.codePointAt(i)
            val chunk = String(Character.toChars(cp))
            val size = chunk.toByteArray().size
            if (used + size + extBytes > maxBytes) break
            sb.append(chunk)
            used += size
            i += Character.charCount(cp)
        }
        return sb.toString() + ext
    }
}
