package io.github.mfachri820.backupper.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FolderPathsTest {

    @Test
    fun `parent and name split on the last slash`() {
        assertThat(FolderPaths.parentOf("DCIM/Camera/IMG_1.jpg")).isEqualTo("DCIM/Camera")
        assertThat(FolderPaths.parentOf("notes.txt")).isEqualTo("")
        assertThat(FolderPaths.nameOf("DCIM/Camera/IMG_1.jpg")).isEqualTo("IMG_1.jpg")
        assertThat(FolderPaths.nameOf("notes.txt")).isEqualTo("notes.txt")
    }

    @Test
    fun `extension is lower case and ignores dotfiles`() {
        assertThat(FolderPaths.extensionOf("IMG.JPG")).isEqualTo("jpg")
        assertThat(FolderPaths.extensionOf("archive.tar.gz")).isEqualTo("gz")
        assertThat(FolderPaths.extensionOf(".nomedia")).isNull()
        assertThat(FolderPaths.extensionOf("README")).isNull()
        assertThat(FolderPaths.extensionOf("weird.")).isNull()
    }

    @Test
    fun `join handles the root`() {
        assertThat(FolderPaths.join("", "DCIM")).isEqualTo("DCIM")
        assertThat(FolderPaths.join("DCIM", "Camera")).isEqualTo("DCIM/Camera")
    }

    @Test
    fun `prefix range covers exactly the descendants`() {
        val prefix = FolderPaths.childPrefix("DCIM")
        val end = FolderPaths.prefixEnd(prefix)
        assertThat(prefix).isEqualTo("DCIM/")
        assertThat(end).isEqualTo("DCIM0")
        fun inRange(p: String) = p >= prefix && p < end
        assertThat(inRange("DCIM/Camera")).isTrue()
        assertThat(inRange("DCIM/Camera/2024")).isTrue()
        assertThat(inRange("DCIM")).isFalse()
        assertThat(inRange("DCIM-old/x")).isFalse() // '-' sorts before '/'
        assertThat(inRange("DCIMx/y")).isFalse()
        assertThat(inRange("DCIM.thumbnails")).isFalse()
    }

    @Test
    fun `root prefix range covers everything`() {
        val prefix = FolderPaths.childPrefix("")
        assertThat(prefix).isEmpty()
        assertThat("Zzz/yy" < FolderPaths.prefixEnd(prefix)).isTrue()
    }

    @Test
    fun `hidden if any segment starts with a dot`() {
        assertThat(FolderPaths.isHidden(".thumbnails/a.jpg")).isTrue()
        assertThat(FolderPaths.isHidden("DCIM/.trashed-1/a.jpg")).isTrue()
        assertThat(FolderPaths.isHidden("DCIM/Camera/a.jpg")).isFalse()
    }

    @Test
    fun `skips Android data, obb and our trash`() {
        assertThat(FolderPaths.shouldSkipDir("Android/data")).isTrue()
        assertThat(FolderPaths.shouldSkipDir("Android/obb")).isTrue()
        assertThat(FolderPaths.shouldSkipDir(".backupper-trash")).isTrue()
        assertThat(FolderPaths.shouldSkipDir("Android/media")).isFalse()
        assertThat(FolderPaths.shouldSkipDir("Download")).isFalse()
    }

    @Test
    fun `on a drive, the backup folder and system folders are skipped`() {
        assertThat(FolderPaths.shouldSkipDriveDir("Backupper")).isTrue()
        assertThat(FolderPaths.shouldSkipDriveDir("backupper")).isTrue()
        assertThat(FolderPaths.shouldSkipDriveDir("System Volume Information")).isTrue()
        assertThat(FolderPaths.shouldSkipDriveDir("\$RECYCLE.BIN")).isTrue()
        assertThat(FolderPaths.shouldSkipDriveDir(".Trashes")).isTrue()
        assertThat(FolderPaths.shouldSkipDriveDir("LOST.DIR")).isTrue()
        assertThat(FolderPaths.shouldSkipDriveDir(".backupper-trash")).isTrue()
        // Only at the top level: an ordinary folder that happens to share the name is fine.
        assertThat(FolderPaths.shouldSkipDriveDir("Photos/Backupper")).isFalse()
        assertThat(FolderPaths.shouldSkipDriveDir("Photos")).isFalse()
        assertThat(FolderPaths.shouldSkipDriveDir("Movies/2024")).isFalse()
    }

    @Test
    fun `backup folder detection ignores case and needs the top level`() {
        assertThat(FolderPaths.isInBackupFolder("Backupper/Pixel/DCIM/a.jpg")).isTrue()
        assertThat(FolderPaths.isInBackupFolder("BACKUPPER/x")).isTrue()
        assertThat(FolderPaths.isInBackupFolder("Backupper")).isTrue()
        assertThat(FolderPaths.isInBackupFolder("Photos/Backupper/a.jpg")).isFalse()
        assertThat(FolderPaths.isInBackupFolder("BackupperOld/a.jpg")).isFalse()
    }

    @Test
    fun `only ordinary empty folders may be removed`() {
        assertThat(FolderPaths.isRemovableEmptyDir("DCIM/Old trip")).isTrue()
        assertThat(FolderPaths.isRemovableEmptyDir("MyStuff")).isTrue()
        assertThat(FolderPaths.isRemovableEmptyDir("DCIM")).isFalse()
        assertThat(FolderPaths.isRemovableEmptyDir("Download")).isFalse()
        assertThat(FolderPaths.isRemovableEmptyDir("Android/media/com.app")).isFalse()
        assertThat(FolderPaths.isRemovableEmptyDir("Pictures/.thumbnails")).isFalse()
        assertThat(FolderPaths.isRemovableEmptyDir("")).isFalse()
    }

    @Test
    fun `LIKE pattern escapes wildcards`() {
        assertThat(FolderPaths.containsLikePattern("IMG")).isEqualTo("%IMG%")
        assertThat(FolderPaths.containsLikePattern(" 100%_done ")).isEqualTo("%100\\%\\_done%")
        assertThat(FolderPaths.containsLikePattern("a\\b")).isEqualTo("%a\\\\b%")
    }
}
