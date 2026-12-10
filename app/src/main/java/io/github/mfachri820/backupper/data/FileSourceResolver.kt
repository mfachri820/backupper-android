package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.SmartGroup
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/** Turns a [FileSource] (folder, kind, smart group, search, inbox) into a live file list. */
@Singleton
class FileSourceResolver @Inject constructor(
    private val index: FileIndexRepository,
    private val groups: SmartGroupRepository,
    private val explore: ExploreRepository,
) {
    fun observe(source: FileSource, sort: FileSort = defaultSort(source)): Flow<List<FileEntity>> = when (source) {
        is FileSource.Folder -> index.observeFilesIn(Volumes.PRIMARY, source.path, sort)
        is FileSource.Kind -> index.observeFilesOfKind(source.kind, sort)
        is FileSource.Group -> groups.observeFiles(source.group, sort)
        is FileSource.Search -> index.search(source.query, sort)
        FileSource.Inbox -> groups.observeInbox(sort)
        // Explore has its own sort orders, carried in the query.
        is FileSource.Explore -> explore.observe(source.query)
    }

    /** Cleanup contexts sort by size, everything else by date (brief section 8). */
    fun defaultSort(source: FileSource): FileSort = when (source) {
        is FileSource.Group -> if (source.group == SmartGroup.SCREENSHOTS || source.group == SmartGroup.MESSENGER_RECEIVED ||
            source.group == SmartGroup.MESSENGER_SENT || source.group == SmartGroup.SIMILAR || source.group == SmartGroup.BLURRY
        ) {
            FileSort.DATE
        } else {
            FileSort.SIZE
        }
        FileSource.Inbox -> FileSort.SIZE
        else -> FileSort.DATE
    }
}
