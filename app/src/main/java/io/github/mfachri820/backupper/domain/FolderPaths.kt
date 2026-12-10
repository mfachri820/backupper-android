package io.github.mfachri820.backupper.domain

/**
 * Pure helpers for the '/'-separated, volume-relative paths stored in the index.
 * The volume root is "" (empty string).
 */
object FolderPaths {

    /** Folder names skipped by the scanner, relative to the volume root (brief section 3). */
    private val skippedDirs = setOf("Android/data", "Android/obb")

    /** The app's own trash folder name, present on every volume. */
    const val TRASH_DIR_NAME = ".backupper-trash"

    fun parentOf(relativePath: String): String {
        val slash = relativePath.lastIndexOf('/')
        return if (slash < 0) "" else relativePath.substring(0, slash)
    }

    fun nameOf(relativePath: String): String = relativePath.substringAfterLast('/')

    /** Lower-case extension without the dot, or null ("archive.tar.gz" → "gz", ".nomedia" → null). */
    fun extensionOf(name: String): String? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.lastIndex) return null
        return name.substring(dot + 1).lowercase()
    }

    fun join(parent: String, name: String): String = if (parent.isEmpty()) name else "$parent/$name"

    /** "" for the root, otherwise "parent/". Children of [parent] all start with this. */
    fun childPrefix(parent: String): String = if (parent.isEmpty()) "" else "$parent/"

    /**
     * Exclusive upper bound for a range scan over paths starting with [prefix].
     * For the root this is a string above any path; otherwise the trailing '/' is replaced by
     * the next character ('0'), so "DCIM/" → "DCIM0".
     */
    fun prefixEnd(prefix: String): String =
        if (prefix.isEmpty()) "￿" else prefix.dropLast(1) + ('/' + 1)

    /** True if any segment of the path starts with '.' (hidden on Android/Linux). */
    fun isHidden(relativePath: String): Boolean =
        relativePath.split('/').any { it.startsWith('.') }

    /** Directories the scanner must never descend into. */
    fun shouldSkipDir(relativeDir: String): Boolean =
        relativeDir in skippedDirs ||
            nameOf(relativeDir) == TRASH_DIR_NAME

    /** Backupper's folder on a backup drive: the backup copies of the phone's files. */
    const val BACKUP_DIR_NAME = "Backupper"

    /**
     * Top-level folders on an external drive that are never indexed or cleaned: Backupper's own
     * backup copies, and the system folders Windows, macOS and Android keep there.
     * Compared ignoring case (FAT/exFAT names are case-insensitive).
     */
    private val driveSkippedTopLevel = setOf(
        BACKUP_DIR_NAME, "System Volume Information", "\$RECYCLE.BIN", "RECYCLER", ".Trashes",
        ".Spotlight-V100", ".fseventsd", ".TemporaryItems", "LOST.DIR", "Android",
    ).map { it.lowercase() }.toSet()

    /** True for paths inside Backupper's backup folder on a drive (relative to the drive root). */
    fun isInBackupFolder(relativePath: String): Boolean =
        relativePath.substringBefore('/').equals(BACKUP_DIR_NAME, ignoreCase = true)

    /** Directories the scanner must never descend into on an external drive. */
    fun shouldSkipDriveDir(relativeDir: String): Boolean =
        shouldSkipDir(relativeDir) ||
            (!relativeDir.contains('/') && relativeDir.lowercase() in driveSkippedTopLevel)

    private val standardTopLevel = setOf(
        "Alarms", "Android", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music",
        "Notifications", "Pictures", "Podcasts", "Recordings", "Ringtones",
    )

    /**
     * Empty folders Backupper may offer to remove (brief 5.4). Never Android's standard folders,
     * anything under Android/ (apps may expect their folders), or hidden folders.
     */
    fun isRemovableEmptyDir(relativeDir: String): Boolean {
        if (relativeDir.isEmpty()) return false
        val segments = relativeDir.split('/')
        if (segments.first() == "Android") return false
        if (segments.size == 1 && segments.first() in standardTopLevel) return false
        return segments.none { it.startsWith('.') }
    }

    /** Builds a LIKE pattern matching [query] anywhere, escaping % and _ with '\'. */
    fun containsLikePattern(query: String): String {
        val escaped = buildString {
            for (c in query.trim()) {
                if (c == '%' || c == '_' || c == '\\') append('\\')
                append(c)
            }
        }
        return "%$escaped%"
    }
}
