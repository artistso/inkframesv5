package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * An immutable block of bytes held deflated (`BEST_SPEED`) when that saves space, or raw
 * when it does not. Shared by undo snapshots and GL-context backups.
 */
internal class PackedPixels private constructor(
    private val data: ByteArray,
    private val deflated: Boolean,
    /** Size of the original data. */
    val rawByteSize: Int,
) {
    /** Heap bytes actually retained. */
    val packedByteSize: Int get() = data.size

    fun unpackBytes(): ByteArray {
        if (!deflated) return data.copyOf()
        val out = ByteArray(rawByteSize)
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            var filled = 0
            while (filled < rawByteSize && !inflater.finished()) {
                val n = inflater.inflate(out, filled, rawByteSize - filled)
                if (n <= 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                filled += n
            }
            check(filled == rawByteSize) { "Packed pixels are truncated: $filled of $rawByteSize bytes" }
        } finally {
            inflater.end()
        }
        return out
    }

    companion object {
        private const val COMPRESS_THRESHOLD_BYTES = 256

        fun of(raw: ByteArray): PackedPixels {
            if (raw.size >= COMPRESS_THRESHOLD_BYTES) {
                val deflater = Deflater(Deflater.BEST_SPEED)
                try {
                    deflater.setInput(raw)
                    deflater.finish()
                    var out = ByteArray(maxOf(256, raw.size / 16))
                    var size = 0
                    while (!deflater.finished() && size < raw.size) {
                        if (size == out.size) out = out.copyOf(minOf(raw.size, out.size * 2))
                        size += deflater.deflate(out, size, out.size - size)
                    }
                    if (deflater.finished() && size < raw.size) {
                        return PackedPixels(out.copyOf(size), deflated = true, rawByteSize = raw.size)
                    }
                } finally {
                    deflater.end()
                }
            }
            return PackedPixels(raw.copyOf(), deflated = false, rawByteSize = raw.size)
        }

        /** Copies all bytes of [src] from position 0 to its limit without moving it. */
        fun bytesOf(src: ByteBuffer): ByteArray {
            val dup = src.duplicate().apply { position(0) }
            return ByteArray(dup.remaining()).also { dup.get(it) }
        }

        /** Wraps [bytes] in a direct buffer positioned at 0, ready for a GL upload. */
        fun direct(bytes: ByteArray): ByteBuffer =
            ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
                put(bytes)
                position(0)
            }
    }
}
