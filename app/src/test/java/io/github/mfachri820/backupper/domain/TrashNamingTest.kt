package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TrashNamingTest {

    @Test
    fun `trash name has a unique prefix and keeps the original name`() {
        assertThat(TrashNaming.trashFileName(42, 1_700_000_000_000, "IMG_1.jpg"))
            .isEqualTo("1700000000000-42-IMG_1.jpg")
    }

    @Test
    fun `long names are truncated to 255 bytes keeping the extension`() {
        val name = "a".repeat(400) + ".jpeg"
        val result = TrashNaming.trashFileName(1, 1_700_000_000_000, name)
        assertThat(result.toByteArray().size).isAtMost(255)
        assertThat(result).endsWith(".jpeg")
        assertThat(result).startsWith("1700000000000-1-aaaa")
    }

    @Test
    fun `truncation never splits a multi-byte character`() {
        val name = "😀".repeat(100) + ".png" // 4 bytes each
        val result = TrashNaming.truncateUtf8(name, 50)
        assertThat(result.toByteArray().size).isAtMost(50)
        assertThat(result).endsWith(".png")
        assertThat(result.removeSuffix(".png").codePoints().allMatch { it == "😀".codePointAt(0) }).isTrue()
    }

    @Test
    fun `restored names add a suffix before the extension`() {
        assertThat(TrashNaming.restoredName("a.jpg", 1)).isEqualTo("a (restored).jpg")
        assertThat(TrashNaming.restoredName("a.jpg", 3)).isEqualTo("a (restored 3).jpg")
        assertThat(TrashNaming.restoredName("README", 1)).isEqualTo("README (restored)")
        assertThat(TrashNaming.restoredName(".nomedia", 2)).isEqualTo(".nomedia (restored 2)")
    }
}
