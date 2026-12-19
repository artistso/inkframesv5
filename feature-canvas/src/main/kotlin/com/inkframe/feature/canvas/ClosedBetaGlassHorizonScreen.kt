package com.inkframe.feature.canvas

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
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
import com.inkframe.core.model.importing.ArchiveIntegrity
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
    var timingOpen by rememberSaveable { mutableStateOf(false) }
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
        state.statusMessage = "THEME · ${next.name}"
    }

    val recoveryController = remember(context, state) {
        ProjectRecoveryController(
            context = context,
            projectProvider = { state.project },
            shouldRestore = state::claimRecoveryRestore,
            onRestored = { loaded ->
                state.replaceProject(loaded)
                canvasView?.requestRender()
            },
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
                val out = runCatching { resolver.openOutputStream(uri) }.getOrNull()
                if (out == null) {
                    state.statusMessage = "COULD NOT OPEN SAVE DESTINATION"
                } else {
                    state.setBusy(true)
                    state.statusMessage = "SAVING ${snapshot.name.uppercase()}…"
                    view.saveProjectTo(snapshot, out) { result ->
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
    }

    fun openNativeArchive(view: CanvasView, bytes: ByteArray, frameActiveLayers: List<String>?) {
        state.setBusy(true)
        state.statusMessage = "OPENING ARCHIVE…"
        view.loadProjectFrom(ByteArrayInputStream(bytes)) { result ->
            view.post {
                state.setBusy(false)
                result.fold(
                    onSuccess = { loaded ->
                        state.replaceProject(loaded)
                        if (frameActiveLayers != null) state.bindFrameActiveLayers(frameActiveLayers)
                        view.requestRender()
                        state.statusMessage = "OPENED ${loaded.name.uppercase()}"
                    },
                    onFailure = { state.statusMessage = "OPEN FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
                )
            }
        }
    }

    fun openWebArchive(view: CanvasView, bytes: ByteArray) {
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
            prepared.fold(
                onSuccess = { (imported, packaged) ->
                    view.loadProjectFrom(ByteArrayInputStream(packaged)) { result ->
                        view.post {
                            state.setBusy(false)
                            result.fold(
                                onSuccess = { loaded ->
                                    state.replaceProject(loaded)
                                    state.bindFrameActiveLayers(imported.activeLayerIds)
                                    view.requestRender()
                                    state.statusMessage = imported.statusLine()
                                },
                                onFailure = { state.statusMessage = "OPEN FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
                            )
                        }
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
                        state.statusMessage = "QUARANTINED · ${error.message ?: "UNREADABLE ARCHIVE"}"
                        return@rememberLauncherForActivityResult
                    }
                    when (val decision = runCatching { ArchiveIntegrity.inspect(bytes) }.getOrElse { error ->
                        ArchiveIntegrity.Decision.Quarantine(error.message ?: "UNREADABLE ARCHIVE")
                    }) {
                        is ArchiveIntegrity.Decision.Quarantine ->
                            state.statusMessage = "QUARANTINED · ${decision.reason}"
                        is ArchiveIntegrity.Decision.Accept -> when (decision.kind) {
                            ArchiveSniffer.Kind.WEB_JSON -> openWebArchive(view, bytes)
                            ArchiveSniffer.Kind.NATIVE_ZIP -> openNativeArchive(view, bytes, frameActiveLayers = null)
                            ArchiveSniffer.Kind.UNKNOWN ->
                                state.statusMessage = "QUARANTINED · Unrecognized archive"
                        }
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
        val plan = ExportPlanner.plan(state.scene, state.project.canvas, ExportPlanner.Range.PLAYBACK)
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
        when (format) {
            ExportManager.ExportFormat.MP4 -> {
                val pfd = runCatching { resolver.openFileDescriptor(uri, "rw") }.getOrNull()
                if (pfd == null) {
                    state.setBusy(false)
                    state.statusMessage = "COULD NOT OPEN VIDEO DESTINATION"
                    return
                }
                view.exportAnimationTo(
                    plan = plan,
                    format = format,
                    out = null,
                    fd = pfd.fileDescriptor,
                    drawListFor = state::buildExportDrawList,
                    onProgress = progress,
                ) { result ->
                    runCatching { pfd.close() }
                    completed(result)
                }
            }
            ExportManager.ExportFormat.GIF, ExportManager.ExportFormat.PNG_SEQUENCE -> {
                val out = runCatching { resolver.openOutputStream(uri) }.getOrNull()
                if (out == null) {
                    state.setBusy(false)
                    state.statusMessage = "COULD NOT OPEN EXPORT DESTINATION"
                    return
                }
                view.exportAnimationTo(
                    plan = plan,
                    format = format,
                    out = out,
                    fd = null,
                    drawListFor = state::buildExportDrawList,
                    onProgress = progress,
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
        selectFrame = state::setFrame,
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
        GlassHorizonAtmosphere(
            isBlue = theme == BetaTheme.BLUE,
            glintAlpha = glintAlpha,
            modifier = Modifier.fillMaxSize(),
        )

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
            stageWidthDeltaDp = 0f
            stageHeightDeltaDp = 0f
            canvasView?.fitToScreen()
        }

        val documentAspect = state.project.canvas.aspectRatio
        val layout = GlassHorizonLayout.compute(
            widthDp = maxWidth.value,
            heightDp = maxHeight.value,
            documentAspect = documentAspect,
            zenMode = state.zenMode,
            timingOpen = timingOpen,
            scrubVisible = timelineOpen,
        )
        val canvasWidth = (layout.canvas.width.dp + stageWidthDeltaDp.dp).coerceIn(200.dp, maxWidth * 0.90f)
        val canvasHeight = (layout.canvas.height.dp + stageHeightDeltaDp.dp).coerceIn(150.dp, maxHeight * 0.84f)
        val frameWidth = canvasWidth + (GlassHorizonLayout.FRAME_PADDING_DP * 2f).dp
        val frameHeight = canvasHeight + (GlassHorizonLayout.FRAME_PADDING_DP * 2f).dp
        val frameLeft = ((maxWidth - frameWidth) / 2)
        val frameTop = layout.frame.top.dp
        fun nodeAnchor(name: String): GlassHorizonLayout.NodeAnchor =
            layout.nodes.first { it.name == name }

        if (!state.zenMode) {
            ClosedBetaTitle(
                palette = palette,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            ClosedBetaTopCluster(
                palette = palette,
                state = state,
                rippleController = rippleController,
                showAllRings = showAllRings,
                timelineOpen = timelineOpen,
                timingOpen = timingOpen,
                onFit = {
                    stageWidthDeltaDp = 0f
                    stageHeightDeltaDp = 0f
                    canvasView?.fitToScreen()
                },
                onResetRotation = { canvasView?.snapRotationZero() },
                onTogglePlayback = ::togglePlayback,
                onToggleAllRings = { showAllRings = !showAllRings },
                onToggleTimeline = { timelineOpen = !timelineOpen },
                onToggleTiming = { timingOpen = !timingOpen },
                onOpenReport = {
                    reportCopied = false
                    showReport = true
                },
                onAdjustHold = { delta -> state.adjustCurrentHold(delta) },
                onApplyTwos = {
                    state.applyAllHolds(2)
                    canvasView?.requestRender()
                },
                onReverse = {
                    state.reverseScene()
                    canvasView?.requestRender()
                },
                onPingPong = {
                    state.pingPongScene()
                    canvasView?.requestRender()
                },
                compact = layout.compactCluster,
                modifier = Modifier.align(Alignment.TopCenter).offset(y = layout.clusterTop.dp),
            )

            AnimatedVisibility(
                visible = true,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.TopCenter).offset(y = layout.hudTop.dp),
            ) {
                ClosedBetaStatusHud(
                    palette = palette,
                    text = GlassCommandPolicy.studioHud(
                        brushName = state.brush.name,
                        layerName = state.activeLayer.name,
                        opacity = state.activeLayer.opacity,
                        blendName = state.activeLayer.blendMode.displayName,
                        hold = state.currentHold,
                        frameIndex = state.currentFrame,
                        frameCount = state.scene.frameCount,
                        circular = state.project.canvas.isCircular,
                        statusMessage = state.statusMessage,
                    ),
                    modifier = Modifier.widthIn(max = maxWidth * 0.86f),
                )
            }
        } else {
            ClosedBetaPill(
                text = "EXIT ZEN",
                palette = palette,
                rippleController = rippleController,
                selected = true,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-16).dp, y = 16.dp),
                onClick = { state.zenMode = false },
            )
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

        if (!state.zenMode) {
            ClosedBetaNode(
                node = BetaNode.TOOLS,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.TOOLS,
                onToggle = { openNode = openNode.toggle(BetaNode.TOOLS) },
                actions = DefaultBrushes.all.take(6).map { brush ->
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
                        state.brush = brush
                    }
                },
                fan = Fan.RIGHT,
                baseX = nodeAnchor("TOOLS").x.dp,
                baseY = nodeAnchor("TOOLS").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.TOOLS] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.TOOLS, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.LINE,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.LINE,
                onToggle = { openNode = openNode.toggle(BetaNode.LINE) },
                actions = listOf(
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
                fan = Fan.RIGHT,
                baseX = nodeAnchor("LINE").x.dp,
                baseY = nodeAnchor("LINE").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.LINE] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.LINE, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.FRAMES,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.FRAMES,
                onToggle = { openNode = openNode.toggle(BetaNode.FRAMES) },
                actions = listOf(
                    BetaAction(id = "rail", label = "TIMELINE", glyph = "TL", selected = timelineOpen) { timelineOpen = !timelineOpen },
                    BetaAction(id = "play", label = "PLAY", glyph = "▶", selected = state.isPlaying) { togglePlayback() },
                    BetaAction(id = "add", label = "ADD", glyph = "+") { navigate.insert() },
                    BetaAction(id = "dup", label = "DUP", glyph = "DP") { state.duplicateCelToNextFrame(); canvasView?.requestRender() },
                    BetaAction(id = "copy", label = "COPY", glyph = "CP") { state.copyCel() },
                    BetaAction(id = "paste", label = "PASTE", glyph = "PS", selected = state.canPaste) { state.pasteCel(); canvasView?.requestRender() },
                    BetaAction(id = "del", label = "DEL", glyph = "×") { state.removeFrame(); canvasView?.requestRender() },
                    BetaAction(id = "loop", label = "LOOP", glyph = "∞", selected = state.scene.loop) { state.toggleLoop() },
                ),
                fan = Fan.UP,
                baseX = nodeAnchor("FRAMES").x.dp,
                baseY = nodeAnchor("FRAMES").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.FRAMES] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.FRAMES, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.LAYERS,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.LAYERS,
                onToggle = { openNode = openNode.toggle(BetaNode.LAYERS) },
                actions = listOf(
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
                fan = Fan.UP,
                baseX = nodeAnchor("LAYERS").x.dp,
                baseY = nodeAnchor("LAYERS").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.LAYERS] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.LAYERS, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.STUDIO,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.STUDIO,
                onToggle = { openNode = openNode.toggle(BetaNode.STUDIO) },
                actions = listOf(
                    BetaAction(id = "about", label = "ABOUT", glyph = "i") { showAbout = true },
                    BetaAction(id = "help", label = "HELP", glyph = "?") { showHelp = true },
                    BetaAction(id = "zen", label = "ZEN", glyph = "ZN", selected = state.zenMode) {
                        openNode = null
                        state.zenMode = !state.zenMode
                    },
                    BetaAction(id = "reset_ui", label = "RESET UI", glyph = "RS") { resetNodeLayout() },
                ),
                fan = Fan.UP,
                baseX = nodeAnchor("STUDIO").x.dp,
                baseY = nodeAnchor("STUDIO").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.STUDIO] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.STUDIO, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            // Right arc concave pucks
            ClosedBetaNode(
                node = BetaNode.COLOR,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.COLOR,
                onToggle = { openNode = openNode.toggle(BetaNode.COLOR) },
                actions = betaSwatches.mapIndexed { idx, argb ->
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
                fan = Fan.LEFT_DOWN,
                baseX = nodeAnchor("COLOR").x.dp,
                baseY = nodeAnchor("COLOR").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.COLOR] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.COLOR, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.SELECT,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.SELECT,
                onToggle = { openNode = openNode.toggle(BetaNode.SELECT) },
                actions = listOf(
                    BetaAction(id = "fill", label = "FILL", glyph = "FL", selected = state.fillActive) {
                        state.eyedropperActive = false
                        state.fillActive = !state.fillActive
                    },
                    BetaAction(id = "pick", label = "PICK", glyph = "PK", selected = state.eyedropperActive) {
                        state.fillActive = false
                        state.eyedropperActive = !state.eyedropperActive
                    },
                    BetaAction(id = "rot_l", label = "ROT -15°", glyph = "↺") { canvasView?.rotateByDegrees(-15f) },
                    BetaAction(id = "rot_r", label = "ROT +15°", glyph = "↻") { canvasView?.rotateByDegrees(15f) },
                    BetaAction(id = "rot_0", label = "ROT 0°", glyph = "0°") { canvasView?.snapRotationZero() },
                ),
                fan = Fan.UP,
                baseX = nodeAnchor("SELECT").x.dp,
                baseY = nodeAnchor("SELECT").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.SELECT] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.SELECT, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.FX,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.FX,
                onToggle = { openNode = openNode.toggle(BetaNode.FX) },
                actions = listOf(
                    BetaAction(id = "checker", label = "CHECKER", glyph = "CK", selected = state.showChecker) {
                        state.showChecker = !state.showChecker
                        canvasView?.setShowChecker(state.showChecker)
                    },
                    BetaAction(id = "circle", label = "CIRCLE", glyph = "○", selected = state.project.canvas.isCircular) {
                        state.toggleCircularCanvas()
                        canvasView?.requestRender()
                    },
                    BetaAction(id = "fit", label = "FIT", glyph = "FT") { canvasView?.fitToScreen() },
                    BetaAction(id = "zoom100", label = "100%", glyph = "1:1") { canvasView?.resetZoom() },
                    BetaAction(id = "report", label = "REPORT", glyph = "RP") {
                        reportCopied = false
                        showReport = true
                    },
                ),
                fan = Fan.LEFT,
                baseX = nodeAnchor("FX").x.dp,
                baseY = nodeAnchor("FX").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.FX] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.FX, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.GALLERY,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.GALLERY,
                onToggle = { openNode = openNode.toggle(BetaNode.GALLERY) },
                actions = listOf(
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
                fan = Fan.UP,
                baseX = nodeAnchor("GALLERY").x.dp,
                baseY = nodeAnchor("GALLERY").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.GALLERY] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.GALLERY, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.REPORT,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.REPORT,
                onToggle = { openNode = openNode.toggle(BetaNode.REPORT) },
                actions = listOf(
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
                fan = Fan.UP,
                baseX = nodeAnchor("REPORT").x.dp,
                baseY = nodeAnchor("REPORT").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.REPORT] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.REPORT, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )
            ClosedBetaNode(
                node = BetaNode.THEMES,
                palette = palette,
                rippleController = rippleController,
                open = openNode == BetaNode.THEMES,
                onToggle = { openNode = openNode.toggle(BetaNode.THEMES) },
                actions = listOf(
                    BetaAction(id = "plum", label = "PLUM", color = betaPalette(BetaTheme.PLUM).accent, selected = theme == BetaTheme.PLUM) {
                        selectTheme(BetaTheme.PLUM)
                    },
                    BetaAction(id = "blue", label = "BLUE", color = betaPalette(BetaTheme.BLUE).accent, selected = theme == BetaTheme.BLUE) {
                        selectTheme(BetaTheme.BLUE)
                    },
                ),
                fan = Fan.LEFT_UP,
                baseX = nodeAnchor("THEMES").x.dp,
                baseY = nodeAnchor("THEMES").y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.THEMES] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.THEMES, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            if (timelineOpen) {
                val rail = layout.rail
                val barW = (rail?.width ?: (maxWidth.value * 0.54f)).dp
                FloatingGlassTimeline(
                    state = state,
                    palette = palette,
                    rippleController = rippleController,
                    baseX = (rail?.left ?: ((maxWidth.value - barW.value) / 2f)).dp,
                    baseY = (rail?.top ?: (maxHeight.value - 72f)).dp,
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
                    onClose = { timelineOpen = false },
                )
            }

            if (openNode != null || timingOpen || timelineOpen) {
                CollapseAllOrb(
                    palette = palette,
                    rippleController = rippleController,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = (-18).dp, y = 72.dp),
                    onClick = {
                        openNode = null
                        timingOpen = false
                        timelineOpen = false
                    },
                )
            }
        }

        // Full-screen zero-latency prismatic fluid-mesh tap ripple overlay (never consumes input)
        PrismaticFluidMeshOverlay(
            controller = rippleController,
            modifier = Modifier.fillMaxSize(),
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
                    gallery.loadEntry(entry, view) { result ->
                        view.post {
                            state.setBusy(false)
                            result.fold(
                                onSuccess = { loaded ->
                                    state.replaceProject(loaded)
                                    view.requestRender()
                                    state.statusMessage = "OPENED ${loaded.name.uppercase()}"
                                },
                                onFailure = { err ->
                                    state.statusMessage = "OPEN FAILED · ${err.message ?: "ERROR"}"
                                },
                            )
                        }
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
