package io.github.mfachri820.backupper.domain

/**
 * Pure image metrics on a small grayscale raster (brief 5.4, Phase 6):
 * - dHash: 64-bit difference hash of a 9×8 downscale; similar photos have a small Hamming distance;
 * - sharpness: variance of the Laplacian (low = blurry);
 * - brightness: mean luminance 0..255 (low = dark).
 */
object PhotoMetrics {

    /** [gray] is row-major width×height luminance 0..255. */
    fun dHash(gray: IntArray, width: Int, height: Int): Long {
        val small = resize(gray, width, height, 9, 8)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (small[y * 9 + x] > small[y * 9 + x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    fun brightness(gray: IntArray): Double = if (gray.isEmpty()) 0.0 else gray.average()

    /** Variance of the 4-neighbour Laplacian. */
    fun sharpness(gray: IntArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3) return 0.0
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val lap = (gray[i - 1] + gray[i + 1] + gray[i - width] + gray[i + width] - 4 * gray[i]).toDouble()
                sum += lap
                sumSq += lap * lap
                n++
            }
        }
        val mean = sum / n
        return sumSq / n - mean * mean
    }

    /** Box-filter downscale. */
    fun resize(gray: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
        val out = IntArray(nw * nh)
        for (y in 0 until nh) {
            val y0 = y * h / nh
            val y1 = maxOf(y0 + 1, (y + 1) * h / nh)
            for (x in 0 until nw) {
                val x0 = x * w / nw
                val x1 = maxOf(x0 + 1, (x + 1) * w / nw)
                var s = 0
                var c = 0
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    s += gray[yy * w + xx]
                    c++
                }
                out[y * nw + x] = s / c
            }
        }
        return out
    }

    data class PhotoPoint(val id: Long, val takenAt: Long, val hash: Long)

    /**
     * Groups near-identical shots (bursts, retakes): sorted by time, a photo joins the current
     * group if it was taken within [windowMs] of the previous one and its hash is within
     * [maxDistance] of any member. Only groups of 2+ are returned.
     */
    fun similarGroups(points: List<PhotoPoint>, maxDistance: Int = 6, windowMs: Long = 10 * 60_000L): List<List<Long>> {
        val sorted = points.sortedBy { it.takenAt }
        val groups = ArrayList<List<Long>>()
        var current = ArrayList<PhotoPoint>()
        for (p in sorted) {
            val last = current.lastOrNull()
            val joins = last != null && p.takenAt - last.takenAt <= windowMs && current.any { hamming(it.hash, p.hash) <= maxDistance }
            if (joins) {
                current += p
            } else {
                if (current.size > 1) groups += current.map { it.id }
                current = arrayListOf(p)
            }
        }
        if (current.size > 1) groups += current.map { it.id }
        return groups
    }

    /** Brief 5.4: blurry or dark photos. Thresholds tuned for ~128 px rasters. */
    const val BLUR_THRESHOLD = 60.0
    const val DARK_THRESHOLD = 28.0

    fun isBlurryOrDark(sharpness: Double, brightness: Double, blurThreshold: Double = BLUR_THRESHOLD, darkThreshold: Double = DARK_THRESHOLD): Boolean =
        sharpness < blurThreshold || brightness < darkThreshold
}
