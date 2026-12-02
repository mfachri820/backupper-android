package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScanDiffTest {

    private val indexed = IndexedState(id = 7, sizeBytes = 100, modifiedAt = 1_000, firstSeenAt = 50, isLocked = true)

    @Test
    fun `unknown path is new`() {
        assertThat(ScanDiff.decide(null, 100, 1_000)).isEqualTo(ScanDecision.New)
    }

    @Test
    fun `same size and mtime is unchanged`() {
        assertThat(ScanDiff.decide(indexed, 100, 1_000)).isEqualTo(ScanDecision.Unchanged(7))
    }

    @Test
    fun `size or mtime change rewrites the row and keeps lock and first-seen`() {
        val expected = ScanDecision.Changed(id = 7, firstSeenAt = 50, isLocked = true)
        assertThat(ScanDiff.decide(indexed, 101, 1_000)).isEqualTo(expected)
        assertThat(ScanDiff.decide(indexed, 100, 2_000)).isEqualTo(expected)
    }
}
