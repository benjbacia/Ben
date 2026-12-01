/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.importer

/**
 * Reads Mozilla's ".jsonlz4" / ".mozlz4" files, the format Zen uses for
 * `zen-sessions.jsonlz4`: the 8-byte magic "mozLz40\0", the decompressed size
 * as a little-endian 32-bit integer, then one raw LZ4 block.
 */
object MozLz4 {

    private val MAGIC = byteArrayOf('m'.code.toByte(), 'o'.code.toByte(), 'z'.code.toByte(), 'L'.code.toByte(), 'z'.code.toByte(), '4'.code.toByte(), '0'.code.toByte(), 0)

    /** Files above this are refused rather than risking running out of memory on a phone. */
    const val MAX_DECOMPRESSED = 256 * 1024 * 1024

    class FormatException(message: String) : IllegalArgumentException(message)

    fun isMozLz4(bytes: ByteArray): Boolean =
        bytes.size >= 12 && MAGIC.indices.all { bytes[it] == MAGIC[it] }

    fun decompress(bytes: ByteArray): ByteArray {
        if (!isMozLz4(bytes)) throw FormatException("Not a mozLz4 file")
        val size = (bytes[8].toInt() and 0xFF) or
            ((bytes[9].toInt() and 0xFF) shl 8) or
            ((bytes[10].toInt() and 0xFF) shl 16) or
            ((bytes[11].toInt() and 0xFF) shl 24)
        if (size < 0 || size > MAX_DECOMPRESSED) throw FormatException("Unreasonable decompressed size $size")
        return decompressBlock(bytes, 12, bytes.size, size)
    }

    /** Decodes one LZ4 block (no frame header) into exactly [outSize] bytes. */
    fun decompressBlock(src: ByteArray, start: Int, end: Int, outSize: Int): ByteArray {
        val out = ByteArray(outSize)
        var ip = start
        var op = 0
        while (ip < end) {
            val token = src[ip++].toInt() and 0xFF
            // Literals
            var litLen = token ushr 4
            if (litLen == 15) {
                while (true) {
                    if (ip >= end) throw FormatException("Truncated literal length")
                    val b = src[ip++].toInt() and 0xFF
                    litLen += b
                    if (b != 255) break
                }
            }
            if (ip + litLen > end || op + litLen > outSize) throw FormatException("Literal run out of bounds")
            System.arraycopy(src, ip, out, op, litLen)
            ip += litLen
            op += litLen
            if (ip >= end) break // the last sequence has literals only
            // Match
            if (ip + 2 > end) throw FormatException("Truncated match offset")
            val offset = (src[ip].toInt() and 0xFF) or ((src[ip + 1].toInt() and 0xFF) shl 8)
            ip += 2
            if (offset == 0 || offset > op) throw FormatException("Bad match offset $offset")
            var matchLen = (token and 0x0F) + 4
            if ((token and 0x0F) == 15) {
                while (true) {
                    if (ip >= end) throw FormatException("Truncated match length")
                    val b = src[ip++].toInt() and 0xFF
                    matchLen += b
                    if (b != 255) break
                }
            }
            if (op + matchLen > outSize) throw FormatException("Match runs past the output")
            var from = op - offset
            // Byte by byte: matches may overlap their own output.
            repeat(matchLen) { out[op++] = out[from++] }
        }
        if (op != outSize) throw FormatException("Decompressed $op bytes, expected $outSize")
        return out
    }

    /**
     * Writes a valid mozLz4 file using literal-only LZ4 (no compression).
     * Ben uses it to export its own session in a format Mozilla tools can read.
     */
    fun compressStored(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(data.size + data.size / 255 + 16)
        out.write(MAGIC)
        val n = data.size
        out.write(n and 0xFF); out.write((n ushr 8) and 0xFF); out.write((n ushr 16) and 0xFF); out.write((n ushr 24) and 0xFF)
        if (n < 15) {
            out.write(n shl 4)
        } else {
            out.write(0xF0)
            var rest = n - 15
            while (rest >= 255) { out.write(255); rest -= 255 }
            out.write(rest)
        }
        out.write(data)
        return out.toByteArray()
    }
}
