package com.inkframe.engine.gl

import com.inkframe.core.model.MotionUv

import android.content.Context
import android.opengl.GLES30
import com.inkframe.core.common.IntRect
import com.inkframe.core.model.RgbaColor

/**
 * Composites a stack of layer surfaces into a single canvas texture and presents the
 * result to the screen with an optional transparency checkerboard.
 *
 * Compositing uses ping-pong surfaces: the running "below" accumulator and the layer
 * being added are read by [composite.frag], which writes the merged result.
 *
 * The last result is remembered. If nothing changed (pan, zoom, rotate, eyedropper) it is
 * reused without any layer pass, and while a stroke is wet only the rectangle the new dabs
 * touched is recomposited.
 */
class Compositor(context: Context, width: Int, height: Int) {
    var width: Int = width
        private set
    var height: Int = height
        private set

    private val compositeProgram = linkProgram(
        context.readAsset("shaders/composite.vert"),
        context.readAsset("shaders/composite.frag"),
    )
    private val presentProgram = linkProgram(
        context.readAsset("shaders/composite.vert"),
        context.readAsset("shaders/present.frag"),
    )

    private val cLayer = GLES30.glGetUniformLocation(compositeProgram, "uLayer")
    private val cBelow = GLES30.glGetUniformLocation(compositeProgram, "uBelow")
    private val cOpacity = GLES30.glGetUniformLocation(compositeProgram, "uOpacity")
    private val cBlend = GLES30.glGetUniformLocation(compositeProgram, "uBlend")
    private val cTint = GLES30.glGetUniformLocation(compositeProgram, "uTint")
    private val cTintStrength = GLES30.glGetUniformLocation(compositeProgram, "uTintStrength")
    private val cMesh = GLES30.glGetUniformLocation(compositeProgram, "uMesh")
    private val cWeights = GLES30.glGetUniformLocation(compositeProgram, "uWeights[0]")
    private val cBaseX = GLES30.glGetUniformLocation(compositeProgram, "uBaseX")
    private val cBaseY = GLES30.glGetUniformLocation(compositeProgram, "uBaseY")
    private val cMotionX = GLES30.glGetUniformLocation(compositeProgram, "uMotionX")
    private val cMotionY = GLES30.glGetUniformLocation(compositeProgram, "uMotionY")
    private val cParallaxOffset = GLES30.glGetUniformLocation(compositeProgram, "uParallaxOffset")

    private val pCanvas = GLES30.glGetUniformLocation(presentProgram, "uCanvas")
    private val pScreen = GLES30.glGetUniformLocation(presentProgram, "uScreenSize")
    private val pCanvasSize = GLES30.glGetUniformLocation(presentProgram, "uCanvasSize")
    private val pInv = GLES30.glGetUniformLocation(presentProgram, "uInv")
    private val pChecker = GLES30.glGetUniformLocation(presentProgram, "uShowChecker")
    private val pCircular = GLES30.glGetUniformLocation(presentProgram, "uIsCircular")
    private val pMirrorView = GLES30.glGetUniformLocation(presentProgram, "uMirrorView")
    private val pBackground = GLES30.glGetUniformLocation(presentProgram, "uBackground")
    private val pSurround = GLES30.glGetUniformLocation(presentProgram, "uSurround")

    // Fullscreen quad: pos.xy, uv.xy
    private val quad = floatBuffer(
        floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
        ),
    )
    private val quadVbo: Int

    private var accumA = GlSurface(width, height)
    private var accumB = GlSurface(width, height)

    private val flattenKey = FlattenKey()
    private var lastResult: GlSurface? = null

    init {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        quadVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        quad.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.capacity() * Float.SIZE_BYTES, quad, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        // Explicitly clear freshly allocated FBOs to avoid stale memory blocks on Adreno GLES.
        accumA.clear(0f, 0f, 0f, 0f)
        accumB.clear(0f, 0f, 0f, 0f)
    }

    /** Reallocates compositor ping-pong targets when document pixel dimensions change. GL thread only. */
    fun resize(newWidth: Int, newHeight: Int) {
        val w = newWidth.coerceAtLeast(1)
        val h = newHeight.coerceAtLeast(1)
        if (w == width && h == height) return
        accumA.release()
        accumB.release()
        width = w
        height = h
        flattenKey.invalidate()
        lastResult = null
        accumA = GlSurface(w, h).apply { clear(0f, 0f, 0f, 0f) }
        accumB = GlSurface(w, h).apply { clear(0f, 0f, 0f, 0f) }
    }

    data class LayerDraw(
        val surface: GlSurface,
        val opacity: Float,
        val blendOrdinal: Int,
        val tintR: Float = 0f,
        val tintG: Float = 0f,
        val tintB: Float = 0f,
        val tintStrength: Float = 0f,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val motion: MotionUv = MotionUv.Identity,
    )

    /**
     * Flattens [layers] (bottom-first) into a single canvas texture and returns it.
     * The returned surface is owned by the compositor; do not release it.
     *
     * [damage] (GL bottom-left coordinates) optionally states that [damagedSurface] differs
     * from its earlier content stamped [damageSinceStamp] only inside that rectangle. It is
     * used only when that is the single difference from the previous result.
     */
    fun flatten(
        layers: List<LayerDraw>,
        damagedSurface: GlSurface? = null,
        damageSinceStamp: Long = 0L,
        damage: IntRect? = null,
    ): GlSurface {
        // Fast path: find the only visible layer without allocating.
        var visibleCount = 0
        var singleVisible: LayerDraw? = null
        for (i in layers.indices) {
            val layer = layers[i]
            if (layer.opacity > 0.001f) {
                visibleCount++
                singleVisible = layer
                if (visibleCount > 1) break
            }
        }
        if (visibleCount == 0) {
            flattenKey.invalidate()
            accumA.clear(0f, 0f, 0f, 0f)
            return accumA
        }
        if (visibleCount == 1 && singleVisible != null &&
            singleVisible.opacity >= 0.999f &&
            singleVisible.blendOrdinal == 0 &&
            singleVisible.tintStrength <= 0.001f &&
            singleVisible.offsetX == 0f &&
            singleVisible.offsetY == 0f && singleVisible.motion == MotionUv.Identity
        ) {
            // Skip an extra full-canvas clear + composite shader pass when presenting one opaque normal layer.
            return singleVisible.surface
        }

        var untransformed = true
        flattenKey.begin()
        for (i in layers.indices) {
            val l = layers[i]
            if (l.opacity <= 0.001f) continue
            if (l.motion != MotionUv.Identity || l.offsetX != 0f || l.offsetY != 0f) untransformed = false
            flattenKey.add(
                l.surface.textureId, l.surface.contentStamp, l.opacity, l.blendOrdinal,
                l.tintR, l.tintG, l.tintB, l.tintStrength,
                l.offsetX, l.offsetY, l.motion,
            )
        }
        val change = flattenKey.end()
        val previous = lastResult
        if (change == FlattenKey.Change.NONE && previous != null) return previous
        val scissor = damage.takeIf {
            untransformed && change == FlattenKey.Change.ONE_SURFACE && previous != null &&
                damagedSurface != null &&
                flattenKey.changedTexture == damagedSurface.textureId &&
                flattenKey.changedPreviousStamp == damageSinceStamp
        }
        // Forget the old result until this one is complete, in case a pass throws.
        lastResult = null
        // Outside the scissor every pass keeps its earlier output. The layer count is the
        // same, so the ping-pong ends on the same target and that output is still correct.
        if (scissor != null) {
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(scissor.x, scissor.y, scissor.w, scissor.h)
        }

        accumA.clear(0f, 0f, 0f, 0f)
        var below = accumA
        var scratch = accumB

        for (i in layers.indices) {
            val layer = layers[i]
            if (layer.opacity <= 0.001f) continue
            scratch.bind()
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glUseProgram(compositeProgram)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, layer.surface.textureId)
            GLES30.glUniform1i(cLayer, 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, below.textureId)
            GLES30.glUniform1i(cBelow, 1)

            GLES30.glUniform1f(cOpacity, layer.opacity)
            GLES30.glUniform1i(cBlend, layer.blendOrdinal)
            GLES30.glUniform3f(cTint, layer.tintR, layer.tintG, layer.tintB)
            GLES30.glUniform1f(cTintStrength, layer.tintStrength)
            val m = layer.motion
            GLES30.glUniform3f(cMotionX, m.xx, m.xy, m.tx)
            GLES30.glUniform3f(cMotionY, m.yx, m.yy, m.ty)
            if (cParallaxOffset >= 0) GLES30.glUniform2f(cParallaxOffset, layer.offsetX, layer.offsetY)

            val skin = m.skin
            if (skin == null) {
                GLES30.glUniform1i(cMesh, 0)
                drawQuad(compositeProgram)
            } else {
                // Seed uncovered pixels with the previous composite, then draw the bent grid.
                GLES30.glUniform1i(cMesh, 1)
                drawQuad(compositeProgram)
                val base = skin.base
                GLES30.glUniform3f(cBaseX, base.xx, base.xy, base.tx)
                GLES30.glUniform3f(cBaseY, base.yx, base.yy, base.ty)
                GLES30.glUniform1fv(cWeights, skin.weights.values.size, skin.weights.values, 0)
                GLES30.glUniform1i(cMesh, 2)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 12 * 12 * 6)
            }

            // Swap: result becomes the new "below".
            val tmp = below; below = scratch; scratch = tmp
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (scissor != null) GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        lastResult = below
        return below
    }

    /**
     * Draws [canvas] to the default framebuffer under the viewport transform described by
     * [invCoeffs] (the packed inverse view→canvas affine: iax, iay, ibx, iby). With the
     * identity-fit transform this frames the whole canvas; pan/zoom/rotate are applied by
     * passing a transformed [invCoeffs].
     */
    fun present(
        canvas: GlSurface,
        screenW: Int,
        screenH: Int,
        showChecker: Boolean,
        backgroundColor: RgbaColor,
        invCoeffs: FloatArray,
        isCircular: Boolean = false,
        mirrorView: Boolean = false,
        surroundColor: RgbaColor = DEFAULT_SURROUND,
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(presentProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, canvas.textureId)
        GLES30.glUniform1i(pCanvas, 0)
        GLES30.glUniform2f(pScreen, screenW.toFloat(), screenH.toFloat())
        GLES30.glUniform2f(pCanvasSize, width.toFloat(), height.toFloat())
        GLES30.glUniform4f(pInv, invCoeffs[0], invCoeffs[1], invCoeffs[2], invCoeffs[3])
        GLES30.glUniform1i(pChecker, if (showChecker) 1 else 0)
        if (pCircular >= 0) GLES30.glUniform1i(pCircular, if (isCircular) 1 else 0)
        if (pMirrorView >= 0) GLES30.glUniform1i(pMirrorView, if (mirrorView) 1 else 0)
        GLES30.glUniform3f(pBackground, backgroundColor.r, backgroundColor.g, backgroundColor.b)
        if (pSurround >= 0) GLES30.glUniform3f(pSurround, surroundColor.r, surroundColor.g, surroundColor.b)

        drawQuad(presentProgram)
    }

    companion object {
        val DEFAULT_SURROUND = RgbaColor(0.09f, 0.01f, 0.07f, 1f)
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

    fun release() {
        accumA.release(); accumB.release()
        GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
        GLES30.glDeleteProgram(compositeProgram)
        GLES30.glDeleteProgram(presentProgram)
    }
}
