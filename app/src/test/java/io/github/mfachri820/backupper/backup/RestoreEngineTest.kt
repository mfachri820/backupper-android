package io.github.mfachri820.backupper.backup

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Test

class RestoreEngineTest {

    private val phone: File = Files.createTempDirectory("phone").toFile()
    private val drive: File = Files.createTempDirectory("drive").toFile()

    private fun onDrive(path: String, content: String): RestoreItem {
        val f = File(drive, path).apply { parentFile!!.mkdirs(); writeText(content) }
        return RestoreItem(path, path.removePrefix("Backupper/Phone/"), f.length())
    }

    @Test
    fun `restores to the original place`() = runBlocking {
        val item = onDrive("Backupper/Phone/DCIM/Camera/a.jpg", "photo")
        val report = RestoreEngine(FileSystemTarget(drive), phone).restore(listOf(item))
        assertThat(report.restored).isEqualTo(1)
        assertThat(File(phone, "DCIM/Camera/a.jpg").readText()).isEqualTo("photo")
        assertThat(phone.walkTopDown().none { it.name.endsWith(".part") }).isTrue()
    }

    @Test
    fun `identical file on the phone is skipped, different one is kept`() = runBlocking {
        val a = onDrive("Backupper/Phone/x/a.txt", "same")
        val b = onDrive("Backupper/Phone/x/b.txt", "from drive")
        File(phone, "x").mkdirs()
        File(phone, "x/a.txt").writeText("same")
        File(phone, "x/b.txt").writeText("changed on phone")

        val report = RestoreEngine(FileSystemTarget(drive), phone).restore(listOf(a, b))
        assertThat(report.skippedIdentical).isEqualTo(1)
        assertThat(report.renamed).isEqualTo(1)
        assertThat(File(phone, "x/b.txt").readText()).isEqualTo("changed on phone") // never overwritten
        assertThat(File(phone, "x/b (1).txt").readText()).isEqualTo("from drive")
    }

    @Test
    fun `refuses paths that escape the phone storage`() = runBlocking {
        File(drive, "Backupper/Phone").mkdirs()
        File(drive, "Backupper/Phone/evil.txt").writeText("x")
        val report = RestoreEngine(FileSystemTarget(drive), phone).restore(listOf(RestoreItem("Backupper/Phone/evil.txt", "../evil.txt", 1)))
        assertThat(report.restored).isEqualTo(0)
        assertThat(File(phone.parentFile, "evil.txt").exists()).isFalse()
    }

    @Test
    fun `phone path comes from the manifest, the device folder, or a restore folder`() {
        assertThat(RestoreEngine.phonePathFor("Backupper/Phone/DCIM/a.jpg", "DCIM/a?.jpg", "Phone")).isEqualTo("DCIM/a?.jpg")
        assertThat(RestoreEngine.phonePathFor("Backupper/Phone/DCIM/a.jpg", null, "Phone")).isEqualTo("DCIM/a.jpg")
        assertThat(RestoreEngine.phonePathFor("Backupper/Old Phone/DCIM/a.jpg", null, "Phone"))
            .isEqualTo("Download/Backupper restore/Old Phone/DCIM/a.jpg")
    }
}
