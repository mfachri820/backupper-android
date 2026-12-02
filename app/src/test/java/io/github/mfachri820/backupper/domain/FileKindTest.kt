package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FileKindTest {

    @Test
    fun `classifies common extensions case-insensitively`() {
        assertThat(FileKind.classify("JPG")).isEqualTo(FileKind.IMAGE)
        assertThat(FileKind.classify("heic")).isEqualTo(FileKind.IMAGE)
        assertThat(FileKind.classify("mp4")).isEqualTo(FileKind.VIDEO)
        assertThat(FileKind.classify("opus")).isEqualTo(FileKind.AUDIO)
        assertThat(FileKind.classify("pdf")).isEqualTo(FileKind.DOCUMENT)
        assertThat(FileKind.classify("zip")).isEqualTo(FileKind.ARCHIVE)
        assertThat(FileKind.classify("apk")).isEqualTo(FileKind.APK)
    }

    @Test
    fun `accepts a leading dot`() {
        assertThat(FileKind.classify(".png")).isEqualTo(FileKind.IMAGE)
    }

    @Test
    fun `falls back to MIME type for unknown extensions`() {
        assertThat(FileKind.classify("weird", "image/x-foo")).isEqualTo(FileKind.IMAGE)
        assertThat(FileKind.classify(null, "video/mp4")).isEqualTo(FileKind.VIDEO)
        assertThat(FileKind.classify(null, "application/vnd.android.package-archive"))
            .isEqualTo(FileKind.APK)
        assertThat(FileKind.classify(null, "text/plain")).isEqualTo(FileKind.DOCUMENT)
    }

    @Test
    fun `extension wins over a conflicting MIME type`() {
        assertThat(FileKind.classify("mp3", "application/octet-stream")).isEqualTo(FileKind.AUDIO)
    }

    @Test
    fun `unknown input is OTHER`() {
        assertThat(FileKind.classify(null, null)).isEqualTo(FileKind.OTHER)
        assertThat(FileKind.classify("xyz", "application/octet-stream")).isEqualTo(FileKind.OTHER)
        assertThat(FileKind.classify("")).isEqualTo(FileKind.OTHER)
    }
}
