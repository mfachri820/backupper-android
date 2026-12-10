package io.github.mfachri820.backupper.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Sort orders of the Explore gallery (photos from every folder, for looking back, not for cleanup). */
enum class ExploreSort {
    NEWEST,
    OLDEST,
    NAME_AZ,
    NAME_ZA,
    LARGEST,
    FOLDER,
}

/**
 * What the Explore gallery shows: [folder] is a volume-relative folder ("" = storage root),
 * or null for every folder.
 */
data class ExploreQuery(
    val sort: ExploreSort = ExploreSort.NEWEST,
    val folder: String? = null,
    val includeVideos: Boolean = true,
) {
    /** Route-safe: "SORT|videos|folder", where folder is "*" for all or "/"+path for one folder. */
    fun encode(): String = "${sort.name}|${if (includeVideos) 1 else 0}|${folder?.let { "/$it" } ?: "*"}"

    companion object {
        fun decode(s: String): ExploreQuery {
            val parts = s.split('|', limit = 3)
            val sort = ExploreSort.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: ExploreSort.NEWEST
            val videos = parts.getOrNull(1) != "0"
            val folder = parts.getOrNull(2)?.takeIf { it.startsWith("/") }?.substring(1)
            return ExploreQuery(sort, folder, videos)
        }
    }
}

/** The facts about a photo that Explore sorts and groups by. [date] is epoch millis. */
data class PhotoFacts(
    val id: Long,
    val name: String,
    val folder: String,
    val date: Long,
    val sizeBytes: Long,
)

/** A heading in the gallery. */
sealed interface ExploreSection {
    data class Month(val year: Int, val month: Int) : ExploreSection
    /** An upper-case first letter, or "#" for names that don't start with a letter. */
    data class Letter(val letter: String) : ExploreSection
    data class Folder(val path: String) : ExploreSection
    /** Largest-first has no meaningful headings. */
    data object All : ExploreSection
}

data class ExploreFolder(val path: String, val count: Int, val latest: Long)

object Explore {

    /** Keeps the chosen folder (if any) and sorts by [ExploreQuery.sort]. Ties fall back to the id. */
    fun <T> arrange(items: List<T>, query: ExploreQuery, facts: (T) -> PhotoFacts): List<T> {
        val keyed = items.map { it to facts(it) }
            .filter { (_, f) -> query.folder == null || f.folder == query.folder }
        val byName = compareBy<PhotoFacts, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
        val primary: Comparator<PhotoFacts> = when (query.sort) {
            ExploreSort.NEWEST -> compareByDescending<PhotoFacts> { it.date }
            ExploreSort.OLDEST -> compareBy<PhotoFacts> { it.date }
            ExploreSort.NAME_AZ -> byName
            ExploreSort.NAME_ZA -> byName.reversed()
            ExploreSort.LARGEST -> compareByDescending<PhotoFacts> { it.sizeBytes }
            // Folders A–Z, newest first inside each folder.
            ExploreSort.FOLDER -> compareBy<PhotoFacts, String>(String.CASE_INSENSITIVE_ORDER) { it.folder }
                .thenByDescending { it.date }
        }
        val comparator = primary.thenBy { it.id }
        return keyed.sortedWith { a, b -> comparator.compare(a.second, b.second) }.map { it.first }
    }

    /** The heading a photo belongs under for [sort]. */
    fun sectionOf(facts: PhotoFacts, sort: ExploreSort, zone: ZoneId): ExploreSection = when (sort) {
        ExploreSort.NEWEST, ExploreSort.OLDEST -> {
            val d = Instant.ofEpochMilli(facts.date).atZone(zone).toLocalDate()
            ExploreSection.Month(d.year, d.monthValue)
        }
        ExploreSort.NAME_AZ, ExploreSort.NAME_ZA -> {
            val c = facts.name.firstOrNull()
            ExploreSection.Letter(if (c != null && c.isLetter()) c.uppercase() else "#")
        }
        ExploreSort.FOLDER -> ExploreSection.Folder(facts.folder)
        ExploreSort.LARGEST -> ExploreSection.All
    }

    /** Splits an already [arrange]d list into consecutive runs under the same heading. */
    fun <T> sections(
        sorted: List<T>,
        sort: ExploreSort,
        zone: ZoneId,
        facts: (T) -> PhotoFacts,
    ): List<Pair<ExploreSection, List<T>>> {
        val out = ArrayList<Pair<ExploreSection, List<T>>>()
        var current: ExploreSection? = null
        var run = ArrayList<T>()
        for (item in sorted) {
            val section = sectionOf(facts(item), sort, zone)
            if (section != current) {
                if (current != null) out += current to run
                current = section
                run = ArrayList()
            }
            run += item
        }
        if (current != null) out += current to run
        return out
    }

    /** Folders that hold photos, the fullest first. */
    fun <T> folders(items: List<T>, facts: (T) -> PhotoFacts): List<ExploreFolder> =
        items.map(facts)
            .groupBy { it.folder }
            .map { (path, fs) -> ExploreFolder(path, fs.size, fs.maxOf { it.date }) }
            .sortedWith(compareByDescending<ExploreFolder> { it.count }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.path })

    /** Photos taken on today's day and month in an earlier year, newest first. */
    fun <T> onThisDay(items: List<T>, today: LocalDate, zone: ZoneId, facts: (T) -> PhotoFacts): List<T> =
        items.map { it to facts(it) }
            .filter { (_, f) ->
                val d = Instant.ofEpochMilli(f.date).atZone(zone).toLocalDate()
                d.year < today.year && d.monthValue == today.monthValue && d.dayOfMonth == today.dayOfMonth
            }
            .sortedWith(compareByDescending<Pair<T, PhotoFacts>> { it.second.date }.thenBy { it.second.id })
            .map { it.first }

    /** Whole years between [date] and [today] (for "3 years ago"). */
    fun yearsAgo(date: Long, today: LocalDate, zone: ZoneId): Int =
        today.year - Instant.ofEpochMilli(date).atZone(zone).year
}
