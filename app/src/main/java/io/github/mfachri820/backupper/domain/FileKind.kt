package io.github.mfachri820.backupper.domain

/** Coarse file category used for grouping, filtering and the storage breakdown. */
enum class FileKind {
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    ARCHIVE,
    APK,
    OTHER,
    ;

    companion object {
        private val byExtension: Map<String, FileKind> = buildMap {
            listOf(
                "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng", "avif", "tif", "tiff",
            ).forEach { put(it, IMAGE) }
            listOf(
                "mp4", "mkv", "mov", "3gp", "3g2", "webm", "avi", "m4v", "ts", "wmv", "flv",
            ).forEach { put(it, VIDEO) }
            listOf(
                "mp3", "m4a", "aac", "wav", "flac", "ogg", "oga", "opus", "amr", "wma", "mid", "midi",
            ).forEach { put(it, AUDIO) }
            listOf(
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf",
                "txt", "md", "csv", "epub", "json", "xml", "html", "htm",
            ).forEach { put(it, DOCUMENT) }
            listOf(
                "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst",
            ).forEach { put(it, ARCHIVE) }
            listOf("apk", "apks", "xapk", "apkm").forEach { put(it, APK) }
        }

        /**
         * Classifies by extension first (case-insensitive, without the dot), then by MIME type.
         */
        fun classify(extension: String?, mimeType: String? = null): FileKind {
            extension?.lowercase()?.removePrefix(".")?.let { ext ->
                byExtension[ext]?.let { return it }
            }
            val mime = mimeType?.lowercase() ?: return OTHER
            return when {
                mime.startsWith("image/") -> IMAGE
                mime.startsWith("video/") -> VIDEO
                mime.startsWith("audio/") -> AUDIO
                mime == "application/vnd.android.package-archive" -> APK
                mime == "application/pdf" || mime.startsWith("text/") -> DOCUMENT
                else -> OTHER
            }
        }
    }
}
