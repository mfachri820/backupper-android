package io.github.mfachri820.backupper.backup

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class BackupEngineTest {

    private lateinit var phone: File
    private lateinit var drive: File
    private val manifest = InMemoryManifest()
    private val removed = ArrayList<String>()
    private val remover = SourceRemover { item -> removed += item.relativePath; item.file.delete() }

    @Before
    fun setUp() {
        phone = Files.createTempDirectory("phone").toFile()
        drive = Files.createTempDirectory("drive").toFile()
    }

    private fun phoneFile(path: String, bytes: Int, seed: Int = path.hashCode()): SourceItem {
        val f = File(phone, path)
        f.parentFile!!.mkdirs()
        f.writeBytes(ByteArray(bytes) { ((it * 31 + seed) and 0xFF).toByte() })
        f.setLastModified(1_700_000_000_000L + bytes)
        return SourceItem(null, "primary", path, f, f.length(), f.lastModified())
    }

    private fun config(mode: BackupMode = BackupMode.COPY) = EngineConfig(
        mode = mode,
        destRoot = "Backupper/Test Phone",
        driveId = "drive-1",
        deviceId = "device-1",
        bufferSize = 4096,
        freeSpaceMarginBytes = 0,
        sampleEvery = 1,
    )

    private fun engine(target: BackupTarget = FileSystemTarget(drive), mode: BackupMode = BackupMode.COPY) =
        BackupEngine(target, manifest, remover, config(mode))

    private fun onDrive(path: String) = File(drive, "Backupper/Test Phone/$path")

    @Test
    fun `copies files with folder structure and records them`() = runBlocking {
        val a = phoneFile("DCIM/Camera/a.jpg", 10_000)
        val b = phoneFile("Documents/b.pdf", 5_000)
        val report = engine().run(listOf(a, b))

        assertThat(report.outcome).isEqualTo(RunOutcome.COMPLETED)
        assertThat(report.copied).isEqualTo(2)
        assertThat(onDrive("DCIM/Camera/a.jpg").readBytes()).isEqualTo(a.file.readBytes())
        assertThat(onDrive("Documents/b.pdf").readBytes()).isEqualTo(b.file.readBytes())
        assertThat(manifest.entries).hasSize(2)
        assertThat(onDrive("DCIM/Camera/a.jpg").lastModified()).isEqualTo(a.modifiedAt)
        assertThat(drive.walkTopDown().none { it.name.endsWith(".part") }).isTrue()
    }

    @Test
    fun `second run only copies what is new`() = runBlocking {
        val a = phoneFile("a.jpg", 1000)
        engine().run(listOf(a))
        val b = phoneFile("b.jpg", 2000)
        val report = engine().run(listOf(a, b))
        assertThat(report.copied).isEqualTo(1)
        assertThat(report.skipped).isEqualTo(1)
    }

    @Test
    fun `never overwrites different content - keeps both`() = runBlocking {
        val a = phoneFile("x/a.jpg", 1000, seed = 1)
        onDrive("x/a.jpg").apply { parentFile!!.mkdirs(); writeText("something else that was here") }
        val report = engine().run(listOf(a))
        assertThat(onDrive("x/a.jpg").readText()).isEqualTo("something else that was here")
        assertThat(onDrive("x/a (1).jpg").readBytes()).isEqualTo(a.file.readBytes())
        assertThat(report.renamedOnDrive).isEqualTo(1)
    }

    @Test
    fun `identical file already on the drive is adopted, not copied again`() = runBlocking {
        val a = phoneFile("x/a.jpg", 1000)
        onDrive("x/a.jpg").apply { parentFile!!.mkdirs(); writeBytes(a.file.readBytes()) }
        val report = engine().run(listOf(a))
        assertThat(report.skipped).isEqualTo(1)
        assertThat(onDrive("x/a (1).jpg").exists()).isFalse()
        assertThat(manifest.entries).hasSize(1)
    }

    @Test
    fun `move mode removes the phone copy only after verification`() = runBlocking {
        val a = phoneFile("a.jpg", 3000)
        val report = engine(mode = BackupMode.MOVE).run(listOf(a))
        assertThat(report.removedFromPhone).isEqualTo(1)
        assertThat(a.file.exists()).isFalse()
        assertThat(onDrive("a.jpg").length()).isEqualTo(3000)
    }

    @Test
    fun `move mode does not remove the source if the copy on the drive is corrupted`() = runBlocking {
        val a = phoneFile("a.jpg", 3000)
        engine().run(listOf(a)) // copy first
        onDrive("a.jpg").writeBytes(ByteArray(3000)) // same size, different bytes
        val report = engine(mode = BackupMode.MOVE).run(listOf(a))
        assertThat(a.file.exists()).isTrue()
        assertThat(removed).isEmpty()
        assertThat(report.failures.single().reason).isEqualTo(FailureReason.VERIFY_FAILED)
    }

    @Test
    fun `drive unplugged mid-file - nothing removed, run interrupted, resume completes`() = runBlocking {
        val items = (1..5).map { phoneFile("f$it.bin", 20_000) }
        val flaky = FlakyTarget(FileSystemTarget(drive), failAfterBytes = 50_000)
        val first = engine(flaky, BackupMode.MOVE).run(items)

        assertThat(first.outcome).isEqualTo(RunOutcome.INTERRUPTED)
        // Every removed source has a verified, complete copy; the rest are still on the phone.
        for (item in items) {
            if (!item.file.exists()) assertThat(onDrive(item.relativePath).length()).isEqualTo(20_000)
        }
        assertThat(items.count { it.file.exists() }).isAtLeast(3)

        // Reconnect: leftover .part files are cleaned and the rest is copied.
        val second = engine(FileSystemTarget(drive), BackupMode.MOVE).run(items.filter { it.file.exists() })
        assertThat(second.outcome).isEqualTo(RunOutcome.COMPLETED)
        assertThat(items.none { it.file.exists() }).isTrue()
        items.forEach { assertThat(onDrive(it.relativePath).length()).isEqualTo(20_000) }
        assertThat(drive.walkTopDown().none { it.name.endsWith(".part") }).isTrue()
    }

    @Test
    fun `fat32-like drive rejects files over its limit and reports them`() = runBlocking {
        val small = phoneFile("small.bin", 500)
        val big = phoneFile("big.bin", 5000)
        val report = engine(FileSystemTarget(drive, maxFileSize = 4096)).run(listOf(small, big))
        assertThat(report.copied).isEqualTo(1)
        assertThat(report.failures.single().reason).isEqualTo(FailureReason.TOO_LARGE_FOR_DRIVE)
        assertThat(onDrive("big.bin").exists()).isFalse()
    }

    @Test
    fun `full disk stops the run without touching sources`() = runBlocking {
        val a = phoneFile("a.bin", 1000)
        val full = object : FileSystemTarget(drive) {
            override fun freeBytes(): Long = 10
        }
        val report = engine(full, BackupMode.MOVE).run(listOf(a))
        assertThat(report.outcome).isEqualTo(RunOutcome.DISK_FULL)
        assertThat(a.file.exists()).isTrue()
    }

    @Test
    fun `names are sanitized for FAT and exFAT`() = runBlocking {
        val a = phoneFile("odd/what? \"why\" <x>:y|z.  ", 100)
        val report = engine().run(listOf(a))
        assertThat(report.copied).isEqualTo(1)
        assertThat(onDrive("odd/what_ _why_ _x__y_z_").exists()).isTrue()
        assertThat(manifest.entries.values.single().sourcePath).isEqualTo("odd/what? \"why\" <x>:y|z.  ")
    }

    @Test
    fun `guard refuses anything outside the Backupper folder`() {
        val guarded = GuardedTarget(FileSystemTarget(drive))
        assertThrows(SecurityException::class.java) { guarded.delete("DCIM/photo.jpg") }
        assertThrows(SecurityException::class.java) { guarded.openOutput("Backupper/../evil.txt") }
        assertThrows(SecurityException::class.java) { guarded.rename("Backupper/a", "/etc/b") }
    }

    @Test
    fun `fat name helpers`() {
        assertThat(FatNames.sanitizeSegment("CON.txt")).isEqualTo("_CON.txt")
        assertThat(FatNames.sanitizeSegment("a:b")).isEqualTo("a_b")
        assertThat(FatNames.sanitizeSegment("trail. ")).isEqualTo("trail_")
        assertThat(FatNames.numbered("d/a.jpg", 2)).isEqualTo("d/a (2).jpg")
        assertThat(FatNames.partPathFor("d/a.jpg")).isEqualTo("d/.a.jpg.part")
    }
}

/** Throws once more than [failAfterBytes] have been written in total, as if the drive vanished. */
class FlakyTarget(private val inner: BackupTarget, private val failAfterBytes: Long) : BackupTarget by inner {
    private var written = 0L
    private var gone = false

    override fun isAvailable(): Boolean = !gone && inner.isAvailable()

    override fun openOutput(path: String): TargetOutput {
        if (gone) throw IOException("drive gone")
        val out = inner.openOutput(path)
        return object : TargetOutput {
            override fun write(buffer: ByteArray, offset: Int, length: Int) {
                if (gone || written + length > failAfterBytes) {
                    gone = true
                    throw IOException("I/O error: drive disconnected")
                }
                out.write(buffer, offset, length)
                written += length
            }
            override fun sync() = if (gone) throw IOException("drive gone") else out.sync()
            override fun close() = out.close()
        }
    }

    override fun rename(from: String, to: String) = if (gone) throw IOException("drive gone") else inner.rename(from, to)
    override fun delete(path: String): Boolean = if (gone) false else inner.delete(path)
}

class InMemoryManifest : ManifestStore {
    val entries = LinkedHashMap<String, ManifestEntry>()
    override suspend fun find(driveId: String, sourceVolumeId: String, sourcePath: String) = entries["$driveId|$sourceVolumeId|$sourcePath"]
    override suspend fun record(entry: ManifestEntry) {
        entries["${entry.driveId}|${entry.sourceVolumeId}|${entry.sourcePath}"] = entry
    }
}
