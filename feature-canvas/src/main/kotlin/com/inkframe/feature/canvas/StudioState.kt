package com.inkframe.feature.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Brush
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.Layer
import com.inkframe.core.model.LayerOps
import com.inkframe.core.model.OnionGhost
import com.inkframe.core.model.OnionSkinPlanner
import com.inkframe.core.model.OnionSkinSettings
import com.inkframe.core.model.PlaybackOps
import com.inkframe.core.model.Project
import com.inkframe.core.model.RecentColors
import com.inkframe.core.model.RgbaColor
import com.inkframe.core.model.Scene
import com.inkframe.core.model.TimelineOps
import com.inkframe.engine.gl.PaintEngine
import java.util.concurrent.atomic.AtomicLong

/**
 * Observable studio state. Holds the document [Project] plus the current editing
 * context (active scene/layer/frame, brush, color, playback state). The Compose UI
 * reads from here; the canvas writes pixels via the engine and only updates model
 * structure through this class.
 */
class StudioState : ViewModel() {

    var project by mutableStateOf(com.inkframe.core.model.InkFrameDefaults.newProject())
        private set

    var activeLayerId by mutableStateOf(project.activeScene!!.layers.first().id)
    var currentFrame by mutableStateOf(0)
        private set
    var brush by mutableStateOf<Brush>(DefaultBrushes.ink)
    var color by mutableStateOf(RgbaColor.BLACK)
    var recentColors by mutableStateOf(RecentColors.empty())
        private set
    var showColorPicker by mutableStateOf(false)
    var showLayerStudio by mutableStateOf(false)
    var celTransformActive by mutableStateOf(false)
    var stageTransformActive by mutableStateOf(false)
    var eyedropperActive by mutableStateOf(false)
    var fillActive by mutableStateOf(false)
    var showBrushSettings by mutableStateOf(false)
    var showProjectCreator by mutableStateOf(false)
    var zenMode by mutableStateOf(false)
    var renamingLayerId by mutableStateOf<String?>(null)

    fun commitColor(newColor: RgbaColor) {
        if (newColor.toArgb() != color.toArgb()) recentColors = recentColors.add(color)
        color = newColor
    }

    var onionSkin by mutableStateOf(OnionSkinSettings())
    var showOnionSettings by mutableStateOf(false)
    var isPlaying by mutableStateOf(false)
        private set
    private var playbackTicksRemaining = 1
    var showChecker by mutableStateOf(false)

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    var statusMessage by mutableStateOf<String?>(null)
    private var _isBusy by mutableStateOf(false)
    val isBusy: Boolean get() = _isBusy

    var zoomPercent by mutableStateOf(100)
        private set

    var rotationDegrees by mutableStateOf(0f)
        private set

    fun setZoom(scale: Float) { zoomPercent = (scale * 100f).toInt().coerceAtLeast(1) }

    fun setViewportMetrics(scale: Float, rotationRad: Float) {
        zoomPercent = (scale * 100f).toInt().coerceAtLeast(1)
        val deg = Math.toDegrees(rotationRad.toDouble()).toFloat()
        val norm = ((deg + 180f) % 360f + 360f) % 360f - 180f
        rotationDegrees = norm
    }

    private var recoveryRestoreClaimed = false

    fun claimRecoveryRestore(): Boolean {
        if (recoveryRestoreClaimed) return false
        recoveryRestoreClaimed = true
        return true
    }

    fun markArtworkModified() {
        val now = System.currentTimeMillis()
        project = project.copy(modifiedAtEpochMs = maxOf(now, project.modifiedAtEpochMs + 1L))
        refreshRenderSnapshot()
    }

    val scene: Scene get() = project.activeScene!!
    val activeLayer: Layer get() = scene.layerById(activeLayerId) ?: scene.layers.first()
    val currentHold: Int get() = scene.holdAt(currentFrame)

    // --- Engine wiring & thread-safe render snapshots ------------------------

    private data class Target(val layer: String, val frame: Int)
    private class Preview(val cel: Cel, var users: Int = 0) {
        @Volatile var committed = false
    }
    private val previews = mutableMapOf<Target, Preview>()
    private var document = Any()

    private val surfaceIds = AtomicLong(1L)
    @Volatile private var engine: PaintEngine? = null
    var onUiInvalidate: (() -> Unit)? = null

    /** Immutable snapshot read by the GL render thread so it never reads Compose SnapshotState off-thread. */
    @Volatile var drawSpecsSnapshot: List<PaintEngine.LayerDrawSpec> = emptyList()
        private set

    @Volatile var backgroundColorSnapshot: RgbaColor = project.canvas.backgroundColor
        private set

    fun refreshRenderSnapshot() {
        drawSpecsSnapshot = buildDrawList()
        backgroundColorSnapshot = project.canvas.backgroundColor
    }

    init {
        refreshRenderSnapshot()
    }

    fun bindEngine(e: PaintEngine) {
        engine = e
        e.onHistoryChanged = {
            canUndo = e.canUndo
            canRedo = e.canRedo
            onUiInvalidate?.invoke()
        }
    }

    /**
     * A wet stroke or fill contributes to the live render only. Multiple contacts can queue
     * before GL replies. Share their target and publish it once, on the first pixel change.
     */
    internal fun prepareStroke(): CanvasView.StrokeConfig {
        val layer = activeLayer
        if (layer.locked) return CanvasView.StrokeConfig(-1L, brush, color, isLayerLocked = true)
        val original = layer.cels[currentFrame]
        val target = Target(layer.id, currentFrame)
        val session = document
        val owner = engine
        val generation = owner?.documentGeneration
        val preview = if (original == null) previews.getOrPut(target) {
            Preview(Cel(surfaceId = surfaceIds.getAndIncrement()))
        } else null
        if (preview != null) preview.users++
        val cel = original ?: checkNotNull(preview).cel
        refreshRenderSnapshot()
        var resolved = false
        return CanvasView.StrokeConfig(
            cel.surfaceId, brush, color, onPixelsCommitted = { preview?.committed = true },
        ) finish@{ changed ->
            if (resolved || document !== session) return@finish false
            resolved = true
            val current = scene.layerById(target.layer)
            val installed = current?.cels?.get(target.frame)
            val accepted = changed && current != null && target.frame in 0 until scene.frameCount &&
                (installed?.surfaceId == cel.surfaceId || (preview != null && installed == null))
            if (preview != null && --preview.users == 0) {
                previews.remove(target)
                if (!accepted && installed == null) {
                    postEngineWork?.invoke { gl ->
                        if (gl === owner && gl.documentGeneration == generation) gl.releaseSurface(cel.surfaceId)
                    }
                }
            }
            if (accepted && (installed == null || !current.visible)) {
                // Preserve auto-unhide on real edits, even if another frame is now selected.
                updateLayer(target.layer) { it.copy(visible = true, cels = it.cels + (target.frame to cel)) }
            } else {
                refreshRenderSnapshot()
            }
            onUiInvalidate?.invoke()
            accepted
        }
    }

    /**
     * Snapshot on UI, resolve on GL after earlier End/Fill events. A save immediately
     * after lift must include the completed stroke even if its UI callback is pending.
     */
    internal fun prepareSave(source: Project): () -> Project {
        if (previews.isEmpty() || source !== project) return { source }
        val pending = previews.toList()
        return {
            val ready = pending.filter { it.second.committed }
            if (ready.isEmpty()) source else source.copy(scenes = source.scenes.map { scene ->
                if (scene !== source.activeScene) scene else scene.copy(layers = scene.layers.map { layer ->
                    val additions = ready.filter { (target, _) ->
                        target.layer == layer.id && target.frame in 0 until scene.frameCount &&
                            target.frame !in layer.cels
                    }.associate { (target, preview) -> target.frame to preview.cel }
                    if (additions.isEmpty()) layer else layer.copy(visible = true, cels = layer.cels + additions)
                })
            })
        }
    }

    fun ensureActiveCel(): Long {
        var layer = activeLayer
        // Never allow an artist to draw invisible strokes onto an accidentally hidden layer.
        if (!layer.visible) {
            toggleLayerVisible(layer.id)
            layer = activeLayer
        }
        val existing = layer.cels[currentFrame]
        if (existing != null) {
            refreshRenderSnapshot()
            return existing.surfaceId
        }
        val sid = previews[Target(layer.id, currentFrame)]?.cel?.surfaceId ?: surfaceIds.getAndIncrement()
        updateLayer(layer.id) { it.copy(cels = it.cels + (currentFrame to Cel(surfaceId = sid))) }
        refreshRenderSnapshot()
        return sid
    }

    fun buildExportDrawList(frame: Int): List<PaintEngine.LayerDrawSpec> {
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in scene.layers) {
            if (!layer.visible) continue
            val cel = layer.celAt(frame) ?: continue
            specs += PaintEngine.LayerDrawSpec(cel.surfaceId, layer.opacity, layer.blendMode.ordinal)
        }
        return specs
    }

    fun buildDrawList(): List<PaintEngine.LayerDrawSpec> {
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in scene.layers) {
            if (!layer.visible) continue
            if (layer.id == activeLayerId) {
                val ghosts = OnionSkinPlanner.plan(currentFrame, onionSkin) { frame ->
                    layer.cels[frame]?.surfaceId
                }
                for (g in ghosts) specs += g.toSpec(layer.opacity, layer.blendMode.ordinal)
            }
            val cel = previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame) ?: continue
            specs += PaintEngine.LayerDrawSpec(cel.surfaceId, layer.opacity, layer.blendMode.ordinal)
        }
        return specs
    }

    private fun OnionGhost.toSpec(layerOpacity: Float, blendOrdinal: Int) =
        PaintEngine.LayerDrawSpec(
            surfaceId = surfaceId,
            opacity = (opacity * layerOpacity).coerceIn(0f, 1f),
            blendOrdinal = blendOrdinal,
            tintR = tint.r,
            tintG = tint.g,
            tintB = tint.b,
            tintStrength = tintStrength,
        )

    fun setBusy(busy: Boolean) { _isBusy = busy }

    var frameActiveLayerIds: List<String> = emptyList()
        private set

    fun bindFrameActiveLayers(ids: List<String>) {
        frameActiveLayerIds = ids
        revealFrameLayer()
    }

    fun replaceProject(loaded: Project) {
        document = Any()
        previews.clear()
        // Cel clipboard entries are engine surface references. Any project replacement may
        // reset or recreate the engine, so retaining them would produce phantom paste cels.
        clipboardCel = null
        clipboardHold = Scene.MIN_HOLD
        celTransformActive = false
        frameActiveLayerIds = emptyList()
        project = loaded
        val firstScene = loaded.activeScene ?: loaded.scenes.firstOrNull()
        activeLayerId = firstScene?.layers?.firstOrNull()?.id ?: activeLayerId
        currentFrame = 0
        val maxId = loaded.scenes
            .flatMap { it.layers }
            .flatMap { it.cels.values }
            .maxOfOrNull { it.surfaceId } ?: 0L
        surfaceIds.set(maxId + 1)
        isPlaying = false
        playbackTicksRemaining = firstScene?.holdAt(0) ?: 1
        refreshRenderSnapshot()
    }

    fun setFrame(frame: Int) {
        currentFrame = frame.coerceIn(0, scene.frameCount - 1)
        playbackTicksRemaining = currentHold
        revealFrameLayer()
        refreshRenderSnapshot()
    }

    private fun revealFrameLayer() {
        val id = frameActiveLayerIds.getOrNull(currentFrame) ?: return
        if (scene.layers.any { it.id == id }) activeLayerId = id
    }

    fun togglePlay() {
        if (isPlaying) {
            stop()
            return
        }
        val range = PlaybackOps.clampRange(scene.playbackRange, scene.frameCount)
        if (PlaybackOps.length(range) <= 1) {
            isPlaying = false
            statusMessage = "ADD AT LEAST 2 FRAMES TO PLAY"
            return
        }
        celTransformActive = false
        if (currentFrame !in range || currentFrame == range.last) currentFrame = range.first
        playbackTicksRemaining = currentHold
        isPlaying = true
        refreshRenderSnapshot()
    }

    fun stop() {
        isPlaying = false
        playbackTicksRemaining = currentHold
    }

    /** Milliseconds per timing tick at the project frame rate. */
    val frameDurationMs: Long get() = PlaybackOps.frameDurationMs(project.canvas.fps)

    fun advancePlayback() {
        val tick = PlaybackOps.nextTick(
            current = currentFrame,
            range = scene.playbackRange,
            loop = scene.loop,
            ticksRemaining = playbackTicksRemaining,
            holdAt = scene::holdAt,
        )
        currentFrame = tick.frame
        playbackTicksRemaining = tick.ticksRemaining.coerceAtLeast(1)
        revealFrameLayer()
        if (!tick.stillPlaying) isPlaying = false
        refreshRenderSnapshot()
    }

    // --- Playback range, FPS, loop and holds ---------------------------------

    fun setInPointToCurrent() = updateScene {
        it.copy(playbackRange = PlaybackOps.setInPoint(it.playbackRange, currentFrame, it.frameCount))
    }

    fun setOutPointToCurrent() = updateScene {
        it.copy(playbackRange = PlaybackOps.setOutPoint(it.playbackRange, currentFrame, it.frameCount))
    }

    fun clearPlaybackRange() = updateScene {
        it.copy(playbackRange = PlaybackOps.fullRange(it.frameCount))
    }

    fun toggleLoop() = updateScene { it.copy(loop = !it.loop) }

    fun setFps(fps: Int) {
        project = project.copy(
            canvas = project.canvas.copy(fps = PlaybackOps.clampFps(fps)),
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
    }

    fun toggleCircularCanvas() {
        val next = !project.canvas.isCircular
        project = project.copy(
            canvas = project.canvas.copy(isCircular = next),
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
        statusMessage = if (next) "CANVAS · CIRCLE" else "CANVAS · RECTANGLE"
    }

    fun setCurrentHold(hold: Int) {
        updateScene { TimelineOps.setHold(it, currentFrame, hold) }
        playbackTicksRemaining = currentHold
        statusMessage = "HOLD · $currentHold"
    }

    fun adjustCurrentHold(delta: Int) = setCurrentHold(currentHold + delta)

    fun addLayer(name: String = "Layer ${scene.layers.size + 1}") {
        val layer = Layer(name = name)
        updateScene { it.copy(layers = it.layers + layer) }
        activeLayerId = layer.id
    }

    // --- Layer management ----------------------------------------------------

    fun moveLayerUp(id: String) = updateScene { LayerOps.moveUp(it, id) }
    fun moveLayerDown(id: String) = updateScene { LayerOps.moveDown(it, id) }
    fun moveLayerTo(id: String, toIndex: Int) = updateScene { LayerOps.moveTo(it, id, toIndex) }
    fun renameLayer(id: String, name: String) = updateScene { LayerOps.rename(it, id, name) }
    fun toggleLayerVisible(id: String) = updateScene { LayerOps.toggleVisible(it, id) }
    fun toggleLayerLocked(id: String) = updateScene { LayerOps.toggleLocked(it, id) }
    fun setLayerOpacity(id: String, opacity: Float) = updateScene { LayerOps.setOpacity(it, id, opacity) }
    fun setLayerBlendMode(id: String, mode: BlendMode) = updateScene { LayerOps.setBlendMode(it, id, mode) }

    fun duplicateLayer(id: String) {
        val source = scene.layerById(id) ?: return
        val clonedPairs = ArrayList< Pair<Long, Long> >()
        val newCels = source.cels.mapValues { (_, cel) ->
            val dstId = surfaceIds.getAndIncrement()
            clonedPairs.add(cel.surfaceId to dstId)
            Cel(surfaceId = dstId)
        }
        val copy = source.copy(
            id = java.util.UUID.randomUUID().toString(),
            name = "${source.name} Copy",
            cels = newCels,
        )
        val idx = LayerOps.indexOf(scene, id).coerceAtLeast(0)
        updateScene { sc ->
            val mutable = sc.layers.toMutableList()
            mutable.add((idx + 1).coerceAtMost(mutable.size), copy)
            sc.copy(layers = mutable)
        }
        activeLayerId = copy.id
        if (clonedPairs.isNotEmpty()) {
            postEngineWork?.invoke { eng ->
                for ((srcId, dstId) in clonedPairs) {
                    eng.cloneSurface(srcId, dstId)
                }
            }
        }
    }

    fun mergeLayerDown(id: String): Boolean {
        val idx = LayerOps.indexOf(scene, id)
        if (idx <= 0) return false
        val upper = scene.layers[idx]
        val lower = scene.layers[idx - 1]
        val mergeOps = ArrayList<Pair<Long, Long>>()
        var updatedLowerCels = lower.cels
        for ((frame, upperCel) in upper.cels) {
            val lowerCel = updatedLowerCels[frame] ?: Cel(surfaceId = surfaceIds.getAndIncrement()).also {
                updatedLowerCels = updatedLowerCels + (frame to it)
            }
            mergeOps.add(lowerCel.surfaceId to upperCel.surfaceId)
        }
        val updatedLower = lower.copy(cels = updatedLowerCels)
        updateScene { sc ->
            val remaining = sc.layers.toMutableList()
            remaining[idx - 1] = updatedLower
            remaining.removeAt(idx)
            sc.copy(layers = remaining)
        }
        activeLayerId = updatedLower.id
        if (mergeOps.isNotEmpty()) {
            postEngineWork?.invoke { eng ->
                for ((lowerSid, upperSid) in mergeOps) {
                    eng.mergeSurfaceOnto(
                        lowerSurfaceId = lowerSid,
                        upperSurfaceId = upperSid,
                        lowerOpacity = 1f,
                        lowerBlendOrdinal = 0,
                        upperOpacity = upper.opacity,
                        upperBlendOrdinal = upper.blendMode.ordinal,
                    )
                }
            }
        }
        return true
    }

    fun deleteLayer(id: String) {
        val nextActive = LayerOps.activeAfterDelete(scene, id, activeLayerId)
        updateScene { LayerOps.delete(it, id) }
        activeLayerId = nextActive
    }

    fun updateBrush(transform: (Brush) -> Brush) {
        brush = transform(brush)
    }

    // --- Timeline editing ----------------------------------------------------

    var postEngineWork: ((block: (PaintEngine) -> Unit) -> Unit)? = null

    var clipboardCel by mutableStateOf<Cel?>(null)
        private set
    private var clipboardHold = Scene.MIN_HOLD

    val canPaste: Boolean get() = clipboardCel != null
    val hasCelAtCurrentFrame: Boolean get() = activeLayer.cels.containsKey(currentFrame)

    fun hasCelAt(frame: Int): Boolean = activeLayer.cels.containsKey(frame)

    fun moveCel(from: Int, to: Int) {
        if (from == to) return
        if (!activeLayer.cels.containsKey(from)) return
        val dest = to.coerceIn(0, scene.frameCount - 1)
        updateLayer(activeLayerId) { TimelineOps.moveCel(it, from, dest) }
        currentFrame = dest
        playbackTicksRemaining = currentHold
    }

    fun clearCelAtCurrentFrame() {
        updateLayer(activeLayerId) { TimelineOps.clearCel(it, currentFrame) }
    }

    fun copyCel() {
        val cel = TimelineOps.explicitCel(activeLayer, currentFrame)
        clipboardCel = cel
        if (cel != null) clipboardHold = currentHold
    }

    fun cutCel() {
        val cel = TimelineOps.explicitCel(activeLayer, currentFrame) ?: return
        clipboardCel = cel
        clipboardHold = currentHold
        updateLayer(activeLayerId) { TimelineOps.clearCel(it, currentFrame) }
    }

    fun duplicateCelToNextFrame() {
        val src = TimelineOps.explicitCel(activeLayer, currentFrame)
        val sourceHold = currentHold
        val to = currentFrame + 1
        if (to >= scene.frameCount) {
            updateScene { currentScene ->
                val inserted = TimelineOps.insertFrames(currentScene, currentScene.frameCount, to - currentScene.frameCount + 1)
                inserted.copy(playbackRange = PlaybackOps.fullRange(inserted.frameCount))
            }
        }
        updateScene { TimelineOps.setHold(it, to, sourceHold) }
        if (src != null) {
            val newId = surfaceIds.getAndIncrement()
            updateLayer(activeLayerId) { TimelineOps.duplicateCel(it, currentFrame, to, newId) }
            postEngineWork?.invoke { engine -> engine.cloneSurface(src.surfaceId, newId) }
        }
        currentFrame = to
        playbackTicksRemaining = currentHold
    }

    fun pasteCel() {
        val clip = clipboardCel ?: return
        val newId = surfaceIds.getAndIncrement()
        updateLayer(activeLayerId) { TimelineOps.pasteCel(it, currentFrame, clip, newId) }
        updateScene { TimelineOps.setHold(it, currentFrame, clipboardHold) }
        playbackTicksRemaining = currentHold
        postEngineWork?.invoke { engine -> engine.cloneSurface(clip.surfaceId, newId) }
    }

    fun insertFrame() {
        val insertionFrame = (currentFrame + 1).coerceAtMost(scene.frameCount)
        updateScene { currentScene ->
            val inserted = TimelineOps.insertFrames(currentScene, insertionFrame, 1)
            inserted.copy(playbackRange = PlaybackOps.fullRange(inserted.frameCount))
        }
        currentFrame = insertionFrame
        playbackTicksRemaining = currentHold
        isPlaying = false
    }

    fun removeFrame() {
        updateScene { TimelineOps.removeFrames(it, currentFrame, 1) }
        currentFrame = currentFrame.coerceIn(0, scene.frameCount - 1)
        playbackTicksRemaining = currentHold
    }

    fun extendExposure(holdFrames: Int = 1) {
        updateScene { TimelineOps.extendExposure(it, currentFrame, holdFrames) }
        playbackTicksRemaining = currentHold
        statusMessage = "HOLD · $currentHold"
    }

    fun applyAllHolds(hold: Int) {
        updateScene { TimelineOps.setAllHolds(it, hold) }
        playbackTicksRemaining = currentHold
        statusMessage = if (hold == 2) "TIMING · ON TWOS" else "TIMING · ALL HOLD $hold"
    }

    fun reverseScene() {
        updateScene { TimelineOps.reverseFrames(it) }
        currentFrame = (scene.frameCount - 1 - currentFrame).coerceIn(0, scene.frameCount - 1)
        playbackTicksRemaining = currentHold
        statusMessage = "TIMING · REVERSED"
    }

    fun pingPongScene() {
        val before = scene.frameCount
        updateScene { TimelineOps.pingPong(it) }
        playbackTicksRemaining = currentHold
        statusMessage = if (scene.frameCount > before) {
            "TIMING · PING-PONG (${scene.frameCount} FRAMES)"
        } else {
            "TIMING · NEED 3+ FRAMES FOR PING-PONG"
        }
    }

    fun moveFrame(from: Int, to: Int) {
        val n = scene.frameCount
        if (n <= 1) return
        val src = from.coerceIn(0, n - 1)
        val dst = to.coerceIn(0, n - 1)
        if (src == dst) return
        updateScene { TimelineOps.moveFrame(it, src, dst) }
        currentFrame = dst
        playbackTicksRemaining = currentHold
        refreshRenderSnapshot()
    }

    fun updateLayer(id: String, transform: (Layer) -> Layer) {
        updateScene { sc -> sc.copy(layers = sc.layers.map { if (it.id == id) transform(it) else it }) }
    }

    private fun updateScene(transform: (Scene) -> Scene) {
        project = project.copy(
            scenes = project.scenes.map { if (it.id == scene.id) transform(it) else it },
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
        refreshRenderSnapshot()
    }
}
