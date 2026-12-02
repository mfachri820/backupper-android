package io.github.mfachri820.backupper.storage

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** SHA-256 helpers. Hex output, lower case. */
object Hashing {
    const val PARTIAL_CHUNK = 64 * 1024
    private const val BUFFER = 1024 * 1024

    /** Hash of the first and last 64 KB plus the length (brief 4: duplicate pre-filter). */
    fun partial(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            val buf = ByteArray(PARTIAL_CHUNK)
            val head = raf.read(buf, 0, minOf(PARTIAL_CHUNK.toLong(), len).toInt())
            if (head > 0) md.update(buf, 0, head)
            if (len > PARTIAL_CHUNK * 2L) {
                raf.seek(len - PARTIAL_CHUNK)
                val tail = raf.read(buf, 0, PARTIAL_CHUNK)
                if (tail > 0) md.update(buf, 0, tail)
            } else if (len > PARTIAL_CHUNK) {
                raf.seek(PARTIAL_CHUNK.toLong())
                val rest = raf.read(buf, 0, (len - PARTIAL_CHUNK).toInt())
                if (rest > 0) md.update(buf, 0, rest)
            }
            md.update(len.toString().toByteArray())
        }
        return md.digest().toHex()
    }

    fun full(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().toHex()
    }

    fun ByteArray.toHex(): String {
        val chars = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(chars)
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
