package io.github.mfachri820.backupper.importance

import io.github.mfachri820.backupper.domain.FileKind

enum class Label { KEEP, UNSURE, JUNK }

enum class VerdictSource { RULES, JEV, USER }

/**
 * Why the engine suggested something. Stored as codes (not text) so the UI can render them in
 * the user's language; [arg] carries a number such as days or a percentage.
 */
enum class ReasonCode {
    LOCKED,
    FAVORITE,
    CAMERA_ORIGINAL,
    NOT_BACKED_UP,
    BACKED_UP,
    SCREENSHOT_OLD_DAYS,
    SCREENSHOT_RECENT,
    MESSENGER_RECEIVED,
    MESSENGER_SENT_COPY,
    EXACT_DUPLICATE,
    APK_INSTALLER,
    OLD_DOWNLOAD_DAYS,
    TEMP_OR_EMPTY,
    KEYWORD_MATCH,
    DOCUMENT,
    LARGE_FILE,
    USER_PATTERN_KEEP,
    JEV_CATEGORY,
    JEV_SAFE_TO_DELETE_PERCENT,
}

data class Reason(val code: ReasonCode, val arg: String? = null) {
    fun encode(): String = if (arg == null) code.name else "${code.name}:$arg"

    companion object {
        fun decode(s: String): Reason? {
            val name = s.substringBefore(':')
            val code = ReasonCode.entries.firstOrNull { it.name == name } ?: return null
            return Reason(code, s.substringAfter(':', "").ifEmpty { null })
        }

        fun encodeAll(reasons: List<Reason>): String = reasons.joinToString(";") { it.encode().replace(";", ",") }
        fun decodeAll(s: String?): List<Reason> = s.orEmpty().split(';').filter { it.isNotBlank() }.mapNotNull(::decode)
    }
}

data class ImportanceVerdict(
    val label: Label,
    /** 0..1, how much the owner would regret losing the file. */
    val importance: Float,
    val category: String?,
    val confidence: Float,
    val reasons: List<Reason>,
    val source: VerdictSource,
    val engineVersion: String,
)

/** Everything the rules (and later Jev) know about a file. Precomputed in Kotlin (brief 6.3). */
data class FileFeatures(
    val name: String,
    val extension: String?,
    val kind: FileKind,
    val role: FolderRole,
    val sizeBytes: Long,
    val ageDays: Long,
    val isFavorite: Boolean,
    val isLocked: Boolean,
    val hasExactDuplicateElsewhere: Boolean,
    /** True if another copy is the group's keeper (this one is an extra). */
    val isDuplicateExtra: Boolean,
    val isBackedUp: Boolean,
    val keywordHit: String?,
)

interface ImportanceClassifier {
    /** Part of the verdict cache key: bump it when the logic changes so files are re-scored. */
    val engineVersion: String

    suspend fun classify(features: FileFeatures): ImportanceVerdict
}
