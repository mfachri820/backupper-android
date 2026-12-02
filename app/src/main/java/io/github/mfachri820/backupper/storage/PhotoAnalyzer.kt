package io.github.mfachri820.backupper.storage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.mfachri820.backupper.domain.PhotoMetrics
import java.io.File

data class PhotoMeasure(val hash: Long, val sharpness: Double, val brightness: Double)

/** Decodes a small grayscale raster of a photo (never the full image) and measures it. */
object PhotoAnalyzer {
    private const val TARGET = 128

    fun analyze(file: File): PhotoMeasure? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= TARGET && bounds.outHeight / (sample * 2) >= TARGET) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = BitmapFactory.decodeFile(file.path, opts)
            if (decoded == null) {
                null
            } else {
                val bmp = Bitmap.createScaledBitmap(decoded, TARGET, TARGET, true)
                if (bmp !== decoded) decoded.recycle()
                val pixels = IntArray(TARGET * TARGET)
                bmp.getPixels(pixels, 0, TARGET, 0, 0, TARGET, TARGET)
                bmp.recycle()
                val gray = IntArray(pixels.size) { i ->
                    val c = pixels[i]
                    ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
                }
                PhotoMeasure(
                    hash = PhotoMetrics.dHash(gray, TARGET, TARGET),
                    sharpness = PhotoMetrics.sharpness(gray, TARGET, TARGET),
                    brightness = PhotoMetrics.brightness(gray),
                )
            }
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
