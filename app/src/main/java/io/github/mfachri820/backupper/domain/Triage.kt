package io.github.mfachri820.backupper.domain

/** What a swipe or a viewer button decides (brief 5.3). */
enum class TriageDecision {
    KEEP,
    DELETE,
    SSD,
    LATER,
    ;

    /** The Tray action this decision stages, or null for Keep (which marks the file reviewed). */
    val trayAction: TrayAction?
        get() = when (this) {
            KEEP -> null
            DELETE -> TrayAction.DELETE
            SSD -> TrayAction.MOVE_TO_SSD
            LATER -> TrayAction.LATER
        }
}

enum class SwipeDirection { LEFT, RIGHT, UP, DOWN }

/** Remappable swipe gestures (brief 5.3). Default: ← Delete, → Keep, ↑ SSD, ↓ Later. */
data class SwipeMapping(val map: Map<SwipeDirection, TriageDecision>) {
    fun decisionFor(direction: SwipeDirection): TriageDecision = map[direction] ?: DEFAULT.map.getValue(direction)

    fun directionFor(decision: TriageDecision): SwipeDirection? =
        SwipeDirection.entries.firstOrNull { decisionFor(it) == decision }

    /** Assigns [decision] to [direction]; the direction that had it before gets the displaced one. */
    fun with(direction: SwipeDirection, decision: TriageDecision): SwipeMapping {
        val previousOwner = directionFor(decision)
        val displaced = decisionFor(direction)
        val next = SwipeDirection.entries.associateWith { decisionFor(it) }.toMutableMap()
        next[direction] = decision
        if (previousOwner != null && previousOwner != direction) next[previousOwner] = displaced
        return SwipeMapping(next)
    }

    fun encode(): String = SwipeDirection.entries.joinToString(",") { "${it.name}=${decisionFor(it).name}" }

    companion object {
        val DEFAULT = SwipeMapping(
            mapOf(
                SwipeDirection.LEFT to TriageDecision.DELETE,
                SwipeDirection.RIGHT to TriageDecision.KEEP,
                SwipeDirection.UP to TriageDecision.SSD,
                SwipeDirection.DOWN to TriageDecision.LATER,
            ),
        )

        fun decode(s: String): SwipeMapping {
            val parsed = s.split(',').mapNotNull { pair ->
                val (d, a) = pair.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
                val dir = SwipeDirection.entries.firstOrNull { it.name == d } ?: return@mapNotNull null
                val dec = TriageDecision.entries.firstOrNull { it.name == a } ?: return@mapNotNull null
                dir to dec
            }.toMap()
            // Every decision must stay reachable; otherwise fall back to the default.
            return if (parsed.size == 4 && parsed.values.toSet().size == 4) SwipeMapping(parsed) else DEFAULT
        }
    }
}

/** A set of files to browse/triage, encoded as a route-safe string. */
sealed interface FileSource {
    data class Folder(val path: String) : FileSource
    data class Kind(val kind: FileKind) : FileSource
    data class Group(val group: SmartGroup) : FileSource
    data class Search(val query: String) : FileSource
    data object Inbox : FileSource
    /** The Explore gallery: photos (and videos) from every folder, for viewing only. */
    data class Explore(val query: ExploreQuery) : FileSource

    fun encode(): String = when (this) {
        is Folder -> "folder:$path"
        is Kind -> "kind:${kind.name}"
        is Group -> "group:${group.name}"
        is Search -> "search:$query"
        Inbox -> "inbox"
        is Explore -> "explore:${query.encode()}"
    }

    companion object {
        fun decode(s: String): FileSource {
            val type = s.substringBefore(':')
            val value = s.substringAfter(':', "")
            return when (type) {
                "folder" -> Folder(value)
                "kind" -> Kind(FileKind.entries.firstOrNull { it.name == value } ?: FileKind.OTHER)
                "group" -> Group(SmartGroup.entries.firstOrNull { it.name == value } ?: SmartGroup.LARGE)
                "search" -> Search(value)
                "explore" -> Explore(ExploreQuery.decode(value))
                else -> Inbox
            }
        }
    }
}

/** Home "Free up space" cards (brief 5.4). */
enum class SmartGroup {
    DUPLICATES,
    LARGE,
    BIG_VIDEOS,
    SCREENSHOTS,
    OLD_DOWNLOADS,
    APKS,
    MESSENGER_RECEIVED,
    MESSENGER_SENT,
    JUNK_FILES,
    LIKELY_JUNK,
    /** Already on a backup drive (same size and date): safe to free (brief 5.4). */
    BACKED_UP,
    /** Bursts and near-identical shots (perceptual hash + time window). */
    SIMILAR,
    /** Blurry or very dark photos (Laplacian variance, mean luminance). */
    BLURRY,
    ;

    /** Groups whose triage cards show several files at once, with a keeper to pick. */
    val isGroupedCards: Boolean get() = this == DUPLICATES || this == SIMILAR
}
