package com.inkframe.vulkan

/**
 * JNI facade for the C++20 native core (`native/engine`, built as
 * `libinkframe_engine.so` by the `:engine-native` Gradle module).
 *
 * Every function is a real call into the native core (blend compositing, LZ4
 * tile codec, arc-length stroke resampling) mirroring the pure-Kotlin
 * implementations in core-model/core-common. Off-device (host JVM tests, x86
 * emulators without the arm64 library) [isAvailable] is false and the guarded
 * entry points return null / -1 instead of throwing [UnsatisfiedLinkError];
 * on the target tablets the library is packaged by Gradle and calls succeed.
 */
object NativeEngine {

    /** True once `libinkframe_engine.so` loaded successfully on this process. */
    val isAvailable: Boolean by lazy {
        try {
            System.loadLibrary("inkframe_engine")
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Native blend-mode count; -1 when the library is unavailable. */
    fun blendModeCount(): Int = if (isAvailable) nativeBlendModeCount() else -1

    /**
     * Composites [src] (straight-alpha RGBA floats 0..1) over [base] with the
     * blend mode at [modeOrdinal] (see `BlendMode.ordinal`) and [opacity].
     * Returns the composited RGBA, or null when unavailable / malformed input.
     */
    fun compositeOver(base: FloatArray, src: FloatArray, modeOrdinal: Int, opacity: Float): FloatArray? {
        if (!isAvailable) return null
        if (base.size < 4 || src.size < 4) return null
        val packed = FloatArray(8)
        System.arraycopy(base, 0, packed, 0, 4)
        System.arraycopy(src, 0, packed, 4, 4)
        val out = FloatArray(4)
        nativeCompositeOver(packed, modeOrdinal, opacity, out)
        return out
    }

    /** LZ4-compresses a raw tile payload; null when unavailable. */
    fun lz4Compress(data: ByteArray): ByteArray? =
        if (isAvailable) nativeLz4Compress(data) else null

    /** LZ4-decompresses into at most [expectedSize] bytes; null when unavailable/corrupt. */
    fun lz4Decompress(data: ByteArray, expectedSize: Int): ByteArray? =
        if (isAvailable) nativeLz4Decompress(data, expectedSize).takeIf { it.isNotEmpty() } else null

    /**
     * Arc-length resamples a packed stroke ([x, y, pressure, timeMs, tilt,
     * orientation] × n) at [spacingPx]; null when unavailable.
     */
    fun resampleStroke(packed: FloatArray, spacingPx: Float): FloatArray? =
        if (isAvailable) nativeResampleStroke(packed, spacingPx).takeIf { it.isNotEmpty() } else null

    private external fun nativeBlendModeCount(): Int

    private external fun nativeCompositeOver(baseAndSrc: FloatArray, mode: Int, opacity: Float, outRgba: FloatArray)

    private external fun nativeLz4Compress(data: ByteArray): ByteArray

    private external fun nativeLz4Decompress(data: ByteArray, expectedSize: Int): ByteArray

    private external fun nativeResampleStroke(packed: FloatArray, spacingPx: Float): FloatArray
}
