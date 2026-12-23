package com.inkframe.engine.gl

import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * CPU-side copy of every cel surface, kept in plain heap memory so it **survives GL context
 * loss** (when Android destroys the EGL context on backgrounding, all textures and FBOs
 * become invalid, but this store does not).
 *
 * Pixels are stored as deflated RGBA rows in GL's bottom-up order, so backup and restore need
 * no per-pixel conversion and sparse line art costs a fraction of its raw size. Each entry
 * remembers the surface's content stamp, so a repeated backup only reads back cels that
 * changed. That matters because the UI thread waits for the final backup on teardown.
 */
class SurfaceBackupStore {

    /** One backed-up surface. */
    class Snapshot internal constructor(
        val width: Int,
        val height: Int,
        internal val stamp: Long,
        internal val pixels: PackedPixels,
    ) {
        /** Inflates the RGBA8 pixels in GL bottom-up row order, positioned at 0. */
        fun rgbaBottomUp(): ByteBuffer = PackedPixels.direct(pixels.unpackBytes())
    }

    private val snapshots = ConcurrentHashMap<Long, Snapshot>()

    val size: Int get() = snapshots.size
    val surfaceIds: Set<Long> get() = snapshots.keys.toSet()

    fun put(surfaceId: Long, width: Int, height: Int, rgbaBottomUp: ByteBuffer, stamp: Long) {
        val bytes = PackedPixels.bytesOf(rgbaBottomUp)
        require(bytes.size == width * height * 4) { "pixel bytes ${bytes.size} != ${width}x$height RGBA" }
        snapshots[surfaceId] = Snapshot(width, height, stamp, PackedPixels.of(bytes))
    }

    /** True when the stored copy already matches a surface whose content stamp is [stamp]. */
    fun isCurrent(surfaceId: Long, stamp: Long): Boolean = snapshots[surfaceId]?.stamp == stamp

    /** Re-links an entry to the surface it was just restored into. */
    internal fun restamp(surfaceId: Long, stamp: Long) {
        snapshots.computeIfPresent(surfaceId) { _, s -> Snapshot(s.width, s.height, stamp, s.pixels) }
    }

    fun get(surfaceId: Long): Snapshot? = snapshots[surfaceId]

    fun contains(surfaceId: Long): Boolean = snapshots.containsKey(surfaceId)

    fun remove(surfaceId: Long) { snapshots.remove(surfaceId) }

    fun clear() = snapshots.clear()

    /** Heap bytes retained by all snapshots, for memory budgeting and diagnostics. */
    fun byteSize(): Long = snapshots.values.sumOf { it.pixels.packedByteSize.toLong() }

    /** Removes snapshots whose ids are not in [keep] (e.g. surfaces no longer referenced). */
    fun retainOnly(keep: Set<Long>) {
        snapshots.keys.retainAll(keep)
    }
}
