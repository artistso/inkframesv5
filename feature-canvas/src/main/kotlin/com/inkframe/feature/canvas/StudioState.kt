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
import com.inkframe.core.model.FrameLocalCompositor
import com.inkframe.core.model.Layer
import com.inkframe.core.model.LayerOps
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

    var project by mutableStateOf(newProject())
        private set

    var activeLayerId by mutableStateOf(project.activeScene!!.layers.first().id)
    var currentFrame by mutableStateOf(0)
        private set
    var brush by mutableStateOf<Brush>(DefaultBrushes.ink)
    var color by mutableStateOf(RgbaColor.BLACK)
    var recentColors by mutableStateOf(RecentColors.empty())
        private set
    var showColorPicker by mutableStateOf(false)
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
     * A cel reserved for one in-progress stroke.
     *
     * [rollback] removes a newly created blank cel when the gesture is cancelled before
     * pixels are committed. Existing artwork is never removed.
     */
    data class StrokeTarget(
        val surfaceId: Long,
        val wasCreated: Boolean,
        val rollback: () -> Unit,
    )

    fun prepareActiveCel(): StrokeTarget {
        val sceneId = scene.id
        val layerId = activeLayer.id
        val frame = currentFrame
        val existing = activeLayer.cels[frame]
        if (existing != null) {
            return StrokeTarget(existing.surfaceId, wasCreated = false, rollback = {})
        }
        val surfaceId = ensureActiveCel()
        return StrokeTarget(
            surfaceId = surfaceId,
            wasCreated = true,
            rollback = { discardPreparedCel(sceneId, layerId, frame, surfaceId) },
        )
    }

    fun ensureActiveCel(): Long {
        val layer = activeLayer
        val existing = layer.cels[currentFrame]
        if (existing != null) {
            refreshRenderSnapshot()
            return existing.surfaceId
        }
        val sid = surfaceIds.getAndIncrement()
        updateLayer(layer.id) { it.copy(cels = it.cels + (currentFrame to Cel(surfaceId = sid))) }
        refreshRenderSnapshot()
        return sid
    }

    private fun discardPreparedCel(
        sceneId: String,
        layerId: String,
        frame: Int,
        surfaceId: Long,
    ) {
        var removed = false
        val updatedScenes = project.scenes.map { candidateScene ->
            if (candidateScene.id != sceneId) return@map candidateScene
            candidateScene.copy(
                layers = candidateScene.layers.map { candidateLayer ->
                    val prepared = candidateLayer.cels[frame]
                    if (candidateLayer.id != layerId || prepared?.surfaceId != surfaceId) {
                        candidateLayer
                    } else {
                        removed = true
                        candidateLayer.copy(cels = candidateLayer.cels - frame)
                    }
                },
            )
        }
        if (!removed) return
        project = project.copy(
            scenes = updatedScenes,
            modifiedAtEpochMs = maxOf(System.currentTimeMillis(), project.modifiedAtEpochMs + 1L),
        )
        refreshRenderSnapshot()
    }

    fun buildExportDrawList(frame: Int): List<PaintEngine.LayerDrawSpec> =
        FrameLocalCompositor.exportFrame(FrameLocalCompositor.sourcesOf(scene), frame).map { it.toDrawSpec() }

    fun buildDrawList(): List<PaintEngine.LayerDrawSpec> =
        FrameLocalCompositor.liveFrame(
            layers = FrameLocalCompositor.sourcesOf(scene),
            frameCount = scene.frameCount,
            currentFrame = currentFrame,
            onion = onionSkin,
        ).map { it.toDrawSpec() }

    private fun FrameLocalCompositor.Cel.toDrawSpec() = PaintEngine.LayerDrawSpec(
        surfaceId = surfaceId,
        opacity = opacity,
        blendOrdinal = blendMode.ordinal,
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
        // Cel clipboard entries are engine surface references. Any project replacement may
        // reset or recreate the engine, so retaining them would produce phantom paste cels.
        clipboardCel = null
        clipboardHold = Scene.MIN_HOLD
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
    fun renameLayer(id: String, name: String) = updateScene { LayerOps.rename(it, id, name) }
    fun toggleLayerVisible(id: String) = updateScene { LayerOps.toggleVisible(it, id) }
    fun toggleLayerLocked(id: String) = updateScene { LayerOps.toggleLocked(it, id) }
    fun setLayerOpacity(id: String, opacity: Float) = updateScene { LayerOps.setOpacity(it, id, opacity) }
    fun setLayerBlendMode(id: String, mode: BlendMode) = updateScene { LayerOps.setBlendMode(it, id, mode) }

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
        val src = TimelineOps.explicitCel(activeLayer, currentFrame) ?: return
        val sourceHold = currentHold
        val to = currentFrame + 1
        val newId = surfaceIds.getAndIncrement()
        if (to >= scene.frameCount) {
            updateScene { currentScene ->
                TimelineOps.insertFrames(currentScene, currentScene.frameCount, to - currentScene.frameCount + 1)
            }
        }
        updateScene { TimelineOps.setHold(it, to, sourceHold) }
        updateLayer(activeLayerId) { TimelineOps.duplicateCel(it, currentFrame, to, newId) }
        postEngineWork?.invoke { engine -> engine.cloneSurface(src.surfaceId, newId) }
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

    private companion object {
        fun newProject(): Project {
            val layer = Layer(name = "Layer 1")
            val scene = Scene(name = "Scene 1", frameCount = 24, layers = listOf(layer))
            return Project(
                name = "Untitled",
                canvas = CanvasSpec(widthPx = 1280, heightPx = 720, fps = 24),
                scenes = listOf(scene),
            )
        }
    }
}
