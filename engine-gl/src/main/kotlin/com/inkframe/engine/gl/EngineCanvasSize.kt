package com.inkframe.engine.gl

/**
 * Canvas pixel size owned by a [PaintEngine]. Tracks the document dimensions the engine's
 * cel surfaces, stroke scratch/preview buffers, and compositor are allocated at.
 *
 * A project load can bring in a document whose canvas differs from the one that was open
 * when the engine was created (gallery open, archive open, crash recovery). [adopt] binds
 * the engine to the loaded document's [width] x [height] and reports whether canvas-sized
 * resources must be rebuilt so drawing, save, and export never mix two document sizes.
 */
internal class EngineCanvasSize(initialWidth: Int, initialHeight: Int) {
    var width: Int = initialWidth
        private set
    var height: Int = initialHeight
        private set

    init {
        require(initialWidth > 0 && initialHeight > 0) {
            "Canvas size must be positive: ${initialWidth}x$initialHeight"
        }
    }

    /**
     * Adopts a loaded document's canvas dimensions. Returns true only when the size
     * actually changed — meaning every canvas-sized resource must be reallocated — and
     * false when the engine already matches the document.
     */
    fun adopt(width: Int, height: Int): Boolean {
        require(width > 0 && height > 0) { "Canvas size must be positive: ${width}x$height" }
        if (width == this.width && height == this.height) return false
        this.width = width
        this.height = height
        return true
    }
}
