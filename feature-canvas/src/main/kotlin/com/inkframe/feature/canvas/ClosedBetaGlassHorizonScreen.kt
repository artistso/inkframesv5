package com.inkframe.feature.canvas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.GlassCommandPolicy
import com.inkframe.core.model.MediaTypes
import com.inkframe.core.model.PlaybackClock
import com.inkframe.core.model.PlaybackOps
import com.inkframe.core.model.RenderedFrameNavigation
import com.inkframe.core.model.RgbaColor
import com.inkframe.core.model.importing.ArchiveSniffer
import com.inkframe.core.model.importing.WebArchiveImporter
import com.inkframe.core.model.web.LayerIdGenerator
import com.inkframe.core.model.web.WebArchiveCodec
import java.io.ByteArrayInputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Unobstructed Glass Horizon studio workspace:
 *  - Full 5-layer atmospheric horizon world
 *  - Centered aspect-accurate drawing stage & perimeter frame board (zero generic title banners,
 *    zero top button toolbars, zero bottom-pinned bars, zero pop-up toasts)
 *  - Eight canonical concave see-through frosted-glass primary pucks (4 left, 4 right)
 *    unfurling custom vector child pucks along golden-ratio seashell spirals
 *  - One-tap REPORT corner verification pill, interactive Cel Transform, ColorDrop, HSV Color
 *    Studio, and drag-and-drop Layer Studio.
 */
@Composable
fun ClosedBetaGlassHorizonScreen(state: StudioState = viewModel()) {
    val context = LocalContext.current
    val importScope = rememberCoroutineScope()
    val themePreferences = remember(context) {
        context.getSharedPreferences("glass-horizon-world", android.content.Context.MODE_PRIVATE)
    }
    val storedTheme = remember(themePreferences) {
        themePreferences.getString("theme", BetaTheme.PLUM.name)
    }
    var canvasView by remember { mutableStateOf<CanvasView?>(null) }
    var openNode by rememberSaveable { mutableStateOf<BetaNode?>(null) }
    var showAllRings by rememberSaveable { mutableStateOf(true) }
    var animationTool by rememberSaveable(state.project.id) { mutableStateOf(AnimationTool.CAMERA) }
    var showExposureSheet by rememberSaveable(state.project.id) { mutableStateOf(false) }
    var timelineOpen by rememberSaveable { mutableStateOf(false) }
    var depthRailsOffset by remember { mutableStateOf(Offset.Zero) }
    var theme by rememberSaveable {
        mutableStateOf(BetaTheme.entries.firstOrNull { it.name == storedTheme } ?: BetaTheme.PLUM)
    }
    var glintPulse by remember { mutableStateOf(false) }
    var sizeRingPreviewUntilMs by remember { mutableLongStateOf(0L) }
    var pendingExportFormat by remember { mutableStateOf<ExportManager.ExportFormat?>(null) }
    val gallery = remember(context) { LocalProjectGallery(context) }
    var galleryEntries by remember { mutableStateOf<List<GalleryProjectEntry>>(emptyList()) }
    var showGallery by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showReport by rememberSaveable { mutableStateOf(false) }
    var reportCopied by remember { mutableStateOf(false) }
    val rippleController = rememberPrismaticRippleController()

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
    }

    val recoveryController = remember(context, state) {
        ProjectRecoveryController(
            context = context,
            projectProvider = { state.project },
            shouldRestore = state::claimRecoveryRestore,
            onRestored = { loaded ->
                state.replaceProject(loaded)
                if (loaded.id == "inkframe-orbit-v1" && context.packageName == "com.inkframe.studio.motion") {
                    state.scene.layerById("orbit-sketch")?.let { state.activeLayerId = it.id }
                    if (state.scene.frameCount > 1) state.togglePlay()
                }
                canvasView?.requestRender()
            },
            onStatus = { message -> state.statusMessage = message },
            onProblem = state::reportProblem,
        )
    }

    LaunchedEffect(state.project.modifiedAtEpochMs) {
        recoveryController.schedule()
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(MediaTypes.DocumentKind.PROJECT.mimeType),
    ) { uri ->
        val view = canvasView
        if (uri != null && view != null) {
            val snapshot = state.project
            val out = runCatching { resolver.openForReplacement(uri) }.getOrNull()
            if (out != null) {
                state.setBusy(true)
                view.saveProjectTo(snapshot, out) { result ->
                    view.post {
                        state.setBusy(false)
                        result.fold(
                            onSuccess = { state.statusMessage = "SAVED ${snapshot.name.uppercase()}" },
                            onFailure = { state.reportProblem("SAVE FAILED · ${it.message ?: "ERROR"}") },
                        )
                    }
                }
            } else {
                state.reportProblem("SAVE FAILED · FILE COULD NOT BE OPENED")
            }
        }
    }

    fun reportOpenFailure(error: Throwable) {
        state.reportProblem("OPEN FAILED · ${error.message ?: "UNREADABLE FILE"}")
    }

    fun openNativeArchive(view: CanvasView, bytes: ByteArray, frameActiveLayers: List<String>?) {
        state.setBusy(true)
        view.loadProjectFrom(ByteArrayInputStream(bytes)) { result ->
            view.post {
                state.setBusy(false)
                result.onSuccess { loaded ->
                    state.replaceProject(loaded)
                    if (frameActiveLayers != null) state.bindFrameActiveLayers(frameActiveLayers)
                    view.requestRender()
                }.onFailure(::reportOpenFailure)
            }
        }
    }

    fun openWebArchive(view: CanvasView, bytes: ByteArray) {
        state.setBusy(true)
        importScope.launch {
            val prepared = withContext(Dispatchers.Default) {
                runCatching {
                    val active = WebArchiveCodec.decodeActiveProject(
                        bytes.toString(Charsets.UTF_8),
                        LayerIdGenerator(),
                        AndroidPngImageIO(),
                    )
                    val imported = WebArchiveImporter.import(active.project)
                    imported to packageImportedArchive(imported)
                }
            }
            prepared.fold(
                onSuccess = { (imported, packaged) ->
                    view.loadProjectFrom(ByteArrayInputStream(packaged)) { result ->
                        view.post {
                            state.setBusy(false)
                            result.onSuccess { loaded ->
                                state.replaceProject(loaded)
                                state.bindFrameActiveLayers(imported.activeLayerIds)
                                view.requestRender()
                            }.onFailure(::reportOpenFailure)
                        }
                    }
                },
                onFailure = { error ->
                    state.setBusy(false)
                    reportOpenFailure(error)
                },
            )
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val view = canvasView
        if (uri != null && view != null) {
            val bytes = runCatching {
                checkNotNull(resolver.openInputStream(uri)) { "FILE COULD NOT BE OPENED" }
                    .use { ArchiveSniffer.readBounded(it) }
            }.getOrElse { error ->
                reportOpenFailure(error)
                return@rememberLauncherForActivityResult
            }
            when (ArchiveSniffer.sniff(bytes)) {
                ArchiveSniffer.Kind.WEB_JSON -> openWebArchive(view, bytes)
                ArchiveSniffer.Kind.NATIVE_ZIP -> openNativeArchive(view, bytes, frameActiveLayers = null)
                ArchiveSniffer.Kind.UNKNOWN -> {
                    state.reportProblem("OPEN FAILED · NOT AN INKFRAME PROJECT")
                }
            }
        }
    }

    fun runExport(format: ExportManager.ExportFormat, uri: Uri) {
        val view = canvasView ?: return
        val plan = ExportPlanner.plan(state.scene, state.project.canvas, ExportPlanner.Range.PLAYBACK)
        state.setBusy(true)
        val completed: (Result<Unit>) -> Unit = { result ->
            view.post {
                state.setBusy(false)
                result.fold(
                    onSuccess = {
                        state.statusMessage = "EXPORTED ${plan.frameCount} FRAMES"
                        glintPulse = true
                    },
                    onFailure = { state.reportProblem("EXPORT FAILED · ${it.message ?: "UNKNOWN ERROR"}") },
                )
            }
        }
        when (format) {
            ExportManager.ExportFormat.MP4 -> {
                val pfd = runCatching { resolver.openFileDescriptor(uri, "rwt") }
                    .recoverCatching { resolver.openFileDescriptor(uri, "rw") }
                    .getOrNull() ?: run {
                    state.setBusy(false)
                    state.reportProblem("EXPORT FAILED · FILE COULD NOT BE OPENED")
                    return
                }
                view.exportAnimationTo(
                    plan = plan,
                    format = format,
                    out = null,
                    fd = pfd.fileDescriptor,
                    drawListFor = state::buildExportDrawList,
                ) { result ->
                    runCatching { pfd.close() }
                    completed(result)
                }
            }
            ExportManager.ExportFormat.GIF, ExportManager.ExportFormat.PNG_SEQUENCE -> {
                val out = runCatching { resolver.openForReplacement(uri) }.getOrNull() ?: run {
                    state.setBusy(false)
                    state.reportProblem("EXPORT FAILED · FILE COULD NOT BE OPENED")
                    return
                }
                view.exportAnimationTo(
                    plan = plan,
                    format = format,
                    out = out,
                    fd = null,
                    drawListFor = state::buildExportDrawList,
                    onResult = completed,
                )
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val format = pendingExportFormat
        pendingExportFormat = null
        if (uri != null && format != null) {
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
        selectFrame = state::setFrame,
        insertFrame = state::insertFrame,
        requestRender = { canvasView?.requestRender() },
    )

    fun togglePlayback() {
        state.togglePlay()
        canvasView?.requestRender()
    }

    fun openAnimation(tool: AnimationTool) {
        openNode = null
        timelineOpen = false
        state.depthRailsOpen = false
        state.stop()
        animationTool = tool
        when (tool) {
            AnimationTool.NEW -> state.showProjectCreator = true
            AnimationTool.SHEET, AnimationTool.VOICE -> {
                if (tool == AnimationTool.VOICE) {
                    tool.initialLayer(state.scene, state.activeLayerId)?.let { state.activeLayerId = it }
                    state.refreshRenderSnapshot()
                }
                showExposureSheet = true
            }
            else -> state.showMotion(true)
        }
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
        layerName = "${state.activeLayer.name}${if (state.activeLayer.locked) " [LOCKED]" else ""}",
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

    LaunchedEffect(state.isPlaying, state.project.canvas.fps, canvasView) {
        if (!state.isPlaying) return@LaunchedEffect
        val clock = PlaybackClock(state.project.canvas.fps, System.nanoTime())
        while (state.isPlaying) {
            delay(clock.delayMs(System.nanoTime()))
            if (!state.isPlaying) break
            val ticks = clock.takeDueTicks(System.nanoTime())
            if (ticks == 0) continue
            state.advancePlayback(ticks)
            canvasView?.requestRender()
        }
    }

    LaunchedEffect(glintPulse) {
        if (glintPulse) {
            delay(180)
            glintPulse = false
        }
    }

    LaunchedEffect(sizeRingPreviewUntilMs) {
        if (sizeRingPreviewUntilMs > 0L) {
            delay(650)
            if (System.currentTimeMillis() >= sizeRingPreviewUntilMs) {
                sizeRingPreviewUntilMs = 0L
            }
        }
    }

    LaunchedEffect(canvasView, state.mirrorViewEnabled, state.canvasSurroundColor) {
        canvasView?.setMirrorView(state.mirrorViewEnabled)
        canvasView?.setSurroundColor(state.canvasSurroundColor)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.violet)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.isCtrlPressed || event.isMetaPressed) &&
                    event.key == Key.K
                ) {
                    state.showCommandPalette = !state.showCommandPalette
                    true
                } else if (event.type == KeyEventType.KeyDown && event.isAltPressed) {
                    when (event.key) {
                        Key.S -> {
                            state.toggleSoloLayerView()
                            canvasView?.requestRender()
                            true
                        }
                        Key.T -> {
                            state.toggleTraceLayerView()
                            canvasView?.requestRender()
                            true
                        }
                        Key.F -> {
                            state.toggleLassoFill()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .pointerInput(openNode) {
                if (openNode != null) {
                    detectTapGestures { openNode = null }
                }
            },
    ) {
        if (theme == BetaTheme.PLUM || theme == BetaTheme.BLUE) {
            GlassHorizonAtmosphere(
                isBlue = theme == BetaTheme.BLUE,
                glintAlpha = glintAlpha,
                modifier = Modifier.fillMaxSize(),
            )
        }

        val density = LocalDensity.current
        var stageWidthDeltaDp by rememberSaveable { mutableFloatStateOf(0f) }
        var stageHeightDeltaDp by rememberSaveable { mutableFloatStateOf(0f) }
        var nodeOffsets by remember {
            mutableStateOf(
                BetaNode.entries.associateWith { n ->
                    Offset(
                        themePreferences.getFloat("node_${n.name}_dx", 0f),
                        themePreferences.getFloat("node_${n.name}_dy", 0f),
                    )
                },
            )
        }
        var spiralTransforms by remember {
            mutableStateOf(
                BetaNode.entries.associateWith { n ->
                    themePreferences.getFloat("spiral_${n.name}_scale", 1f) to
                        themePreferences.getFloat("spiral_${n.name}_rot", 0f)
                },
            )
        }
        var timelineOffset by remember {
            mutableStateOf(
                Offset(
                    themePreferences.getFloat("floating_timeline_dx", 0f),
                    themePreferences.getFloat("floating_timeline_dy", 0f),
                ),
            )
        }
        var detachedActionOffsets by remember {
            mutableStateOf(
                buildMap<String, Offset> {
                    val keys = themePreferences.getStringSet("detached_action_keys", emptySet()).orEmpty()
                    keys.forEach { key ->
                        val dx = themePreferences.getFloat("detach_${key}_dx", Float.NaN)
                        val dy = themePreferences.getFloat("detach_${key}_dy", Float.NaN)
                        if (!dx.isNaN() && !dy.isNaN()) {
                            put(key, Offset(dx, dy))
                        }
                    }
                },
            )
        }

        fun saveNodeOffset(node: BetaNode, offset: Offset) {
            nodeOffsets = nodeOffsets + (node to offset)
            themePreferences.edit()
                .putFloat("node_${node.name}_dx", offset.x)
                .putFloat("node_${node.name}_dy", offset.y)
                .apply()
        }
        fun saveSpiralTransform(node: BetaNode, scale: Float, rotDeg: Float) {
            spiralTransforms = spiralTransforms + (node to (scale to rotDeg))
            themePreferences.edit()
                .putFloat("spiral_${node.name}_scale", scale)
                .putFloat("spiral_${node.name}_rot", rotDeg)
                .apply()
        }
        fun saveTimelineOffset(offset: Offset) {
            timelineOffset = offset
            themePreferences.edit()
                .putFloat("floating_timeline_dx", offset.x)
                .putFloat("floating_timeline_dy", offset.y)
                .apply()
        }
        fun detachAction(key: String, offset: Offset) {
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
                editor.remove("node_${n.name}_dx")
                    .remove("node_${n.name}_dy")
                    .remove("spiral_${n.name}_scale")
                    .remove("spiral_${n.name}_rot")
            }
            detachedActionOffsets.keys.forEach { key ->
                editor.remove("detach_${key}_dx").remove("detach_${key}_dy")
            }
            editor.remove("detached_action_keys")
                .remove("floating_timeline_dx")
                .remove("floating_timeline_dy")
                .apply()
            nodeOffsets = BetaNode.entries.associateWith { Offset.Zero }
            spiralTransforms = BetaNode.entries.associateWith { 1f to 0f }
            detachedActionOffsets = emptyMap()
            timelineOffset = Offset.Zero
            stageWidthDeltaDp = 0f
            stageHeightDeltaDp = 0f
            state.stageTransformActive = false
            state.celTransformActive = false
            canvasView?.fitToScreen()
        }

        // Centered, aspect-accurate stage with generous horizon space & zero top banner clutter
        val documentAspect = state.project.canvas.aspectRatio
        val canvasWidthLimit = maxWidth * if (state.zenMode) 0.90f else 0.70f
        val canvasHeightLimit = if (state.zenMode) maxHeight * 0.88f
            else minOf(maxHeight * 0.74f, (maxHeight - 126.dp).coerceAtLeast(165.dp))
        val baseCanvasWidth = minOf(canvasWidthLimit, canvasHeightLimit * documentAspect)
        val baseCanvasHeight = baseCanvasWidth / documentAspect
        val canvasWidth = (baseCanvasWidth + stageWidthDeltaDp.dp).coerceIn(220.dp, maxWidth * 0.92f)
        val canvasHeight = (baseCanvasHeight + stageHeightDeltaDp.dp).coerceIn(165.dp, maxHeight * 0.88f)
        val frameWidth = canvasWidth + 28.dp
        val frameHeight = canvasHeight + 28.dp
        val frameLeft = (maxWidth - frameWidth) / 2
        val frameTop = ((maxHeight - frameHeight) / 2).coerceAtLeast(
            if (state.zenMode) 18.dp else minOf(76.dp, (maxHeight - frameHeight - 20.dp).coerceAtLeast(18.dp)),
        )

        ClosedBetaStage(
            state = state,
            palette = palette,
            rippleController = rippleController,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            showAllRings = showAllRings,
            onFrame = navigate::select,
            onAddFrame = navigate::insert,
            onMoveFrame = { from, to ->
                state.moveFrame(from, to)
                canvasView?.requestRender()
            },
            onDuplicateFrameAt = { from ->
                state.setFrame(from)
                state.requestArtworkEdit(ArtworkEdit.DUPLICATE_CEL)
                canvasView?.requestRender()
            },
            onResizeStageDelta = { dwPx, dhPx, proportional ->
                val dw = with(density) { dwPx.toDp().value }
                val dh = with(density) { dhPx.toDp().value }
                if (proportional) {
                    val dominant = if (kotlin.math.abs(dw) >= kotlin.math.abs(dh)) dw else dh * documentAspect
                    stageWidthDeltaDp = (stageWidthDeltaDp + dominant).coerceIn(-200f, 340f)
                    stageHeightDeltaDp = (stageHeightDeltaDp + dominant / documentAspect).coerceIn(-150f, 280f)
                } else {
                    stageWidthDeltaDp = (stageWidthDeltaDp + dw).coerceIn(-200f, 340f)
                    stageHeightDeltaDp = (stageHeightDeltaDp + dh).coerceIn(-150f, 280f)
                }
                canvasView?.fitToScreen()
            },
            onRotateDeltaDeg = { deltaDeg -> canvasView?.rotateByDegrees(deltaDeg) },
            onResetRotation = { canvasView?.snapRotationZero() },
            onCanvasTouchBegan = {
                if (openNode != null) openNode = null
            },
            onLockedLayerTouch = {
                glintPulse = true
            },
            onCanvasReady = { view ->
                canvasView = view
                recoveryController.attach(view)
            },
            onArtworkChanged = state::markArtworkModified,
            modifier = Modifier.align(Alignment.TopStart).offset(x = frameLeft, y = frameTop),
        )

        // Live optical brush-radius ring preview when scrubbing brush size on the LINE -> SIZE puck
        if (sizeRingPreviewUntilMs > 0L) {
            val previewDiameterDp = with(density) {
                val scale = canvasView?.currentViewport?.scale ?: 1f
                (state.brush.sizePx * scale).coerceIn(4f, 480f).toDp()
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(
                        x = frameLeft + (frameWidth - previewDiameterDp) / 2,
                        y = frameTop + (frameHeight - previewDiameterDp) / 2,
                    )
                    .size(previewDiameterDp),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color(state.color.toArgb()).copy(alpha = 0.25f),
                        radius = size.minDimension * 0.5f,
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = size.minDimension * 0.5f,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }
        }

        // Playground StageStatusBeacon docked top-left inside the cinema stage:
        // crisp micro-chips ONLY when an exceptional mode is active; tap any chip to turn it off.
        val beaconChips = buildList {
            if (state.mirrorViewEnabled) {
                add(
                    StatusBeaconChip("mirror", "Mirror View", BeaconChipTone.CYAN) {
                        state.toggleMirrorView()
                        canvasView?.requestRender()
                    },
                )
            }
            if (state.layerViewMode == LayerViewMode.SOLO) {
                add(
                    StatusBeaconChip("solo", "Solo · ${state.activeLayer.name}", BeaconChipTone.AMBER) {
                        state.toggleSoloLayerView()
                        canvasView?.requestRender()
                    },
                )
            } else if (state.layerViewMode == LayerViewMode.TRACE) {
                add(
                    StatusBeaconChip("trace", "Trace · ${state.activeLayer.name}", BeaconChipTone.VIOLET) {
                        state.toggleTraceLayerView()
                        canvasView?.requestRender()
                    },
                )
            }
            if (state.interfacePrefs.lassoFillEnabled || state.brush.fillStroke) {
                add(
                    StatusBeaconChip("lasso_fill", "Lasso Fill", BeaconChipTone.EMERALD) {
                        if (state.interfacePrefs.lassoFillEnabled) state.toggleLassoFill()
                        if (state.brush.fillStroke) state.brush = DefaultBrushes.ink
                    },
                )
            }
            if (state.eyedropperActive && state.interfacePrefs.eyedropperCurrentLayerOnly) {
                add(
                    StatusBeaconChip("pick_lyr", "Pick · Layer Only", BeaconChipTone.SKY) {
                        state.interfacePrefs = state.interfacePrefs.copy(eyedropperCurrentLayerOnly = false)
                    },
                )
            }
            if (state.parallaxPreviewEnabled) {
                add(
                    StatusBeaconChip("parallax", "Parallax Preview", BeaconChipTone.ROSE) {
                        state.toggleParallaxPreview()
                        canvasView?.requestRender()
                    },
                )
            }
        }
        GlassStageStatusBeacon(
            chips = beaconChips,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = frameLeft + 20.dp, y = frameTop + 20.dp),
        )

        if (state.zenMode) {
            GlassCornerMicroPill(
                text = "ZEN",
                icon = ActionIconKind.ZEN_EYE,
                palette = palette,
                rippleController = rippleController,
                selected = true,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-16).dp, y = 14.dp),
                onClick = { state.zenMode = false },
            )
        } else {
            // Top-left non-obstructive corner cluster: 1-tap REPORT proof pill + CMD palette + transient active-mode chip
            Row(
                modifier = Modifier.align(Alignment.TopStart).offset(x = 16.dp, y = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCornerMicroPill(
                    text = "REPORT",
                    icon = ActionIconKind.REPORT_PULSE,
                    palette = palette,
                    rippleController = rippleController,
                    onClick = {
                        reportCopied = false
                        showReport = true
                    },
                )
                GlassCornerMicroPill(
                    text = "CMD",
                    icon = ActionIconKind.CIRCLE_PORTAL,
                    palette = palette,
                    rippleController = rippleController,
                    selected = state.showCommandPalette,
                    onClick = { state.showCommandPalette = true },
                )
                if (state.fillActive) {
                    GlassCornerMicroPill(
                        text = "FILL",
                        icon = ActionIconKind.FILL_DROP,
                        palette = palette,
                        rippleController = rippleController,
                        selected = true,
                        onClick = { state.fillActive = false },
                    )
                }
                if (state.eyedropperActive) {
                    GlassCornerMicroPill(
                        text = "PICK",
                        icon = ActionIconKind.EYEDROPPER,
                        palette = palette,
                        rippleController = rippleController,
                        selected = true,
                        onClick = { state.eyedropperActive = false },
                    )
                }
                if (state.activeLayer.locked) {
                    GlassCornerMicroPill(
                        text = "LOCKED",
                        icon = ActionIconKind.LOCK_CLOSED,
                        palette = palette,
                        rippleController = rippleController,
                        selected = true,
                        onClick = { state.toggleLayerLocked(state.activeLayerId) },
                    )
                }
            }

            // Top-right non-obstructive corner cluster: contextual rotation reset + collapse orb
            val rotDeg = state.rotationDegrees.roundToInt()
            Row(
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-16).dp, y = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (rotDeg != 0) {
                    GlassCornerMicroPill(
                        text = "${rotDeg}°",
                        icon = ActionIconKind.ROTATE_ZERO,
                        palette = palette,
                        rippleController = rippleController,
                        selected = true,
                        onClick = { canvasView?.snapRotationZero() },
                    )
                }
                if (openNode != null || timelineOpen || state.depthRailsOpen || state.celTransformActive || state.stageTransformActive) {
                    CollapseAllOrb(
                        palette = palette,
                        rippleController = rippleController,
                        onClick = {
                            openNode = null
                            timelineOpen = false
                            state.depthRailsOpen = false
                            state.celTransformActive = false
                            state.stageTransformActive = false
                        },
                    )
                }
            }

            // Eight canonical Glass Horizon primary concave frosted-glass pucks (4 left, 4 right; NOTHING at bottom)
            val leftX = 18.dp
            val rightX = maxWidth - 74.dp
            val topStart = 68.dp
            val arcSpan = (maxHeight * 0.62f - topStart).coerceAtLeast(220.dp)
            val step = (arcSpan / 3f).coerceIn(74.dp, 118.dp)
            val handleColorDrop: (Offset, RgbaColor) -> Boolean = { rootPt, dropRgba ->
                val dropped = canvasView?.colorDropAtRootPoint(rootPt.x, rootPt.y, dropRgba) == true
                if (dropped) state.commitColor(dropRgba)
                dropped
            }

            // --- Left Arc: TOOLS, LINE, FRAMES, LAYERS -----------------------
            val toolsSpiral = spiralTransforms[BetaNode.TOOLS] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.TOOLS,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.TOOLS,
                onToggle = { openNode = openNode.toggle(BetaNode.TOOLS) },
                actions = DefaultBrushes.all.map { brush ->
                    BetaAction(
                        id = brush.id,
                        label = brush.name.uppercase(),
                        icon = brushIconKind(brush.id),
                        selected = state.brush.id == brush.id && !state.fillActive && !state.eyedropperActive,
                        onLongClick = {
                            state.fillActive = false
                            state.eyedropperActive = false
                            state.brush = brush
                            state.showBrushSettings = true
                        },
                    ) {
                        state.fillActive = false
                        state.eyedropperActive = false
                        state.brush = brush
                    }
                } + BetaAction(
                    id = "brush_lab",
                    label = "BRUSH LAB",
                    icon = ActionIconKind.BRUSH_LAB,
                ) {
                    openNode = null
                    state.showBrushSettings = true
                },
                baseX = leftX,
                baseY = topStart,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.TOOLS] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.TOOLS, it) },
                spiralScale = toolsSpiral.first,
                spiralRotationDeg = toolsSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.TOOLS, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            val lineSpiral = spiralTransforms[BetaNode.LINE] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.LINE,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.LINE,
                onToggle = { openNode = openNode.toggle(BetaNode.LINE) },
                actions = listOf(
                    BetaAction(
                        id = "size_scrub",
                        label = "SIZE",
                        icon = ActionIconKind.SIZE_RING,
                        badgeText = "${state.brush.sizePx.roundToInt()}",
                        onScrubDelta = { delta ->
                            state.updateBrush { cur ->
                                val nextSz = (cur.sizePx + delta * 0.35f).coerceIn(1f, 512f)
                                cur.copy(sizePx = nextSz, minSizePx = cur.minSizePx.coerceAtMost(nextSz))
                            }
                            sizeRingPreviewUntilMs = System.currentTimeMillis() + 600L
                        },
                    ) {
                        val preset = DefaultBrushes.all.firstOrNull { it.id == state.brush.id }
                        if (preset != null) state.updateBrush { it.copy(sizePx = preset.sizePx) }
                        sizeRingPreviewUntilMs = System.currentTimeMillis() + 600L
                    },
                    BetaAction(id = "sz_up", label = "SIZE +", icon = ActionIconKind.PLUS) {
                        state.updateBrush { it.copy(sizePx = (it.sizePx + 4f).coerceAtMost(512f)) }
                        sizeRingPreviewUntilMs = System.currentTimeMillis() + 600L
                    },
                    BetaAction(id = "sz_dn", label = "SIZE −", icon = ActionIconKind.MINUS) {
                        state.updateBrush { cur ->
                            val nextSz = (cur.sizePx - 4f).coerceAtLeast(1f)
                            cur.copy(sizePx = nextSz, minSizePx = cur.minSizePx.coerceAtMost(nextSz))
                        }
                        sizeRingPreviewUntilMs = System.currentTimeMillis() + 600L
                    },
                    BetaAction(
                        id = "opacity",
                        label = "OPACITY",
                        icon = ActionIconKind.OPACITY_DROP,
                        badgeText = "${(state.activeLayer.opacity * 100f).roundToInt()}%",
                        onScrubDelta = { delta ->
                            state.beginLayerOpacityGesture()
                            val nextOp = (state.activeLayer.opacity + delta * 0.004f).coerceIn(0.05f, 1f)
                            state.setLayerOpacity(state.activeLayerId, nextOp)
                            canvasView?.requestRender()
                        },
                        onScrubEnd = { state.endLayerOpacityGesture() },
                    ) {
                        val next = GlassCommandPolicy.nextOpacity(state.activeLayer.opacity)
                        state.setLayerOpacity(state.activeLayerId, next)
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "onion",
                        label = "ONION",
                        icon = ActionIconKind.ONION_SKIN,
                        badgeText = if (state.onionSkin.enabled) "${state.onionSkin.framesBefore}/${state.onionSkin.framesAfter}" else null,
                        selected = state.onionSkin.enabled,
                        onLongClick = { state.showOnionSettings = true },
                    ) {
                        state.onionSkin = state.onionSkin.copy(enabled = !state.onionSkin.enabled)
                        state.refreshRenderSnapshot()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "clear", label = "CLEAR", icon = ActionIconKind.CLEAR_SWEEP) {
                        state.requestArtworkEdit(ArtworkEdit.CLEAR_CEL)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "undo", label = "UNDO", icon = ActionIconKind.UNDO, selected = state.canUndo) {
                        canvasView?.undo()
                    },
                    BetaAction(id = "redo", label = "REDO", icon = ActionIconKind.REDO, selected = state.canRedo) {
                        canvasView?.redo()
                    },
                ),
                baseX = leftX,
                baseY = topStart + step,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.LINE] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.LINE, it) },
                spiralScale = lineSpiral.first,
                spiralRotationDeg = lineSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.LINE, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            val framesSpiral = spiralTransforms[BetaNode.FRAMES] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.FRAMES,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.FRAMES,
                onToggle = { openNode = openNode.toggle(BetaNode.FRAMES) },
                actions = listOf(
                    BetaAction(id = "rail", label = "TIMELINE", icon = ActionIconKind.TIMELINE_RAIL, selected = timelineOpen) {
                        timelineOpen = !timelineOpen
                    },
                    BetaAction(id = "xsheet", label = "X-SHEET", icon = ActionIconKind.HOLD_CLOCK) {
                        openAnimation(AnimationTool.SHEET)
                    },
                    BetaAction(
                        id = "depth_rails",
                        label = "RAILS",
                        icon = ActionIconKind.DEPTH_RAILS,
                        selected = state.depthRailsOpen || state.isDepthSeparated,
                    ) {
                        state.depthRailsOpen = !state.depthRailsOpen
                    },
                    BetaAction(
                        id = "play",
                        label = if (state.isPlaying) "PAUSE" else "PLAY",
                        icon = if (state.isPlaying) ActionIconKind.PAUSE else ActionIconKind.PLAY,
                        selected = state.isPlaying,
                    ) { togglePlayback() },
                    BetaAction(id = "add", label = "ADD", icon = ActionIconKind.PLUS) { navigate.insert() },
                    BetaAction(id = "dup", label = "DUPLICATE", icon = ActionIconKind.DUPLICATE) {
                        state.requestArtworkEdit(ArtworkEdit.DUPLICATE_CEL)
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "tween",
                        label = "IN-BETWEEN",
                        icon = ActionIconKind.TWEEN_INBETWEEN,
                    ) {
                        if (state.insertInBetweenFrame()) {
                            canvasView?.requestRender()
                        }
                    },
                    BetaAction(
                        id = "hold",
                        label = "HOLD",
                        icon = ActionIconKind.HOLD_CLOCK,
                        badgeText = "H${state.currentHold}",
                        selected = state.currentHold > 1,
                        onLongClick = { state.setCurrentHold(1) },
                    ) {
                        val nextHold = if (state.currentHold >= 8) 1 else state.currentHold + 1
                        state.setCurrentHold(nextHold)
                    },
                    BetaAction(id = "twos", label = "TWOS", icon = ActionIconKind.TWOS) {
                        state.applyAllHolds(2)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "motion", label = "MOTION", icon = ActionIconKind.TWEEN_INBETWEEN) {
                        openAnimation(AnimationTool.CAMERA)
                    },
                    BetaAction(id = "pingpong", label = "PING-PONG", icon = ActionIconKind.PING_PONG) {
                        state.pingPongScene()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "reverse", label = "REVERSE", icon = ActionIconKind.REVERSE) {
                        state.reverseScene()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "copy", label = "COPY", icon = ActionIconKind.COPY) { state.copyCel() },
                    BetaAction(id = "paste", label = "PASTE", icon = ActionIconKind.PASTE, selected = state.canPaste) {
                        state.requestArtworkEdit(ArtworkEdit.PASTE_CEL)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "loop", label = "LOOP", icon = ActionIconKind.LOOP, selected = state.scene.loop) {
                        state.toggleLoop()
                    },
                    BetaAction(id = "del", label = "DELETE", icon = ActionIconKind.DELETE) {
                        state.requestArtworkEdit(ArtworkEdit.DELETE_FRAME)
                        canvasView?.requestRender()
                    },
                ),
                baseX = leftX,
                baseY = topStart + step * 2f,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.FRAMES] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.FRAMES, it) },
                spiralScale = framesSpiral.first,
                spiralRotationDeg = framesSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.FRAMES, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            val layersSpiral = spiralTransforms[BetaNode.LAYERS] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.LAYERS,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.LAYERS,
                onToggle = { openNode = openNode.toggle(BetaNode.LAYERS) },
                statusAlert = state.activeLayer.locked,
                actions = listOf(
                    BetaAction(
                        id = "stack",
                        label = "STACK",
                        icon = ActionIconKind.LAYER_STACK,
                        badgeText = "${state.scene.layers.size}",
                    ) {
                        openNode = null
                        state.showLayerStudio = true
                    },
                    BetaAction(id = "add", label = "ADD", icon = ActionIconKind.PLUS) {
                        state.addLayer()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "next", label = "CYCLE", icon = ActionIconKind.LAYER_CYCLE) {
                        val layers = state.scene.layers
                        val current = layers.indexOfFirst { it.id == state.activeLayerId }.coerceAtLeast(0)
                        state.activeLayerId = layers[(current + 1) % layers.size].id
                        state.refreshRenderSnapshot()
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "vis",
                        label = "VISIBLE",
                        icon = if (state.activeLayer.visible) ActionIconKind.EYE_OPEN else ActionIconKind.EYE_CLOSED,
                        selected = state.activeLayer.visible,
                    ) {
                        state.toggleLayerVisible(state.activeLayerId)
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "solo",
                        label = "SOLO",
                        icon = ActionIconKind.ZEN_EYE,
                        selected = state.layerViewMode == LayerViewMode.SOLO,
                    ) {
                        state.toggleSoloLayerView()
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "trace",
                        label = "TRACE",
                        icon = ActionIconKind.ONION_SKIN,
                        selected = state.layerViewMode == LayerViewMode.TRACE,
                    ) {
                        state.toggleTraceLayerView()
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "lock",
                        label = if (state.activeLayer.locked) "UNLOCK" else "LOCK",
                        icon = if (state.activeLayer.locked) ActionIconKind.LOCK_CLOSED else ActionIconKind.LOCK_OPEN,
                        selected = state.activeLayer.locked,
                    ) {
                        state.toggleLayerLocked(state.activeLayerId)
                    },
                    BetaAction(
                        id = "blend",
                        label = state.activeLayer.blendMode.displayName.take(6).uppercase(),
                        icon = ActionIconKind.BLEND_RINGS,
                    ) {
                        val modes = BlendMode.entries
                        val next = modes[(modes.indexOf(state.activeLayer.blendMode) + 1) % modes.size]
                        state.setLayerBlendMode(state.activeLayerId, next)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "merge", label = "MERGE", icon = ActionIconKind.MERGE_DOWN) {
                        state.requestArtworkEdit(ArtworkEdit.MERGE_LAYER)
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "del", label = "DELETE", icon = ActionIconKind.DELETE) {
                        state.requestArtworkEdit(ArtworkEdit.DELETE_LAYER)
                        canvasView?.requestRender()
                    },
                ),
                baseX = leftX,
                baseY = topStart + step * 3f,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.LAYERS] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.LAYERS, it) },
                spiralScale = layersSpiral.first,
                spiralRotationDeg = layersSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.LAYERS, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            // --- Right Arc: COLOR, ACTIONS, GALLERY, STUDIO ------------------
            val colorSpiral = spiralTransforms[BetaNode.COLOR] ?: (1f to 0f)
            val colorSwatches = remember(state.recentColors) {
                (state.recentColors.colors.map { it.toArgb() } + betaSwatches).distinct().take(9)
            }
            ClosedBetaNode(
                node = BetaNode.COLOR,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.COLOR,
                onToggle = { openNode = openNode.toggle(BetaNode.COLOR) },
                ringAccentColor = Color(state.color.toArgb()),
                onColorDrop = handleColorDrop,
                actions = listOf(
                    BetaAction(id = "spectrum", label = "SPECTRUM", icon = ActionIconKind.COLOR_WHEEL) {
                        openNode = null
                        state.showColorPicker = true
                    },
                    BetaAction(
                        id = "pick",
                        label = "PICK",
                        icon = ActionIconKind.EYEDROPPER,
                        badgeText = if (state.interfacePrefs.eyedropperCurrentLayerOnly) "LYR" else "ALL",
                        selected = state.eyedropperActive,
                        onLongClick = {
                            val next = !state.interfacePrefs.eyedropperCurrentLayerOnly
                            state.interfacePrefs = state.interfacePrefs.copy(eyedropperCurrentLayerOnly = next)
                            state.statusMessage = if (next) {
                                "Eyedropper: current layer only"
                            } else {
                                "Eyedropper: all visible layers"
                            }
                        },
                    ) {
                        state.fillActive = false
                        state.eyedropperActive = !state.eyedropperActive
                        openNode = null
                    },
                    BetaAction(
                        id = "popup_palette",
                        label = "PALETTE",
                        icon = ActionIconKind.RINGS_TOGGLE,
                        selected = state.popupPaletteOpen,
                    ) {
                        val densityPx = context.resources.displayMetrics.density
                        state.openPopupPalette(
                            anchorXPx = maxWidth.value * densityPx * 0.5f,
                            anchorYPx = maxHeight.value * densityPx * 0.5f,
                        )
                        openNode = null
                    },
                ) + colorSwatches.mapIndexed { idx, argb ->
                    val rgba = RgbaColor.fromArgb(argb)
                    BetaAction(
                        id = "swatch_$idx",
                        label = "#%06X".format(argb and 0xFFFFFF),
                        color = Color(argb),
                        dropColor = rgba,
                        selected = (state.color.toArgb() and 0xFFFFFF) == (argb and 0xFFFFFF),
                    ) {
                        state.commitColor(rgba)
                        canvasView?.requestRender()
                    }
                },
                baseX = rightX,
                baseY = topStart,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.COLOR] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.COLOR, it) },
                spiralScale = colorSpiral.first,
                spiralRotationDeg = colorSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.COLOR, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            val actionsSpiral = spiralTransforms[BetaNode.ACTIONS] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.ACTIONS,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.ACTIONS,
                onToggle = { openNode = openNode.toggle(BetaNode.ACTIONS) },
                actions = listOf(
                    BetaAction(
                        id = "transform",
                        label = "TRANSFORM",
                        icon = ActionIconKind.TRANSFORM_GIZMO,
                        selected = state.celTransformActive,
                    ) {
                        openNode = null
                        state.ensureActiveCel()
                        state.celTransformActive = !state.celTransformActive
                    },
                    BetaAction(
                        id = "fill",
                        label = "FILL",
                        icon = ActionIconKind.FILL_DROP,
                        selected = state.fillActive,
                    ) {
                        state.eyedropperActive = false
                        state.fillActive = !state.fillActive
                        openNode = null
                    },
                    BetaAction(id = "flip_h", label = "FLIP H", icon = ActionIconKind.FLIP_H) {
                        val cel = state.activeLayer.cels[state.currentFrame]
                        if (cel != null && !state.activeLayer.locked) {
                            canvasView?.applyCelTransform(surfaceId = cel.surfaceId, flipH = true)
                        }
                    },
                    BetaAction(
                        id = "mirror_view",
                        label = "MIRROR",
                        icon = ActionIconKind.FLIP_H,
                        selected = state.mirrorViewEnabled,
                    ) {
                        state.toggleMirrorView()
                    },
                    BetaAction(id = "flip_v", label = "FLIP V", icon = ActionIconKind.FLIP_V) {
                        val cel = state.activeLayer.cels[state.currentFrame]
                        if (cel != null && !state.activeLayer.locked) {
                            canvasView?.applyCelTransform(surfaceId = cel.surfaceId, flipV = true)
                        }
                    },
                    BetaAction(id = "rot_l", label = "ROT −15°", icon = ActionIconKind.ROTATE_LEFT) {
                        canvasView?.rotateByDegrees(-15f)
                    },
                    BetaAction(id = "rot_r", label = "ROT +15°", icon = ActionIconKind.ROTATE_RIGHT) {
                        canvasView?.rotateByDegrees(15f)
                    },
                    BetaAction(id = "rot_0", label = "ROT 0°", icon = ActionIconKind.ROTATE_ZERO) {
                        canvasView?.snapRotationZero()
                    },
                    BetaAction(id = "fit", label = "FIT", icon = ActionIconKind.FIT_VIEW) {
                        stageWidthDeltaDp = 0f
                        stageHeightDeltaDp = 0f
                        canvasView?.fitToScreen()
                    },
                    BetaAction(id = "zoom100", label = "100%", icon = ActionIconKind.ZOOM_100) {
                        canvasView?.resetZoom()
                    },
                    BetaAction(
                        id = "stage_frame",
                        label = "STAGE SIZE",
                        icon = ActionIconKind.STAGE_FRAME,
                        selected = state.stageTransformActive,
                    ) {
                        openNode = null
                        state.stageTransformActive = !state.stageTransformActive
                    },
                    BetaAction(
                        id = "panel_prefs",
                        label = "PANELS",
                        icon = ActionIconKind.LAYER_STACK,
                        selected = state.showPanelPrefs,
                    ) {
                        openNode = null
                        state.showPanelPrefs = true
                    },
                    BetaAction(
                        id = "actions_menu",
                        label = "MENU",
                        icon = ActionIconKind.INFO,
                        selected = state.showActionsSheet,
                    ) {
                        openNode = null
                        state.showActionsSheet = true
                    },
                ),
                baseX = rightX,
                baseY = topStart + step,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.ACTIONS] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.ACTIONS, it) },
                spiralScale = actionsSpiral.first,
                spiralRotationDeg = actionsSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.ACTIONS, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            val gallerySpiral = spiralTransforms[BetaNode.GALLERY] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.GALLERY,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.GALLERY,
                onToggle = { openNode = openNode.toggle(BetaNode.GALLERY) },
                actions = listOf(
                    BetaAction(id = "projects", label = "PROJECTS", icon = ActionIconKind.PROJECTS) {
                        openNode = null
                        refreshGallery()
                        showGallery = true
                    },
                    BetaAction(id = "new", label = "NEW", icon = ActionIconKind.PLUS) {
                        openNode = null
                        state.showProjectCreator = true
                    },
                    BetaAction(id = "open", label = "OPEN", icon = ActionIconKind.OPEN_FOLDER) {
                        openNode = null
                        openLauncher.launch(MediaTypes.PROJECT_OPEN_MIME_TYPES)
                    },
                    BetaAction(id = "save", label = "SAVE", icon = ActionIconKind.SAVE_ARCHIVE) {
                        openNode = null
                        saveLauncher.launch(MediaTypes.suggestedFileName(state.project.name, MediaTypes.DocumentKind.PROJECT))
                    },
                    BetaAction(id = "gif", label = "GIF", icon = ActionIconKind.EXPORT_GIF) {
                        openNode = null
                        launchExport(ExportManager.ExportFormat.GIF)
                    },
                    BetaAction(id = "mp4", label = "VIDEO", icon = ActionIconKind.EXPORT_VIDEO) {
                        openNode = null
                        launchExport(ExportManager.ExportFormat.MP4)
                    },
                    BetaAction(id = "png", label = "PNG", icon = ActionIconKind.EXPORT_PNG) {
                        openNode = null
                        launchExport(ExportManager.ExportFormat.PNG_SEQUENCE)
                    },
                ),
                baseX = rightX,
                baseY = topStart + step * 2f,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.GALLERY] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.GALLERY, it) },
                spiralScale = gallerySpiral.first,
                spiralRotationDeg = gallerySpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.GALLERY, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            val studioSpiral = spiralTransforms[BetaNode.STUDIO] ?: (1f to 0f)
            ClosedBetaNode(
                node = BetaNode.STUDIO,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.STUDIO,
                onToggle = { openNode = openNode.toggle(BetaNode.STUDIO) },
                actions = listOf(
                    BetaAction(
                        id = "checker",
                        label = "CHECKER",
                        icon = ActionIconKind.CHECKER,
                        selected = state.showChecker,
                    ) {
                        state.showChecker = !state.showChecker
                        canvasView?.setShowChecker(state.showChecker)
                    },
                    BetaAction(
                        id = "circle",
                        label = "CIRCLE",
                        icon = ActionIconKind.CIRCLE_PORTAL,
                        selected = state.project.canvas.isCircular,
                    ) {
                        state.toggleCircularCanvas()
                        canvasView?.requestRender()
                    },
                    BetaAction(
                        id = "rings",
                        label = if (showAllRings) "24 SLOTS" else "FIT SLOTS",
                        icon = ActionIconKind.RINGS_TOGGLE,
                        selected = showAllRings,
                    ) {
                        showAllRings = !showAllRings
                    },
                    BetaAction(
                        id = "plum",
                        label = "PLUM",
                        color = betaPalette(BetaTheme.PLUM).accent,
                        selected = theme == BetaTheme.PLUM,
                    ) { selectTheme(BetaTheme.PLUM) },
                    BetaAction(
                        id = "blue",
                        label = "BLUE",
                        color = betaPalette(BetaTheme.BLUE).accent,
                        selected = theme == BetaTheme.BLUE,
                    ) { selectTheme(BetaTheme.BLUE) },
                    BetaAction(id = "zen", label = "ZEN", icon = ActionIconKind.ZEN_EYE, selected = state.zenMode) {
                        openNode = null
                        state.zenMode = !state.zenMode
                    },
                    BetaAction(id = "reset_ui", label = "RESET UI", icon = ActionIconKind.RESET_SPIRAL) {
                        resetNodeLayout()
                    },
                    BetaAction(id = "report", label = "REPORT", icon = ActionIconKind.REPORT_PULSE) {
                        openNode = null
                        reportCopied = false
                        showReport = true
                    },
                    BetaAction(id = "help", label = "HELP", icon = ActionIconKind.HELP) {
                        openNode = null
                        showHelp = true
                    },
                    BetaAction(id = "about", label = "ABOUT", icon = ActionIconKind.INFO) {
                        openNode = null
                        showAbout = true
                    },
                ),
                baseX = rightX,
                baseY = topStart + step * 3f,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.STUDIO] ?: Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.STUDIO, it) },
                spiralScale = studioSpiral.first,
                spiralRotationDeg = studioSpiral.second,
                onSpiralTransformChange = { sc, rt -> saveSpiralTransform(BetaNode.STUDIO, sc, rt) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            // Floating draggable frosted timeline — positioned cleanly above the stage top sky
            // (or in upper open margin) so it NEVER pins to the bottom edge and NEVER blocks drawing!
            if (timelineOpen) {
                val barW = (maxWidth * 0.56f).coerceIn(320.dp, 660.dp)
                val defaultTimelineY = (frameTop - 58.dp).coerceAtLeast(14.dp)
                FloatingGlassTimeline(
                    state = state,
                    palette = palette,
                    rippleController = rippleController,
                    baseX = (maxWidth - barW) / 2,
                    baseY = defaultTimelineY,
                    barWidth = barW,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    dragOffsetPx = timelineOffset,
                    onDragOffsetChange = ::saveTimelineOffset,
                    onPrevious = { navigate.select((state.currentFrame - 1).coerceAtLeast(0)) },
                    onTogglePlay = ::togglePlayback,
                    onNext = { navigate.select((state.currentFrame + 1).coerceAtMost(state.scene.frameCount - 1)) },
                    onFrame = navigate::select,
                    onAddFrame = navigate::insert,
                    onAdjustHold = { delta -> state.adjustCurrentHold(delta) },
                    onSetLoopIn = { frame ->
                        val nextRange = PlaybackOps.setInPoint(state.scene.playbackRange, frame, state.scene.frameCount)
                        if (nextRange != state.scene.playbackRange) {
                            state.setFrame(frame)
                            state.setInPointToCurrent()
                        }
                    },
                    onSetLoopOut = { frame ->
                        val nextRange = PlaybackOps.setOutPoint(state.scene.playbackRange, frame, state.scene.frameCount)
                        if (nextRange != state.scene.playbackRange) {
                            state.setFrame(frame)
                            state.setOutPointToCurrent()
                        }
                    },
                    onClose = { timelineOpen = false },
                )
            }

            if (state.depthRailsOpen) {
                FloatingDepthRailsPanel(
                    state = state,
                    palette = palette,
                    rippleController = rippleController,
                    baseX = (maxWidth - 324.dp).coerceAtLeast(16.dp),
                    baseY = 92.dp,
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    dragOffsetPx = depthRailsOffset,
                    onDragOffsetChange = { depthRailsOffset = it },
                    onRequestRender = { canvasView?.requestRender() },
                    onClose = { state.depthRailsOpen = false },
                )
            }

            if (openNode == null && !timelineOpen && !state.stageTransformActive && !state.celTransformActive) {
                val narrow = maxWidth < 920.dp
                val reserved = if (narrow) 185.dp else 380.dp
                AnimationShortcuts(
                    playing = state.isPlaying,
                    compact = narrow,
                    modifier = Modifier.align(if (narrow) Alignment.TopEnd else Alignment.TopCenter)
                        .offset(x = if (narrow) (-10).dp else 0.dp, y = 8.dp)
                        .widthIn(max = (maxWidth - reserved).coerceAtLeast(140.dp)),
                    onPlay = ::togglePlayback,
                    onTool = ::openAnimation,
                )
            }

            if (state.popupPaletteOpen) {
                PopupPaletteOverlay(
                    anchorPx = Offset(state.popupPaletteAnchorX, state.popupPaletteAnchorY),
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    palette = palette,
                    currentColor = state.color,
                    currentBrushId = state.brush.id,
                    recentColors = state.recentColors.colors,
                    onSelectColor = { rgba ->
                        state.commitColor(rgba)
                        canvasView?.requestRender()
                    },
                    onSelectBrush = { chosen ->
                        state.brush = chosen
                    },
                    onDismiss = { state.closePopupPalette() },
                )
            }
        }

        // Full-screen zero-latency prismatic fluid-mesh tap ripple overlay (never consumes input)
        PrismaticFluidMeshOverlay(
            controller = rippleController,
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (state.showPanelPrefs) {
        GlassPanelPrefsDialog(
            palette = palette,
            prefs = state.panelBehavior,
            onChange = { state.panelBehavior = it },
            surroundColor = state.canvasSurroundColor,
            onSurroundColorChange = { state.canvasSurroundColor = it },
            radialSymmetry = state.radialSymmetry,
            onRadialSymmetryChange = { state.radialSymmetry = it },
            onDismiss = { state.showPanelPrefs = false },
        )
    }

    if (state.showActionsSheet) {
        GlassActionsSheet(
            state = state,
            palette = palette,
            onImport = { openLauncher.launch(arrayOf("*/*")) },
            onAddLayer = {
                state.addLayer()
                canvasView?.requestRender()
            },
            onAddFrame = { navigate.insert() },
            onExportPng = { launchExport(ExportManager.ExportFormat.PNG_SEQUENCE) },
            onExportGif = { launchExport(ExportManager.ExportFormat.GIF) },
            onExportVideo = { launchExport(ExportManager.ExportFormat.MP4) },
            onOpenHelp = { showHelp = true },
            onOpenAbout = { showAbout = true },
            onRequestRender = { canvasView?.requestRender() },
            currentTheme = theme,
            onSelectTheme = ::selectTheme,
            onDismiss = { state.showActionsSheet = false },
        )
    }

    if (state.showCommandPalette) {
        val commandItems = remember(state.brush, theme, state.layerViewMode, state.mirrorViewEnabled, state.interfacePrefs) {
            buildList {
                AnimationTool.entries.forEach { tool ->
                    add(CommandPaletteItem("animate_${tool.name}", tool.label, "Animation", tool.search) {
                        openAnimation(tool)
                    })
                }
                // Brushes & Tools
                DefaultBrushes.all.forEach { b ->
                    add(
                        CommandPaletteItem(
                            id = "brush_${b.id}",
                            label = "Brush: ${b.name}",
                            category = "Brushes",
                            keywords = "${b.kind.name} ${if (b.fillStroke) "lasso fill" else ""}",
                            accentHex = 0xFF38BDF8,
                        ) {
                            state.fillActive = false
                            state.eyedropperActive = false
                            state.brush = b
                        },
                    )
                }
                add(
                    CommandPaletteItem("lasso_fill_toggle", "Toggle Lasso Fill", "Tools", "polygon fill stroke", "Alt+F", 0xFF34D399) {
                        state.toggleLassoFill()
                    },
                )
                add(
                    CommandPaletteItem("eyedropper_toggle", "Eyedropper Tool", "Tools", "pick sample colour", null, 0xFF38BDF8) {
                        state.fillActive = false
                        state.eyedropperActive = !state.eyedropperActive
                    },
                )
                add(
                    CommandPaletteItem("color_drop_tool", "Smart Flood Fill", "Tools", "bucket fill", null, 0xFFF59E0B) {
                        state.eyedropperActive = false
                        state.fillActive = !state.fillActive
                    },
                )
                // View modes
                add(
                    CommandPaletteItem("view_mirror", "Toggle Mirror Reference View", "View", "flip horizontal check symmetry", null, 0xFF22D3EE) {
                        state.toggleMirrorView()
                        canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("view_solo", "Toggle Solo Layer View", "View", "isolate active layer", "Alt+S", 0xFFF59E0B) {
                        state.toggleSoloLayerView()
                        canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("view_trace", "Toggle Trace Layer View", "View", "dim other layers lightbox", "Alt+T", 0xFFA78BFA) {
                        state.toggleTraceLayerView()
                        canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("view_depth_rails", "Open Depth Rails & Parallax (FG / MG / BG)", "View", "multiplane camera parallax", null, 0xFFFB7185) {
                        state.depthRailsOpen = true
                    },
                )
                add(
                    CommandPaletteItem("view_zen", "Toggle Zen Mode", "View", "hide chrome fullscreen", null, 0xFF94A3B8) {
                        state.zenMode = !state.zenMode
                    },
                )
                // Layer Fills & Effects
                add(
                    CommandPaletteItem("fx_grid", "Layer Fill: Grid", "Fills & FX", "reference grid lines", null, 0xFF4DF3FF) {
                        if (state.fillActiveLayerGrid()) canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("fx_paper", "Layer Fill: Warm Paper Behind Paint", "Fills & FX", "paper texture grain underlay", null, 0xFFFCD34D) {
                        if (state.fillActiveLayerPaper()) canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("fx_extract_lines", "Effect: Extract Scanned Lines", "Fills & FX", "remove white paper transparent ink", null, 0xFFA78BFA) {
                        if (state.extractActiveLayerScannedLines()) canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("fx_outline", "Effect: Outline Paint", "Fills & FX", "stroke ring border", null, 0xFFFB7185) {
                        if (state.outlineActiveLayer()) canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("fx_flat", "Effect: Flat Steps (Posterize)", "Fills & FX", "quantize flat cel shading", null, 0xFF34D399) {
                        if (state.posterizeActiveLayerFlatSteps()) canvasView?.requestRender()
                    },
                )
                // Timeline & Tweening
                add(
                    CommandPaletteItem("tl_tween", "Insert In-Between Tween Frame", "Timeline", "tween slide fade breakdown", null, 0xFFFF8A5C) {
                        if (state.insertInBetweenFrame()) canvasView?.requestRender()
                    },
                )
                add(
                    CommandPaletteItem("tl_toggle", "Toggle Floating Timeline", "Timeline", "frames animation bar", null, 0xFFFF5CA8) {
                        timelineOpen = !timelineOpen
                    },
                )
                // Studio Themes
                BetaTheme.entries.forEach { t ->
                    add(
                        CommandPaletteItem(
                            id = "theme_${t.name}",
                            label = "Theme: ${t.displayName}",
                            category = "Themes",
                            keywords = t.shortDesc,
                            accentHex = t.swatchBar.getOrElse(2) { 0xFF38BDF8 },
                        ) {
                            selectTheme(t)
                        },
                    )
                }
            }
        }
        GlassCommandPaletteDialog(
            palette = palette,
            items = commandItems,
            onDismiss = { state.showCommandPalette = false },
        )
    }

    if (state.showColorPicker) {
        GlassColorStudioDialog(
            palette = palette,
            currentColor = state.color,
            recentColors = state.recentColors.colors,
            onColorChange = { nextColor ->
                state.commitColor(nextColor)
                canvasView?.requestRender()
            },
            onActivateEyedropper = {
                state.fillActive = false
                state.eyedropperActive = true
            },
            onDismiss = { state.showColorPicker = false },
        )
    }

    if (state.showLayerStudio) {
        GlassLayerStudioDialog(
            palette = palette,
            layers = state.scene.layers,
            activeLayerId = state.activeLayerId,
            currentFrame = state.currentFrame,
            onSelectLayer = { id ->
                state.activeLayerId = id
                state.refreshRenderSnapshot()
                canvasView?.requestRender()
            },
            onAddLayer = {
                state.addLayer()
                canvasView?.requestRender()
            },
            onDuplicateLayer = { id ->
                state.duplicateLayer(id)
                canvasView?.requestRender()
            },
            onMergeDown = { id ->
                state.requestArtworkEdit(ArtworkEdit.MERGE_LAYER, id)
                canvasView?.requestRender()
            },
            onDeleteLayer = { id ->
                state.requestArtworkEdit(ArtworkEdit.DELETE_LAYER, id)
                canvasView?.requestRender()
            },
            onToggleVisible = { id ->
                state.toggleLayerVisible(id)
                canvasView?.requestRender()
            },
            onToggleLocked = { id -> state.toggleLayerLocked(id) },
            onMoveLayerTo = { id, toIndex ->
                state.moveLayerTo(id, toIndex)
                canvasView?.requestRender()
            },
            onOpacityChange = { id, op ->
                state.beginLayerOpacityGesture()
                state.setLayerOpacity(id, op)
                canvasView?.requestRender()
            },
            onOpacityChangeFinished = { state.endLayerOpacityGesture() },
            onBlendModeChange = { id, mode ->
                state.setLayerBlendMode(id, mode)
                canvasView?.requestRender()
            },
            onClearCel = {
                state.requestArtworkEdit(ArtworkEdit.CLEAR_CEL)
                canvasView?.requestRender()
            },
            onFillGrid = {
                if (state.fillActiveLayerGrid()) canvasView?.requestRender()
            },
            onFillPaper = {
                if (state.fillActiveLayerPaper()) canvasView?.requestRender()
            },
            onExtractLines = {
                if (state.extractActiveLayerScannedLines()) canvasView?.requestRender()
            },
            onApplyOutline = {
                if (state.outlineActiveLayer()) canvasView?.requestRender()
            },
            onApplyFlatSteps = {
                if (state.posterizeActiveLayerFlatSteps()) canvasView?.requestRender()
            },
            onDismiss = { state.showLayerStudio = false },
        )
    }

    if (showExposureSheet) {
        GlassExposureSheet(
            state = state,
            voiceMode = animationTool == AnimationTool.VOICE,
            palette = palette,
            onSelect = navigate::select,
            onRender = { canvasView?.requestRender() },
            onDismiss = { showExposureSheet = false },
        )
    }

    if (state.showOnionSettings) {
        GlassOnionSkinDialog(
            palette = palette,
            settings = state.onionSkin,
            onChange = { nextSettings ->
                state.onionSkin = nextSettings
                state.refreshRenderSnapshot()
                canvasView?.requestRender()
            },
            onDismiss = { state.showOnionSettings = false },
        )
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
                if (view != null) {
                    state.setBusy(true)
                    gallery.saveProject(state.project, view) { result ->
                        view.post {
                            state.setBusy(false)
                            result.onSuccess { refreshGallery() }.onFailure {
                                state.reportProblem("SAVE FAILED · ${it.message ?: "ERROR"}")
                            }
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
                if (view != null) {
                    showGallery = false
                    state.setBusy(true)
                    gallery.loadEntry(entry, view) { result ->
                        view.post {
                            state.setBusy(false)
                            result.onSuccess { loaded ->
                                state.replaceProject(loaded)
                                view.requestRender()
                            }.onFailure(::reportOpenFailure)
                        }
                    }
                }
            },
            onDuplicateEntry = { entry ->
                importScope.launch {
                    val result = withContext(Dispatchers.IO) { gallery.duplicateEntry(entry) }
                    result.onSuccess { refreshGallery() }
                }
            },
            onDeleteEntry = { entry ->
                importScope.launch {
                    withContext(Dispatchers.IO) { gallery.deleteEntry(entry) }
                    refreshGallery()
                }
            },
            onDismiss = { showGallery = false },
        )
    }

    if (state.motionOpen) {
        MotionStudio(state, palette, animationTool) { canvasView?.requestRender() }
    }

    if (showAbout) {
        GlassAboutDialog(
            palette = palette,
            projectSummary = buildWorkspaceSummary(),
            onCopyReport = ::copyOfflineReport,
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

    state.pendingArtworkConfirm?.let { pending ->
        GlassArtworkConfirmDialog(
            palette = palette,
            description = pending.description,
            actionLabel = pending.actionLabel,
            onConfirm = {
                state.confirmArtworkEdit()
                canvasView?.requestRender()
            },
            onDismiss = state::cancelArtworkEdit,
        )
    }

    state.problemMessage?.let { message ->
        GlassProblemNotice(message = message, palette = palette, onTimeout = state::dismissProblem)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    state.stop()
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

/**
 * Opens [uri] to be overwritten. Plain "w" does not truncate on Android 10 and later, so
 * replacing a longer file would leave its old tail behind and corrupt the archive. Some
 * providers do not support "wt", so fall back instead of failing.
 */
private fun ContentResolver.openForReplacement(uri: Uri): OutputStream? =
    runCatching { openOutputStream(uri, "wt") }.recoverCatching { openOutputStream(uri, "w") }.getOrThrow()
