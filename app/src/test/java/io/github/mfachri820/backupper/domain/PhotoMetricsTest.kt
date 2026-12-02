package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import io.github.mfachri820.backupper.domain.PhotoMetrics.PhotoPoint
import org.junit.Test

class PhotoMetricsTest {

    private fun gradient(w: Int, h: Int, shift: Int = 0) = IntArray(w * h) { i -> ((i % w) * 255 / w + shift).coerceIn(0, 255) }
    private fun checker(w: Int, h: Int) = IntArray(w * h) { i -> if (((i % w) / 4 + (i / w) / 4) % 2 == 0) 0 else 255 }

    @Test
    fun `identical and slightly brighter images have nearly the same hash`() {
        val a = PhotoMetrics.dHash(gradient(64, 64), 64, 64)
        val b = PhotoMetrics.dHash(gradient(64, 64, shift = 3), 64, 64)
        assertThat(PhotoMetrics.hamming(a, b)).isAtMost(4)
    }

    @Test
    fun `different images have distant hashes`() {
        val a = PhotoMetrics.dHash(gradient(64, 64), 64, 64)
        val reversed = IntArray(64 * 64) { i -> 255 - (i % 64) * 255 / 64 }
        val b = PhotoMetrics.dHash(reversed, 64, 64)
        assertThat(PhotoMetrics.hamming(a, b)).isGreaterThan(40)
    }

    @Test
    fun `flat image is blurry, sharp edges are not`() {
        val flat = IntArray(64 * 64) { 128 }
        assertThat(PhotoMetrics.sharpness(flat, 64, 64)).isWithin(1e-9).of(0.0)
        assertThat(PhotoMetrics.sharpness(checker(64, 64), 64, 64)).isGreaterThan(1000.0)
        assertThat(PhotoMetrics.isBlurryOrDark(PhotoMetrics.sharpness(flat, 64, 64), 128.0)).isTrue()
    }

    @Test
    fun `dark images are flagged`() {
        val dark = IntArray(100) { 10 }
        assertThat(PhotoMetrics.brightness(dark)).isWithin(1e-9).of(10.0)
        assertThat(PhotoMetrics.isBlurryOrDark(sharpness = 500.0, brightness = 10.0)).isTrue()
        assertThat(PhotoMetrics.isBlurryOrDark(sharpness = 500.0, brightness = 120.0)).isFalse()
    }

    @Test
    fun `bursts close in time and look are grouped, others are not`() {
        val min = 60_000L
        val groups = PhotoMetrics.similarGroups(
            listOf(
                PhotoPoint(1, 0, 0b1111),
                PhotoPoint(2, 1 * min, 0b1110), // 1 bit away, 1 min later → same burst
                PhotoPoint(3, 2 * min, 0b1100), // 1 bit from #2 → same burst
                PhotoPoint(4, 3 * min, -1L), // very different → new group
                PhotoPoint(5, 120 * min, -1L), // same look but 2 h later → not grouped with #4
            ),
        )
        assertThat(groups).containsExactly(listOf(1L, 2L, 3L))
    }
}
