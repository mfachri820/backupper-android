package io.github.mfachri820.backupper.backup

/**
 * File-name rules for FAT32/exFAT drives (brief 7.3 step 1). Applied per path segment; the
 * original path is kept in the manifest, so the mapping is always recorded.
 */
object FatNames {
    private val forbidden = setOf('\\', ':', '*', '?', '"', '<', '>', '|')
    private val reserved = setOf("CON", "PRN", "AUX", "NUL") +
        (1..9).map { "COM$it" } + (1..9).map { "LPT$it" }
    private const val MAX_CHARS = 255

    fun sanitizeSegment(segment: String): String {
        val sb = StringBuilder(segment.length)
        for (c in segment) sb.append(if (c in forbidden || c.code < 0x20) '_' else c)
        var s = sb.toString()
        // Trailing dots and spaces are silently dropped by FAT; make them visible instead.
        val trimmed = s.trimEnd('.', ' ')
        if (trimmed.length != s.length) s = trimmed + "_".repeat(1)
        if (s.isEmpty()) s = "_"
        if (s.substringBefore('.').uppercase() in reserved) s = "_$s"
        return truncate(s)
    }

    fun sanitizePath(path: String): String = path.split('/').joinToString("/") { sanitizeSegment(it) }

    /** "a/b.jpg" → "a/b (1).jpg", "a/b (2).jpg", … for keep-both collisions (brief 7.3 step 4). */
    fun numbered(path: String, n: Int): String {
        val dir = path.substringBeforeLast('/', "")
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val (base, ext) = if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
        val candidate = truncate("$base ($n)$ext")
        return if (dir.isEmpty()) candidate else "$dir/$candidate"
    }

    fun partPathFor(path: String): String {
        val dir = path.substringBeforeLast('/', "")
        val name = truncate(".${path.substringAfterLast('/')}.part")
        return if (dir.isEmpty()) name else "$dir/$name"
    }

    private fun truncate(name: String): String {
        if (name.length <= MAX_CHARS) return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot <= 16) name.substring(dot) else ""
        return name.substring(0, MAX_CHARS - ext.length) + ext
    }
}
