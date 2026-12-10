package io.github.mfachri820.backupper.ui.files

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.storage.Volumes
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Large preview (brief 5.3): image, muted autoplaying video (only when [playVideo]), first page
 * of a PDF, or an icon and the name for anything else.
 */
@Composable
fun FilePreview(
    file: FileEntity,
    playVideo: Boolean,
    modifier: Modifier = Modifier,
    videoControls: Boolean = false,
    contentScale: ContentScale = ContentScale.Fit,
    /** Photos can be pinched and double-tapped (the viewer); loaded sharper for that. */
    zoomable: Boolean = false,
) {
    val path = remember(file.volumeId, file.relativePath) { Volumes.fileOf(file.volumeId, file.relativePath) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        // Keyed by the file: a VideoView (AndroidView factory) and other per-file state must be
        // recreated when the same slot shows a different file, or the old preview stays on screen.
        key(file.volumeId, file.relativePath) {
            when {
                path == null -> FileIconPreview(file)
                file.kind == FileKind.IMAGE && zoomable -> {
                    val context = LocalPlatformContext.current
                    val request = remember(path) {
                        // Bigger than the screen so zooming in stays sharp, capped to keep memory in check.
                        ImageRequest.Builder(context).data(path).size(ZOOM_DECODE_PX, ZOOM_DECODE_PX).build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = file.name,
                        contentScale = contentScale,
                        modifier = Modifier.fillMaxSize().zoomable(),
                    )
                }
                file.kind == FileKind.IMAGE -> AsyncImage(
                    model = path,
                    contentDescription = file.name,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
                file.kind == FileKind.VIDEO && playVideo -> MutedVideo(path, videoControls)
                file.kind == FileKind.VIDEO -> AsyncImage(
                    model = path,
                    contentDescription = file.name,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
                file.extension == "pdf" -> PdfFirstPage(path, file)
                else -> FileIconPreview(file)
            }
        }
    }
}

private const val ZOOM_DECODE_PX = 2560

@Composable
private fun MutedVideo(file: File, controls: Boolean) {
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                if (controls) setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                setOnPreparedListener { mp ->
                    if (!controls) mp.setVolume(0f, 0f)
                    mp.isLooping = !controls
                    start()
                }
                setOnErrorListener { _, _, _ -> true } // keep the card usable if a codec fails
                setVideoPath(file.absolutePath)
            }
        },
        onRelease = { it.stopPlayback() },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun PdfFirstPage(file: File, entity: FileEntity) {
    var bitmap by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        renderer.openPage(0).use { page ->
                            val width = 1080
                            val height = (width.toFloat() * page.height / page.width).toInt().coerceIn(1, 4000)
                            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp.asImageBitmap()
                        }
                    }
                }
            }
        }
        bitmap = result.getOrNull()
        failed = result.isFailure
    }
    val b = bitmap
    when {
        b != null -> Image(b, contentDescription = entity.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        failed -> FileIconPreview(entity)
    }
}

@Composable
private fun FileIconPreview(file: FileEntity) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(24.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_file),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(96.dp),
        )
        Text(file.name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}
