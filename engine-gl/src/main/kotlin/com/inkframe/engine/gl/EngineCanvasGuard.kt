package com.inkframe.engine.gl

/**
 * Fails closed when a save or export targets a canvas size that differs from the live
 * engine's canvas. A mismatch means the engine is still allocated for a different
 * document than the one being written: saving would embed wrong-sized PNGs in the
 * archive and exporting would produce scrambled or rejected frames, so the operation
 * must stop with a clear message instead of writing corrupt output.
 */
object EngineCanvasGuard {

    /**
     * Throws [IllegalStateException] unless [documentWidth] x [documentHeight] equals
     * [engineWidth] x [engineHeight]. [operation] names the attempted work (e.g. `"SAVE"`)
     * for the error message.
     */
    fun requireMatch(
        operation: String,
        documentWidth: Int,
        documentHeight: Int,
        engineWidth: Int,
        engineHeight: Int,
    ) {
        if (documentWidth == engineWidth && documentHeight == engineHeight) return
        throw IllegalStateException(
            "$operation canvas ${documentWidth}x$documentHeight does not match the live " +
                "engine canvas ${engineWidth}x$engineHeight — reopen the project to rebind " +
                "the canvas",
        )
    }
}
