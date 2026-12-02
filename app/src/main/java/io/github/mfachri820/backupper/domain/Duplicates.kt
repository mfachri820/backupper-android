package io.github.mfachri820.backupper.domain

import io.github.mfachri820.backupper.importance.FolderRole

/** How to pick the copy to keep in a group of exact duplicates (brief 5.2). */
enum class KeeperRule {
    /** Prefer DCIM/Camera (then other non-messenger folders) over messenger copies; ties → oldest. */
    PREFER_CAMERA,
    NEWEST,
    OLDEST,
    HIGHEST_RESOLUTION,
}

data class DuplicateCandidate(
    val id: Long,
    val parentPath: String,
    val modifiedAt: Long,
    val width: Int?,
    val height: Int?,
    val isLocked: Boolean,
)

object DuplicateKeeper {

    /**
     * The id to keep. Locked copies always win (they can't be deleted anyway); among several
     * locked copies, or none, [rule] decides. Ties are broken deterministically by id.
     */
    fun choose(group: List<DuplicateCandidate>, rule: KeeperRule): Long {
        require(group.isNotEmpty())
        val pool = group.filter { it.isLocked }.ifEmpty { group }
        val comparator: Comparator<DuplicateCandidate> = when (rule) {
            KeeperRule.PREFER_CAMERA -> compareBy<DuplicateCandidate> { roleRank(it.parentPath) }
                .thenBy { it.modifiedAt }
            KeeperRule.NEWEST -> compareByDescending { it.modifiedAt }
            KeeperRule.OLDEST -> compareBy { it.modifiedAt }
            KeeperRule.HIGHEST_RESOLUTION -> compareByDescending<DuplicateCandidate> { (it.width ?: 0).toLong() * (it.height ?: 0) }
                .thenBy { roleRank(it.parentPath) }
        }
        return pool.sortedWith(comparator.thenBy { it.id }).first().id
    }

    /** Every id in the group except the keeper. */
    fun extras(group: List<DuplicateCandidate>, rule: KeeperRule): List<Long> {
        val keep = choose(group, rule)
        return group.filter { it.id != keep && !it.isLocked }.map { it.id }
    }

    private fun roleRank(parentPath: String): Int = when (FolderRole.of(parentPath)) {
        FolderRole.CAMERA -> 0
        FolderRole.PICTURES, FolderRole.DOCUMENTS, FolderRole.MOVIES, FolderRole.MUSIC -> 1
        FolderRole.OTHER, FolderRole.SCREENSHOTS, FolderRole.SCREEN_RECORDINGS -> 2
        FolderRole.DOWNLOADS, FolderRole.APP_MEDIA -> 3
        FolderRole.WHATSAPP_RECEIVED, FolderRole.TELEGRAM, FolderRole.OTHER_MESSENGER -> 4
        FolderRole.WHATSAPP_SENT -> 5
    }
}
