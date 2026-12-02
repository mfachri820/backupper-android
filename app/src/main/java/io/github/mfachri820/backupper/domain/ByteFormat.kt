package io.github.mfachri820.backupper.domain

import java.util.Locale

/**
 * Human-readable sizes using decimal (SI) units, the same convention Android's Settings app
 * and `android.text.format.Formatter` use, so our numbers match what the system shows.
 *
 * - Below 1 kB: whole bytes ("999 B").
 * - Below 100 in the chosen unit: one decimal ("4.2 GB", "18.4 GB").
 * - Otherwise: no decimals ("412 GB").
 */
object ByteFormat {
    private val units = arrayOf("B", "kB", "MB", "GB", "TB", "PB", "EB")

    fun format(bytes: Long, locale: Locale = Locale.getDefault()): String {
        require(bytes >= 0) { "bytes must be >= 0, was $bytes" }
        if (bytes < 1000) return "$bytes B"
        var value = bytes.toDouble()
        var unit = 0
        // 999.5 rather than 1000 so that e.g. 999,960 B shows as "1.0 MB", not "1000 kB".
        while (value >= 999.5 && unit < units.lastIndex) {
            value /= 1000.0
            unit++
        }
        val pattern = if (value >= 99.95) "%.0f %s" else "%.1f %s"
        return String.format(locale, pattern, value, units[unit])
    }
}
