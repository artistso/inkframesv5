package com.inkframe.feature.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.ArtworkEditDecision
import com.inkframe.core.model.ArtworkEditPolicy
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Brush
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.DocumentEditHistory
import com.inkframe.core.model.GhostTrail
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
    var ghostTrail by mutableStateOf(GhostTrail())
        private set

    fun updateGhostTrail(transform: (GhostTrail) -> GhostTrail) {
        val next = transform(ghostTrail)
        if (next == ghostTrail) return
        ghostTrail = next
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
    }

    fun restoreColors(active: RgbaColor, recent: List<RgbaColor>) {
        color = active
        recentColors = RecentColors.of(recent)
    }

    var showOnionSettings by mutableStateOf(false)
    var isPlaying by mutableStateOf(false)
        private set
    private var playbackTicksRemaining = 1
    var showChecker by mutableStateOf(false)

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private data class EditSnapshot(
        val project: Project,
        val frame: Int,
        val layerId: String,
        val frameLayerIds: List<String>,
    )

    private var documentHistory = DocumentEditHistory<EditSnapshot>(capacity = 48)
    var editHistory by mutableStateOf(DocumentEditHistory.Summary())
        private set
    private var editDepth = 0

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
        // A real pixel change starts a new editing branch. Do not allow a stale
        // structural redo to hide a drawing the artist just made or revised.
        if (documentHistory.discardRedo()) publishEditHistory()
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
        canUndo = e.canUndo
        canRedo = e.canRedo
        e.onHistoryChanged = {
            canUndo = e.canUndo
            canRedo = e.canRedo
            onUiInvalidate?.invoke()
        }
    }

    val activeLayerEditable: Boolean get() = activeLayer.visible && !activeLayer.locked

    private fun allowActiveLayerEdit(): Boolean {
        if (activeLayerEditable) return true
        statusMessage = if (activeLayer.locked) "LAYER LOCKED · UNLOCK TO EDIT" else "LAYER HIDDEN · SHOW TO EDIT"
        return false
    }

    /**
     * The first finger can draw before a second finger turns the stream into a pinch.
     * Until release, show a new surface only to the live renderer. Autosave, export,
     * held exposures and document Undo/Redo must still see the original document.
     */
    internal fun prepareStroke(fingerDrawing: Boolean): CanvasView.StrokeConfig? {
        if (!fingerDrawing || activeLayer.cels.containsKey(currentFrame)) {
            val id = ensureActiveCel() ?: return null
            return CanvasView.StrokeConfig(id, brush, color)
        }
        if (!allowActiveLayerEdit()) return null
        stop()
        val source = project
        val layer = activeLayer.id
        val frame = currentFrame
        val cel = Cel(surfaceId = surfaceIds.getAndIncrement())
        drawSpecsSnapshot = buildDrawList(cel)
        return CanvasView.StrokeConfig(cel.surfaceId, brush, color) { keep ->
            if (keep && project === source && currentFrame == frame && activeLayer.id == layer) {
                updateLayer(layer, "Create drawing cel") { it.copy(cels = it.cels + (frame to cel)) }
                true
            } else {
                refreshRenderSnapshot()
                false
            }
        }
    }

    internal fun editableDrawing(): Long? {
        if (!allowActiveLayerEdit()) return null
        stop()
        val id = activeLayer.cels[currentFrame]?.surfaceId
        if (id == null) statusMessage = "Select an authored cel or paste a drawing here first."
        return id
    }

    fun ensureActiveCel(): Long? {
        // Do not allocate hidden or locked cels, even for eraser and fill gestures.
        if (!allowActiveLayerEdit()) return null
        // Drawing always targets a stable, paused frame, even during preview.
        stop()
        val layer = activeLayer
        val existing = layer.cels[currentFrame]
        if (existing != null) {
            refreshRenderSnapshot()
            return existing.surfaceId
        }
        val sid = surfaceIds.getAndIncrement()
        updateLayer(layer.id, "Create drawing cel") { it.copy(cels = it.cels + (currentFrame to Cel(surfaceId = sid))) }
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

    fun buildDrawList(): List<PaintEngine.LayerDrawSpec> = buildDrawList(null)

    private fun buildDrawList(preview: Cel?): List<PaintEngine.LayerDrawSpec> {
        val specs = ArrayList<PaintEngine.LayerDrawSpec>()
        for (layer in scene.layers) {
            if (!layer.visible) continue
            val cel = if (preview != null && layer.id == activeLayerId) preview else layer.celAt(currentFrame)
            if (layer.id == activeLayerId || onionSkin.allVisibleLayers) {
                // Trail owns the past while active. Future onion ghosts remain editing-only.
                val trail = ghostTrail.enabled && (!isPlaying || ghostTrail.duringPlayback)
                val past = if (trail) {
                    val range = if (isPlaying) scene.playbackRange else 0 until scene.frameCount
                    ghostTrail.plan(layer, currentFrame, cel?.surfaceId, range, isPlaying && scene.loop)
                } else emptyList()
                for (g in past) specs += g.toSpec(layer.opacity, layer.blendMode.ordinal)
                if (!isPlaying && onionSkin.enabled) {
                    val skin = if (trail) onionSkin.copy(framesBefore = 0) else onionSkin
                    val ghosts = OnionSkinPlanner.plan(currentFrame, skin, cel?.surfaceId) { frame ->
                        layer.cels[frame]?.surfaceId
                    }
                    for (g in ghosts) {
                        if (past.none { it.surfaceId == g.surfaceId }) specs += g.toSpec(layer.opacity, layer.blendMode.ordinal)
                    }
                }
            }
            if (cel == null) continue
            specs += PaintEngine.LayerDrawSpec(cel.surfaceId, layer.opacity, layer.blendMode.ordinal)
        }
        return specs
    }

    fun updateOnionSkin(transform: (OnionSkinSettings) -> OnionSkinSettings) {
        val next = transform(onionSkin)
        if (next == onionSkin) return
        onionSkin = next
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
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
        frameActiveLayerIds = if (ids.isEmpty()) emptyList() else List(scene.frameCount) { ids.getOrNull(it).orEmpty() }
        revealFrameLayer()
    }

    /** Publish the editor side only after GL has validated every image and closed the input. */
    internal fun publishArchive(loaded: Project, layers: List<String>?) {
        val history = documentHistory
        val nextId = surfaceIds.get()
        val held = clipboardHold
        val ticks = playbackTicksRemaining
        val frameLayers = frameActiveLayerIds
        val specs = drawSpecsSnapshot
        val background = backgroundColorSnapshot
        try {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                documentHistory = DocumentEditHistory(capacity = 48)
                replaceProject(loaded)
                if (layers != null) bindFrameActiveLayers(layers)
                refreshRenderSnapshot()
                canUndo = false
                canRedo = false
            }
        } catch (failure: Throwable) {
            // Non-Compose fields need explicit rollback alongside the discarded snapshot.
            documentHistory = history
            surfaceIds.set(nextId)
            clipboardHold = held
            playbackTicksRemaining = ticks
            frameActiveLayerIds = frameLayers
            drawSpecsSnapshot = specs
            backgroundColorSnapshot = background
            throw failure
        }
    }

    fun replaceProject(loaded: Project) {
        // Engine-backed surface handles belong only to this project session.
        documentHistory.clear()
        publishEditHistory()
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
        isPlaying = false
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
            statusMessage = if (scene.frameCount < 2) "ADD AT LEAST 2 FRAMES TO PLAY" else "SELECT AT LEAST 2 FRAMES TO PLAY"
            return
        }
        if (currentFrame !in range || currentFrame == range.last) currentFrame = range.first
        playbackTicksRemaining = currentHold
        revealFrameLayer()
        isPlaying = true
        refreshRenderSnapshot()
    }

    fun stop() {
        if (!isPlaying) return
        isPlaying = false
        playbackTicksRemaining = currentHold
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
    }

    /** Milliseconds per timing tick at the project frame rate. */
    val frameDurationMs: Long get() = PlaybackOps.frameDurationMs(project.canvas.fps)

    fun advancePlayback(ticks: Long = 1L): Boolean {
        if (ticks <= 0L) return false
        val wasPlaying = isPlaying
        val previousFrame = currentFrame
        val tick = PlaybackOps.advanceTicks(
            current = currentFrame,
            range = scene.playbackRange,
            loop = scene.loop,
            ticksRemaining = playbackTicksRemaining,
            ticks = ticks,
            holdAt = scene::holdAt,
        )
        currentFrame = tick.frame
        playbackTicksRemaining = tick.ticksRemaining.coerceAtLeast(1)
        if (!tick.stillPlaying) isPlaying = false
        val changed = currentFrame != previousFrame || isPlaying != wasPlaying
        if (changed) {
            revealFrameLayer()
            refreshRenderSnapshot()
        }
        return changed
    }

    // --- Playback range, FPS, loop and holds ---------------------------------

    fun setInPointToCurrent() = updateScene("Set playback in-point") {
        it.copy(playbackRange = PlaybackOps.setInPoint(it.playbackRange, currentFrame, it.frameCount))
    }

    fun setOutPointToCurrent() = updateScene("Set playback out-point") {
        it.copy(playbackRange = PlaybackOps.setOutPoint(it.playbackRange, currentFrame, it.frameCount))
    }

    fun clearPlaybackRange() = updateScene("Reset playback range") {
        it.copy(playbackRange = PlaybackOps.fullRange(it.frameCount))
    }

    fun toggleLoop() = updateScene("Change loop mode") { it.copy(loop = !it.loop) }

    fun setFps(fps: Int) = documentEdit("Change frame rate") {
        val next = PlaybackOps.clampFps(fps)
        if (project.canvas.fps == next) return@documentEdit
        stop()
        project = project.copy(
            canvas = project.canvas.copy(fps = next),
            modifiedAtEpochMs = nextModifiedAt(),
        )
    }

    fun toggleCircularCanvas() = documentEdit("Change canvas shape") {
        stop()
        val next = !project.canvas.isCircular
        project = project.copy(
            canvas = project.canvas.copy(isCircular = next),
            modifiedAtEpochMs = nextModifiedAt(),
        )
        statusMessage = if (next) "CANVAS · CIRCLE" else "CANVAS · RECTANGLE"
    }

    fun setCurrentHold(hold: Int) {
        updateScene("Change frame hold") { TimelineOps.setHold(it, currentFrame, hold) }
        playbackTicksRemaining = currentHold
        statusMessage = "HOLD · $currentHold"
    }

    fun adjustCurrentHold(delta: Int) = setCurrentHold(currentHold + delta)

    internal fun reserveImageLayer(): Layer {
        stop()
        return Layer(name = "Image ${scene.layers.size + 1}",
            cels = mapOf(currentFrame to Cel(surfaceId = surfaceIds.getAndIncrement())))
    }

    internal fun placeImageLayer(layer: Layer) {
        check(layer.cels.keys.single() == currentFrame) { "Frame changed during import" }
        documentEdit("Import image") {
            updateScene("Import image") { it.copy(layers = it.layers + layer) }
            selectLayer(layer.id)
        }
    }

    fun addLayer(name: String = "Layer ${scene.layers.size + 1}") = documentEdit("Add layer") {
        val layer = Layer(name = name)
        updateScene("Add layer") { it.copy(layers = it.layers + layer) }
        selectLayer(layer.id)
    }

    /** Change the editing target and refresh onion skin immediately. Imported frame
     * layer choices should follow a deliberate selection when that frame is revisited. */
    fun selectLayer(id: String) {
        if (scene.layerById(id) == null) return
        stop()
        activeLayerId = id
        if (currentFrame in frameActiveLayerIds.indices) {
            frameActiveLayerIds = frameActiveLayerIds.toMutableList().apply { set(currentFrame, id) }
        }
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
    }

    // --- Layer management ----------------------------------------------------

    fun moveLayerUp(id: String) = updateScene("Move layer up") { LayerOps.moveUp(it, id) }
    fun moveLayerDown(id: String) = updateScene("Move layer down") { LayerOps.moveDown(it, id) }
    fun renameLayer(id: String, name: String) = updateScene("Rename layer") { LayerOps.rename(it, id, name) }
    fun toggleLayerVisible(id: String) = updateScene("Change layer visibility") { LayerOps.toggleVisible(it, id) }
    fun toggleLayerLocked(id: String) = updateScene("Change layer lock") { LayerOps.toggleLocked(it, id) }
    fun setLayerOpacity(id: String, opacity: Float, group: Any? = null) =
        updateScene("Change layer opacity", group) { LayerOps.setOpacity(it, id, opacity) }
    fun setLayerBlendMode(id: String, mode: BlendMode) = updateScene("Change blend mode") { LayerOps.setBlendMode(it, id, mode) }

    fun deleteLayer(id: String) = documentEdit("Delete layer") {
        val layer = scene.layerById(id) ?: return@documentEdit
        if (scene.layers.size <= 1 || layer.locked) return@documentEdit
        val nextActive = LayerOps.activeAfterDelete(scene, id, activeLayerId)
        updateScene("Delete layer") { LayerOps.delete(it, id) }
        frameActiveLayerIds = frameActiveLayerIds.map { if (it == id) nextActive else it }
        selectLayer(nextActive)
    }

    fun artworkEditDecision(kind: ArtworkEdit): ArtworkEditDecision =
        ArtworkEditPolicy.decide(kind, scene, activeLayerId, currentFrame, canPaste)

    /** Recheck the current document at execution, not just when opening a confirmation. */
    fun executeArtworkEdit(kind: ArtworkEdit, confirmed: Boolean = false): Boolean {
        val decision = artworkEditDecision(kind)
        if (decision is ArtworkEditDecision.Blocked || (decision is ArtworkEditDecision.Confirm && !confirmed)) return false
        when (kind) {
            ArtworkEdit.CLEAR_CEL -> clearCelAtCurrentFrame()
            ArtworkEdit.CUT_CEL -> cutCel()
            ArtworkEdit.DELETE_FRAME -> removeFrame()
            ArtworkEdit.DELETE_LAYER -> deleteLayer(activeLayerId)
            ArtworkEdit.DUPLICATE_CEL -> duplicateCelToNextFrame()
            ArtworkEdit.PASTE_CEL -> pasteCel()
        }
        return true
    }

    fun renameProject(name: String) = documentEdit("Rename project") {
        val title = name.trim().filterNot(Char::isISOControl).take(80)
        if (title.isEmpty() || title == project.name) return@documentEdit
        stop()
        project = project.copy(name = title, modifiedAtEpochMs = nextModifiedAt())
        statusMessage = "Renamed · $title"
    }

    fun chooseBrush(next: Brush) {
        fillActive = false
        eyedropperActive = false
        brush = next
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

    fun moveCel(from: Int, to: Int) = documentEdit("Move cel") {
        if (!allowActiveLayerEdit() || from == to) return@documentEdit
        if (!activeLayer.cels.containsKey(from)) return@documentEdit
        val dest = to.coerceIn(0, scene.frameCount - 1)
        updateLayer(activeLayerId, "Move cel") { TimelineOps.moveCel(it, from, dest) }
        val layerId = activeLayerId
        setFrame(dest)
        selectLayer(layerId)
    }

    fun clearCelAtCurrentFrame() {
        if (!allowActiveLayerEdit()) return
        updateLayer(activeLayerId, "Clear cel") { TimelineOps.clearCel(it, currentFrame) }
    }

    fun copyCel() {
        stop()
        // Copy the visible exposure, not a live handle that could change before paste.
        val cel = activeLayer.celAt(currentFrame) ?: run {
            statusMessage = "NO CEL TO COPY"
            return
        }
        val previousCopy = clipboardCel?.surfaceId
        val snapshot = surfaceIds.getAndIncrement()
        postEngineWork?.invoke { engine ->
            engine.cloneSurface(cel.surfaceId, snapshot)
            previousCopy?.let(engine::releaseSurface)
        }
        clipboardCel = cel.copy(surfaceId = snapshot)
        clipboardHold = currentHold
        statusMessage = "CEL COPIED"
    }

    fun cutCel() {
        if (!allowActiveLayerEdit() || !hasCelAtCurrentFrame) return
        copyCel()
        updateLayer(activeLayerId, "Cut cel") { TimelineOps.clearCel(it, currentFrame) }
    }

    fun duplicateCelToNextFrame() = documentEdit("Duplicate cel") {
        if (!allowActiveLayerEdit()) return@documentEdit
        val sourceLayerId = activeLayerId
        val src = activeLayer.celAt(currentFrame) ?: return@documentEdit
        val sourceHold = currentHold
        val to = currentFrame + 1
        val newId = surfaceIds.getAndIncrement()
        if (to >= scene.frameCount) {
            updateScene("Insert frame") { currentScene ->
                TimelineOps.insertFrames(currentScene, currentScene.frameCount, to - currentScene.frameCount + 1)
            }
            if (frameActiveLayerIds.isNotEmpty()) frameActiveLayerIds = frameActiveLayerIds + activeLayerId
        }
        updateScene("Change frame hold") { TimelineOps.setHold(it, to, sourceHold) }
        updateLayer(sourceLayerId, "Duplicate cel") { TimelineOps.pasteCel(it, to, src, newId) }
        postEngineWork?.invoke { engine -> engine.cloneSurface(src.surfaceId, newId) }
        setFrame(to)
        selectLayer(sourceLayerId)
    }

    fun pasteCel() = documentEdit("Paste cel") {
        if (!allowActiveLayerEdit()) return@documentEdit
        val clip = clipboardCel ?: return@documentEdit
        val newId = surfaceIds.getAndIncrement()
        updateLayer(activeLayerId, "Paste cel") { TimelineOps.pasteCel(it, currentFrame, clip, newId) }
        updateScene("Change frame hold") { TimelineOps.setHold(it, currentFrame, clipboardHold) }
        playbackTicksRemaining = currentHold
        postEngineWork?.invoke { engine -> engine.cloneSurface(clip.surfaceId, newId) }
    }

    fun insertFrame() = documentEdit("Insert frame") {
        val insertionFrame = (currentFrame + 1).coerceAtMost(scene.frameCount)
        updateScene("Insert frame") { currentScene ->
            val inserted = TimelineOps.insertFrames(currentScene, insertionFrame, 1)
            inserted.copy(playbackRange = PlaybackOps.fullRange(inserted.frameCount))
        }
        if (frameActiveLayerIds.isNotEmpty()) {
            frameActiveLayerIds = frameActiveLayerIds.toMutableList().apply {
                add(insertionFrame, activeLayerId)
            }
        }
        setFrame(insertionFrame)
        isPlaying = false
    }

    fun removeFrame() = documentEdit("Delete frame") {
        if (scene.frameCount <= 1 || scene.layers.any { it.locked && it.cels.containsKey(currentFrame) }) return@documentEdit
        if (currentFrame in frameActiveLayerIds.indices) {
            frameActiveLayerIds = frameActiveLayerIds.toMutableList().apply { removeAt(currentFrame) }
        }
        updateScene("Delete frame") { TimelineOps.removeFrames(it, currentFrame, 1) }
        setFrame(currentFrame)
    }

    fun extendExposure(holdFrames: Int = 1) {
        updateScene("Extend exposure") { TimelineOps.extendExposure(it, currentFrame, holdFrames) }
        playbackTicksRemaining = currentHold
        statusMessage = "HOLD · $currentHold"
    }

    fun applyAllHolds(hold: Int) {
        updateScene("Set all holds") { TimelineOps.setAllHolds(it, hold) }
        playbackTicksRemaining = currentHold
        statusMessage = if (hold == 2) "TIMING · ON TWOS" else "TIMING · ALL HOLD $hold"
    }

    fun reverseScene() = documentEdit("Reverse frames") {
        frameActiveLayerIds = frameActiveLayerIds.reversed()
        updateScene("Reverse frames") { TimelineOps.reverseFrames(it) }
        setFrame(scene.frameCount - 1 - currentFrame)
        statusMessage = "TIMING · REVERSED"
    }

    fun pingPongScene() = documentEdit("Create ping-pong cycle") {
        val before = scene.frameCount
        updateScene("Create ping-pong cycle") { TimelineOps.pingPong(it) }
        if (frameActiveLayerIds.isNotEmpty() && scene.frameCount > before) {
            frameActiveLayerIds = frameActiveLayerIds + List(scene.frameCount - before) { frameActiveLayerIds[before - 2 - it] }
        }
        playbackTicksRemaining = currentHold
        statusMessage = if (scene.frameCount > before) {
            "TIMING · PING-PONG (${scene.frameCount} FRAMES)"
        } else {
            "TIMING · NEED 3+ FRAMES FOR PING-PONG"
        }
    }

    fun moveFrame(from: Int, to: Int) = documentEdit("Move frame") {
        val n = scene.frameCount
        if (n <= 1) return@documentEdit
        if (from !in 0 until n || to !in 0 until n || from == to) return@documentEdit
        if (frameActiveLayerIds.isNotEmpty()) {
            frameActiveLayerIds = frameActiveLayerIds.toMutableList()
                .apply { add(to, removeAt(from)) }
        }
        isPlaying = false
        updateScene("Move frame") { TimelineOps.moveFrame(it, from, to) }
        setFrame(to)
    }

    fun updateLayer(id: String, label: String = "Edit layer", transform: (Layer) -> Layer) {
        updateScene(label) { sc -> sc.copy(layers = sc.layers.map { if (it.id == id) transform(it) else it }) }
    }

    private fun updateScene(label: String, group: Any? = null, transform: (Scene) -> Scene) = documentEdit(label, group) {
        stop()
        val before = scene
        val after = transform(before)
        if (after == before) return@documentEdit
        project = project.copy(
            scenes = project.scenes.map { if (it.id == before.id) after else it },
            modifiedAtEpochMs = nextModifiedAt(),
        )
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
    }

    // --- Document edit history (separate from the GL pixel history) ---------

    private fun nextModifiedAt(): Long = maxOf(System.currentTimeMillis(), project.modifiedAtEpochMs + 1L)

    private fun captureEdit(): EditSnapshot = EditSnapshot(
        // Undo never rewinds the save/recovery clock. Normalize it for no-op detection.
        project = project.copy(modifiedAtEpochMs = 0L),
        frame = currentFrame,
        layerId = activeLayerId,
        frameLayerIds = frameActiveLayerIds.toList(),
    )

    private fun publishEditHistory() {
        editHistory = documentHistory.summary
    }

    /** A compound command records one before/after pair, after all selection updates. */
    private fun documentEdit(label: String, group: Any? = null, block: () -> Unit) {
        if (editDepth > 0) {
            block()
            return
        }
        val before = captureEdit()
        editDepth++
        try {
            block()
        } finally {
            editDepth--
            val after = captureEdit()
            if ((before.project != after.project || before.frameLayerIds != after.frameLayerIds) &&
                documentHistory.record(label, before, after, group)
            ) {
                publishEditHistory()
            }
        }
    }

    fun undoDocumentEdit(): Boolean {
        if (isBusy) return false
        val entry = documentHistory.undo() ?: return false
        restoreEdit(entry.before)
        statusMessage = "EDIT UNDO · ${entry.label}"
        publishEditHistory()
        return true
    }

    fun redoDocumentEdit(): Boolean {
        if (isBusy) return false
        val entry = documentHistory.redo() ?: return false
        restoreEdit(entry.after)
        statusMessage = "EDIT REDO · ${entry.label}"
        publishEditHistory()
        return true
    }

    private fun restoreEdit(snapshot: EditSnapshot) {
        // GPU surfaces are retained for this project session (including those detached
        // by deletion). Keep their ids and current pixels, and never rewind the id allocator.
        isPlaying = false
        project = snapshot.project.copy(modifiedAtEpochMs = nextModifiedAt())
        currentFrame = snapshot.frame.coerceIn(0, scene.frameCount - 1)
        activeLayerId = scene.layerById(snapshot.layerId)?.id ?: scene.layers.first().id
        frameActiveLayerIds = snapshot.frameLayerIds.takeIf { it.size == scene.frameCount } ?: emptyList()
        playbackTicksRemaining = currentHold
        refreshRenderSnapshot()
        onUiInvalidate?.invoke()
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
