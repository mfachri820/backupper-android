package io.github.mfachri820.backupper.data

import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.di.DefaultDispatcher
import io.github.mfachri820.backupper.domain.Explore
import io.github.mfachri820.backupper.domain.ExploreQuery
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileSort
import io.github.mfachri820.backupper.domain.PhotoFacts
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** Photos (and optionally videos) from every folder, for the Explore gallery. Read-only. */
@Singleton
class ExploreRepository @Inject constructor(
    private val index: FileIndexRepository,
    @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) {
    /** Every visible photo (and video), unsorted. Hidden folders (thumbnail caches, .nomedia trees) are left out. */
    fun observeMedia(includeVideos: Boolean): Flow<List<FileEntity>> {
        val images = index.observeFilesOfKind(FileKind.IMAGE, FileSort.DATE)
        val all = if (includeVideos) {
            combine(images, index.observeFilesOfKind(FileKind.VIDEO, FileSort.DATE)) { a, b -> a + b }
        } else {
            images
        }
        return all.map { files -> files.filter { !it.isHidden } }.flowOn(dispatcher)
    }

    /** The gallery in the order the query asks for (the viewer pages through this). */
    fun observe(query: ExploreQuery): Flow<List<FileEntity>> =
        observeMedia(query.includeVideos)
            .map { Explore.arrange(it, query, FileEntity::photoFacts) }
            .flowOn(dispatcher)
}

fun FileEntity.photoFacts(): PhotoFacts = PhotoFacts(id, name, parentPath, modifiedAt, sizeBytes)
