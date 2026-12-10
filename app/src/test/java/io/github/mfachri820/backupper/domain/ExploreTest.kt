package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test

class ExploreTest {

    private val utc = ZoneOffset.UTC

    private fun at(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).atStartOfDay(utc).toInstant().toEpochMilli()

    private fun photo(id: Long, name: String, folder: String, date: Long, size: Long = 1) =
        PhotoFacts(id, name, folder, date, size)

    private val a = photo(1, "beach.jpg", "DCIM/Camera", at(2024, 7, 1), 300)
    private val b = photo(2, "Alps.jpg", "Pictures/Trips", at(2023, 12, 10), 900)
    private val c = photo(3, "cat.jpg", "DCIM/Camera", at(2024, 7, 20), 100)
    private val d = photo(4, "2019 party.jpg", "Pictures/Trips", at(2019, 12, 10), 500)
    private val all = listOf(a, b, c, d)

    private fun arrange(sort: ExploreSort, folder: String? = null) =
        Explore.arrange(all, ExploreQuery(sort, folder), { it }).map { it.id }

    @Test
    fun `newest and oldest sort by date across folders`() {
        assertThat(arrange(ExploreSort.NEWEST)).containsExactly(3L, 1L, 2L, 4L).inOrder()
        assertThat(arrange(ExploreSort.OLDEST)).containsExactly(4L, 2L, 1L, 3L).inOrder()
    }

    @Test
    fun `name sorts ignore case`() {
        assertThat(arrange(ExploreSort.NAME_AZ)).containsExactly(4L, 2L, 1L, 3L).inOrder()
        assertThat(arrange(ExploreSort.NAME_ZA)).containsExactly(3L, 1L, 2L, 4L).inOrder()
    }

    @Test
    fun `largest first sorts by size`() {
        assertThat(arrange(ExploreSort.LARGEST)).containsExactly(2L, 4L, 1L, 3L).inOrder()
    }

    @Test
    fun `folder sort groups folders and puts the newest first inside each`() {
        assertThat(arrange(ExploreSort.FOLDER)).containsExactly(3L, 1L, 2L, 4L).inOrder()
    }

    @Test
    fun `a chosen folder keeps only its photos`() {
        assertThat(arrange(ExploreSort.NEWEST, folder = "Pictures/Trips")).containsExactly(2L, 4L).inOrder()
        assertThat(arrange(ExploreSort.NEWEST, folder = "")).isEmpty()
    }

    @Test
    fun `date sorts are split into months`() {
        val sorted = Explore.arrange(all, ExploreQuery(ExploreSort.NEWEST), { it })
        val sections = Explore.sections(sorted, ExploreSort.NEWEST, utc) { it }
        assertThat(sections.map { it.first }).containsExactly(
            ExploreSection.Month(2024, 7),
            ExploreSection.Month(2023, 12),
            ExploreSection.Month(2019, 12),
        ).inOrder()
        assertThat(sections.first().second.map { it.id }).containsExactly(3L, 1L).inOrder()
    }

    @Test
    fun `name sorts are split by first letter with digits under hash`() {
        val sorted = Explore.arrange(all, ExploreQuery(ExploreSort.NAME_AZ), { it })
        val sections = Explore.sections(sorted, ExploreSort.NAME_AZ, utc) { it }
        assertThat(sections.map { it.first }).containsExactly(
            ExploreSection.Letter("#"),
            ExploreSection.Letter("A"),
            ExploreSection.Letter("B"),
            ExploreSection.Letter("C"),
        ).inOrder()
    }

    @Test
    fun `largest first has a single section`() {
        val sections = Explore.sections(all, ExploreSort.LARGEST, utc) { it }
        assertThat(sections).hasSize(1)
        assertThat(sections.single().first).isEqualTo(ExploreSection.All)
    }

    @Test
    fun `folders list the fullest first`() {
        val folders = Explore.folders(all + photo(5, "x.jpg", "DCIM/Camera", at(2020, 1, 1))) { it }
        assertThat(folders.map { it.path to it.count }).containsExactly("DCIM/Camera" to 3, "Pictures/Trips" to 2).inOrder()
        assertThat(folders.first().latest).isEqualTo(at(2024, 7, 20))
    }

    @Test
    fun `on this day finds the same date in earlier years only`() {
        val today = LocalDate.of(2025, 12, 10)
        val thisYear = photo(6, "today.jpg", "DCIM/Camera", at(2025, 12, 10))
        val found = Explore.onThisDay(all + thisYear, today, utc) { it }.map { it.id }
        assertThat(found).containsExactly(2L, 4L).inOrder()
        assertThat(Explore.yearsAgo(d.date, today, utc)).isEqualTo(6)
    }

    @Test
    fun `query survives encoding including odd folder names`() {
        listOf(
            ExploreQuery(),
            ExploreQuery(ExploreSort.OLDEST, folder = "", includeVideos = false),
            ExploreQuery(ExploreSort.FOLDER, folder = "a|b/c*d"),
            ExploreQuery(ExploreSort.NEWEST, folder = "x|y", from = 1_000L, until = 2_000L),
            ExploreQuery(from = 5L),
        ).forEach { assertThat(ExploreQuery.decode(it.encode())).isEqualTo(it) }
        assertThat(ExploreQuery.decode("garbage")).isEqualTo(ExploreQuery())
    }

    @Test
    fun `view preferences survive encoding and default to large photos`() {
        val prefs = ExplorePrefs(ExploreSort.OLDEST, includeVideos = false, layout = ExploreLayout.FEED, captions = false)
        assertThat(ExplorePrefs.decode(prefs.encode())).isEqualTo(prefs)
        assertThat(ExplorePrefs.decode(null)).isEqualTo(ExplorePrefs())
        assertThat(ExplorePrefs().layout).isEqualTo(ExploreLayout.LARGE)
        assertThat(ExplorePrefs.decode("junk").sort).isEqualTo(ExploreSort.NEWEST)
    }

    @Test
    fun `pinching steps one size at a time and stops at the ends`() {
        assertThat(ExploreLayout.LARGE.bigger()).isEqualTo(ExploreLayout.FEED)
        assertThat(ExploreLayout.FEED.bigger()).isEqualTo(ExploreLayout.FEED)
        assertThat(ExploreLayout.COMFORTABLE.smaller()).isEqualTo(ExploreLayout.COMPACT)
        assertThat(ExploreLayout.COMPACT.smaller()).isEqualTo(ExploreLayout.COMPACT)
    }

    @Test
    fun `a date range keeps whole days, first to last inclusive`() {
        // 1 to 6 January 2024 (in any order) covers the 1st 00:00 up to the 7th 00:00.
        val (from, until) = ExploreQuery.dayRange(LocalDate.of(2024, 1, 6), LocalDate.of(2024, 1, 1), utc)
        assertThat(from).isEqualTo(at(2024, 1, 1))
        assertThat(until).isEqualTo(at(2024, 1, 7))
        val photos = listOf(
            photo(1, "a.jpg", "DCIM", at(2023, 12, 31) + 86_399_000),
            photo(2, "b.jpg", "DCIM", at(2024, 1, 1)),
            photo(3, "c.jpg", "DCIM", at(2024, 1, 6) + 86_399_000),
            photo(4, "d.jpg", "DCIM", at(2024, 1, 7)),
        )
        val kept = Explore.arrange(photos, ExploreQuery(ExploreSort.OLDEST, from = from, until = until), { it }).map { it.id }
        assertThat(kept).containsExactly(2L, 3L).inOrder()
    }
}
