package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Assert.assertThrows
import org.junit.Test

class ByteFormatTest {

    private fun fmt(bytes: Long) = ByteFormat.format(bytes, Locale.US)

    @Test
    fun `small values are whole bytes`() {
        assertThat(fmt(0)).isEqualTo("0 B")
        assertThat(fmt(1)).isEqualTo("1 B")
        assertThat(fmt(999)).isEqualTo("999 B")
    }

    @Test
    fun `uses decimal SI units like Android Settings`() {
        assertThat(fmt(1_000)).isEqualTo("1.0 kB")
        assertThat(fmt(1_500_000)).isEqualTo("1.5 MB")
        assertThat(fmt(4_200_000_000)).isEqualTo("4.2 GB")
        assertThat(fmt(18_400_000_000)).isEqualTo("18.4 GB")
        assertThat(fmt(2_000_000_000_000)).isEqualTo("2.0 TB")
    }

    @Test
    fun `drops decimals from 100 upward`() {
        assertThat(fmt(412_000_000_000)).isEqualTo("412 GB")
        assertThat(fmt(931_500_000_000)).isEqualTo("932 GB")
        assertThat(fmt(99_960)).isEqualTo("100 kB")
    }

    @Test
    fun `rolls over to the next unit instead of showing 1000`() {
        assertThat(fmt(999_960)).isEqualTo("1.0 MB")
        assertThat(fmt(999_499)).isEqualTo("999 kB")
    }

    @Test
    fun `handles the largest values`() {
        assertThat(fmt(Long.MAX_VALUE)).isEqualTo("9.2 EB")
    }

    @Test
    fun `respects locale decimal separator`() {
        assertThat(ByteFormat.format(4_200_000_000, Locale.GERMANY)).isEqualTo("4,2 GB")
    }

    @Test
    fun `rejects negative sizes`() {
        assertThrows(IllegalArgumentException::class.java) { fmt(-1) }
    }
}
