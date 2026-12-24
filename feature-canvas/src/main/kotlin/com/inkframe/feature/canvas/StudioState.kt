package com.inkframe.feature.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.inkframe.core.common.Command
import com.inkframe.core.common.GuideKind
import com.inkframe.core.common.SelectionMask
import com.inkframe.core.common.SymmetryMode
import com.inkframe.core.common.UndoStack
import com.inkframe.core.common.Vec2
import com.inkframe.core.model.AdjustmentMath
import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.ArtworkEditDecision
import com.inkframe.core.model.ArtworkEditPolicy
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
import com.inkframe.engine.gl.CompositeCommand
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

    // Assisted drawing: symmetry copies, QuickShape snap, guide overlays.
    var symmetryMode by mutableStateOf(SymmetryMode.NONE)
    var symmetryRadialCopies by mutableStateOf(8)
    var quickShapeEnabled by mutableStateOf(false)
    var guideKind by mutableStateOf(GuideKind.NONE)

    // Selection: null = whole canvas. Mutated through the selection ops below so
    // Compose recomposes; the mask instance is replaced (not edited) on each op.
    var selectionMask by mutableStateOf<SelectionMask?>(null)
    var selectionToolActive by mutableStateOf(false)
    var selectionShape by mutableStateOf("RECT")
    var wandTolerance by mutableStateOf(32)

    // Flood-fill tuning (toolbar sliders).
    var fillTolerance by mutableStateOf(24)
    var fillGapClosing by mutableStateOf(0)

    // Full canvas→view affine (ax, ay, bx, by) for guides/selection overlays.
    var viewportAx by mutableStateOf(1f)
        private set
    var viewportAy by mutableStateOf(0f)
        private set
    var viewportBx by mutableStateOf(0f)
        private set
    var viewportBy by mutableStateOf(0f)
        private set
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

    fun setViewportMetrics(
        scale: Float,
        rotationRad: Float,
        ax: Float = viewportAx,
        ay: Float = viewportAy,
        bx: Float = viewportBx,
        by: Float = viewportBy,
    ) {
        zoomPercent = (scale * 100f).toInt().coerceAtLeast(1)
        val deg = Math.toDegrees(rotationRad.toDouble()).toFloat()
        val norm = ((deg + 180f) % 360f + 360f) % 360f - 180f
        rotationDegrees = norm
        viewportAx = ax
        viewportAy = ay
        viewportBx = bx
        viewportBy = by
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
        // Fill boundaries come from the reference (ink) layer's cel at this frame.
        val referenceSurfaceId = scene.layers
            .firstOrNull { it.isReference && it.id != layer.id }
            ?.celAt(currentFrame)?.surfaceId ?: -1L
        return CanvasView.StrokeConfig(
            targetSurfaceId = cel.surfaceId,
            brush = brush,
            color = color,
            isLayerLocked = false,
            symmetryMode = symmetryMode,
            symmetryCenter = Vec2(project.canvas.widthPx * 0.5f, project.canvas.heightPx * 0.5f),
            radialCopies = symmetryRadialCopies,
            selectionMask = selectionMask,
            alphaLock = layer.alphaLock,
            quickShape = quickShapeEnabled,
            fillTolerance = fillTolerance,
            fillGapClosing = fillGapClosing,
            fillReferenceSurfaceId = referenceSurfaceId,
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

    fun buildExportDrawList(frame: Int): List<PaintEngine.LayerDrawSpec> {
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in scene.layers) {
            if (!layer.visible) continue
            val cel = layer.celAt(frame) ?: continue
            specs += PaintEngine.LayerDrawSpec(
                cel.surfaceId, layer.opacity, layer.blendMode.ordinal,
                clippingMask = layer.clippingMask,
            )
        }
        return specs
    }

    fun buildDrawList(): List<PaintEngine.LayerDrawSpec> {
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in scene.layers) {
            if (!layer.visible) continue
            if (!isPlaying && layer.id == activeLayerId) {
                val currentSurface = (previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame))?.surfaceId
                val ghosts = OnionSkinPlanner.plan(
                    currentFrame, onionSkin, currentSurface,
                    frameCount = scene.frameCount,
                ) { frame -> layer.cels[frame]?.surfaceId }
                for (g in ghosts) specs += g.toSpec(layer.opacity, layer.blendMode.ordinal)
            }
            val cel = previews[Target(layer.id, currentFrame)]?.cel ?: layer.celAt(currentFrame) ?: continue
            specs += PaintEngine.LayerDrawSpec(
                cel.surfaceId, layer.opacity, layer.blendMode.ordinal,
                clippingMask = layer.clippingMask,
            )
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

    /** Reference (ink) layer: its pixels bound flood fills on other layers. */
    fun setLayerReference(id: String, reference: Boolean) = undoable("Layer Reference") {
        updateScene { LayerOps.setReference(it, id, reference) }
    }

    /** Alpha lock: paint/fill confined to the layer's existing silhouette. */
    fun setLayerAlphaLock(id: String, locked: Boolean) = undoable("Layer Alpha Lock") {
        updateScene { LayerOps.setAlphaLock(it, id, locked) }
    }

    /** Clip-to-below: layer shows only where the layer beneath it has alpha. */
    fun setLayerClippingMask(id: String, clipping: Boolean) = undoable("Layer Clipping Mask") {
        updateScene { LayerOps.setClippingMask(it, id, clipping) }
    }

    // ---- Selection -------------------------------------------------------------

    fun setSelection(mask: SelectionMask?) {
        selectionMask = mask?.takeIf {
            it.width == project.canvas.widthPx && it.height == project.canvas.heightPx
        }
    }

    fun clearSelection() {
        selectionMask = null
    }

    fun selectAll() {
        val m = SelectionMask(project.canvas.widthPx, project.canvas.heightPx)
        m.fillRect(0, 0, m.width, m.height)
        selectionMask = m
    }

    fun invertSelection() {
        val cur = selectionMask ?: return
        selectionMask = cur.copied().also { it.invert() }
    }

    fun featherSelection(radius: Int) {
        val cur = selectionMask ?: return
        selectionMask = cur.copied().also { it.feather(radius) }
    }

    fun expandSelection(radius: Int) {
        val cur = selectionMask ?: return
        selectionMask = cur.copied().also { it.expand(radius) }
    }

    fun contractSelection(radius: Int) {
        val cur = selectionMask ?: return
        selectionMask = cur.copied().also { it.contract(radius) }
    }

    private fun SelectionMask.copied(): SelectionMask =
        SelectionMask(width, height).also { System.arraycopy(alpha, 0, it.alpha, 0, alpha.size) }

    // ---- Adjustments on the active cel ------------------------------------------

    /**
     * Applies a per-pixel ARGB adjustment to the active cel on the GL thread
     * (confined to the selection when one is active). Undoable via the engine
     * history. Returns true when the edit was dispatched.
     */
    fun applyActiveAdjustment(transform: (Int) -> Int, label: String): Boolean {
        if (refuseIfLocked(activeLayer)) return false
        val cel = activeLayer.celAt(currentFrame) ?: run {
            reportProblem("NOTHING TO ADJUST ON THIS FRAME")
            return false
        }
        val eng = engine ?: run {
            reportProblem("CANVAS NOT READY")
            return false
        }
        val poster = postEngineWork ?: run {
            reportProblem("CANVAS NOT READY")
            return false
        }
        val surfaceId = cel.surfaceId
        val mask = selectionMask
        poster { gl -> if (gl === eng) gl.applyAdjustment(surfaceId, transform, label, mask) }
        return true
    }

    fun applyActiveCurves(curves: AdjustmentMath.Curves): Boolean =
        applyActiveAdjustment(curves::applyToArgb, "Curves")

    fun applyActiveLevels(levels: AdjustmentMath.Levels): Boolean =
        applyActiveAdjustment(levels::applyToArgb, "Levels")

    /** Contrast S-curve on the luminance channel (undoable). */
    fun applyActiveSCurve(): Boolean =
        applyActiveAdjustment(
            AdjustmentMath.Curves(
                luminance = AdjustmentMath.ToneCurve(
                    listOf(
                        Vec2(0f, 0f), Vec2(0.25f, 0.18f), Vec2(0.5f, 0.5f),
                        Vec2(0.75f, 0.82f), Vec2(1f, 1f),
                    ),
                ),
            )::applyToArgb,
            "S-Curve",
        )

    /** Gaussian blur on the active cel; [radius] 1..256. */
    fun applyActiveBlur(radius: Int): Boolean {
        if (refuseIfLocked(activeLayer)) return false
        val cel = activeLayer.celAt(currentFrame) ?: run {
            reportProblem("NOTHING TO BLUR ON THIS FRAME")
            return false
        }
        val eng = engine ?: run {
            reportProblem("CANVAS NOT READY")
            return false
        }
        val poster = postEngineWork ?: run {
            reportProblem("CANVAS NOT READY")
            return false
        }
        val surfaceId = cel.surfaceId
        val mask = selectionMask
        val r = radius.coerceIn(1, 256)
        poster { gl -> if (gl === eng) gl.applyBlur(surfaceId, r, "Blur", mask) }
        return true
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
