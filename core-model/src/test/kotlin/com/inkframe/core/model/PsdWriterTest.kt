package com.inkframe.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural tests for [PsdWriter]: the produced bytes are parsed back field by
 * field (header, layer records, raw channel planes, and a PackBits decode of the
 * merged composite) so the writer's layout is verified without Photoshop.
 */
class PsdWriterTest {

    private fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun i16(b: ByteArray, off: Int): Int =
        if (u16(b, off) >= 0x8000) u16(b, off) - 0x10000 else u16(b, off)

    private fun u32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun ascii(b: ByteArray, off: Int, len: Int): String =
        String(b, off, len, Charsets.US_ASCII)

    private class Cursor(var pos: Int) {
        fun u16(b: ByteArray): Int = ((b[pos].toInt() and 0xFF) shl 8).also { pos += 0 }.let {
            val v = it or (b[pos + 1].toInt() and 0xFF)
            pos += 2
            v
        }
    }

    private fun fixture(): Pair<ByteArray, IntArray> {
        val w = 3
        val h = 2
        val bg = IntArray(w * h) { 0xFF204060.toInt() }
        val ink = IntArray(w * h) { 0x80FF8000.toInt() } // half-alpha orange
        val layers = listOf(
            PsdLayer("BG", bg, opacity = 1f, visible = true, blendMode = BlendMode.NORMAL),
            PsdLayer(
                "Ink", ink, opacity = 0.5f, visible = false,
                blendMode = BlendMode.MULTIPLY, clippingMask = true,
            ),
        )
        val composite = IntArray(w * h) { 0xFF102030.toInt() }
        return PsdWriter.write(w, h, layers, composite) to composite
    }

    @Test
    fun headerAndSectionLengthsAreWellFormed() {
        val (bytes, _) = fixture()
        assertEquals("8BPS", ascii(bytes, 0, 4))
        assertEquals(1, u16(bytes, 4)) // version
        assertEquals(4, u16(bytes, 12)) // channels
        assertEquals(2, u32(bytes, 14)) // height
        assertEquals(3, u32(bytes, 18)) // width
        assertEquals(8, u16(bytes, 22)) // depth
        assertEquals(3, u16(bytes, 24)) // RGB
        assertEquals(0, u32(bytes, 26)) // colour mode data empty
        assertEquals(0, u32(bytes, 30)) // image resources empty
        val sectionLen = u32(bytes, 34)
        val layerInfoLen = u32(bytes, 38)
        assertEquals(sectionLen, 4 + layerInfoLen + 4) // + global mask info length field
        assertEquals(2, u16(bytes, 42)) // two layer records
    }

    @Test
    fun layerRecordsCarryNameOpacityBlendAndFlags() {
        val (bytes, _) = fixture()
        var pos = 44
        fun record(): Triple<String, String, Int> {
            // rect (16 bytes) + channel count (2) + 4 * (id 2 + length 4)
            pos += 16
            assertEquals(4, u16(bytes, pos)); pos += 2
            repeat(4) { pos += 6 }
            val blend = ascii(bytes, pos, 4); pos += 4
            val opacity = bytes[pos].toInt() and 0xFF; pos += 1
            val clipping = bytes[pos].toInt() and 0xFF; pos += 1
            val flags = bytes[pos].toInt() and 0xFF; pos += 1
            pos += 1 // filler
            val extraLen = u32(bytes, pos); pos += 4
            val extraStart = pos
            pos += 8 // mask + blending range lengths
            val nameLen = bytes[pos].toInt() and 0xFF; pos += 1
            val name = String(bytes, pos, nameLen, Charsets.ISO_8859_1)
            pos += nameLen
            // Skip padding to the 4-byte multiple (length byte + name + pad).
            pos += ((1 + nameLen + 3) / 4) * 4 - 1 - nameLen
            pos += 4 // tagged blocks length
            assertEquals(extraLen, pos - extraStart)
            lastClipping = clipping
            lastFlags = flags
            return Triple(name, blend, opacity)
        }
        val first = record()
        assertEquals("BG", first.first)
        assertEquals("norm", first.second)
        assertEquals(255, first.third)
        assertEquals(0, lastClipping)
        assertEquals(0x02, lastFlags and 0x02) // visible bit set
        val second = record()
        assertEquals("Ink", second.first)
        assertEquals("mul ", second.second)
        assertEquals(128, second.third) // 0.5 opacity byte
        assertEquals(1, lastClipping)
        assertEquals(0, lastFlags and 0x02) // hidden layer
    }

    private var lastClipping = -1
    private var lastFlags = -1

    @Test
    fun rawLayerChannelPlanesHoldStraightAlphaBytes() {
        val (bytes, _) = fixture()
        var pos = 44
        // Skip both records using their declared extra-data lengths.
        repeat(2) {
            pos += 16 + 2 + 24 + 4 + 1 + 1 + 1 + 1
            val extraLen = u32(bytes, pos); pos += 4 + extraLen
        }
        // First layer, red channel: compression 0 then R bytes (0x20 for 0xFF204060).
        assertEquals(0, u16(bytes, pos)); pos += 2
        val reds = bytes.copyOfRange(pos, pos + 6).map { it.toInt() and 0xFF }
        assertEquals(List(6) { 0x20 }, reds)
        pos += 6
        // Alpha channel of the first layer is opaque everywhere.
        pos += 2 + 6 + 2 + 6 + 2 + 6 // G and B planes (with compression fields)
        assertEquals(0, u16(bytes, pos)); pos += 2
        val alphas = bytes.copyOfRange(pos, pos + 6).map { it.toInt() and 0xFF }
        assertEquals(List(6) { 0xFF }, alphas)
    }

    @Test
    fun mergedCompositePackBitsDecodesBackToComposite() {
        val (bytes, composite) = fixture()
        // Walk past header + layer/mask section to the merged image data.
        var pos = 34
        val sectionLen = u32(bytes, pos); pos += 4 + sectionLen
        assertEquals(1, u16(bytes, pos)); pos += 2 // RLE compression
        val w = 3; val h = 2
        val counts = IntArray(4 * h)
        for (i in counts.indices) {
            counts[i] = u16(bytes, pos); pos += 2
        }
        val decoded = IntArray(w * h)
        val shifts = intArrayOf(16, 8, 0, 24)
        for (plane in 0..3) {
            for (y in 0 until h) {
                val rowBytes = decodePackBits(bytes, pos, counts[plane * h + y], w)
                pos += counts[plane * h + y]
                for (x in 0 until w) {
                    decoded[y * w + x] = decoded[y * w + x] or (rowBytes[x] shl shifts[plane])
                }
            }
        }
        assertArrayEquals(composite, decoded)
        assertEquals(bytes.size, pos)
    }

    private fun decodePackBits(bytes: ByteArray, start: Int, byteCount: Int, width: Int): IntArray {
        val out = IntArray(width)
        var written = 0
        var i = start
        val end = start + byteCount
        while (i < end) {
            val header = bytes[i].toInt()
            i++
            when {
                header in 0..127 -> {
                    val n = header + 1
                    repeat(n) { out[written++] = bytes[i].toInt() and 0xFF; i++ }
                }
                header == -128 -> Unit
                else -> {
                    val value = bytes[i].toInt() and 0xFF
                    i++
                    repeat(1 - header) { out[written++] = value }
                }
            }
        }
        assertEquals(width, written)
        return out
    }

    @Test
    fun blendSignaturesCoverEveryMode() {
        val expected = mapOf(
            BlendMode.NORMAL to "norm",
            BlendMode.MULTIPLY to "mul ",
            BlendMode.SCREEN to "scr ",
            BlendMode.LINEAR_BURN to "lbrn",
            BlendMode.COLOR_DODGE to "cdod",
            BlendMode.LUMINOSITY to "lum ",
            BlendMode.HUE to "hue ",
        )
        for ((mode, signature) in expected) {
            assertEquals(signature, PsdWriter.blendSignature(mode))
            assertEquals(4, PsdWriter.blendSignature(mode).length)
        }
        assertEquals(BlendMode.entries.size, BlendMode.entries.map { PsdWriter.blendSignature(it) }.distinct().size)
    }
}
