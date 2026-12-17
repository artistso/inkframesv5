package com.inkframe.feature.canvas

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.GlassCommandPolicy
import com.inkframe.core.model.InkFrameDefaults
import com.inkframe.core.model.MediaTypes
import com.inkframe.core.model.importing.ArchiveSniffer
import com.inkframe.core.model.importing.WebArchiveImporter
import com.inkframe.core.model.web.LayerIdGenerator
import com.inkframe.core.model.web.WebArchiveCodec
import java.io.ByteArrayInputStream
import com.inkframe.core.model.RenderedFrameNavigation
import com.inkframe.core.model.RgbaColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Closed-beta Glass Horizon shell.
 *
 * This is the native Kotlin target for the Play closed-beta screenshots: glass world,
 * top command cluster, perimeter frame board, bottom scrub rail and radial controls.
 */
@Composable
fun ClosedBetaGlassHorizonScreen(state: StudioState = viewModel()) {
    val context = LocalContext.current
    val importScope = rememberCoroutineScope()
    val openSequence = remember { OpenSequence() }
    val themePreferences = remember(context) {
        context.getSharedPreferences("glass-horizon-world", android.content.Context.MODE_PRIVATE)
    }
    val storedTheme = remember(themePreferences) {
        themePreferences.getString("theme", BetaTheme.PLUM.name)
    }
    var canvasView by remember { mutableStateOf<CanvasView?>(null) }
    var openNode by rememberSaveable { mutableStateOf<BetaNode?>(null) }
    var showAllRings by rememberSaveable { mutableStateOf(true) }
    var timelineOpen by rememberSaveable { mutableStateOf(true) }
    var orbit by rememberSaveable { mutableStateOf(themePreferences.getBoolean("orbit", false)) }
    var reversed by rememberSaveable { mutableStateOf(themePreferences.getBoolean("reverse_shelves", false)) }
    var favorite by rememberSaveable { mutableStateOf(themePreferences.getString("favorite", null)) }
    val move = canvasView?.moveEditor
    var timingOpen by rememberSaveable { mutableStateOf(false) }
    fun openMove() {
        openNode = null
        timingOpen = false
        canvasView?.startMove(state)
    }
    BackHandler(move == null && (state.zenMode || openNode != null || timingOpen)) {
        timingOpen = false
        openNode = null
        state.zenMode = false
    }
    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        state.statusMessage = null
    }
    var theme by rememberSaveable {
        mutableStateOf(BetaTheme.entries.firstOrNull { it.name == storedTheme } ?: BetaTheme.PLUM)
    }
    var glintPulse by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf<ExportManager.ExportFormat?>(null) }
    val gallery = remember(context) { LocalProjectGallery(context) }
    var galleryEntries by remember { mutableStateOf<List<GalleryProjectEntry>>(emptyList()) }
    var showGallery by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showReport by rememberSaveable { mutableStateOf(false) }
    var reportCopied by remember { mutableStateOf(false) }
    val rippleController = remember { PrismaticRippleController(enabled = false) }

    fun refreshGallery() {
        importScope.launch {
            galleryEntries = withContext(Dispatchers.IO) { gallery.listEntries() }
        }
    }

    val glintAlpha by animateFloatAsState(
        targetValue = if (glintPulse) 0.72f else 0f,
        animationSpec = tween(durationMillis = if (glintPulse) 120 else 360),
        label = "Glass Horizon interaction glint",
    )
    val palette = betaPalette(theme)
    val resolver = context.contentResolver

    fun selectTheme(next: BetaTheme) {
        if (theme == next) return
        theme = next
        themePreferences.edit().putString("theme", next.name).apply()
        glintPulse = true
        state.statusMessage = "THEME · ${next.name}"
    }

    val recoveryController = remember(context, state) {
        ProjectRecoveryController(
            context = context,
            projectProvider = { state.project },
            shouldRestore = state::claimRecoveryRestore,
            onStatus = { message -> state.statusMessage = message },
        )
    }

    LaunchedEffect(state.project.modifiedAtEpochMs) {
        recoveryController.schedule()
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(MediaTypes.DocumentKind.PROJECT.mimeType),
    ) { uri ->
        val view = canvasView
        when {
            uri == null -> state.statusMessage = "SAVE CANCELLED"
            view == null -> state.statusMessage = "CANVAS NOT READY"
            else -> {
                val snapshot = state.project
                state.setBusy(true)
                state.statusMessage = "SAVING ${snapshot.name.uppercase()}…"
                view.saveProjectTo(snapshot, { resolver.openOutputStream(uri) }) { result ->
                    view.post {
                        state.setBusy(false)
                        state.statusMessage = result.fold(
                            onSuccess = { "SAVED ${snapshot.name.uppercase()}" },
                            onFailure = { "SAVE FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
                        )
                    }
                }
            }
        }
    }

    fun openNativeArchive(view: CanvasView, bytes: ByteArray, frameActiveLayers: List<String>?, request: Any) {
        state.setBusy(true)
        state.statusMessage = "OPENING ARCHIVE…"
        view.loadProjectFrom(ByteArrayInputStream(bytes), frameActiveLayers) { result ->
            if (openSequence.isCurrent(request)) state.setBusy(false)
            result.fold(
                onSuccess = { loaded ->
                    view.requestRender()
                    if (openSequence.isCurrent(request)) state.statusMessage = "OPENED ${loaded.name.uppercase()}"
                },
                onFailure = { if (openSequence.isCurrent(request)) state.statusMessage = "OPEN FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
            )
        }
    }

    fun openWebArchive(view: CanvasView, bytes: ByteArray, request: Any) {
        state.setBusy(true)
        state.statusMessage = "OPENING ARCHIVE…"
        importScope.launch {
            val prepared = withContext(Dispatchers.Default) {
                runCatching {
                    val active = WebArchiveCodec.decodeActiveProject(
                        bytes.toString(Charsets.UTF_8),
                        LayerIdGenerator(),
                        AndroidPngImageIO(),
                    )
                    val imported = WebArchiveImporter.import(active.project).let { result ->
                        if (active.total <= 1) {
                            result
                        } else {
                            result.copy(
                                notes = result.notes +
                                    "Opened project ${active.index + 1} of ${active.total}; other gallery projects were left unread",
                            )
                        }
                    }
                    imported to packageImportedArchive(imported)
                }
            }
            if (!openSequence.isCurrent(request) || canvasView !== view) return@launch
            prepared.fold(
                onSuccess = { (imported, packaged) ->
                    view.loadProjectFrom(ByteArrayInputStream(packaged), imported.activeLayerIds) { result ->
                        if (openSequence.isCurrent(request)) state.setBusy(false)
                        result.fold(
                            onSuccess = {
                                view.requestRender()
                                if (openSequence.isCurrent(request)) state.statusMessage = imported.statusLine()
                            },
                            onFailure = { if (openSequence.isCurrent(request)) state.statusMessage = "OPEN FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
                        )
                    }
                },
                onFailure = { error ->
                    state.setBusy(false)
                    state.statusMessage = "OPEN FAILED · ${error.message ?: "UNKNOWN ERROR"}"
                },
            )
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val view = canvasView
        when {
            uri == null -> state.statusMessage = "OPEN CANCELLED"
            view == null -> state.statusMessage = "CANVAS NOT READY"
            else -> {
                val input = runCatching { resolver.openInputStream(uri) }.getOrNull()
                if (input == null) {
                    state.statusMessage = "COULD NOT OPEN ARCHIVE"
                } else {
                    val bytes = runCatching { input.use { ArchiveSniffer.readBounded(it) } }.getOrElse { error ->
                        state.statusMessage = "OPEN FAILED · ${error.message ?: "UNKNOWN ERROR"}"
                        return@rememberLauncherForActivityResult
                    }
                    val request = openSequence.begin()
                    when (ArchiveSniffer.sniff(bytes)) {
                        ArchiveSniffer.Kind.WEB_JSON -> openWebArchive(view, bytes, request)
                        ArchiveSniffer.Kind.NATIVE_ZIP -> openNativeArchive(view, bytes, frameActiveLayers = null, request = request)
                        ArchiveSniffer.Kind.UNKNOWN -> state.statusMessage = "UNRECOGNIZED ARCHIVE"
                    }
                }
            }
        }
    }

    fun runExport(format: ExportManager.ExportFormat, uri: android.net.Uri) {
        val view = canvasView ?: run {
            state.statusMessage = "CANVAS NOT READY"
            return
        }
        val project = state.project
        val sceneSnapshot = checkNotNull(project.activeScene)
        val plan = ExportPlanner.plan(sceneSnapshot, project.canvas, ExportPlanner.Range.PLAYBACK)
        state.setBusy(true)
        state.statusMessage = "EXPORTING 0 / ${plan.frameCount}"
        val completed: (Result<Unit>) -> Unit = { result ->
            view.post {
                state.setBusy(false)
                state.statusMessage = result.fold(
                    onSuccess = { "EXPORTED ${format.name.replace('_', ' ')}" },
                    onFailure = { "EXPORT FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
                )
            }
        }
        val progress: (Int, Int) -> Unit = { done, total ->
            view.post { state.statusMessage = "EXPORTING $done / $total" }
        }
        view.exportAnimationTo(
            plan = plan,
            format = format,
            openStream = { resolver.openOutputStream(uri) },
            openDescriptor = { resolver.openFileDescriptor(uri, "rw") },
            drawListFor = { frame -> state.buildExportDrawList(sceneSnapshot, frame) },
            onProgress = progress,
            onResult = completed,
        )
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val format = pendingExportFormat
        pendingExportFormat = null
        if (uri == null || format == null) {
            state.statusMessage = "EXPORT CANCELLED"
        } else {
            runExport(format, uri)
        }
    }

    fun launchExport(format: ExportManager.ExportFormat) {
        pendingExportFormat = format
        val kind = when (format) {
            ExportManager.ExportFormat.MP4 -> MediaTypes.DocumentKind.MP4
            ExportManager.ExportFormat.GIF -> MediaTypes.DocumentKind.GIF
            ExportManager.ExportFormat.PNG_SEQUENCE -> MediaTypes.DocumentKind.PNG_SEQUENCE
        }
        exportLauncher.launch(MediaTypes.suggestedFileName(state.project.name, kind))
    }

    val navigate = RenderedFrameNavigation(
        selectFrame = { state.stop(); state.setFrame(it) },
        insertFrame = state::insertFrame,
        requestRender = { canvasView?.requestRender() },
    )

    fun togglePlayback() {
        state.togglePlay()
        canvasView?.requestRender()
    }

    fun buildWorkspaceSummary(): String = GlassCommandPolicy.offlineReport(
        projectName = state.project.name,
        widthPx = state.project.canvas.widthPx,
        heightPx = state.project.canvas.heightPx,
        fps = state.project.canvas.fps,
        frameIndex = state.currentFrame,
        frameCount = state.scene.frameCount,
        hold = state.currentHold,
        layerName = state.activeLayer.name,
        layerCount = state.scene.layers.size,
        brushName = state.brush.name,
        brushSizePx = state.brush.sizePx.roundToInt(),
    )

    fun buildDrawingTelemetrySummary(): String =
        canvasView?.drawingReport()?.formatForReport() ?: "CanvasView not attached yet"

    fun copyOfflineReport() {
        val report = buildString {
            appendLine(buildWorkspaceSummary())
            appendLine("---")
            append(buildDrawingTelemetrySummary())
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("InkFrame report", report))
        reportCopied = true
    }

    LaunchedEffect(state.isPlaying, canvasView) {
        while (state.isPlaying) {
            delay(state.frameDurationMs)
            if (!state.isPlaying) break
            state.advancePlayback()
            canvasView?.requestRender()
        }
    }

    LaunchedEffect(glintPulse) {
        if (glintPulse) {
            delay(180)
            glintPulse = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.violet),
    ) {
        if (theme != BetaTheme.GRAPHITE) GlassHorizonAtmosphere(
            isBlue = theme == BetaTheme.BLUE,
            glintAlpha = glintAlpha,
            modifier = Modifier.fillMaxSize(),
        )

        Box(Modifier.fillMaxSize().background(Color(0x42120F1D)))
        val density = androidx.compose.ui.platform.LocalDensity.current
        var stageWidthDeltaDp by rememberSaveable { mutableStateOf(0f) }
        var stageHeightDeltaDp by rememberSaveable { mutableStateOf(0f) }
        var nodeOffsets by remember {
            mutableStateOf(
                BetaNode.entries.associateWith { n ->
                    androidx.compose.ui.geometry.Offset(
                        themePreferences.getFloat("node_${n.name}_dx", 0f),
                        themePreferences.getFloat("node_${n.name}_dy", 0f),
                    )
                },
            )
        }
        var timelineOffset by remember {
            mutableStateOf(
                androidx.compose.ui.geometry.Offset(
                    themePreferences.getFloat("floating_timeline_dx", 0f),
                    themePreferences.getFloat("floating_timeline_dy", 0f),
                ),
            )
        }
        var detachedActionOffsets by remember {
            mutableStateOf(
                buildMap<String, androidx.compose.ui.geometry.Offset> {
                    val keys = themePreferences.getStringSet("detached_action_keys", emptySet()).orEmpty()
                    keys.forEach { key ->
                        val dx = themePreferences.getFloat("detach_${key}_dx", Float.NaN)
                        val dy = themePreferences.getFloat("detach_${key}_dy", Float.NaN)
                        if (!dx.isNaN() && !dy.isNaN()) {
                            put(key, androidx.compose.ui.geometry.Offset(dx, dy))
                        }
                    }
                },
            )
        }
        fun saveNodeOffset(node: BetaNode, offset: androidx.compose.ui.geometry.Offset) {
            nodeOffsets = nodeOffsets + (node to offset)
            themePreferences.edit()
                .putFloat("node_${node.name}_dx", offset.x)
                .putFloat("node_${node.name}_dy", offset.y)
                .apply()
        }
        fun saveTimelineOffset(offset: androidx.compose.ui.geometry.Offset) {
            timelineOffset = offset
            themePreferences.edit()
                .putFloat("floating_timeline_dx", offset.x)
                .putFloat("floating_timeline_dy", offset.y)
                .apply()
        }
        fun detachAction(key: String, offset: androidx.compose.ui.geometry.Offset) {
            val next = detachedActionOffsets + (key to offset)
            detachedActionOffsets = next
            themePreferences.edit()
                .putStringSet("detached_action_keys", next.keys.toSet())
                .putFloat("detach_${key}_dx", offset.x)
                .putFloat("detach_${key}_dy", offset.y)
                .apply()
        }
        fun reattachAction(key: String) {
            val next = detachedActionOffsets - key
            detachedActionOffsets = next
            themePreferences.edit()
                .putStringSet("detached_action_keys", next.keys.toSet())
                .remove("detach_${key}_dx")
                .remove("detach_${key}_dy")
                .apply()
        }
        fun resetNodeLayout() {
            val editor = themePreferences.edit()
            BetaNode.entries.forEach { n ->
                editor.remove("node_${n.name}_dx").remove("node_${n.name}_dy")
            }
            detachedActionOffsets.keys.forEach { key ->
                editor.remove("detach_${key}_dx").remove("detach_${key}_dy")
            }
            editor.remove("detached_action_keys")
                .remove("floating_timeline_dx")
                .remove("floating_timeline_dy")
                .apply()
            nodeOffsets = BetaNode.entries.associateWith { androidx.compose.ui.geometry.Offset.Zero }
            detachedActionOffsets = emptyMap()
            timelineOffset = androidx.compose.ui.geometry.Offset.Zero
            orbit = false
            reversed = false
            favorite = null
            themePreferences.edit().remove("orbit").remove("reverse_shelves").remove("favorite").apply()
            stageWidthDeltaDp = 0f
            stageHeightDeltaDp = 0f
            canvasView?.fitToScreen()
        }

        fun togglePaper() {
            if (canvasView?.canSwitchPaper == true && !state.isBusy && !state.archivePublishing) {
                state.toggleCircularCanvas()
            }
        }
        val documentAspect = state.project.canvas.aspectRatio
        val plan = WorkspaceLayout(maxWidth.value, maxHeight.value, documentAspect, state.zenMode,
            timelineOpen, stageWidthDeltaDp, stageHeightDeltaDp)
        val canvasWidth = plan.paperW.dp
        val canvasHeight = plan.paperH.dp
        val frameWidth = canvasWidth + 28.dp
        val frameHeight = canvasHeight + 28.dp
        val frameLeft = (maxWidth - frameWidth) / 2
        val frameTop = plan.top.dp
        val radial = orbit && plan.orbitAvailable

        val compactCommands = plan.compact && (timingOpen || openNode != null)
        if (move == null && !state.zenMode && !compactCommands) {
            EditorHeader(state, palette, canvasView, maxWidth >= 900.dp,
                timelineOpen, timingOpen, showAllRings, ::openMove,
                togglePaper = ::togglePaper,
                fit = {
                    stageWidthDeltaDp = 0f
                    stageHeightDeltaDp = 0f
                    canvasView?.fitToScreen()
                },
                timeline = { timelineOpen = !timelineOpen },
                timing = { openNode = null; timingOpen = !timingOpen },
                rings = { showAllRings = !showAllRings },
                zen = { state.zenMode = true; openNode = null; timingOpen = false },
                modifier = Modifier.align(Alignment.TopCenter).padding(8.dp).zIndex(3f))
        } else if (state.zenMode && move == null) {
            ClosedBetaPill("Exit focus", palette, rippleController, selected = true,
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).zIndex(3f)) { state.zenMode = false }
        }

        ClosedBetaStage(
            state = state,
            palette = palette,
            rippleController = rippleController,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            showAllRings = showAllRings,
            compact = plan.compact,
            onFrame = navigate::select,
            onAddFrame = navigate::insert,
            onMoveFrame = { from, to ->
                state.moveFrame(from, to)
                canvasView?.requestRender()
            },
            onResizeStageDelta = { dwPx, dhPx, proportional ->
                val dw = with(density) { dwPx.toDp().value }
                val dh = with(density) { dhPx.toDp().value }
                if (proportional) {
                    val dominant = if (kotlin.math.abs(dw) >= kotlin.math.abs(dh)) dw else dh * documentAspect
                    stageWidthDeltaDp = (stageWidthDeltaDp + dominant).coerceIn(-180f, 340f)
                    stageHeightDeltaDp = (stageHeightDeltaDp + dominant / documentAspect).coerceIn(-140f, 280f)
                } else {
                    stageWidthDeltaDp = (stageWidthDeltaDp + dw).coerceIn(-180f, 340f)
                    stageHeightDeltaDp = (stageHeightDeltaDp + dh).coerceAtLeast(-140f).coerceAtMost(280f)
                }
                canvasView?.fitToScreen()
            },
            onRotateDeltaDeg = { deltaDeg -> canvasView?.rotateByDegrees(deltaDeg) },
            onResetRotation = { canvasView?.snapRotationZero() },
            onCanvasReady = { view ->
                canvasView = view
                recoveryController.attach(view)
            },
            onArtworkChanged = state::markArtworkModified,
            modifier = Modifier.align(Alignment.TopStart).offset(x = frameLeft, y = frameTop),
        )

        if (move != null) {
            canvasView?.let { MoveControls(move, it, palette) }
        } else if (!state.zenMode) {
            val groups = mapOf(
                BetaNode.TOOLS to DefaultBrushes.all.take(6).map { brush ->
                    BetaAction(
                        id = brush.id,
                        label = brush.name.uppercase(),
                        glyph = brush.name.take(2),
                        selected = state.brush.id == brush.id,
                        onLongClick = {
                            state.brush = brush
                            state.showBrushSettings = true
                        },
                    ) {
                        canvasView?.handTool = false
                        state.fillActive = false
                        state.eyedropperActive = false
                        state.brush = brush
                    }
                },
                BetaNode.LINE to listOf(
                    BetaAction(id = "op", label = GlassCommandPolicy.opacityLabel(state.activeLayer.opacity), glyph = "OP") {
                        val next = GlassCommandPolicy.nextOpacity(state.activeLayer.opacity)
                        state.setLayerOpacity(state.activeLayerId, next)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "sz_reset", label = "SIZE ${state.brush.sizePx.roundToInt()}", glyph = "SZ") {
                        val preset = DefaultBrushes.all.firstOrNull { it.id == state.brush.id }
                        if (preset != null) state.updateBrush { it.copy(sizePx = preset.sizePx) }
                    },
                    BetaAction(id = "sz_up", label = "SIZE +", glyph = "+") {
                        state.updateBrush { it.copy(sizePx = (it.sizePx + 4f).coerceAtMost(512f)) }
                    },
                    BetaAction(id = "sz_dn", label = "SIZE −", glyph = "−") {
                        state.updateBrush { it.copy(sizePx = (it.sizePx - 4f).coerceAtLeast(1f)) }
                    },
                    BetaAction(id = "onion", label = "ONION", glyph = "ON", selected = state.onionSkin.enabled) {
                        state.onionSkin = state.onionSkin.copy(enabled = !state.onionSkin.enabled)
                        state.refreshRenderSnapshot()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "clear", label = "CLEAR", glyph = "CL") {
                        state.clearCelAtCurrentFrame()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "undo", label = "UNDO", glyph = "↶", selected = state.canUndo) { canvasView?.undo() },
                    BetaAction(id = "redo", label = "REDO", glyph = "↷", selected = state.canRedo) { canvasView?.redo() },
                ),
                BetaNode.FRAMES to listOf(
                    BetaAction(id = "rail", label = "TIMELINE", glyph = "TL", selected = timelineOpen) { timelineOpen = !timelineOpen },
                    BetaAction(id = "play", label = "PLAY", glyph = "▶", selected = state.isPlaying) { togglePlayback() },
                    BetaAction(id = "add", label = "ADD", glyph = "+") { navigate.insert() },
                    BetaAction(id = "dup", label = "DUP", glyph = "DP") { state.duplicateCelToNextFrame(); canvasView?.requestRender() },
                    BetaAction(id = "copy", label = "COPY", glyph = "CP") { state.copyCel() },
                    BetaAction(id = "paste", label = "PASTE", glyph = "PS", selected = state.canPaste) { state.pasteCel(); canvasView?.requestRender() },
                    BetaAction(id = "del", label = "DEL", glyph = "×") { state.removeFrame(); canvasView?.requestRender() },
                    BetaAction(id = "loop", label = "LOOP", glyph = "∞", selected = state.scene.loop) { state.toggleLoop() },
                ),
                BetaNode.LAYERS to listOf(
                    BetaAction(id = "lock", label = if (state.activeLayer.locked) "UNLOCK" else "LOCK",
                        selected = state.activeLayer.locked) { state.toggleLayerLocked(state.activeLayerId) },
                    BetaAction(id = "add", label = "ADD", glyph = "+") { state.addLayer(); canvasView?.requestRender() },
                    BetaAction(id = "next", label = "NEXT", glyph = "NX") {
                        val layers = state.scene.layers
                        val current = layers.indexOfFirst { it.id == state.activeLayerId }.coerceAtLeast(0)
                        state.activeLayerId = layers[(current + 1) % layers.size].id
                        state.refreshRenderSnapshot()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "vis", label = "VISIBLE", glyph = "VS", selected = state.activeLayer.visible) {
                        state.toggleLayerVisible(state.activeLayerId)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "blend", label = state.activeLayer.blendMode.displayName.take(6).uppercase(), glyph = "BL") {
                        val modes = BlendMode.entries
                        val next = modes[(modes.indexOf(state.activeLayer.blendMode) + 1) % modes.size]
                        state.setLayerBlendMode(state.activeLayerId, next)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "del", label = "DELETE", glyph = "×") { state.deleteLayer(state.activeLayerId); canvasView?.requestRender() },
                ),
                BetaNode.STUDIO to listOf(
                    BetaAction(id = "sides", label = "SWAP SIDES", selected = reversed) {
                        reversed = !reversed
                        themePreferences.edit().putBoolean("reverse_shelves", reversed).apply()
                    },
                    BetaAction(id = "about", label = "ABOUT", glyph = "i") { showAbout = true },
                    BetaAction(id = "help", label = "HELP", glyph = "?") { showHelp = true },
                    BetaAction(id = "zen", label = "ZEN", glyph = "ZN", selected = state.zenMode) {
                        openNode = null
                        state.zenMode = !state.zenMode
                    },
                    BetaAction(id = "reset_ui", label = "RESET UI", glyph = "RS") { resetNodeLayout() },
                ) + if (plan.orbitAvailable) listOf(BetaAction(id = "orbit", label = "ORBIT", selected = radial) {
                    orbit = !orbit
                    openNode = null
                    themePreferences.edit().putBoolean("orbit", orbit).apply()
                }) else emptyList(),
                BetaNode.COLOR to betaSwatches.mapIndexed { idx, argb ->
                    BetaAction(
                        id = "swatch_$idx",
                        label = "#%06X".format(argb and 0xFFFFFF),
                        color = Color(argb),
                        selected = state.color.toArgb() == argb,
                    ) {
                        state.commitColor(RgbaColor.fromArgb(argb))
                        canvasView?.requestRender()
                    }
                },
                BetaNode.SELECT to listOf(
                    BetaAction(id = "move", label = "MOVE", glyph = "↔", onClick = ::openMove),
                    BetaAction(id = "fill", label = "FILL", glyph = "FL", selected = state.fillActive) {
                        canvasView?.handTool = false
                        state.eyedropperActive = false
                        state.fillActive = !state.fillActive
                    },
                    BetaAction(id = "pick", label = "PICK", glyph = "PK", selected = state.eyedropperActive) {
                        canvasView?.handTool = false
                        state.fillActive = false
                        state.eyedropperActive = !state.eyedropperActive
                    },
                    BetaAction(id = "rot_l", label = "ROT -15°", glyph = "↺") { canvasView?.rotateByDegrees(-15f) },
                    BetaAction(id = "rot_r", label = "ROT +15°", glyph = "↻") { canvasView?.rotateByDegrees(15f) },
                    BetaAction(id = "rot_0", label = "ROT 0°", glyph = "0°") { canvasView?.snapRotationZero() },
                ),
                BetaNode.FX to listOf(
                    BetaAction(id = "checker", label = "CHECKER", glyph = "CK", selected = state.showChecker) {
                        state.showChecker = !state.showChecker
                        canvasView?.setShowChecker(state.showChecker)
                    },
                    BetaAction(id = "circle", label = "CIRCLE", glyph = "○", selected = state.project.canvas.isCircular) {
                        togglePaper()
                    },
                    BetaAction(id = "fit", label = "FIT", glyph = "FT") { canvasView?.fitToScreen() },
                    BetaAction(id = "zoom100", label = "100%", glyph = "1:1") { canvasView?.resetZoom() },
                    BetaAction(id = "report", label = "REPORT", glyph = "RP") {
                        reportCopied = false
                        showReport = true
                    },
                ),
                BetaNode.GALLERY to listOf(
                    BetaAction(id = "projects", label = "PROJECTS", glyph = "PR") {
                        refreshGallery()
                        showGallery = true
                    },
                    BetaAction(id = "new", label = "NEW", glyph = "+") { state.showProjectCreator = true },
                    BetaAction(id = "open", label = "OPEN", glyph = "OP") { openLauncher.launch(MediaTypes.PROJECT_OPEN_MIME_TYPES) },
                    BetaAction(id = "save", label = "SAVE", glyph = "SV") {
                        saveLauncher.launch(MediaTypes.suggestedFileName(state.project.name, MediaTypes.DocumentKind.PROJECT))
                    },
                    BetaAction(id = "gif", label = "GIF", glyph = "GF") { launchExport(ExportManager.ExportFormat.GIF) },
                    BetaAction(id = "mp4", label = "VIDEO", glyph = "MP") { launchExport(ExportManager.ExportFormat.MP4) },
                    BetaAction(id = "png", label = "PNG", glyph = "PN") { launchExport(ExportManager.ExportFormat.PNG_SEQUENCE) },
                ),
                BetaNode.REPORT to listOf(
                    BetaAction(id = "undo", label = "UNDO", glyph = "↶", selected = state.canUndo) { canvasView?.undo() },
                    BetaAction(id = "redo", label = "REDO", glyph = "↷", selected = state.canRedo) { canvasView?.redo() },
                    BetaAction(id = "report", label = "REPORT", glyph = "RP") {
                        reportCopied = false
                        showReport = true
                    },
                    BetaAction(id = "save", label = "SAVE", glyph = "SV") {
                        saveLauncher.launch(MediaTypes.suggestedFileName(state.project.name, MediaTypes.DocumentKind.PROJECT))
                    },
                ),
                BetaNode.THEMES to listOf(
                    BetaAction(id = "graphite", label = "GRAPHITE", color = Color(0xFF343942),
                        selected = theme == BetaTheme.GRAPHITE) { selectTheme(BetaTheme.GRAPHITE) },
                    BetaAction(id = "plum", label = "PLUM", color = betaPalette(BetaTheme.PLUM).accent, selected = theme == BetaTheme.PLUM) {
                        selectTheme(BetaTheme.PLUM)
                    },
                    BetaAction(id = "blue", label = "BLUE", color = betaPalette(BetaTheme.BLUE).accent, selected = theme == BetaTheme.BLUE) {
                        selectTheme(BetaTheme.BLUE)
                    },
                ),
            )
            val tools = listOf(BetaNode.TOOLS, BetaNode.LINE, BetaNode.COLOR, BetaNode.SELECT, BetaNode.LAYERS, BetaNode.FRAMES)
            val workspace = listOf(BetaNode.GALLERY, BetaNode.REPORT, BetaNode.FX, BetaNode.THEMES, BetaNode.STUDIO)
            val left = if (reversed) workspace else tools
            val right = if (reversed) tools else workspace
            fun toggle(node: BetaNode) {
                timingOpen = false
                openNode = openNode.toggle(node)
            }
            fun pin(node: BetaNode) {
                favorite = node.name.takeUnless { it == favorite }
                themePreferences.edit().putString("favorite", favorite).apply()
                state.statusMessage = if (favorite == null) "Shortcut unpinned" else "${node.label} pinned first"
            }
            fun ordered(nodes: List<BetaNode>) = nodes.sortedByDescending { it.name == favorite }
            if (radial) {
                for (node in left + right) androidx.compose.runtime.key(node, reversed) {
                    val onLeft = node in left
                    val nodes = if (onLeft) left else right
                    val x = if (onLeft) 20.dp else maxWidth - 78.dp
                    val y = 90.dp + ((maxHeight - 256.dp) / (nodes.size - 1)) * nodes.indexOf(node)
                    ClosedBetaNode(node, palette, rippleController, openNode == node, { toggle(node) },
                        groups.getValue(node), if (onLeft) Fan.RIGHT else Fan.LEFT, x, y, maxWidth, maxHeight,
                        nodeOffsets[node] ?: Offset.Zero, { saveNodeOffset(node, it) },
                        detachedActionOffsets, ::detachAction, ::reattachAction,
                        modifier = Modifier.zIndex(if (openNode == node) 2f else 1f))
                }
            } else if (plan.sides) {
                val shelf = Modifier.padding(horizontal = 8.dp).heightIn(max = (maxHeight - 146.dp).coerceAtLeast(1.dp))
                EditorShelf(ordered(left), openNode, palette, true, shelf.align(Alignment.CenterStart), ::pin, ::toggle)
                EditorShelf(ordered(right), openNode, palette, true, shelf.align(Alignment.CenterEnd), ::pin, ::toggle)
            } else {
                EditorShelf(ordered(left + right), openNode, palette, false,
                    Modifier.align(Alignment.BottomCenter).padding(6.dp), ::pin, ::toggle)
            }
            val commands = if (timingOpen) listOf(
                BetaAction("less", "Hold −") { state.adjustCurrentHold(-1) },
                BetaAction("more", "Hold ${state.currentHold} +") { state.adjustCurrentHold(1) },
                BetaAction("twos", "Twos") { state.applyAllHolds(2); canvasView?.requestRender() },
                BetaAction("reverse", "Reverse") { state.reverseScene(); canvasView?.requestRender() },
                BetaAction("bounce", "Ping-pong") { state.pingPongScene(); canvasView?.requestRender() },
            ) else if (!radial) openNode?.let { groups[it] } else null
            val maxStrip = (if (plan.sides) maxWidth - 184.dp else maxWidth - 12.dp).coerceAtLeast(1.dp)
            if (commands != null) androidx.compose.runtime.key(openNode, timingOpen) {
                EditorActions(palette, state, commands, Modifier.align(Alignment.TopCenter)
                    .offset(y = if (plan.compact) 8.dp else 62.dp).widthIn(max = maxStrip).zIndex(2f)) {
                    timingOpen = false
                    openNode = null
                }
            } else if (!plan.compact && openNode == null) {
                EditorReadout(state, palette, Modifier.align(Alignment.TopCenter)
                    .offset(y = 69.dp).widthIn(max = maxStrip))
            }

            if (timelineOpen) {
                val barW = (maxWidth - 24.dp).coerceIn(1.dp, 980.dp)
                FloatingGlassTimeline(
                    state = state,
                    palette = palette,
                    rippleController = rippleController,
                    baseX = (maxWidth - barW) / 2,
                    baseY = plan.railY.dp,
                    barWidth = barW,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight - plan.shelfHeight.dp,
                    dragOffsetPx = timelineOffset,
                    onDragOffsetChange = ::saveTimelineOffset,
                    onPrevious = { navigate.select((state.currentFrame - 1).coerceAtLeast(0)) },
                    onTogglePlay = ::togglePlayback,
                    onNext = { navigate.select((state.currentFrame + 1).coerceAtMost(state.scene.frameCount - 1)) },
                    onFrame = navigate::select,
                    onAddFrame = navigate::insert,
                    onClose = { timelineOpen = false },
                )
            }

        }
    }

    if (showReport) {
        GlassReportDialog(
            palette = palette,
            drawingSummary = buildDrawingTelemetrySummary(),
            projectSummary = buildWorkspaceSummary(),
            copied = reportCopied,
            onCopyReport = ::copyOfflineReport,
            onDismiss = { showReport = false },
        )
    }

    if (showGallery) {
        GlassProjectGalleryDialog(
            palette = palette,
            currentProjectName = state.project.name,
            entries = galleryEntries,
            onSaveCurrent = {
                val view = canvasView
                if (view == null) {
                    state.statusMessage = "CANVAS NOT READY"
                } else {
                    state.setBusy(true)
                    gallery.saveProject(state.project, view) { result ->
                        view.post {
                            state.setBusy(false)
                            result.fold(
                                onSuccess = { saved ->
                                    refreshGallery()
                                    state.statusMessage = "SAVED TO GALLERY · ${saved.name.uppercase()}"
                                },
                                onFailure = { err ->
                                    state.statusMessage = "GALLERY SAVE FAILED · ${err.message ?: "ERROR"}"
                                },
                            )
                        }
                    }
                }
            },
            onNewProject = {
                showGallery = false
                state.showProjectCreator = true
            },
            onImportArchive = {
                showGallery = false
                openLauncher.launch(MediaTypes.PROJECT_OPEN_MIME_TYPES)
            },
            onOpenEntry = { entry ->
                val view = canvasView
                if (view == null) {
                    state.statusMessage = "CANVAS NOT READY"
                } else {
                    showGallery = false
                    state.setBusy(true)
                    val request = openSequence.begin()
                    gallery.loadEntry(entry, view) { result ->
                        if (openSequence.isCurrent(request)) state.setBusy(false)
                        result.fold(
                            onSuccess = { loaded ->
                                view.requestRender()
                                if (openSequence.isCurrent(request)) state.statusMessage = "OPENED ${loaded.name.uppercase()}"
                            },
                            onFailure = { err ->
                                if (openSequence.isCurrent(request)) state.statusMessage = "OPEN FAILED · ${err.message ?: "ERROR"}"
                            },
                        )
                    }
                }
            },
            onDuplicateEntry = { entry ->
                importScope.launch {
                    val result = withContext(Dispatchers.IO) { gallery.duplicateEntry(entry) }
                    result.fold(
                        onSuccess = { copy ->
                            refreshGallery()
                            state.statusMessage = "DUPLICATED · ${copy.name.uppercase()}"
                        },
                        onFailure = { err ->
                            state.statusMessage = "DUPLICATE FAILED · ${err.message ?: "ERROR"}"
                        },
                    )
                }
            },
            onDeleteEntry = { entry ->
                importScope.launch {
                    withContext(Dispatchers.IO) { gallery.deleteEntry(entry) }
                    refreshGallery()
                    state.statusMessage = "DELETED · ${entry.name.uppercase()}"
                }
            },
            onDismiss = { showGallery = false },
        )
    }

    if (showAbout) {
        val summary = GlassCommandPolicy.offlineReport(
            projectName = state.project.name,
            widthPx = state.project.canvas.widthPx,
            heightPx = state.project.canvas.heightPx,
            fps = state.project.canvas.fps,
            frameIndex = state.currentFrame,
            frameCount = state.scene.frameCount,
            hold = state.currentHold,
            layerName = state.activeLayer.name,
            layerCount = state.scene.layers.size,
            brushName = state.brush.name,
            brushSizePx = state.brush.sizePx.roundToInt(),
        )
        GlassAboutDialog(
            palette = palette,
            projectSummary = summary,
            onCopyReport = { copyOfflineReport() },
            onDismiss = { showAbout = false },
        )
    }

    if (showHelp) {
        GlassQuickHelpDialog(
            palette = palette,
            onOpenGallery = {
                showHelp = false
                refreshGallery()
                showGallery = true
            },
            onSaveArchive = {
                showHelp = false
                saveLauncher.launch(MediaTypes.suggestedFileName(state.project.name, MediaTypes.DocumentKind.PROJECT))
            },
            onDismiss = { showHelp = false },
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    recoveryController.saveNow()
                    canvasView?.onPause()
                }
                Lifecycle.Event.ON_RESUME -> canvasView?.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            recoveryController.close()
            state.stop()
        }
    }
}
