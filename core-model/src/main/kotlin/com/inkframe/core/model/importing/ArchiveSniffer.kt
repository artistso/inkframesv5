package com.inkframe.core.model.importing

import java.io.InputStream

/** Distinguishes a native ZIP package from a historical JSON web archive. */
object ArchiveSniffer {
    const val MAX_BYTES: Int = 32 * 1024 * 1024

    enum class Kind { NATIVE_ZIP, WEB_JSON, UNKNOWN }

    fun sniff(bytes: ByteArray): Kind {
        var index = 0
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            index = 3
        }
        while (index < bytes.size && bytes[index].toInt().toChar().isWhitespace()) index++
        if (index >= bytes.size) return Kind.UNKNOWN
        if (index + 1 < bytes.size && bytes[index] == 'P'.code.toByte() && bytes[index + 1] == 'K'.code.toByte()) {
            return Kind.NATIVE_ZIP
        }
        if (bytes[index] == '{'.code.toByte()) return Kind.WEB_JSON
        return Kind.UNKNOWN
    }

    fun readBounded(input: InputStream, maxBytes: Int = MAX_BYTES): ByteArray {
        require(maxBytes > 0)
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (total > maxBytes - read) {
                throw ArchiveTooLargeException(maxBytes)
            }
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}

class ArchiveTooLargeException(maxBytes: Int) :
    IllegalArgumentException("Archive exceeds $maxBytes bytes")
