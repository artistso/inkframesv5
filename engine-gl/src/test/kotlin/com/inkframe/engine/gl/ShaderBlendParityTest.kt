package com.inkframe.engine.gl

import com.inkframe.core.model.BlendMode
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parity guard between the Kotlin [BlendMode] ordinals and the shipping GL shader.
 *
 * `composite.frag` dispatches on the raw ordinal passed from `StudioState`, so if a
 * mode is ever added to the enum without a matching shader branch it would silently
 * render as Normal. This test reads the shader asset and requires a dispatch branch
 * for every ordinal (the CPU mirror's hand-computed values live in BlendMathTest;
 * the Vulkan mirror is covered by the native host tests).
 *
 * The asset is located relative to the module working directory used by Gradle; if
 * the file cannot be reached (exotic test runners) the test is skipped via JUnit
 * assumptions rather than failing spuriously — CI runs it for real.
 */
class ShaderBlendParityTest {

    @Test
    fun compositeShaderDispatchesEveryBlendOrdinal() {
        val candidates = listOf(
            File("src/main/assets/shaders/composite.frag"),
            File("engine-gl/src/main/assets/shaders/composite.frag"),
            File("../engine-gl/src/main/assets/shaders/composite.frag"),
        )
        val shader = candidates.firstOrNull { it.isFile }
        assumeTrue("composite.frag not reachable from test working dir", shader != null)
        val text = shader!!.readText()
        assertTrue(text.contains("#version 300 es"))
        for (mode in BlendMode.entries.drop(1)) {
            assertTrue(
                "composite.frag is missing the dispatch branch for ${mode.name} (ordinal ${mode.ordinal})",
                text.contains("mode == ${mode.ordinal}"),
            )
        }
    }
}
