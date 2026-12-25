package com.inkframe.feature.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.inkframe.core.common.Command
import com.inkframe.core.common.UndoStack
import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.ArtworkEditDecision
import com.inkframe.core.model.ArtworkEditPolicy
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Brush
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.DepthGroup
import com.inkframe.core.model.Layer
import com.inkframe.core.model.LayerOps
import com.inkframe.core.model.MotionRig
import com.inkframe.core.model.MotionTrack
import com.inkframe.core.model.OnionGhost
import com.inkframe.core.model.OnionSkinPlanner
import com.inkframe.core.model.OnionSkinSettings
import com.inkframe.core.model.PlaybackOps
import com.inkframe.core.model.Project
import com.inkframe.core.model.RadialSymmetrySettings
import com.inkframe.core.model.RecentColors
import com.inkframe.core.model.RgbaColor
import com.inkframe.core.model.Scene
import com.inkframe.core.model.TimelineOps
import com.inkframe.engine.gl.CompositeCommand
import com.inkframe.engine.gl.LayerEffectsAndFills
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
    var motionOpen by mutableStateOf(false)
        private set
    var celTransformActive by mutableStateOf(false)
    var stageTransformActive by mutableStateOf(false)
    var eyedropperActive by mutableStateOf(false)
    var fillActive by mutableStateOf(false)
    var showBrushSettings by mutableStateOf(false)
    var showProjectCreator by mutableStateOf(false)
    var zenMode by mutableStateOf(false)
    var depthRailsOpen by mutableStateOf(false)
    var parallaxPreviewEnabled by mutableStateOf(false)
        private set
    var parallaxX by mutableStateOf(0f)
        private set
    var parallaxY by mutableStateOf(0f)
        private set
    var collapsedDepthGroups by mutableStateOf(emptySet<DepthGroup>())
        private set
    var panelBehavior by mutableStateOf(PanelBehaviorPrefs())
    var interfacePrefs by mutableStateOf(InterfacePrefs())
    var showActionsSheet by mutableStateOf(false)
    var showPanelPrefs by mutableStateOf(false)
    var showCommandPalette by mutableStateOf(false)
    var popupPaletteOpen by mutableStateOf(false)
    var popupPaletteAnchorX by mutableStateOf(0f)
        private set
    var popupPaletteAnchorY by mutableStateOf(0f)
        private set
    var layerViewMode by mutableStateOf(LayerViewMode.NORMAL)
        private set
    var mirrorViewEnabled by mutableStateOf(false)
        private set
    var canvasSurroundColor by mutableStateOf(RgbaColor(0.09f, 0.01f, 0.07f, 1f))
    var radialSymmetry by mutableStateOf(RadialSymmetrySettings())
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

    var pendingArtworkConfirm by mutableStateOf<PendingArtworkConfirm?>(null)
        private set

    data class PendingArtworkConfirm(
        val kind: ArtworkEdit,
        val layerId: String,
        val frame: Int,
        val description: String,
        val actionLabel: String,
        val documentToken: Any,
    )

    /** Something the artist asked for did not happen. Shown briefly, unlike [statusMessage]. */
    var problemMessage by mutableStateOf<String?>(null)
        private set

    fun reportProblem(message: String) {
        statusMessage = message
        problemMessage = message
    }

    fun dismissProblem() { problemMessage = null }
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
        /** Set when Undo removes this stroke's new cel before the UI finish callback runs. */
        @Volatile var undone = false
    }
    private val previews = mutableMapOf<Target, Preview>()
    private var document = Any()

    /** Fallback history used in pure JVM unit tests when no GL [PaintEngine] is bound. */
    private val fallbackStructuralHistory = UndoStack()

    /** Dispatches Compose state mutations onto the UI thread when invoked from the GL thread. */
    var postUiWork: ((() -> Unit) -> Unit)? = null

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
            runOnUiThreadOrInline {
                canUndo = e.canUndo
                canRedo = e.canRedo
            }
            onUiInvalidate?.invoke()
        }
    }

    private fun runOnUiThreadOrInline(block: () -> Unit) {
        val dispatcher = postUiWork
        if (dispatcher != null) dispatcher(block) else block()
    }

    private fun recordStructuralCommand(command: Command) {
        val poster = postEngineWork
        if (poster != null) {
            poster { eng -> eng.pushAppliedCommand(command) }
        } else {
            fallbackStructuralHistory.pushAlreadyApplied(command)
            canUndo = fallbackStructuralHistory.canUndo
            canRedo = fallbackStructuralHistory.canRedo
        }
    }

    /** Direct undo helper for unit tests when no [CanvasView] / [PaintEngine] is attached. */
    fun undoStructuralFallback(): Boolean {
        val ok = fallbackStructuralHistory.undo()
        canUndo = fallbackStructuralHistory.canUndo
        canRedo = fallbackStructuralHistory.canRedo
        return ok
    }

    /** Direct redo helper for unit tests when no [CanvasView] / [PaintEngine] is attached. */
    fun redoStructuralFallback(): Boolean {
        val ok = fallbackStructuralHistory.redo()
        canUndo = fallbackStructuralHistory.canUndo
        canRedo = fallbackStructuralHistory.canRedo
        return ok
    }

    /**
     * Stages a wet stroke or fill into the live render snapshot without mutating the document's
     * committed cels yet. If the stroke/fill is cancelled or changes zero pixels, the held
     * exposure from an earlier frame stays intact and no blank cel is leaked.
     */
    internal fun prepareStroke(): CanvasView.StrokeConfig {
        if (isPlaying) stop()
        val layer = activeLayer
        if (layer.locked) return CanvasView.StrokeConfig(-1L, brush, color, isLayerLocked = true)
        val original = layer.cels[currentFrame]
        val target = Target(layer.id, currentFrame)
        val session = document
        val owner = engine
        val generation = owner?.documentGeneration
        val preview = if (original == null) {
            previews.getOrPut(target) {
                Preview(Cel(surfaceId = surfaceIds.getAndIncrement()))
            }
        } else {
            null
        }
        if (preview != null) preview.users++
        val cel = original ?: checkNotNull(preview).cel
        refreshRenderSnapshot()
        var resolved = false
        return CanvasView.StrokeConfig(
            targetSurfaceId = cel.surfaceId,
            brush = brush,
            color = color,
            isLayerLocked = false,
            lassoFillStroke = brush.fillStroke || interfacePrefs.lassoFillEnabled,
            onPixelsCommitted = {
                if (preview != null && !preview.committed) {
                    preview.committed = true
                    owner?.extendLastCommand(placeCelCommand(target.layer, target.frame, cel))
                }
            },
        ) finish@{ changed ->
            if (resolved || document !== session) return@finish false
            resolved = true
            val current = scene.layerById(target.layer)
            val installed = current?.cels?.get(target.frame)
            val accepted = changed && current != null && target.frame in 0 until scene.frameCount &&
                preview?.undone != true &&
                (installed?.surfaceId == cel.surfaceId || (preview != null && installed == null))
            if (preview != null && --preview.users == 0) {
                previews.remove(target)
                if (!accepted && installed == null) {
                    postEngineWork?.invoke { gl ->
                        if (gl === owner && gl.documentGeneration == generation) {
                            gl.releaseSurface(cel.surfaceId)
                        }
                    }
                }
            }
            if (accepted && (installed == null || !current.visible)) {
                // Auto-unhide hidden layers only when real pixels were committed.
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
     * after pen lift includes the completed stroke even if its UI callback is still queued.
     */
    internal fun prepareSave(source: Project): () -> Project {
        if (previews.isEmpty() || source !== project) return { source }
        val pending = previews.toList()
        return {
            val ready = pending.filter { it.second.committed && !it.second.undone }
            if (ready.isEmpty()) {
                source
            } else {
                source.copy(
                    scenes = source.scenes.map { sc ->
                        if (sc !== source.activeScene) {
                            sc
                        } else {
                            sc.copy(
                                layers = sc.layers.map { layer ->
                                    val additions = ready.filter { (target, _) ->
                                        target.layer == layer.id &&
                                            target.frame in 0 until sc.frameCount &&
                                            target.frame !in layer.cels
                                    }.associate { (target, pv) -> target.frame to pv.cel }
                                    if (additions.isEmpty()) layer else layer.copy(visible = true, cels = layer.cels + additions)
                                },
                            )
                        }
                    },
                )
            }
        }
    }

    class PreparedActiveCel internal constructor(
        val surfaceId: Long,
        val wasCreated: Boolean,
        private val rollbackAction: () -> Unit,
    ) {
        private var rolledBack = false

        fun rollback() {
            if (!wasCreated || rolledBack) return
            rolledBack = true
            rollbackAction()
        }
    }

    fun prepareActiveCel(): PreparedActiveCel {
        var layer = activeLayer
        val frame = currentFrame
        // Never allow an artist to draw invisible strokes onto an accidentally hidden layer.
        if (!layer.visible) {
            // Auto-unhide is part of drawing, not a separate undoable visibility edit.
            updateScene { LayerOps.toggleVisible(it, layer.id) }
            layer = activeLayer
        }
        val existing = layer.cels[frame]
        if (existing != null) {
            refreshRenderSnapshot()
            return PreparedActiveCel(existing.surfaceId, wasCreated = false) {}
        }
        val layerId = layer.id
        val sid = previews[Target(layerId, frame)]?.cel?.surfaceId ?: surfaceIds.getAndIncrement()
        updateLayer(layerId) { it.copy(cels = it.cels + (frame to Cel(surfaceId = sid))) }
        refreshRenderSnapshot()
        return PreparedActiveCel(sid, wasCreated = true) {
            updateLayer(layerId) { current ->
                if (current.cels[frame]?.surfaceId == sid) {
                    current.copy(cels = current.cels - frame)
                } else {
                    current
                }
            }
            refreshRenderSnapshot()
        }
    }

    fun ensureActiveCel(): Long = prepareActiveCel().surfaceId

    fun buildExportDrawList(frame: Int): List<PaintEngine.LayerDrawSpec> = motionDrawList(scene, frame)

    private fun motionDrawList(source: Scene, frame: Int): List<PaintEngine.LayerDrawSpec> {
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in source.layers) {
            if (!layer.visible) continue
            val cel = layer.celAt(frame) ?: continue
            specs += PaintEngine.LayerDrawSpec(cel.surfaceId, layer.opacity, layer.blendMode.ordinal,
                motion = MotionRig.uv(source, project.canvas, layer, frame))
        }
        return specs
    }

    fun poseJoint(childId: String, tipX: Float, tipY: Float, x: Float, y: Float, flip: Boolean): Boolean {
        val next = com.inkframe.core.model.JointSolver.pose(scene, project.canvas, childId,
            currentFrame, tipX, tipY, x, y, flip) ?: return false
        if (next != scene) undoable("Two-joint IK") { updateScene { next } }
        return true
    }

    fun showMotion(open: Boolean) {
        motionOpen = open
        stop()
    }

    // Preview only in the render snapshot. Autosave and undo never see intermediate slider positions.
    fun editMotion(layerId: String?, track: MotionTrack, commit: Boolean) {
        val original = scene
        val candidate = if (layerId == null) {
            original.copy(camera = track)
        } else {
            val layer = original.layerById(layerId) ?: return
            if (layer.locked || !MotionRig.canParent(original, layerId, track.parent)) return
            original.copy(layers = original.layers.map { if (it.id == layerId) it.copy(motion = track) else it })
        }
        if (!commit) {
            drawSpecsSnapshot = motionDrawList(candidate, currentFrame)
        } else if (candidate != original) {
            undoable(if (layerId == null) "Camera motion" else "Layer rig") { updateScene { candidate } }
        } else {
            refreshRenderSnapshot()
        }
    }

    fun buildDrawList(): List<PaintEngine.LayerDrawSpec> {
        if (motionOpen || (isPlaying && (scene.camera.keys.isNotEmpty() ||
                scene.layers.any { it.motion.keys.isNotEmpty() }))) {
            return motionDrawList(scene, currentFrame)
        }
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        val useParallax = parallaxPreviewEnabled && (parallaxX != 0f || parallaxY != 0f)
        for (layer in scene.layers) {
            if (!layer.visible) continue
            val isActive = layer.id == activeLayerId
            if (layerViewMode == LayerViewMode.SOLO && !isActive) continue
            val effectiveOpacity = if (layerViewMode == LayerViewMode.TRACE && !isActive) {
                (layer.opacity * TRACE_DIM_FACTOR).coerceIn(0f, 1f)
            } else {
                layer.opacity
            }
            val ox = if (useParallax) parallaxX * MAX_PARALLAX_UV * layer.depthGroup.parallaxFactor else 0f
            val oy = if (useParallax) parallaxY * MAX_PARALLAX_UV * layer.depthGroup.parallaxFactor else 0f
            if (!isPlaying && isActive) {
                val currentSurface = (previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame))?.surfaceId
                val ghosts = OnionSkinPlanner.plan(currentFrame, onionSkin, currentSurface) { frame ->
                    layer.cels[frame]?.surfaceId
                }
                for (g in ghosts) specs += g.toSpec(effectiveOpacity, layer.blendMode.ordinal, ox, oy)
            }
            val cel = previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame) ?: continue
            specs += PaintEngine.LayerDrawSpec(
                surfaceId = cel.surfaceId,
                opacity = effectiveOpacity,
                blendOrdinal = layer.blendMode.ordinal,
                offsetX = ox,
                offsetY = oy,
            )
        }
        return specs
    }

    /**
     * Builds the draw-spec list sampled by the Eyedropper tool. When
     * [InterfacePrefs.eyedropperCurrentLayerOnly] is enabled, samples only the active
     * layer at full opacity with NORMAL blend so underlying layers and onion-skin ghosts
     * never pollute the sampled colour; otherwise samples the composited visible stack
     * (excluding onion-skin ghosts).
     */
    fun buildEyedropperSpecs(): List<PaintEngine.LayerDrawSpec> {
        if (interfacePrefs.eyedropperCurrentLayerOnly) {
            val layer = activeLayer
            val cel = previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame) ?: return emptyList()
            return listOf(PaintEngine.LayerDrawSpec(surfaceId = cel.surfaceId, opacity = 1f, blendOrdinal = 0))
        }
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in scene.layers) {
            if (!layer.visible) continue
            val isActive = layer.id == activeLayerId
            if (layerViewMode == LayerViewMode.SOLO && !isActive) continue
            val cel = previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame) ?: continue
            specs += PaintEngine.LayerDrawSpec(
                surfaceId = cel.surfaceId,
                opacity = layer.opacity,
                blendOrdinal = layer.blendMode.ordinal,
            )
        }
        return specs
    }

    private fun OnionGhost.toSpec(
        layerOpacity: Float,
        blendOrdinal: Int,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
    ) =
        PaintEngine.LayerDrawSpec(
            surfaceId = surfaceId,
            opacity = (opacity * layerOpacity).coerceIn(0f, 1f),
            blendOrdinal = blendOrdinal,
            tintR = tint.r,
            tintG = tint.g,
            tintB = tint.b,
            tintStrength = tintStrength,
            offsetX = offsetX,
            offsetY = offsetY,
        )

    fun setBusy(busy: Boolean) { _isBusy = busy }

    var frameActiveLayerIds: List<String> = emptyList()
        private set

    fun bindFrameActiveLayers(ids: List<String>) {
        frameActiveLayerIds = ids
        revealFrameLayer()
    }

    fun replaceProject(loaded: Project) {
        motionOpen = false
        document = Any()
        previews.clear()
        fallbackStructuralHistory.clear()
        canUndo = false
        canRedo = false
        // Cel clipboard entries are engine surface references. Any project replacement may
        // reset or recreate the engine, so retaining them would produce phantom paste cels.
        clipboardCel = null
        clipboardHold = Scene.MIN_HOLD
        pendingArtworkConfirm = null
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
        if (isPlaying) stop()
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
            reportProblem("ADD AT LEAST 2 FRAMES TO PLAY")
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
        refreshRenderSnapshot()
    }

    /** Advances [ticks] timing ticks at once, so a late frame is skipped instead of delaying the rest. */
    fun advancePlayback(ticks: Int = 1) {
        repeat(ticks) { if (isPlaying || ticks == 1) advanceOneTick() }
        revealFrameLayer()
        refreshRenderSnapshot()
    }

    private fun advanceOneTick() {
        val tick = PlaybackOps.nextTick(
            current = currentFrame,
            range = scene.playbackRange,
            loop = scene.loop,
            ticksRemaining = playbackTicksRemaining,
            holdAt = scene::holdAt,
        )
        currentFrame = tick.frame
        playbackTicksRemaining = tick.ticksRemaining.coerceAtLeast(1)
        if (!tick.stillPlaying) isPlaying = false
    }

    // --- Playback range, FPS, loop and holds ---------------------------------

    fun setInPointToCurrent() = undoable("Set In Point") {
        updateScene {
            it.copy(playbackRange = PlaybackOps.setInPoint(it.playbackRange, currentFrame, it.frameCount))
        }
    }

    fun setOutPointToCurrent() = undoable("Set Out Point") {
        updateScene {
            it.copy(playbackRange = PlaybackOps.setOutPoint(it.playbackRange, currentFrame, it.frameCount))
        }
    }

    fun clearPlaybackRange() = undoable("Clear Playback Range") {
        updateScene {
            it.copy(playbackRange = PlaybackOps.fullRange(it.frameCount))
        }
    }

    fun toggleLoop() = undoable("Toggle Loop") { updateScene { it.copy(loop = !it.loop) } }

    fun setFps(fps: Int) = undoable("Set FPS") {
        project = project.copy(
            canvas = project.canvas.copy(fps = PlaybackOps.clampFps(fps)),
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
    }

    fun toggleCircularCanvas() = undoable("Canvas Shape") {
        val next = !project.canvas.isCircular
        project = project.copy(
            canvas = project.canvas.copy(isCircular = next),
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
        statusMessage = if (next) "CANVAS · CIRCLE" else "CANVAS · RECTANGLE"
    }

    fun setCurrentHold(hold: Int) {
        undoable("Set Hold") { updateScene { TimelineOps.setHold(it, currentFrame, hold) } }
        playbackTicksRemaining = currentHold
        statusMessage = "HOLD · $currentHold"
    }

    fun adjustCurrentHold(delta: Int) = setCurrentHold(currentHold + delta)

    // --- Undoable structure --------------------------------------------------

    /** Everything a structural Undo step restores, including canvas and layer settings. */
    private data class DocumentState(
        val scene: Scene,
        val fps: Int,
        val circular: Boolean,
        val activeLayerId: String,
        val currentFrame: Int,
    )

    private fun captureScene() = DocumentState(
        scene = scene,
        fps = project.canvas.fps,
        circular = project.canvas.isCircular,
        activeLayerId = activeLayerId,
        currentFrame = currentFrame,
    )

    private fun restoreScene(target: DocumentState) {
        project = project.copy(
            canvas = project.canvas.copy(fps = target.fps, isCircular = target.circular),
            scenes = project.scenes.map { if (it.id == scene.id) target.scene else it },
            modifiedAtEpochMs = System.currentTimeMillis(),
        )
        activeLayerId = target.activeLayerId
        currentFrame = target.currentFrame.coerceIn(0, scene.frameCount - 1)
        playbackTicksRemaining = currentHold
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
    }

    /**
     * Swaps the live scene with the remembered one on every undo and redo. Remembering the live
     * scene at that moment, not at the time of the edit, keeps cels that later strokes placed,
     * so redoing "add layer, draw" brings the drawing back too.
     */
    private fun sceneSwapCommand(name: String, before: DocumentState): Command {
        val session = document
        return object : Command {
            private var other = before
            override val label: String = name
            override fun apply() = swap()
            override fun revert() = swap()

            private fun swap() = runOnUiThreadOrInline {
                if (document === session) {
                    val live = captureScene()
                    restoreScene(other)
                    other = live
                }
            }
        }
    }

    /** Runs a synchronous scene edit and records it as one Undo step if it changed anything. */
    private inline fun undoable(name: String, edit: () -> Unit) {
        if (isPlaying) stop()
        val before = captureScene()
        edit()
        // The edit may move the playhead or selection after its last scene update.
        refreshRenderSnapshot()
        if (captureScene() != before) {
            recordStructuralCommand(sceneSwapCommand(name, before))
        }
    }

    private var opacityGestureBefore: DocumentState? = null

    fun beginLayerOpacityGesture() {
        if (opacityGestureBefore == null) opacityGestureBefore = captureScene()
    }

    fun endLayerOpacityGesture() {
        val before = opacityGestureBefore ?: return
        opacityGestureBefore = null
        refreshRenderSnapshot()
        if (captureScene() != before) {
            recordStructuralCommand(sceneSwapCommand("Layer Opacity", before))
        }
    }

    /** The timeline half of a stroke that had to create its own cel. */
    internal fun placeCelCommand(layerId: String, frame: Int, cel: Cel): Command {
        val session = document
        fun previewForCel(): Preview? =
            previews[Target(layerId, frame)]?.takeIf { it.cel.surfaceId == cel.surfaceId }
        fun edit(transform: (Layer) -> Layer) = runOnUiThreadOrInline {
            if (document === session) {
                updateLayer(layerId, transform)
                onUiInvalidate?.invoke()
            }
        }
        return object : Command {
            override val label: String = "Place Cel"
            override fun apply() = edit { layer ->
                previewForCel()?.undone = false
                if (frame in layer.cels) layer else layer.copy(cels = layer.cels + (frame to cel))
            }

            // Removing the cel, not just its pixels, lets an earlier held drawing show again.
            // Undo can arrive after the GL commit and before finish() installs the cel, so the
            // preview is marked even when the layer does not hold that cel yet.
            override fun revert() = edit { layer ->
                previewForCel()?.undone = true
                if (layer.cels[frame]?.surfaceId == cel.surfaceId) layer.copy(cels = layer.cels - frame) else layer
            }
        }
    }

    private fun refuseIfLocked(vararg layers: Layer): Boolean {
        val locked = layers.firstOrNull { it.locked } ?: return false
        reportProblem("${locked.name.uppercase()} IS LOCKED")
        return true
    }

    fun artworkEditDecision(kind: ArtworkEdit, layerId: String = activeLayerId): ArtworkEditDecision =
        ArtworkEditPolicy.decide(kind, scene, layerId, currentFrame, canPaste)

    /**
     * Asks before a destructive edit. Ready actions run immediately. Confirm actions wait
     * for [confirmArtworkEdit]. The document, layer and frame are rechecked on confirm.
     */
    fun requestArtworkEdit(kind: ArtworkEdit, layerId: String = activeLayerId): Boolean {
        return when (val decision = artworkEditDecision(kind, layerId)) {
            ArtworkEditDecision.Ready -> performArtworkEdit(kind, layerId)
            is ArtworkEditDecision.Blocked -> {
                reportProblem(decision.reason.uppercase())
                false
            }
            is ArtworkEditDecision.Confirm -> {
                pendingArtworkConfirm = PendingArtworkConfirm(
                    kind = kind,
                    layerId = layerId,
                    frame = currentFrame,
                    description = decision.description,
                    actionLabel = decision.actionLabel,
                    documentToken = document,
                )
                false
            }
        }
    }

    fun confirmArtworkEdit(): Boolean {
        val pending = pendingArtworkConfirm ?: return false
        pendingArtworkConfirm = null
        if (document !== pending.documentToken ||
            currentFrame != pending.frame ||
            scene.layerById(pending.layerId) == null
        ) {
            reportProblem("THE DOCUMENT CHANGED · CONFIRM AGAIN")
            return false
        }
        return when (val decision = artworkEditDecision(pending.kind, pending.layerId)) {
            ArtworkEditDecision.Ready, is ArtworkEditDecision.Confirm ->
                performArtworkEdit(pending.kind, pending.layerId)
            is ArtworkEditDecision.Blocked -> {
                reportProblem(decision.reason.uppercase())
                false
            }
        }
    }

    fun cancelArtworkEdit() {
        pendingArtworkConfirm = null
    }

    private fun performArtworkEdit(kind: ArtworkEdit, layerId: String): Boolean = when (kind) {
        ArtworkEdit.CLEAR_CEL -> {
            clearCelAtCurrentFrame()
            true
        }
        ArtworkEdit.CUT_CEL -> {
            cutCel()
            true
        }
        ArtworkEdit.DELETE_FRAME -> {
            removeFrame()
            scene.frameCount >= 1
        }
        ArtworkEdit.DELETE_LAYER -> {
            val before = scene.layers.size
            deleteLayer(layerId)
            scene.layers.size < before
        }
        ArtworkEdit.MERGE_LAYER -> mergeLayerDown(layerId)
        ArtworkEdit.DUPLICATE_CEL -> {
            duplicateCelToNextFrame()
            true
        }
        ArtworkEdit.PASTE_CEL -> {
            pasteCel()
            canPaste
        }
    }

    fun addLayer(name: String = "Layer ${scene.layers.size + 1}") = undoable("Add Layer") {
        val layer = Layer(name = name)
        updateScene { it.copy(layers = it.layers + layer) }
        activeLayerId = layer.id
    }

    // --- Layer management ----------------------------------------------------

    fun moveLayerUp(id: String) = undoable("Move Layer") { updateScene { LayerOps.moveUp(it, id) } }
    fun moveLayerDown(id: String) = undoable("Move Layer") { updateScene { LayerOps.moveDown(it, id) } }
    fun moveLayerTo(id: String, toIndex: Int) =
        undoable("Reorder Layer") { updateScene { LayerOps.moveTo(it, id, toIndex) } }

    fun renameLayer(id: String, name: String) = undoable("Rename Layer") {
        updateScene { LayerOps.rename(it, id, name) }
    }
    fun toggleLayerVisible(id: String) = undoable("Layer Visibility") {
        updateScene { LayerOps.toggleVisible(it, id) }
    }
    fun toggleLayerLocked(id: String) = undoable("Layer Lock") {
        updateScene { LayerOps.toggleLocked(it, id) }
    }
    fun setLayerOpacity(id: String, opacity: Float) {
        if (opacityGestureBefore != null) {
            updateScene { LayerOps.setOpacity(it, id, opacity) }
        } else {
            undoable("Layer Opacity") { updateScene { LayerOps.setOpacity(it, id, opacity) } }
        }
    }
    fun setLayerBlendMode(id: String, mode: BlendMode) = undoable("Layer Blend") {
        updateScene { LayerOps.setBlendMode(it, id, mode) }
    }

    fun duplicateLayer(id: String) {
        val source = scene.layerById(id) ?: return
        val before = captureScene()
        val clonedPairs = ArrayList<Pair<Long, Long>>()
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
        refreshRenderSnapshot()
        val structureCmd = sceneSwapCommand("Duplicate Layer", before)
        val poster = postEngineWork
        if (poster != null) {
            poster { eng ->
                for ((srcId, dstId) in clonedPairs) {
                    eng.cloneSurface(srcId, dstId)
                }
                eng.pushAppliedCommand(structureCmd)
            }
        } else {
            recordStructuralCommand(structureCmd)
        }
    }

    fun mergeLayerDown(id: String): Boolean {
        val idx = LayerOps.indexOf(scene, id)
        if (idx <= 0) return false
        val upper = scene.layers[idx]
        val lower = scene.layers[idx - 1]
        if (refuseIfLocked(upper, lower)) return false
        if (upper.motion != MotionTrack() || lower.motion != MotionTrack() ||
            scene.layers.any { it.motion.parent == upper.id || it.motion.parent == lower.id } ||
            (upper.depthGroup != lower.depthGroup && scene.camera.keys.any { it.depth > 0f })) {
            reportProblem("CLEAR LAYER MOTION AND MATCH DEPTH BEFORE MERGING")
            return false
        }
        val before = captureScene()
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
        refreshRenderSnapshot()
        val structureCmd = sceneSwapCommand("Merge Layer", before)
        val poster = postEngineWork
        if (poster != null) {
            poster { eng ->
                val subCommands = ArrayList<Command>(mergeOps.size + 1)
                for ((lowerSid, upperSid) in mergeOps) {
                    val pixelCmd = eng.mergeSurfaceCommand(
                        lowerSurfaceId = lowerSid,
                        upperSurfaceId = upperSid,
                        lowerOpacity = 1f,
                        lowerBlendOrdinal = 0,
                        upperOpacity = upper.opacity,
                        upperBlendOrdinal = upper.blendMode.ordinal,
                    )
                    if (pixelCmd != null) subCommands.add(pixelCmd)
                }
                subCommands.add(structureCmd)
                eng.pushAppliedCommand(CompositeCommand(subCommands, label = "Merge Layer"))
            }
        } else {
            recordStructuralCommand(structureCmd)
        }
        return true
    }

    fun deleteLayer(id: String) {
        val layer = scene.layerById(id) ?: return
        if (scene.layers.size <= 1 || refuseIfLocked(layer)) return
        // GPU surfaces of the deleted layer are kept alive so Undo restores artwork immediately.
        undoable("Delete Layer") {
            val nextActive = LayerOps.activeAfterDelete(scene, id, activeLayerId)
            updateScene { LayerOps.delete(it, id) }
            activeLayerId = nextActive
        }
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
        if (from == to || !activeLayer.cels.containsKey(from) || refuseIfLocked(activeLayer)) return
        val dest = to.coerceIn(0, scene.frameCount - 1)
        undoable("Move Cel") {
            updateLayer(activeLayerId) { TimelineOps.moveCel(it, from, dest) }
            currentFrame = dest
            playbackTicksRemaining = currentHold
        }
    }

    fun clearCelAtCurrentFrame() {
        if (refuseIfLocked(activeLayer)) return
        undoable("Clear Cel") { updateLayer(activeLayerId) { TimelineOps.clearCel(it, currentFrame) } }
    }

    fun copyCel() {
        copyToClipboard(TimelineOps.explicitCel(activeLayer, currentFrame))
    }

    fun cutCel() {
        val cel = TimelineOps.explicitCel(activeLayer, currentFrame) ?: return
        if (refuseIfLocked(activeLayer)) return
        copyToClipboard(cel)
        undoable("Cut Cel") { updateLayer(activeLayerId) { TimelineOps.clearCel(it, currentFrame) } }
    }

    /**
     * The clipboard owns a private copy of the pixels. Sharing the live surface would paste
     * whatever was drawn after the copy, instead of what the artist copied.
     */
    private fun copyToClipboard(cel: Cel?) {
        val previous = clipboardCel
        if (cel == null) {
            clipboardCel = null
        } else {
            val copyId = surfaceIds.getAndIncrement()
            postEngineWork?.invoke { engine -> engine.cloneSurface(cel.surfaceId, copyId) }
            clipboardCel = Cel(surfaceId = copyId, transform = cel.transform)
            clipboardHold = currentHold
        }
        if (previous != null) postEngineWork?.invoke { engine -> engine.releaseSurface(previous.surfaceId) }
    }

    fun duplicateCelToNextFrame() {
        val src = TimelineOps.explicitCel(activeLayer, currentFrame)
        if (src != null && refuseIfLocked(activeLayer)) return
        val sourceHold = currentHold
        val to = currentFrame + 1
        undoable("Duplicate Frame") {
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
    }

    fun pasteCel() {
        val clip = clipboardCel ?: return
        if (refuseIfLocked(activeLayer)) return
        val newId = surfaceIds.getAndIncrement()
        undoable("Paste Cel") {
            updateLayer(activeLayerId) { TimelineOps.pasteCel(it, currentFrame, clip, newId) }
            updateScene { TimelineOps.setHold(it, currentFrame, clipboardHold) }
            playbackTicksRemaining = currentHold
        }
        postEngineWork?.invoke { engine -> engine.cloneSurface(clip.surfaceId, newId) }
    }

    fun insertFrame() = undoable("Insert Frame") {
        val insertionFrame = (currentFrame + 1).coerceAtMost(scene.frameCount)
        updateScene { currentScene ->
            val inserted = TimelineOps.insertFrames(currentScene, insertionFrame, 1)
            inserted.copy(playbackRange = PlaybackOps.fullRange(inserted.frameCount))
        }
        currentFrame = insertionFrame
        playbackTicksRemaining = currentHold
        isPlaying = false
    }

    private data class TweenSynthesisJob(val fromId: Long?, val toId: Long?, val dstId: Long)

    /**
     * Tweening / In-between: inserts a new frame between [currentFrame] and the next frame
     * (wrapping to frame 0 when on the final frame of a multi-frame scene), sliding and fading
     * each unlocked visible layer's drawings into the new frame. Selects the newly created
     * in-between frame so tapping again subdivides further for smoother motion.
     */
    fun insertInBetweenFrame(): Boolean {
        if (scene.frameCount < 2) {
            reportProblem("ADD AT LEAST 2 FRAMES BEFORE CREATING AN IN-BETWEEN")
            return false
        }
        val fromIdx = currentFrame.coerceIn(0, scene.frameCount - 1)
        val nextIdx = if (fromIdx + 1 < scene.frameCount) fromIdx + 1 else 0
        val insertAt = (fromIdx + 1).coerceAtMost(scene.frameCount)
        val jobs = ArrayList<TweenSynthesisJob>()

        undoable("In-Between Frame") {
            isPlaying = false
            // Snapshot resolved cels at fromIdx and nextIdx BEFORE shifting frame indices.
            val perLayerSources = scene.layers.associate { layer ->
                layer.id to (layer.celAt(fromIdx) to layer.celAt(nextIdx))
            }
            updateScene { currentScene ->
                var inserted = TimelineOps.insertFrames(currentScene, insertAt, 1)
                inserted = inserted.copy(playbackRange = PlaybackOps.fullRange(inserted.frameCount))
                val updatedLayers = inserted.layers.map { layer ->
                    if (layer.locked || !layer.visible) return@map layer
                    val (celA, celB) = perLayerSources[layer.id] ?: (null to null)
                    if (celA == null && celB == null) return@map layer
                    val dstId = surfaceIds.getAndIncrement()
                    jobs += TweenSynthesisJob(celA?.surfaceId, celB?.surfaceId, dstId)
                    TimelineOps.setCel(layer, insertAt, Cel(surfaceId = dstId))
                }
                inserted.copy(layers = updatedLayers)
            }
            currentFrame = insertAt
            playbackTicksRemaining = currentHold
            statusMessage = "In-between frame ${insertAt + 1}/${scene.frameCount} (tap again for more)"
        }

        if (jobs.isNotEmpty()) {
            postEngineWork?.invoke { eng ->
                for (job in jobs) {
                    eng.synthesizeTweenSurface(job.fromId, job.toId, job.dstId, t = 0.5f)
                }
            }
        }
        return true
    }

    fun removeFrame() {
        if (scene.frameCount <= 1) return
        val protected = scene.layers.firstOrNull { it.locked && it.cels.containsKey(currentFrame) }
        if (protected != null) {
            reportProblem("UNLOCK ${protected.name.uppercase()} BEFORE DELETING THIS FRAME")
            return
        }
        undoable("Remove Frame") {
            updateScene { TimelineOps.removeFrames(it, currentFrame, 1) }
            currentFrame = currentFrame.coerceIn(0, scene.frameCount - 1)
            playbackTicksRemaining = currentHold
        }
    }

    fun extendExposure(holdFrames: Int = 1) {
        undoable("Extend Hold") { updateScene { TimelineOps.extendExposure(it, currentFrame, holdFrames) } }
        playbackTicksRemaining = currentHold
        statusMessage = "HOLD · $currentHold"
    }

    fun applyAllHolds(hold: Int) {
        undoable("Set All Holds") { updateScene { TimelineOps.setAllHolds(it, hold) } }
        playbackTicksRemaining = currentHold
        statusMessage = if (hold == 2) "TIMING · ON TWOS" else "TIMING · ALL HOLD $hold"
    }

    fun reverseScene() {
        undoable("Reverse Frames") {
            updateScene { TimelineOps.reverseFrames(it) }
            currentFrame = (scene.frameCount - 1 - currentFrame).coerceIn(0, scene.frameCount - 1)
        }
        playbackTicksRemaining = currentHold
        statusMessage = "TIMING · REVERSED"
    }

    fun pingPongScene() {
        val before = scene.frameCount
        undoable("Ping-Pong") { updateScene { TimelineOps.pingPong(it) } }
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
        undoable("Move Frame") {
            updateScene { TimelineOps.moveFrame(it, src, dst) }
            currentFrame = dst
            playbackTicksRemaining = currentHold
        }
    }

    val isDepthSeparated: Boolean
        get() = LayerOps.isDepthSeparated(scene)

    fun setLayerDepthGroup(id: String, group: DepthGroup) = undoable("Layer Depth Rail") {
        updateScene { LayerOps.setDepthGroup(it, id, group) }
    }

    fun autoSeparateDepthRails() {
        depthRailsOpen = true
        collapsedDepthGroups = emptySet()
        undoable("Auto-Separate Depth Rails") {
            updateScene { LayerOps.autoSeparateDepthGroups(it) }
        }
        statusMessage = "Separated layers into FG / MG / BG rails"
    }

    fun autoCollapseDepthRails() {
        parallaxPreviewEnabled = false
        parallaxX = 0f
        parallaxY = 0f
        collapsedDepthGroups = emptySet()
        undoable("Collapse Depth Rails") {
            updateScene { LayerOps.collapseDepthGroups(it) }
        }
        statusMessage = "Collapsed layers to Middle ground"
    }

    fun toggleParallaxPreview() {
        parallaxPreviewEnabled = !parallaxPreviewEnabled
        if (!parallaxPreviewEnabled) {
            parallaxX = 0f
            parallaxY = 0f
        }
        refreshRenderSnapshot()
    }

    fun setParallaxOffset(x: Float, y: Float) {
        val nx = x.coerceIn(-1f, 1f)
        val ny = y.coerceIn(-1f, 1f)
        if (nx == parallaxX && ny == parallaxY) return
        parallaxX = nx
        parallaxY = ny
        if (!parallaxPreviewEnabled) parallaxPreviewEnabled = true
        refreshRenderSnapshot()
    }

    fun resetParallaxOffset() {
        parallaxX = 0f
        parallaxY = 0f
        refreshRenderSnapshot()
    }

    fun toggleDepthGroupCollapsed(group: DepthGroup) {
        collapsedDepthGroups = if (group in collapsedDepthGroups) {
            collapsedDepthGroups - group
        } else {
            collapsedDepthGroups + group
        }
    }

    fun openPopupPalette(anchorXPx: Float, anchorYPx: Float) {
        popupPaletteAnchorX = anchorXPx
        popupPaletteAnchorY = anchorYPx
        popupPaletteOpen = true
    }

    fun closePopupPalette() {
        popupPaletteOpen = false
    }

    fun triggerPenButton(anchorXPx: Float, anchorYPx: Float, onUndo: () -> Unit = {}) {
        when (panelBehavior.penButtonAction) {
            PenButtonAction.POPUP_PALETTE -> openPopupPalette(anchorXPx, anchorYPx)
            PenButtonAction.EYEDROPPER -> {
                fillActive = false
                eyedropperActive = !eyedropperActive
            }
            PenButtonAction.UNDO -> onUndo()
            PenButtonAction.NONE -> Unit
        }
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

    fun toggleSoloLayerView() {
        layerViewMode = if (layerViewMode == LayerViewMode.SOLO) LayerViewMode.NORMAL else LayerViewMode.SOLO
        refreshRenderSnapshot()
    }

    fun toggleTraceLayerView() {
        layerViewMode = if (layerViewMode == LayerViewMode.TRACE) LayerViewMode.NORMAL else LayerViewMode.TRACE
        refreshRenderSnapshot()
    }

    fun toggleMirrorView() {
        mirrorViewEnabled = !mirrorViewEnabled
    }

    fun toggleLassoFill() {
        interfacePrefs = interfacePrefs.copy(lassoFillEnabled = !interfacePrefs.lassoFillEnabled)
        statusMessage = if (interfacePrefs.lassoFillEnabled) "Lasso fill on (Alt+F)" else "Lasso fill off"
    }

    /**
     * Runs an undoable full-layer pixel operation on the active layer's cel at [currentFrame].
     * When [createCelIfMissing] is true (e.g. Grid or Paper fill), an empty cel is placed and
     * grouped into the same single Undo step.
     */
    private fun applyActiveLayerEffect(
        label: String,
        createCelIfMissing: Boolean,
        op: (argb: IntArray, width: Int, height: Int) -> Boolean,
    ): Boolean {
        if (isPlaying) stop()
        val layer = activeLayer
        if (refuseIfLocked(layer)) return false
        val existing = layer.cels[currentFrame]
        if (existing == null && !createCelIfMissing) {
            reportProblem("NO PAINT ON ACTIVE CEL")
            return false
        }
        val before = if (existing == null) captureScene() else null
        val targetCel = existing ?: Cel(surfaceId = surfaceIds.getAndIncrement()).also { created ->
            updateLayer(layer.id) { it.copy(cels = it.cels + (currentFrame to created)) }
        }
        val structureCmd = before?.let { sceneSwapCommand(label, it) }
        val poster = postEngineWork
        if (poster != null) {
            poster { eng ->
                val changed = eng.applyLayerPixelOp(targetCel.surfaceId, label, op)
                if (changed && structureCmd != null) {
                    eng.extendLastCommand(structureCmd)
                }
                runOnUiThreadOrInline {
                    if (changed) {
                        statusMessage = label
                        markArtworkModified()
                    }
                    onUiInvalidate?.invoke()
                }
            }
        } else {
            if (structureCmd != null) recordStructuralCommand(structureCmd)
            statusMessage = label
        }
        return true
    }

    fun fillActiveLayerGrid(spacingPx: Int = 48): Boolean {
        val strokeColor = color
        return applyActiveLayerEffect("Grid Fill", createCelIfMissing = true) { argb, w, h ->
            LayerEffectsAndFills.fillGrid(argb, w, h, strokeColor, spacingPx = spacingPx)
        }
    }

    fun fillActiveLayerPaper(): Boolean {
        val warmPaper = RgbaColor(0.96f, 0.94f, 0.89f, 1f)
        return applyActiveLayerEffect("Paper Fill", createCelIfMissing = true) { argb, w, h ->
            LayerEffectsAndFills.fillPaperBehind(argb, w, h, warmPaper)
        }
    }

    fun extractActiveLayerScannedLines(): Boolean =
        applyActiveLayerEffect("Extract Scanned Lines", createCelIfMissing = false) { argb, w, h ->
            LayerEffectsAndFills.extractScannedLines(argb, w, h)
        }

    fun outlineActiveLayer(radiusPx: Int = 3): Boolean {
        val strokeColor = color
        return applyActiveLayerEffect("Outline Effect", createCelIfMissing = false) { argb, w, h ->
            LayerEffectsAndFills.applyOutline(argb, w, h, strokeColor, radiusPx = radiusPx)
        }
    }

    fun posterizeActiveLayerFlatSteps(steps: Int = 4): Boolean =
        applyActiveLayerEffect("Flat Steps ($steps)", createCelIfMissing = false) { argb, w, h ->
            LayerEffectsAndFills.applyFlatSteps(argb, w, h, steps = steps)
        }

    companion object {
        /** Max screen-only UV shift at parallaxX/Y = ±1 before per-group parallaxFactor. */
        const val MAX_PARALLAX_UV = 0.10f
        /** Opacity multiplier applied to non-active layers when Trace view is enabled. */
        const val TRACE_DIM_FACTOR = 0.25f
    }
}

/** Screen-only layer view mode; never modifies saved artwork or export output. */
enum class LayerViewMode { NORMAL, SOLO, TRACE }
