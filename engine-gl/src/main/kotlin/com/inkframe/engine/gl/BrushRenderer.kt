package com.inkframe.engine.gl

import android.content.Context
import android.opengl.GLES30
import com.inkframe.core.common.IntRect
import com.inkframe.core.model.Brush
import java.nio.FloatBuffer

/**
 * Stamps brush dabs into a stroke **scratch** surface using point sprites, then
 * composites the finished scratch onto a cel exactly once.
 *
 * Why a scratch buffer? If dabs were stamped straight onto the cel with the brush
 * opacity baked in, overlapping dabs (dense spacing, soft tips, slow strokes, turns)
 * would accumulate and darken. Instead:
 *
 *   1. [stampToScratch] writes per-dab *flow* into the scratch buffer. For normal
 *      brushes it uses GL_MAX blending so overlaps take the maximum coverage (uniform,
 *      no darkening). For build-up brushes (airbrush) it accumulates additively, which
 *      is the desired airbrush behaviour.
 *   2. [compositeScratchToCel] applies the whole flattened stroke to the cel a single
 *      time at the brush's overall opacity (or subtracts it, for the eraser).
 */
class BrushRenderer(context: Context) {
    private val program = linkProgram(
        context.readAsset("shaders/brush.vert"),
        context.readAsset("shaders/brush.frag"),
    )
    private val uCanvasSize = GLES30.glGetUniformLocation(program, "uCanvasSize")
    private val uColor = GLES30.glGetUniformLocation(program, "uColor")
    private val uHardness = GLES30.glGetUniformLocation(program, "uHardness")
    private val uGrainAmount = GLES30.glGetUniformLocation(program, "uGrainAmount")
    private val uWetEdge = GLES30.glGetUniformLocation(program, "uWetEdge")

    private val overlayProgram = linkProgram(
        context.readAsset("shaders/composite.vert"),
        context.readAsset("shaders/stroke_overlay.frag"),
    )
    private val oStroke = GLES30.glGetUniformLocation(overlayProgram, "uStroke")
    private val oOpacity = GLES30.glGetUniformLocation(overlayProgram, "uOpacity")

    private val vbo: Int
    private val quadVbo: Int
    private var cpuBuffer: FloatBuffer = directFloatBuffer(INITIAL_DABS * VERTS_PER_DAB * FLOATS_PER_VERTEX)

    init {
        val ids = IntArray(2)
        GLES30.glGenBuffers(2, ids, 0)
        vbo = ids[0]
        quadVbo = ids[1]
        // Fullscreen quad: pos.xy, uv.xy
        val quad = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
        )
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * Float.SIZE_BYTES, floatBuffer(quad), GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /**
     * Stamps [dabs] into the [scratch] surface. [buildUp] selects additive accumulation
     * (airbrush) vs. GL_MAX (uniform coverage, no darkening). The brush [color] RGB is
     * written; per-dab flow comes from each [Dab].
     */
    fun stampToScratch(scratch: GlSurface, brush: Brush, color: com.inkframe.core.model.RgbaColor, dabs: List<Dab>, buildUp: Boolean) {
        if (dabs.isEmpty()) return
        scratch.bind()

        GLES30.glEnable(GLES30.GL_BLEND)
        if (buildUp) {
            // Accumulate coverage: src.a + dst.a*(1-src.a), color follows coverage.
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glBlendFuncSeparate(
                GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA,
                GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA,
            )
        } else {
            // Take the max coverage where dabs overlap -> uniform stroke, no build-up.
            // RGB also maxed; since all dabs share the brush color this is exact.
            GLES30.glBlendEquation(GLES30.GL_MAX)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE)
        }

        GLES30.glUseProgram(program)
        GLES30.glUniform2f(uCanvasSize, scratch.width.toFloat(), scratch.height.toFloat())
        GLES30.glUniform1f(uHardness, brush.hardness)
        if (uGrainAmount >= 0) GLES30.glUniform1f(uGrainAmount, brush.grainAmount.coerceIn(0f, 1f))
        if (uWetEdge >= 0) GLES30.glUniform1f(uWetEdge, brush.wetEdge.coerceIn(0f, 1f))
        GLES30.glUniform4f(uColor, color.r, color.g, color.b, 1f)

        val vertexCount = dabs.size * VERTS_PER_DAB
        ensureCapacity(vertexCount)
        cpuBuffer.clear()
        for (d in dabs) {
            val half = (d.size * 0.5f).coerceAtLeast(0.75f)
            val x0 = d.center.x - half
            val y0 = d.center.y - half
            val x1 = d.center.x + half
            val y1 = d.center.y + half
            val flow = d.flow
            // Triangle 1: TL, BL, TR
            cpuBuffer.put(x0).put(y0).put(-1f).put(-1f).put(flow)
            cpuBuffer.put(x0).put(y1).put(-1f).put(1f).put(flow)
            cpuBuffer.put(x1).put(y0).put(1f).put(-1f).put(flow)
            // Triangle 2: TR, BL, BR
            cpuBuffer.put(x1).put(y0).put(1f).put(-1f).put(flow)
            cpuBuffer.put(x0).put(y1).put(-1f).put(1f).put(flow)
            cpuBuffer.put(x1).put(y1).put(1f).put(1f).put(flow)
        }
        cpuBuffer.position(0)

        val byteCount = vertexCount * FLOATS_PER_VERTEX * Float.SIZE_BYTES
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        // Orphan the backing store so mobile TBDR GPUs do not stall waiting for the prior draw.
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, byteCount, null, GLES30.GL_STREAM_DRAW)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteCount, cpuBuffer)

        val stride = FLOATS_PER_VERTEX * Float.SIZE_BYTES
        GLES30.glEnableVertexAttribArray(0) // aPos
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1) // aLocal
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 2 * Float.SIZE_BYTES)
        GLES30.glEnableVertexAttribArray(2) // aFlow
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, stride, 4 * Float.SIZE_BYTES)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        // Restore default blend equation and unbind offscreen FBO for subsequent passes.
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /**
     * Composites the finished [scratch] stroke onto [target] a single time at
     * [opacity]. When [erase] is true the scratch coverage is subtracted from the
     * target's alpha (eraser); otherwise it is painted source-over.
     */
    fun compositeScratchToCel(
        target: GlSurface,
        scratch: GlSurface,
        opacity: Float,
        erase: Boolean,
        scissorRect: IntRect? = null,
    ) {
        target.bind()
        if (scissorRect != null) {
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(scissorRect.x, scissorRect.y, scissorRect.w, scissorRect.h)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
        if (erase) {
            GLES30.glBlendFuncSeparate(
                GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_ALPHA,
                GLES30.GL_ZERO, GLES30.GL_ONE_MINUS_SRC_ALPHA,
            )
        } else {
            GLES30.glBlendFuncSeparate(
                GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA,
                GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA,
            )
        }

        GLES30.glUseProgram(overlayProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, scratch.textureId)
        GLES30.glUniform1i(oStroke, 0)
        GLES30.glUniform1f(oOpacity, opacity.coerceIn(0f, 1f))
        drawQuad(overlayProgram)
        if (scissorRect != null) {
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    /**
     * Copies [src]'s pixels into [dst], replacing them (blend disabled). Used to seed a
     * stroke preview surface from the untouched cel before overlaying the wet stroke.
     * When [scissorRect] is non-null (in GL bottom-left coordinates), only that sub-region
     * is updated so tile-based mobile GPUs skip untouched canvas tiles.
     */
    fun blit(dst: GlSurface, src: GlSurface, scissorRect: IntRect? = null) {
        dst.bind()
        if (scissorRect != null) {
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(scissorRect.x, scissorRect.y, scissorRect.w, scissorRect.h)
        }
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(overlayProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, src.textureId)
        GLES30.glUniform1i(oStroke, 0)
        GLES30.glUniform1f(oOpacity, 1f)
        drawQuad(overlayProgram)
        if (scissorRect != null) {
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun drawQuad(@Suppress("UNUSED_PARAMETER") program: Int) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        val stride = 4 * Float.SIZE_BYTES
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, stride, 2 * Float.SIZE_BYTES)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun ensureCapacity(vertexCount: Int) {
        val needed = vertexCount * FLOATS_PER_VERTEX
        if (cpuBuffer.capacity() < needed) {
            cpuBuffer = directFloatBuffer(needed * 2)
        }
    }

    fun release() {
        GLES30.glDeleteBuffers(2, intArrayOf(vbo, quadVbo), 0)
        GLES30.glDeleteProgram(program)
        GLES30.glDeleteProgram(overlayProgram)
    }

    private companion object {
        const val VERTS_PER_DAB = 6
        const val FLOATS_PER_VERTEX = 5   // x, y, localX, localY, flow
        const val INITIAL_DABS = 1024
    }
}
