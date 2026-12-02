package io.github.mfachri820.backupper.domain

/** What the incremental scanner should do with a file it found on disk. */
sealed interface ScanDecision {
    /** Same path, size and mtime as indexed: only bump lastSeenScanId. */
    data class Unchanged(val id: Long) : ScanDecision

    /** Indexed but modified: rewrite the row (keeping id, firstSeenAt, isLocked; dropping hashes). */
    data class Changed(val id: Long, val firstSeenAt: Long, val isLocked: Boolean) : ScanDecision

    /** Not in the index yet. */
    data object New : ScanDecision
}

data class IndexedState(
    val id: Long,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val firstSeenAt: Long,
    val isLocked: Boolean,
)

object ScanDiff {
    fun decide(existing: IndexedState?, sizeBytes: Long, modifiedAt: Long): ScanDecision = when {
        existing == null -> ScanDecision.New
        existing.sizeBytes == sizeBytes && existing.modifiedAt == modifiedAt ->
            ScanDecision.Unchanged(existing.id)
        else -> ScanDecision.Changed(existing.id, existing.firstSeenAt, existing.isLocked)
    }
}
