package com.inkframe.core.model

import java.io.ByteArrayOutputStream

/** One layer of a PSD export: straight-alpha top-down ARGB pixels plus its studio state. */
data class PsdLayer(
    val name: String,
    val argb: IntArray,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val blendMode: BlendMode = BlendMode.NORMAL,
    /** Clipped to the layer below (PSD clipping byte 1). */
    val clippingMask: Boolean = false,
)

/**
 * Layered PSD (Photoshop document) writer: 8-bit RGB, raw layer channels, RLE
 * (PackBits) merged composite — the interoperable subset every PSD reader accepts.
 *
 * Layer order in the file is bottom-to-top, matching the studio stack (index 0 is
 * the bottom layer). Each layer record carries its name (Pascal string padded to a
 * multiple of 4), opacity byte, visibility flag, clipping byte and the 4-byte Adobe
 * blend-mode signature for its [BlendMode] (see [blendSignature]). Channel image
 * data is stored uncompressed per layer (compression 0) so the layout is unambiguous;
 * the merged preview at the end of the file is PackBits-RLE (compression 1) with the
 * standard per-row byte-count table.
 *
 * This is a pure byte writer over caller-supplied pixels — the app supplies cel
 * surfaces read back from the engine — so the full structure is unit-tested here by
 * parsing the produced bytes back (header, layer records, channel payloads, and a
 * PackBits decode of the merged composite).
 */
object PsdWriter {

    /** Adobe 4-byte blend-mode signatures (PSD spec, "Blending Mode" table). */
    fun blendSignature(mode: BlendMode): String = when (mode) {
        BlendMode.NORMAL -> "norm"
        BlendMode.MULTIPLY -> "mul "
        BlendMode.SCREEN -> "scr "
        BlendMode.OVERLAY -> "over"
        BlendMode.ADD -> "add " // linear dodge
        BlendMode.DARKEN -> "dark"
        BlendMode.LIGHTEN -> "lite"
        BlendMode.DIFFERENCE -> "diff"
        BlendMode.COLOR_BURN -> "cbrn"
        BlendMode.LINEAR_BURN -> "lbrn"
        BlendMode.COLOR_DODGE -> "cdod"
        BlendMode.SOFT_LIGHT -> "sLit"
        BlendMode.HARD_LIGHT -> "hLit"
        BlendMode.VIVID_LIGHT -> "vLit"
        BlendMode.EXCLUSION -> "smud"
        BlendMode.HUE -> "hue "
        BlendMode.SATURATION -> "sat "
        BlendMode.COLOR -> "colr"
        BlendMode.LUMINOSITY -> "lum "
    }

    /**
     * Serializes [layers] (bottom-to-top) over a [width] x [height] canvas with
     * [compositeArgb] (same size, top-down ARGB) as the merged preview. Layer pixel
     * arrays must be straight-alpha top-down ARGB of the canvas size.
     */
    fun write(width: Int, height: Int, layers: List<PsdLayer>, compositeArgb: IntArray): ByteArray {
        require(width >= 1 && height >= 1) { "canvas dimensions must be positive" }
        require(compositeArgb.size >= width * height) { "composite too small for ${width}x$height" }
        for (layer in layers) {
            require(layer.argb.size >= width * height) {
                "layer '${layer.name}' too small for ${width}x$height"
            }
        }

        val out = ByteArrayOutputStream()
        // ---- File header ----------------------------------------------------------
        out.writeAscii("8BPS")
        out.writeU16(1) // version
        repeat(6) { out.writeByte(0) } // reserved
        out.writeU16(4) // channels (RGBA)
        out.writeU32(height)
        out.writeU32(width)
        out.writeU16(8) // depth
        out.writeU16(3) // colour mode: RGB
        // ---- Colour Mode Data + Image Resources (both empty) ----------------------
        out.writeU32(0)
        out.writeU32(0)

        // ---- Layer and Mask Information -------------------------------------------
        val layerInfo = buildLayerInfo(width, height, layers)
        val globalMaskInfo = ByteArrayOutputStream().also { it.writeU32(0) }.toByteArray()
        out.writeU32(4 + layerInfo.size + globalMaskInfo.size)
        out.writeU32(layerInfo.size)
        out.write(layerInfo)
        out.write(globalMaskInfo)

        // ---- Merged image data (RLE / PackBits) ------------------------------------
        writeMergedImageData(out, width, height, compositeArgb)
        return out.toByteArray()
    }

    /** LayerInfo section: u16 record count, records, then raw channel image data. */
    private fun buildLayerInfo(width: Int, height: Int, layers: List<PsdLayer>): ByteArray {
        val records = ByteArrayOutputStream()
        records.writeU16(layers.size)
        val channelData = ByteArrayOutputStream()
        val planeBytes = width * height
        for (layer in layers) {
            // Bounding rect: top, left, bottom, right.
            records.writeI32(0)
            records.writeI32(0)
            records.writeI32(height)
            records.writeI32(width)
            records.writeU16(4) // channel count
            // Channel info in stored order: R(0), G(1), B(2), transparency(-1).
            for (channelId in CHANNEL_ORDER) {
                records.writeI16(channelId)
                records.writeU32(2 + planeBytes) // compression field + raw plane
            }
            records.writeAscii(blendSignature(layer.blendMode))
            val opacityByte = (layer.opacity.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            records.writeByte(opacityByte)
            records.writeByte(if (layer.clippingMask) 1 else 0)
            // Flags: bit 1 (0x02) = visible.
            records.writeByte(if (layer.visible) 0x02 else 0x00)
            records.writeByte(0) // filler
            // Extra data: mask length (0), blending-range length (0), name, tag size.
            val nameBytes = layer.name.toByteArray(Charsets.ISO_8859_1).take(255).toByteArray()
            val paddedNameLength = ((1 + nameBytes.size + 3) / 4) * 4
            records.writeU32(4 + 4 + paddedNameLength + 4)
            records.writeU32(0) // layer mask data
            records.writeU32(0) // layer blending range
            records.writeByte(nameBytes.size)
            records.write(nameBytes)
            repeat(paddedNameLength - 1 - nameBytes.size) { records.writeByte(0) }
            records.writeU32(0) // tagged blocks

            // Channel image data (raw, compression = 0), same order as the record.
            for (shift in CHANNEL_SHIFTS) {
                channelData.writeU16(0)
                for (i in 0 until planeBytes) {
                    channelData.writeByte((layer.argb[i] ushr shift) and 0xFF)
                }
            }
        }
        records.write(channelData.toByteArray())
        return records.toByteArray()
    }

    /** Merged composite: compression 1 (RLE), row-byte-count table, PackBits planes. */
    private fun writeMergedImageData(
        out: ByteArrayOutputStream,
        width: Int,
        height: Int,
        compositeArgb: IntArray,
    ) {
        out.writeU16(1) // RLE
        val encodedPlanes = ArrayList<ByteArray>(CHANNEL_SHIFTS.size * height)
        for (shift in CHANNEL_SHIFTS) {
            for (y in 0 until height) {
                val row = ByteArray(width)
                val base = y * width
                for (x in 0 until width) row[x] = ((compositeArgb[base + x] ushr shift) and 0xFF).toByte()
                encodedPlanes += packBitsEncode(row)
            }
        }
        for (plane in encodedPlanes) out.writeU16(plane.size)
        for (plane in encodedPlanes) out.write(plane)
    }

    /**
     * PackBits encoder using literal runs only (header byte n-1, then n bytes,
     * n ≤ 128). Always valid; repeated bytes simply do not compress, which keeps
     * the encoder trivially correct for every row.
     */
    private fun packBitsEncode(row: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var offset = 0
        while (offset < row.size) {
            val chunk = minOf(128, row.size - offset)
            out.writeByte(chunk - 1)
            out.write(row, offset, chunk)
            offset += chunk
        }
        return out.toByteArray()
    }

    /** Channel IDs in stored order: red, green, blue, transparency. */
    private val CHANNEL_ORDER = intArrayOf(0, 1, 2, -1)

    /** Bit shifts in [CHANNEL_ORDER] order: R, G, B, A. */
    private val CHANNEL_SHIFTS = intArrayOf(16, 8, 0, 24)

    // ---- Big-endian writers ---------------------------------------------------------

    private fun ByteArrayOutputStream.writeByte(value: Int) {
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU16(value: Int) {
        writeByte(value ushr 8)
        writeByte(value)
    }

    private fun ByteArrayOutputStream.writeI16(value: Int) = writeU16(value and 0xFFFF)

    private fun ByteArrayOutputStream.writeU32(value: Int) {
        writeByte(value ushr 24)
        writeByte(value ushr 16)
        writeByte(value ushr 8)
        writeByte(value)
    }

    private fun ByteArrayOutputStream.writeI32(value: Int) = writeU32(value)

    private fun ByteArrayOutputStream.writeAscii(text: String) {
        write(text.toByteArray(Charsets.US_ASCII))
    }
}
