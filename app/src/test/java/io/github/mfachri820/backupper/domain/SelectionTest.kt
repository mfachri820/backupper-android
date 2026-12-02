package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Test

class SelectionTest {

    private val ids = listOf(10L, 11L, 12L, 13L, 14L, 15L)

    @Test
    fun `drag forward selects the range on top of the base selection`() {
        val result = RangeSelection.apply(setOf(99L), ids, anchorIndex = 1, currentIndex = 3, selecting = true)
        assertThat(result).containsExactly(99L, 11L, 12L, 13L)
    }

    @Test
    fun `drag backwards selects the range too`() {
        val result = RangeSelection.apply(emptySet(), ids, anchorIndex = 4, currentIndex = 2, selecting = true)
        assertThat(result).containsExactly(12L, 13L, 14L)
    }

    @Test
    fun `moving back shrinks the range because it is recomputed from the base`() {
        val base = emptySet<Long>()
        RangeSelection.apply(base, ids, 0, 5, selecting = true)
        val shrunk = RangeSelection.apply(base, ids, 0, 2, selecting = true)
        assertThat(shrunk).containsExactly(10L, 11L, 12L)
    }

    @Test
    fun `dragging from a selected item deselects`() {
        val base = ids.toSet()
        val result = RangeSelection.apply(base, ids, 1, 2, selecting = false)
        assertThat(result).containsExactly(10L, 13L, 14L, 15L)
    }

    @Test
    fun `out of range indexes are clamped`() {
        assertThat(RangeSelection.apply(emptySet(), ids, 4, 99, true)).containsExactly(14L, 15L)
        assertThat(RangeSelection.apply(emptySet(), emptyList(), 0, 3, true)).isEmpty()
    }

    @Test
    fun `invert flips membership`() {
        assertThat(RangeSelection.invert(setOf(10L, 12L), ids)).containsExactly(11L, 13L, 14L, 15L)
    }

    private val now = 1_000L * 24 * 60 * 60 * 1000 // day 1000
    private fun day(d: Int) = d.toLong() * 24 * 60 * 60 * 1000

    private val candidates = listOf(
        RuleCandidate(1, 500_000_000, day(990), FileKind.VIDEO, "mp4", isLocked = false),
        RuleCandidate(2, 2_000_000, day(800), FileKind.IMAGE, "jpg", isLocked = false),
        RuleCandidate(3, 900_000_000, day(500), FileKind.VIDEO, "MKV", isLocked = true),
        RuleCandidate(4, 50_000, day(100), FileKind.APK, "apk", isLocked = false),
    )

    @Test
    fun `empty rule selects nothing`() {
        assertThat(SelectionRules.select(candidates, SelectionRule(), now)).isEmpty()
    }

    @Test
    fun `size rule never selects locked files`() {
        val rule = SelectionRule(minSizeBytes = 100_000_000)
        assertThat(SelectionRules.select(candidates, rule, now)).containsExactly(1L)
    }

    @Test
    fun `age rule uses modification date`() {
        val rule = SelectionRule(olderThanDays = 180)
        assertThat(SelectionRules.select(candidates, rule, now)).containsExactly(2L, 4L)
    }

    @Test
    fun `criteria are combined with AND and extensions ignore case and dots`() {
        val rule = SelectionRule(kinds = setOf(FileKind.VIDEO, FileKind.APK), extensions = SelectionRules.parseExtensions(".MP4, apk"))
        assertThat(SelectionRules.select(candidates, rule, now)).containsExactly(1L, 4L)
    }

    @Test
    fun `parses extension lists`() {
        assertThat(SelectionRules.parseExtensions(" jpg, .PNG  mp4;;")).containsExactly("jpg", "png", "mp4")
    }

    @Test
    fun `month grouping uses the given zone`() {
        val millis = 1_709_251_200_000L // 2024-03-01T00:00:00Z
        assertThat(DateGroups.monthOf(millis, ZoneOffset.UTC)).isEqualTo(YearMonth.of(2024, 3))
        assertThat(DateGroups.monthOf(millis, ZoneOffset.ofHours(-5))).isEqualTo(YearMonth.of(2024, 2))
    }

    @Test
    fun `delete and move free space, copy and later do not`() {
        assertThat(TrayAction.DELETE.freesSpace).isTrue()
        assertThat(TrayAction.MOVE_TO_SSD.freesSpace).isTrue()
        assertThat(TrayAction.COPY_TO_SSD.freesSpace).isFalse()
        assertThat(TrayAction.LATER.freesSpace).isFalse()
    }
}
