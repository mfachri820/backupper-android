package io.github.mfachri820.backupper.storage

import android.content.Context
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class MediaInfo(
    val mimeType: String?,
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    val isFavorite: Boolean,
)

/**
 * Reads media metadata (dimensions, duration, favourite flag) from MediaStore in one query.
 * With All files access we may read the DATA column for every item.
 */
@Singleton
class MediaStoreReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Map from volume-relative path to media info, for files under [root]. */
    @Suppress("DEPRECATION") // DATA is the only way to get absolute paths; fine with All files access.
    fun read(root: File): HashMap<String, MediaInfo> {
        val result = HashMap<String, MediaInfo>(16_384)
        val rootPrefix = root.absolutePath.trimEnd('/') + "/"
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.IS_FAVORITE,
        )
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} != ${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE}"
        val uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val cursor = try {
            context.contentResolver.query(uri, projection, selection, null, null)
        } catch (_: SecurityException) {
            null
        } ?: return result
        cursor.use { c ->
            val iData = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
            val iMime = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val iWidth = c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)
            val iHeight = c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)
            val iDuration = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
            val iFavorite = c.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_FAVORITE)
            while (c.moveToNext()) {
                val path = c.getString(iData) ?: continue
                if (!path.startsWith(rootPrefix)) continue
                result[path.substring(rootPrefix.length)] = MediaInfo(
                    mimeType = c.getString(iMime),
                    width = if (c.isNull(iWidth)) null else c.getInt(iWidth).takeIf { it > 0 },
                    height = if (c.isNull(iHeight)) null else c.getInt(iHeight).takeIf { it > 0 },
                    durationMs = if (c.isNull(iDuration)) null else c.getLong(iDuration).takeIf { it > 0 },
                    isFavorite = !c.isNull(iFavorite) && c.getInt(iFavorite) != 0,
                )
            }
        }
        return result
    }
}
