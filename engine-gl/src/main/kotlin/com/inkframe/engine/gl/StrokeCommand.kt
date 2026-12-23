package com.inkframe.engine.gl

import com.inkframe.core.common.Command
import com.inkframe.core.common.IntRect
import java.nio.ByteBuffer

/**
 * Compressed before/after pixel snapshot for the dirty rectangle of one stroke or cel edit,
 * inspired by ProCraft's `canvas_history.rs`.
 *
 * The second image is stored as the bytes that differ (`before XOR after`). A stroke's
 * bounding box is mostly untouched pixels, so that difference is mostly zeros and costs
 * almost nothing, even when the stroke crosses detailed existing artwork.
 *
 * @param surfaceId the cel surface the edit was applied to
 * @param rect the affected rectangle in GL (bottom-left origin) coordinates
 * @param before RGBA8 pixels of [rect] prior to the edit
 * @param after  RGBA8 pixels of [rect] after the edit
 */
class StrokeSnapshot(
    val surfaceId: Long,
    val rect: IntRect,
    before: ByteBuffer,
    after: ByteBuffer,
) {
    private val packedBefore: PackedPixels
    private val packedDelta: PackedPixels

    init {
        val b = PackedPixels.bytesOf(before)
        val delta = PackedPixels.bytesOf(after)
        require(b.size == delta.size) { "before (${b.size}) and after (${delta.size}) sizes differ" }
        packedBefore = PackedPixels.of(b)
        xorInto(delta, b)
        packedDelta = PackedPixels.of(delta)
    }

    /** Compressed heap bytes retained for both before & after snapshots. */
    val compressedByteSize: Int get() = packedBefore.packedByteSize + packedDelta.packedByteSize

    /** Uncompressed byte size of both before & after buffers combined. */
    val uncompressedByteSize: Int get() = packedBefore.rawByteSize + packedDelta.rawByteSize

    /** Inflates and returns a [ByteBuffer] positioned at 0 with `before` pixels. */
    val before: ByteBuffer get() = PackedPixels.direct(packedBefore.unpackBytes())

    /** Inflates and returns a [ByteBuffer] positioned at 0 with `after` pixels. */
    val after: ByteBuffer
        get() {
            val bytes = packedBefore.unpackBytes()
            xorInto(bytes, packedDelta.unpackBytes())
            return PackedPixels.direct(bytes)
        }

    private companion object {
        fun xorInto(target: ByteArray, other: ByteArray) {
            for (i in target.indices) target[i] = (target[i].toInt() xor other[i].toInt()).toByte()
        }
    }
}

/**
 * An undoable stroke or pixel edit. [apply]/[revert] restore the after/before snapshot of
 * the dirty rectangle to the cel surface.
 */
class StrokeCommand(
    private val snapshot: StrokeSnapshot,
    private val restore: (surfaceId: Long, rect: IntRect, pixels: ByteBuffer) -> Unit,
    override val label: String = "Brush stroke",
) : Command {
    override fun apply() = restore(snapshot.surfaceId, snapshot.rect, snapshot.after)
    override fun revert() = restore(snapshot.surfaceId, snapshot.rect, snapshot.before)

    /** Heap cost of this command's packed snapshots, for history budgeting & telemetry. */
    val byteSize: Int get() = snapshot.compressedByteSize
    override val retainedBytes: Long get() = byteSize.toLong()
}

/**
 * Groups multiple [Command]s (such as multi-frame layer merges paired with UI layer-list
 * restoration) into a single atomic Undo/Redo step.
 */
class CompositeCommand(
    private val commands: List<Command>,
    override val label: String,
) : Command {
    override fun apply() {
        for (i in commands.indices) commands[i].apply()
    }

    override fun revert() {
        for (i in commands.indices.reversed()) commands[i].revert()
    }

    override val retainedBytes: Long get() = commands.sumOf { it.retainedBytes }
}
