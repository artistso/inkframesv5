package com.inkframe.engine.gl

import android.opengl.GLES30.*
import kotlin.math.cos
import kotlin.math.sin

/** One full-screen draw per presented preview, never one GL task per MotionEvent. */
internal class CelTransformPass {
    private val program = linkProgram(
        """#version 300 es
        void main() {
            vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
            gl_Position = vec4(p, 0.0, 1.0);
        }""",
        """#version 300 es
        precision highp float;
        precision highp int;
        uniform highp sampler2D ink;
        uniform vec4 box;
        uniform vec2 pivot;
        uniform vec2 inv;
        uniform bool pixel;
        out vec4 result;
        bool inside(vec2 p) {
            return all(greaterThanEqual(p, box.xy)) && all(lessThan(p, box.zw));
        }
        vec4 atPixel(ivec2 p) {
            if (!inside(vec2(p))) return vec4(0.0);
            vec4 c = texelFetch(ink, ivec2(p.x, textureSize(ink, 0).y - 1 - p.y), 0);
            return vec4(c.rgb * c.a, c.a);
        }
        vec4 sampleCut(vec2 p) {
            if (!inside(p)) return vec4(0.0);
            if (pixel) return atPixel(ivec2(floor(p)));
            ivec2 i = ivec2(floor(p - 0.5));
            vec2 f = fract(p - 0.5);
            return mix(mix(atPixel(i), atPixel(i + ivec2(1,0)), f.x),
                       mix(atPixel(i + ivec2(0,1)), atPixel(i + ivec2(1,1)), f.x), f.y);
        }
        void main() {
            vec2 p = vec2(gl_FragCoord.x, float(textureSize(ink, 0).y) - gl_FragCoord.y);
            vec4 base = inside(p) ? vec4(0.0) : texelFetch(ink, ivec2(gl_FragCoord.xy), 0);
            vec2 d = p - pivot;
            vec2 src = (box.xy + box.zw) * 0.5 + vec2(dot(inv, d), inv.x*d.y - inv.y*d.x);
            vec4 cut = sampleCut(src);
            float under = base.a * (1.0 - cut.a);
            float a = cut.a + under;
            result = cut.a == 0.0 ? base : vec4((cut.rgb + base.rgb * under) / a, a);
        }""",
    )
    private val box = glGetUniformLocation(program, "box")
    private val pivot = glGetUniformLocation(program, "pivot")
    private val inv = glGetUniformLocation(program, "inv")
    private val pixel = glGetUniformLocation(program, "pixel")

    fun draw(input: GlSurface, output: GlSurface, move: CelPlacement) {
        val rect = move.source
        val dither = glIsEnabled(GL_DITHER)
        try {
            output.bind()
            glDisable(GL_BLEND)
            glDisable(GL_DITHER)
            glUseProgram(program)
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, input.textureId)
            glUniform4f(box, rect.x.toFloat(), rect.y.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
            glUniform2f(pivot, move.center.x, move.center.y)
            glUniform2f(inv, cos(move.angle) / move.scale, sin(move.angle) / move.scale)
            glUniform1i(pixel, if (move.pixel) 1 else 0)
            glDrawArrays(GL_TRIANGLES, 0, 3)
            checkGlError("cel transform")
        } finally {
            if (dither) glEnable(GL_DITHER)
            glBindTexture(GL_TEXTURE_2D, 0)
            glUseProgram(0)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
        }
    }

    fun release() = glDeleteProgram(program)
}
