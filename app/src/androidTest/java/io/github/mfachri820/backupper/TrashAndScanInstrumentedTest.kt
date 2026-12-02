package io.github.mfachri820.backupper

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.data.db.AppDatabase
import io.github.mfachri820.backupper.importance.FeatureContextFactory
import io.github.mfachri820.backupper.importance.RuleBasedClassifier
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.MediaStoreReader
import io.github.mfachri820.backupper.storage.PostScanProcessor
import io.github.mfachri820.backupper.storage.ScanState
import io.github.mfachri820.backupper.storage.TrashManager
import io.github.mfachri820.backupper.storage.Volumes
import java.io.File
import javax.inject.Provider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Brief section 10: instrumented tests for Trash move/restore and incremental rescans.
 * The primary volume is redirected to an app-private folder, so no permission is needed.
 */
@RunWith(AndroidJUnit4::class)
class TrashAndScanInstrumentedTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File
    private lateinit var db: AppDatabase
    private lateinit var scanner: FileScanner
    private lateinit var trash: TrashManager

    @Before
    fun setUp() {
        root = File(context.cacheDir, "fake-storage").apply { deleteRecursively(); mkdirs() }
        Volumes.overrideRoot = root
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val settings = SettingsRepository(context)
        val post = PostScanProcessor(
            analysisDao = db.analysisDao(),
            verdictDao = db.verdictDao(),
            featureContexts = FeatureContextFactory(db.analysisDao(), db.backupDao(), db.decisionDao(), settings),
            rulesProvider = Provider { RuleBasedClassifier() },
            io = Dispatchers.IO,
        )
        scanner = FileScanner(db, db.fileDao(), MediaStoreReader(context), post, Dispatchers.IO, CoroutineScope(SupervisorJob() + Dispatchers.Default))
        trash = TrashManager(context, db.fileDao(), db.trashDao(), Dispatchers.IO)
    }

    @After
    fun tearDown() {
        db.close()
        Volumes.overrideRoot = null
        root.deleteRecursively()
    }

    private fun write(path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText(text) }

    private suspend fun scan(): ScanState.Done {
        val before = (scanner.state.value as? ScanState.Done)?.finishedAtElapsed
        scanner.requestScan()
        return withTimeout(30_000) {
            scanner.state.first { it is ScanState.Done && it.finishedAtElapsed != before } as ScanState.Done
        }
    }

    @Test
    fun incrementalRescanAddsChangesAndRemoves() = runBlocking {
        write("DCIM/Camera/a.jpg", "a")
        write("Download/b.pdf", "bb")
        val first = scan()
        assertThat(first.added).isEqualTo(2)

        val second = scan()
        assertThat(second.added).isEqualTo(0)
        assertThat(second.updated).isEqualTo(0)

        File(root, "Download/b.pdf").apply { writeText("changed"); setLastModified(lastModified() + 5_000) }
        File(root, "DCIM/Camera/a.jpg").delete()
        write("Music/c.mp3", "c")
        val third = scan()
        assertThat(third.added).isEqualTo(1)
        assertThat(third.updated).isEqualTo(1)
        assertThat(third.removed).isEqualTo(1)
    }

    @Test
    fun trashMovesAndRestoresToTheOriginalPlace() = runBlocking {
        write("Pictures/x.png", "pixels")
        scan()
        val file = db.analysisDao().allFiles(Volumes.PRIMARY).single()

        val result = trash.moveToTrash(listOf(file))
        assertThat(result.trashedIds).hasSize(1)
        assertThat(File(root, "Pictures/x.png").exists()).isFalse()
        assertThat(File(root, ".backupper-trash/.nomedia").exists()).isTrue()
        assertThat(db.fileDao().byId(file.id)).isNull()

        val restore = trash.restore(result.trashedIds)
        assertThat(restore.restored).isEqualTo(1)
        assertThat(File(root, "Pictures/x.png").readText()).isEqualTo("pixels")
    }

    @Test
    fun restoreNeverOverwritesANewFileWithTheSameName() = runBlocking {
        write("Pictures/x.png", "old")
        scan()
        val file = db.analysisDao().allFiles(Volumes.PRIMARY).single()
        val ids = trash.moveToTrash(listOf(file)).trashedIds
        write("Pictures/x.png", "new")

        val restore = trash.restore(ids)
        assertThat(restore.renamed).isEqualTo(1)
        assertThat(File(root, "Pictures/x.png").readText()).isEqualTo("new")
        assertThat(File(root, "Pictures/x (restored).png").readText()).isEqualTo("old")
    }

    @Test
    fun lockedFilesAreNeverTrashed() = runBlocking {
        write("Documents/passport.pdf", "id")
        scan()
        val file = db.analysisDao().allFiles(Volumes.PRIMARY).single()
        db.fileDao().setLocked(file.id, true)
        val result = trash.moveToTrash(listOf(file.copy(isLocked = true)))
        assertThat(result.trashedIds).isEmpty()
        assertThat(File(root, "Documents/passport.pdf").exists()).isTrue()
    }
}
