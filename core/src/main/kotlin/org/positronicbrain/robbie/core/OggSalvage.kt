package org.positronicbrain.robbie.core

import java.io.File
import java.io.RandomAccessFile

/**
 * Make a playable file of an Ogg/Opus recording the recorder never closed.
 *
 * Ogg is a chain of pages, each with its own checksum, so what was written before the process
 * died is exactly as good as a finished file up to the last whole page. The torn tail is cut
 * off. Returns the length in milliseconds, or null, leaving the file alone, when it holds no
 * whole page of audio.
 */
fun salvageOgg(file: File): Long? {
    if (!file.isFile) return null
    var end = 0L
    var pages = 0
    var samples = 0L
    var preSkip = 0L
    RandomAccessFile(file, "r").use { input ->
        val size = input.length()
        while (size - end >= HEADER) {
            val header = ByteArray(HEADER).also { input.seek(end); input.readFully(it) }
            if (String(header, 0, 4, Charsets.US_ASCII) != "OggS" || header[4].toInt() != 0) break
            val segments = header[26].toInt() and 0xFF
            if (size - end < HEADER + segments) break
            val table = ByteArray(segments).also(input::readFully)
            val length = table.sumOf { it.toInt() and 0xFF }
            if (size - end < HEADER + segments + length) break
            val body = ByteArray(length).also(input::readFully)
            val stored = littleEndian(header, 22, 4).toInt()
            header.fill(0, 22, 26)
            if (oggCrc(header, table, body) != stored) break
            if (pages == 0) {
                if (body.size < 12 || String(body, 0, 8, Charsets.US_ASCII) != "OpusHead") return null
                preSkip = littleEndian(body, 10, 2)
            }
            // The first two pages describe the stream; -1 marks a page where no packet ends.
            val granule = littleEndian(header, 6, 8)
            if (pages >= 2 && granule > samples) samples = granule
            pages += 1
            end += HEADER + segments + length
        }
    }
    val durationMs = (samples - preSkip) / SAMPLES_PER_MS
    if (pages < 3 || durationMs <= 0) return null
    RandomAccessFile(file, "rw").use { it.setLength(end) }
    return durationMs
}

private const val HEADER = 27

/** Opus positions count at 48 kHz whatever was recorded. */
private const val SAMPLES_PER_MS = 48

private fun littleEndian(bytes: ByteArray, at: Int, count: Int): Long =
    (count - 1 downTo 0).fold(0L) { value, i -> (value shl 8) or (bytes[at + i].toLong() and 0xFF) }

private val CRC = IntArray(256) { index ->
    (0 until 8).fold(index shl 24) { r, _ -> if (r < 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
}

internal fun oggCrc(vararg parts: ByteArray): Int = parts.fold(0) { start, part ->
    part.fold(start) { crc, byte -> (crc shl 8) xor CRC[((crc ushr 24) xor byte.toInt()) and 0xFF] }
}
