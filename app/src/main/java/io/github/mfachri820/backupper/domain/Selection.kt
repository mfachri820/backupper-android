package io.github.mfachri820.backupper.domain

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** What a file in the Tray is meant to become when the user presses Apply (brief 5.1). */
enum class TrayAction {
    DELETE,
    COPY_TO_SSD,
    MOVE_TO_SSD,
    LATER,
    ;

    /** True if applying this action frees space on the phone. */
    val freesSpace: Boolean get() = this == DELETE || this == MOVE_TO_SSD

    /** Actions that may never touch a locked file. */
    val isDestructive: Boolean get() = this == DELETE || this == MOVE_TO_SSD

    /** Copies the file to a backup drive: only for files on the phone. */
    val sendsToDrive: Boolean get() = this == COPY_TO_SSD || this == MOVE_TO_SSD
}

/**
 * Google-Photos-style range selection: dragging from an anchor selects (or, if the anchor was
 * already selected, deselects) every item between the anchor and the item under the finger,
 * on top of the selection that existed when the drag started. Moving back shrinks the range.
 */
object RangeSelection {
    fun apply(
        base: Set<Long>,
        orderedIds: List<Long>,
        anchorIndex: Int,
        currentIndex: Int,
        selecting: Boolean,
    ): Set<Long> {
        if (orderedIds.isEmpty()) return base
        val from = minOf(anchorIndex, currentIndex).coerceIn(0, orderedIds.lastIndex)
        val to = maxOf(anchorIndex, currentIndex).coerceIn(0, orderedIds.lastIndex)
        val result = HashSet<Long>(base)
        for (i in from..to) {
            if (selecting) result.add(orderedIds[i]) else result.remove(orderedIds[i])
        }
        return result
    }

    fun invert(current: Set<Long>, all: List<Long>): Set<Long> {
        val result = HashSet<Long>(all.size)
        for (id in all) if (id !in current) result.add(id)
        return result
    }
}

/** Criteria for "Select by rule…". All non-null criteria must match (AND). */
data class SelectionRule(
    val minSizeBytes: Long? = null,
    val olderThanDays: Int? = null,
    val kinds: Set<FileKind> = emptySet(),
    val extensions: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = minSizeBytes == null && olderThanDays == null && kinds.isEmpty() && extensions.isEmpty()
}

/** The facts a rule needs about a file (kept separate from Room for testability). */
data class RuleCandidate(
    val id: Long,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val kind: FileKind,
    val extension: String?,
    val isLocked: Boolean,
)

object SelectionRules {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Ids matching [rule]. Locked files are never selected by a rule (brief 5.2). */
    fun select(candidates: List<RuleCandidate>, rule: SelectionRule, nowMillis: Long): Set<Long> {
        if (rule.isEmpty) return emptySet()
        val cutoff = rule.olderThanDays?.let { nowMillis - it * DAY_MS }
        val exts = rule.extensions.map { it.lowercase().removePrefix(".") }.toSet()
        return candidates.asSequence()
            .filter { !it.isLocked }
            .filter { rule.minSizeBytes == null || it.sizeBytes >= rule.minSizeBytes }
            .filter { cutoff == null || it.modifiedAt < cutoff }
            .filter { rule.kinds.isEmpty() || it.kind in rule.kinds }
            .filter { exts.isEmpty() || (it.extension != null && it.extension.lowercase() in exts) }
            .map { it.id }
            .toSet()
    }

    /** Parses "jpg, .PNG  mp4" into {"jpg","png","mp4"}. */
    fun parseExtensions(text: String): Set<String> =
        text.split(',', ' ', ';').map { it.trim().removePrefix(".").lowercase() }.filter { it.isNotEmpty() }.toSet()
}

/** Month buckets for date headers in grids. */
object DateGroups {
    fun monthOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): YearMonth =
        YearMonth.from(Instant.ofEpochMilli(millis).atZone(zone))
}
