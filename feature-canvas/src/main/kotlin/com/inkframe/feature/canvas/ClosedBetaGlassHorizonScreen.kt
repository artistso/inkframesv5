package com.inkframe.feature.canvas

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.zIndex
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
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
import com.inkframe.core.model.ArtworkEdit
import com.inkframe.core.model.ArtworkEditDecision
import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.Project
import com.inkframe.core.model.DefaultBrushes
import com.inkframe.core.model.ExportPlanner
import com.inkframe.core.model.GlassCommandPolicy
import com.inkframe.core.model.InkFrameDefaults
import com.inkframe.core.model.MediaTypes
import com.inkframe.core.model.PlaybackOps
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
    RememberCreativeChoices(state, themePreferences)
    val storedTheme = remember(themePreferences) {
        themePreferences.getString("theme", BetaTheme.PLUM.name)
    }
    var canvasView by remember { mutableStateOf<CanvasView?>(null) }
    var openNode by rememberSaveable { mutableStateOf<BetaNode?>(null) }
    var showAllRings by rememberSaveable { mutableStateOf(true) }
    var timelineOpen by rememberSaveable { mutableStateOf(false) }
    var resizing by rememberSaveable { mutableStateOf(false) }
    var timingOpen by rememberSaveable { mutableStateOf(false) }
    var showPrevious by rememberSaveable { mutableStateOf(false) }
    var showRename by rememberSaveable { mutableStateOf(false) }
    var showAnimation by rememberSaveable { mutableStateOf(false) }
    var showLayers by rememberSaveable { mutableStateOf(false) }
    var exportFailure by rememberSaveable { mutableStateOf<String?>(null) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var pendingArtworkEdit by remember { mutableStateOf<PendingArtworkEdit?>(null) }
    var theme by rememberSaveable {
        mutableStateOf(BetaTheme.entries.firstOrNull { it.name == storedTheme } ?: BetaTheme.PLUM)
    }
    var glintPulse by remember { mutableStateOf(false) }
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

    fun openNativeArchive(view: CanvasView, bytes: ByteArray) {
        state.setBusy(true)
        state.statusMessage = "OPENING ARCHIVE…"
        view.loadProjectFrom(ByteArrayInputStream(bytes)) { result ->
            state.setBusy(false)
            state.statusMessage = result.fold(
                onSuccess = { "OPENED ${it.name.uppercase()}" },
                onFailure = { "OPEN FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
            )
        }
    }

    fun openWebArchive(view: CanvasView, bytes: ByteArray) {
        state.setBusy(true)
        state.statusMessage = "OPENING ARCHIVE…"
        val ticket = view.beginOpen()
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
            if (!view.ownsOpen(ticket)) {
                state.setBusy(false)
                return@launch
            }
            prepared.fold(
                onSuccess = { (imported, packaged) ->
                    view.openArchive(ticket, { ByteArrayInputStream(packaged) }, imported.activeLayerIds) { result ->
                        state.setBusy(false)
                        state.statusMessage = result.fold(
                            onSuccess = { imported.statusLine() },
                            onFailure = { "OPEN FAILED · ${it.message ?: "UNKNOWN ERROR"}" },
                        )
                    }
                },
                onFailure = { error ->
                    view.cancelOpen()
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
                    when (ArchiveSniffer.sniff(bytes)) {
                        ArchiveSniffer.Kind.WEB_JSON -> openWebArchive(view, bytes)
                        ArchiveSniffer.Kind.NATIVE_ZIP -> openNativeArchive(view, bytes)
                        ArchiveSniffer.Kind.UNKNOWN -> state.statusMessage = "UNRECOGNIZED ARCHIVE"
                    }
                }
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val view = canvasView
        when {
            uri == null -> state.statusMessage = "Image import cancelled"
            view == null -> state.statusMessage = "Canvas not ready"
            state.isBusy -> state.statusMessage = "Finish the current operation first"
            else -> {
                val target = state.reserveImageLayer()
                val size = state.project.canvas
                val ticket = view.beginOpen()
                state.setBusy(true)
                state.statusMessage = "Importing image as a new layer…"
                importScope.launch {
                    val decoded = try {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                checkNotNull(resolver.openInputStream(uri)) { "Cannot open image" }.use {
                                    decodeImageLayer(it, size.widthPx, size.heightPx)
                                }
                            }
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        if (view.ownsOpen(ticket)) view.cancelOpen()
                        state.setBusy(false)
                        throw cancelled
                    }
                    if (!view.ownsOpen(ticket)) {
                        state.setBusy(false)
                        state.statusMessage = "Image import interrupted"
                        return@launch
                    }
                    decoded.fold(
                        onSuccess = { pixels ->
                            view.openImageLayer(ticket, target.cels.values.single().surfaceId, pixels,
                                install = { state.placeImageLayer(target) }) { result ->
                                state.setBusy(false)
                                state.statusMessage = result.fold(
                                    onSuccess = { "Imported · ${target.name} · Undo in History" },
                                    onFailure = { it.message ?: "Image import failed" },
                                )
                            }
                        },
                        onFailure = {
                            view.cancelOpen()
                            state.setBusy(false)
                            state.statusMessage = "Import failed · ${it.message ?: "Unreadable image"}"
                        },
                    )
                }
            }
        }
    }

    fun chooseImage() {
        state.stop()
        imagePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
    }

    fun runExport(format: ExportManager.ExportFormat, uri: android.net.Uri?) {
        if (uri == null) {
            state.statusMessage = "EXPORT CANCELLED"
            return
        }
        val view = canvasView ?: run {
            state.statusMessage = "CANVAS NOT READY"
            return
        }
        val plan = if (format == ExportManager.ExportFormat.PNG_STILL) {
            ExportPlanner.still(state.scene, state.project.canvas, state.currentFrame)
        } else ExportPlanner.plan(state.scene, state.project.canvas, ExportPlanner.Range.PLAYBACK)
        state.setBusy(true)
        val initialTotal = if (format == ExportManager.ExportFormat.PNG_SEQUENCE) {
            plan.pngSequenceFrameCount
        } else plan.frameCount
        state.statusMessage = "EXPORTING 0 / $initialTotal"
        val completed: (Result<Unit>) -> Unit = { result ->
            view.post {
                state.setBusy(false)
                state.statusMessage = result.fold(
                    onSuccess = { "EXPORTED ${format.name.replace('_', ' ')}" },
                    onFailure = { error ->
                        val reason = error.message?.takeIf { it.isNotBlank() }
                            ?: "Could not export. Check available space and try again."
                        exportFailure = reason
                        "EXPORT FAILED · $reason"
                    },
                )
            }
        }
        val progress: (Int, Int) -> Unit = { done, total ->
            view.post { state.statusMessage = "EXPORTING $done / $total" }
        }
        view.exportAnimationTo(
            plan, format, context.cacheDir,
            openDestination = {
                checkNotNull(resolver.openOutputStream(uri, "wt")) { "Cannot open export destination" }
            },
            drawListFor = state::buildExportDrawList,
            onProgress = progress,
            onResult = completed,
        )
    }

    val saveGif = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(MediaTypes.DocumentKind.GIF.mimeType),
    ) { runExport(ExportManager.ExportFormat.GIF, it) }
    val saveStill = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(MediaTypes.DocumentKind.PNG_STILL.mimeType),
    ) { runExport(ExportManager.ExportFormat.PNG_STILL, it) }
    val savePngs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(MediaTypes.DocumentKind.PNG_SEQUENCE.mimeType),
    ) { runExport(ExportManager.ExportFormat.PNG_SEQUENCE, it) }
    val saveVideo = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(MediaTypes.DocumentKind.MP4.mimeType),
    ) { runExport(ExportManager.ExportFormat.MP4, it) }

    fun launchExport(format: ExportManager.ExportFormat) {
        state.stop()
        val base = if (format == ExportManager.ExportFormat.PNG_STILL) {
            "${state.project.name}-${state.currentFrame + 1}"
        } else state.project.name
        val name = MediaTypes.suggestedFileName(base, format.kind)
        when (format) {
            ExportManager.ExportFormat.MP4 -> saveVideo.launch(name)
            ExportManager.ExportFormat.GIF -> saveGif.launch(name)
            ExportManager.ExportFormat.PNG_STILL -> saveStill.launch(name)
            ExportManager.ExportFormat.PNG_SEQUENCE -> savePngs.launch(name)
        }
    }

    val navigate = RenderedFrameNavigation(
        selectFrame = state::setFrame,
        insertFrame = state::insertFrame,
        requestRender = { canvasView?.requestRender() },
    )

    fun requestArtworkEdit(kind: ArtworkEdit) {
        state.stop()
        when (val decision = state.artworkEditDecision(kind)) {
            is ArtworkEditDecision.Blocked -> android.widget.Toast.makeText(
                context, decision.reason, android.widget.Toast.LENGTH_SHORT,
            ).show()
            is ArtworkEditDecision.Confirm -> pendingArtworkEdit = PendingArtworkEdit(
                kind, decision, state.project, state.activeLayerId, state.currentFrame,
            )
            ArtworkEditDecision.Ready -> {
                state.executeArtworkEdit(kind)
                canvasView?.requestRender()
            }
        }
    }

    fun flipDrawing(horizontal: Boolean) {
        val id = state.editableDrawing() ?: return
        val view = canvasView
        if (view == null) state.statusMessage = "CANVAS NOT READY"
        else view.flipCel(id, horizontal) { state.statusMessage = it }
    }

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
    ) + "\nDocument history: undo=${state.editHistory.undoLabels.size} redo=${state.editHistory.redoLabels.size}"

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
        if (!state.isPlaying || canvasView == null) return@LaunchedEffect
        val fps = state.project.canvas.fps
        val start = System.nanoTime()
        var consumed = 0L
        while (state.isPlaying) {
            val remaining = PlaybackOps.nextTickDeadlineNanos(consumed, fps) - (System.nanoTime() - start)
            if (remaining > 0L) delay((remaining + 999_999L) / 1_000_000L)
            if (!state.isPlaying) break
            val due = PlaybackOps.elapsedTicks(System.nanoTime() - start, fps)
            if (due > consumed) {
                val changed = state.advancePlayback(due - consumed)
                consumed = due
                if (changed) canvasView?.requestRender()
            }
        }
    }

    LaunchedEffect(glintPulse) {
        if (glintPulse) {
            delay(180)
            glintPulse = false
        }
    }

    BackHandler(enabled = state.zenMode || resizing || openNode != null || timingOpen || timelineOpen) {
        when {
            state.zenMode -> state.zenMode = false
            openNode != null -> openNode = null
            resizing -> resizing = false
            timingOpen -> timingOpen = false
            else -> timelineOpen = false
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.violet)
            .safeDrawingPadding(),
    ) {
        GlassHorizonAtmosphere(
            isBlue = theme == BetaTheme.BLUE,
            glintAlpha = glintAlpha,
            modifier = Modifier.fillMaxSize(),
        )

        val density = androidx.compose.ui.platform.LocalDensity.current
        var stageWidthDeltaDp by rememberSaveable { mutableStateOf(0f) }
        var stageHeightDeltaDp by rememberSaveable { mutableStateOf(0f) }
        val compact = maxHeight < 520.dp
        val header = if (compact) 46.dp else 96.dp
        val barW = (maxWidth * 0.54f).coerceIn(360.dp, 640.dp)
            .coerceAtMost((maxWidth - 24.dp).coerceAtLeast(1.dp))
        val railY = header + if (timingOpen) 40.dp else 0.dp
        val homes = remember(maxWidth, maxHeight) {
            val left = listOf(BetaNode.TOOLS, BetaNode.LINE, BetaNode.FRAMES, BetaNode.LAYERS, BetaNode.STUDIO)
            val right = listOf(BetaNode.COLOR, BetaNode.SELECT, BetaNode.FX, BetaNode.GALLERY, BetaNode.REPORT, BetaNode.THEMES)
            BetaNode.entries.associateWith { node ->
                val column = if (node in left) left else right
                val center = WorkspaceLayout.home(
                    maxWidth.value, maxHeight.value, node in right, column.indexOf(node), column.size,
                )
                Offset(center.x - 28f, center.y - 28f)
            }
        }

        // New saves use fractions of usable travel. Honour pixel offsets from older projects.
        val nodeX = WorkspaceLayout.Travel(10f, maxWidth.value - 66f)
        val nodeY = WorkspaceLayout.Travel(10f, maxHeight.value - 86f)
        val railX = WorkspaceLayout.Travel(12f, (maxWidth - barW).value - 12f)
        val railTravelY = WorkspaceLayout.Travel(12f, maxHeight.value - 64f)
        val railHome = Offset((maxWidth - barW).value / 2, railY.value)
        val px = density.density
        fun restore(key: String, home: Offset, x: WorkspaceLayout.Travel, y: WorkspaceLayout.Travel): Offset {
            val u = themePreferences.getFloat("${key}_u", Float.NaN)
            val v = themePreferences.getFloat("${key}_v", Float.NaN)
            return if (u.isFinite() && v.isFinite()) {
                (Offset(x.restore(u), y.restore(v)) - home) * px
            } else {
                Offset(themePreferences.getFloat("${key}_dx", 0f), themePreferences.getFloat("${key}_dy", 0f))
            }
        }
        fun save(key: String, home: Offset, delta: Offset, x: WorkspaceLayout.Travel, y: WorkspaceLayout.Travel) {
            val point = home + delta / px
            themePreferences.edit()
                .putFloat("${key}_u", x.fraction(point.x))
                .putFloat("${key}_v", y.fraction(point.y))
                .remove("${key}_dx").remove("${key}_dy")
                .apply()
        }
        var nodeOffsets by remember(maxWidth, maxHeight, px) {
            mutableStateOf(homes.mapValues { (node, home) -> restore("node_${node.name}", home, nodeX, nodeY) })
        }
        var timelineOffset by remember(maxWidth, maxHeight, railHome, px) {
            mutableStateOf(restore("floating_timeline", railHome, railX, railTravelY))
        }
        var detachedActionOffsets by remember(maxWidth, maxHeight, px) {
            mutableStateOf(
                buildMap<String, androidx.compose.ui.geometry.Offset> {
                    val keys = themePreferences.getStringSet("detached_action_keys", emptySet()).orEmpty()
                    keys.forEach { key ->
                        val u = themePreferences.getFloat("detach_${key}_u", Float.NaN)
                        val v = themePreferences.getFloat("detach_${key}_v", Float.NaN)
                        if (u.isFinite() && v.isFinite()) {
                            put(key, Offset(u * maxWidth.value, v * maxHeight.value) * px)
                        } else {
                            val dx = themePreferences.getFloat("detach_${key}_dx", Float.NaN)
                            val dy = themePreferences.getFloat("detach_${key}_dy", Float.NaN)
                            if (dx.isFinite() && dy.isFinite()) put(key, Offset(dx, dy))
                        }
                    }
                },
            )
        }
        fun saveNodeOffset(node: BetaNode, offset: Offset) {
            nodeOffsets = nodeOffsets + (node to offset)
            save("node_${node.name}", homes.getValue(node), offset, nodeX, nodeY)
        }
        fun saveTimelineOffset(offset: Offset) {
            timelineOffset = offset
            save("floating_timeline", railHome, offset, railX, railTravelY)
        }
        fun detachAction(key: String, offset: androidx.compose.ui.geometry.Offset) {
            val next = detachedActionOffsets + (key to offset)
            detachedActionOffsets = next
            themePreferences.edit()
                .putStringSet("detached_action_keys", next.keys.toSet())
                .putFloat("detach_${key}_u", offset.x / (maxWidth.value * px).coerceAtLeast(1f))
                .putFloat("detach_${key}_v", offset.y / (maxHeight.value * px).coerceAtLeast(1f))
                .remove("detach_${key}_dx").remove("detach_${key}_dy")
                .apply()
        }
        fun reattachAction(key: String) {
            val next = detachedActionOffsets - key
            detachedActionOffsets = next
            themePreferences.edit()
                .putStringSet("detached_action_keys", next.keys.toSet())
                .remove("detach_${key}_u").remove("detach_${key}_v")
                .remove("detach_${key}_dx")
                .remove("detach_${key}_dy")
                .apply()
        }
        fun resetNodeLayout() {
            val editor = themePreferences.edit()
            BetaNode.entries.forEach { n ->
                editor.remove("node_${n.name}_u").remove("node_${n.name}_v")
                editor.remove("node_${n.name}_dx").remove("node_${n.name}_dy")
            }
            detachedActionOffsets.keys.forEach { key ->
                editor.remove("detach_${key}_u").remove("detach_${key}_v")
                editor.remove("detach_${key}_dx").remove("detach_${key}_dy")
            }
            editor.remove("detached_action_keys")
                .remove("floating_timeline_u").remove("floating_timeline_v")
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

        val round = state.project.canvas.isCircular
        val documentAspect = if (round) 1f else state.project.canvas.aspectRatio
        val canvasWidthLimit = maxWidth * if (state.zenMode) 0.88f else 0.64f
        val canvasHeightLimit = maxHeight * if (state.zenMode) 0.86f else 0.64f
        val baseCanvasWidth = minOf(canvasWidthLimit, canvasHeightLimit * documentAspect)
        val baseCanvasHeight = baseCanvasWidth / documentAspect
        val stageStart = if (state.zenMode) 12.dp else {
            railY + (if (timelineOpen) 52.dp else 0.dp) + 24.dp
        }
        val stageEnd = maxHeight - if (state.zenMode) 12.dp else 40.dp
        val safe = frameLimits(maxWidth.value, maxHeight.value, stageStart.value, stageEnd.value,
            state.zenMode, density.density)
        val maxW = (safe.width / density.density - 28f).coerceAtLeast(1f)
        val maxH = (safe.height / density.density - 28f).coerceAtLeast(1f)
        val bounds = remember(maxW, maxH) { StageBounds(maxW, maxH) }
        val width = bounds.width(baseCanvasWidth.value + stageWidthDeltaDp)
        val height = bounds.height(baseCanvasHeight.value + stageHeightDeltaDp)
        val home = PaperArea(safe.cx, safe.cy,
            (if (round) minOf(width, height) else width) * density.density,
            (if (round) minOf(width, height) else height) * density.density)

        ClosedBetaStage(
            resizing = resizing,
            state = state,
            palette = palette,
            rippleController = rippleController,
            home = home,
            safe = safe,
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
                val (w, h) = if (round) {
                    val diameter = minOf(bounds.width(baseCanvasWidth.value + stageWidthDeltaDp),
                        bounds.height(baseCanvasHeight.value + stageHeightDeltaDp))
                    val next = (diameter + if (proportional) (dw + dh) / 2f else dw + dh)
                        .coerceIn(minOf(150f, maxW, maxH), minOf(maxW, maxH))
                    next to next
                } else bounds.resize(
                    bounds.width(baseCanvasWidth.value + stageWidthDeltaDp),
                    bounds.height(baseCanvasHeight.value + stageHeightDeltaDp),
                    dw, dh, proportional,
                )
                stageWidthDeltaDp = w - baseCanvasWidth.value
                stageHeightDeltaDp = h - baseCanvasHeight.value
            },
            onRotateDeltaDeg = { deltaDeg -> canvasView?.rotateByDegrees(deltaDeg) },
            onResetRotation = { canvasView?.snapRotationZero() },
            onCanvasReady = { view ->
                canvasView = view
                recoveryController.attach(view)
            },
            onArtworkChanged = state::markArtworkModified,
        )

        val selecting = canvasView?.lasso
        if (selecting != null) {
            LassoBar(state, selecting, palette, Modifier.align(Alignment.TopCenter).offset(y = 8.dp).zIndex(9f))
        } else if (!state.zenMode) {
            if (!compact) ClosedBetaTitle(
                palette = palette,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            if (!compact) ClosedBetaPill(
                text = "ZEN", palette = palette, rippleController = rippleController,
                modifier = Modifier.align(Alignment.TopStart).offset(16.dp, 12.dp).zIndex(3f),
                onClick = { openNode = null; state.zenMode = true },
            )
            ClosedBetaTopCluster(
                resizing = resizing,
                onToggleResize = { openNode = null; resizing = !resizing },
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
                onToggleAllRings = { resizing = false; showAllRings = !showAllRings },
                onToggleTimeline = { timelineOpen = !timelineOpen },
                onToggleTiming = { timingOpen = !timingOpen },
                onOpenAnimation = {
                    state.stop()
                    showAnimation = true
                },
                onOpenHistory = {
                    state.stop()
                    showHistory = true
                },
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
                modifier = Modifier.align(Alignment.TopCenter).offset(y = header - 38.dp),
            )
        } else {
            ClosedBetaPill(
                text = "EXIT ZEN",
                palette = palette,
                rippleController = rippleController,
                selected = true,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-16).dp, y = 16.dp).zIndex(7f),
                onClick = { state.zenMode = false },
            )
        }

        if (!state.zenMode && selecting == null) {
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
                            state.chooseBrush(if (state.brush.id == brush.id) state.brush else brush)
                            state.showBrushSettings = true
                        },
                    ) {
                        state.chooseBrush(if (state.brush.id == brush.id) state.brush else brush)
                    }
                } + brushBranch(state),
                baseX = homes.getValue(BetaNode.TOOLS).x.dp,
                baseY = homes.getValue(BetaNode.TOOLS).y.dp,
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
                        state.updateOnionSkin { it.copy(enabled = !it.enabled) }
                    },
                    BetaAction(id = "clear", label = "CLEAR", glyph = "CL") {
                        requestArtworkEdit(ArtworkEdit.CLEAR_CEL)
                    },
                    BetaAction(id = "undo", label = "UNDO", glyph = "↶", selected = state.canUndo) { canvasView?.undo() },
                    BetaAction(id = "redo", label = "REDO", glyph = "↷", selected = state.canRedo) { canvasView?.redo() },
                ),
                baseX = homes.getValue(BetaNode.LINE).x.dp,
                baseY = homes.getValue(BetaNode.LINE).y.dp,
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
                    branch("cels", "CE", listOf(
                        BetaAction("dup", "DUP", "DP") { requestArtworkEdit(ArtworkEdit.DUPLICATE_CEL) },
                        BetaAction("copy", "COPY", "CP") { state.copyCel() },
                        BetaAction("cut", "CUT", "CT") { requestArtworkEdit(ArtworkEdit.CUT_CEL) },
                        BetaAction("paste", "PASTE", "PS", state.canPaste) { requestArtworkEdit(ArtworkEdit.PASTE_CEL) },
                        BetaAction("del", "DELETE", "×") { requestArtworkEdit(ArtworkEdit.DELETE_FRAME) },
                    )),
                    timingBranch(state) { showAnimation = true },
                ),
                baseX = homes.getValue(BetaNode.FRAMES).x.dp,
                baseY = homes.getValue(BetaNode.FRAMES).y.dp,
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
                    BetaAction(id = "stack", label = "STACK", glyph = "ST") {
                        state.stop()
                        showLayers = true
                    },
                    BetaAction(id = "add", label = "ADD", glyph = "+") { state.addLayer(); canvasView?.requestRender() },
                    BetaAction("image", "IMAGE", "IM") { chooseImage() },
                    BetaAction(id = "next", label = "NEXT", glyph = "NX") {
                        val layers = state.scene.layers
                        val current = layers.indexOfFirst { it.id == state.activeLayerId }.coerceAtLeast(0)
                        state.selectLayer(layers[(current + 1) % layers.size].id)
                    },
                    BetaAction(id = "lock", label = if (state.activeLayer.locked) "UNLOCK" else "LOCK", glyph = "LK", selected = state.activeLayer.locked) {
                        state.toggleLayerLocked(state.activeLayerId)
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
                    BetaAction(id = "del", label = "DELETE", glyph = "×") { requestArtworkEdit(ArtworkEdit.DELETE_LAYER) },
                ),
                baseX = homes.getValue(BetaNode.LAYERS).x.dp,
                baseY = homes.getValue(BetaNode.LAYERS).y.dp,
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
                    BetaAction("name", "RENAME", "Aa") { showRename = true },
                    BetaAction(id = "about", label = "ABOUT", glyph = "i") { showAbout = true },
                    BetaAction(id = "help", label = "HELP", glyph = "?") { showHelp = true },
                    BetaAction(id = "zen", label = "ZEN", glyph = "ZN", selected = state.zenMode) {
                        openNode = null
                        state.zenMode = !state.zenMode
                    },
                    BetaAction(id = "reset_ui", label = "RESET UI", glyph = "RS") { resetNodeLayout() },
                ),
                baseX = homes.getValue(BetaNode.STUDIO).x.dp,
                baseY = homes.getValue(BetaNode.STUDIO).y.dp,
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
                } + BetaAction("mix", "MIX", "+") { state.showColorPicker = true },
                baseX = homes.getValue(BetaNode.COLOR).x.dp,
                baseY = homes.getValue(BetaNode.COLOR).y.dp,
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
                    BetaAction("lasso", "LASSO", "◌") {
                        openNode = null
                        resizing = false
                        val view = canvasView
                        if (view == null) state.statusMessage = "Canvas not ready"
                        else view.beginLasso(state, with(density) { 24.dp.toPx() })
                    },
                    branch("flip", "↔", listOf(
                        BetaAction("flip_x", "FLIP X", "↔") { flipDrawing(true) },
                        BetaAction("flip_y", "FLIP Y", "↕") { flipDrawing(false) },
                    )),
                    BetaAction(id = "rot_l", label = "ROT -15°", glyph = "↺") { canvasView?.rotateByDegrees(-15f) },
                    BetaAction(id = "rot_r", label = "ROT +15°", glyph = "↻") { canvasView?.rotateByDegrees(15f) },
                    BetaAction(id = "rot_0", label = "ROT 0°", glyph = "0°") { canvasView?.snapRotationZero() },
                ),
                baseX = homes.getValue(BetaNode.SELECT).x.dp,
                baseY = homes.getValue(BetaNode.SELECT).y.dp,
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
                baseX = homes.getValue(BetaNode.FX).x.dp,
                baseY = homes.getValue(BetaNode.FX).y.dp,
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
                    BetaAction("image", "IMAGE", "IM") { chooseImage() },
                    BetaAction("previous", "RECOVER", "↶") { showPrevious = true },
                    branch("export", "EX", listOf(
                        BetaAction("gif", "GIF", "GF") { launchExport(ExportManager.ExportFormat.GIF) },
                        BetaAction("mp4", "VIDEO", "MP") { launchExport(ExportManager.ExportFormat.MP4) },
                        BetaAction("still", "STILL", "PN") { launchExport(ExportManager.ExportFormat.PNG_STILL) },
                        BetaAction("png", "PNG ZIP", "ZP") { launchExport(ExportManager.ExportFormat.PNG_SEQUENCE) },
                    )),
                ),
                baseX = homes.getValue(BetaNode.GALLERY).x.dp,
                baseY = homes.getValue(BetaNode.GALLERY).y.dp,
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
                    branch("view", "VW", listOf(
                        BetaAction("fit", "FIT", "FT") { canvasView?.fitToScreen() },
                        BetaAction("actual", "100%", "1:1") { canvasView?.resetZoom() },
                        branch("rotate", "↻", listOf(-90, -15, 15, 90).map { angle ->
                            BetaAction("turn_$angle", "$angle°", if (angle < 0) "↶" else "↷") {
                                canvasView?.rotateByDegrees(angle.toFloat())
                            }
                        }),
                    )),
                    branch("export", "EX", listOf(
                        BetaAction("still", "STILL", "PN") { launchExport(ExportManager.ExportFormat.PNG_STILL) },
                        BetaAction("gif", "GIF", "GF") { launchExport(ExportManager.ExportFormat.GIF) },
                        BetaAction("video", "VIDEO", "MP") { launchExport(ExportManager.ExportFormat.MP4) },
                        BetaAction("sequence", "PNG ZIP", "ZP") { launchExport(ExportManager.ExportFormat.PNG_SEQUENCE) },
                    )),
                    BetaAction(id = "history", label = "HISTORY", glyph = "HI") {
                        state.stop()
                        showHistory = true
                    },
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
                baseX = homes.getValue(BetaNode.REPORT).x.dp,
                baseY = homes.getValue(BetaNode.REPORT).y.dp,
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
                baseX = homes.getValue(BetaNode.THEMES).x.dp,
                baseY = homes.getValue(BetaNode.THEMES).y.dp,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                dragOffsetPx = nodeOffsets[BetaNode.THEMES] ?: androidx.compose.ui.geometry.Offset.Zero,
                onDragOffsetChange = { saveNodeOffset(BetaNode.THEMES, it) },
                detachedOffsetsPx = detachedActionOffsets,
                onDetachAction = ::detachAction,
                onReattachAction = ::reattachAction,
            )

            if (timelineOpen) {
                FloatingGlassTimeline(
                    state = state,
                    palette = palette,
                    rippleController = rippleController,
                    baseX = (maxWidth - barW) / 2,
                    baseY = railY,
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

            if (!compact && (openNode != null || timingOpen || timelineOpen)) {
                CollapseAllOrb(
                    palette = palette,
                    rippleController = rippleController,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = (-18).dp, y = 16.dp),
                    onClick = {
                        openNode = null
                        timingOpen = false
                        timelineOpen = false
                    },
                )
            }
        }

        StudioFeedback(state, palette, Modifier.align(Alignment.BottomCenter).offset(y = (-78).dp).zIndex(8f))

        // Full-screen zero-latency prismatic fluid-mesh tap ripple overlay (never consumes input)
        PrismaticFluidMeshOverlay(
            controller = rippleController,
            modifier = Modifier.fillMaxSize(),
        )
    }

    exportFailure?.let { reason ->
        GlassExportFailure(reason, palette) { exportFailure = null }
    }

    if (showHistory) {
        GlassHistoryDialog(
            state = state,
            palette = palette,
            onPixelUndo = { canvasView?.undo() },
            onPixelRedo = { canvasView?.redo() },
            onDismiss = { showHistory = false },
        )
    }

    if (showLayers) {
        GlassLayersDialog(
            state = state,
            palette = palette,
            onDelete = { requestArtworkEdit(ArtworkEdit.DELETE_LAYER) },
            onOpenHistory = {
                showLayers = false
                showHistory = true
            },
            onDismiss = { showLayers = false },
        )
    }

    pendingArtworkEdit?.let { pending ->
        GlassArtworkConfirmation(
            decision = pending.decision,
            palette = palette,
            onDismiss = { pendingArtworkEdit = null },
            onConfirm = {
                pendingArtworkEdit = null
                if (pending.project == state.project && pending.layerId == state.activeLayerId &&
                    pending.frame == state.currentFrame && state.executeArtworkEdit(pending.kind, confirmed = true)
                ) {
                    canvasView?.requestRender()
                } else {
                    android.widget.Toast.makeText(context, "Artwork changed · review the edit again.", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (state.showColorPicker) ColorMixer(state, palette, themePreferences)
    if (showRename) RenameProject(state, palette) { showRename = false }

    if (showPrevious) {
        GlassModalShell("Previous autosave", "LOCAL RECOVERY", palette, { showPrevious = false }) {
            androidx.compose.material3.Text(
                "Replace this project with the previous autosave? Unsaved changes and undo history will be lost. Save a copy first if you need them.",
                color = Color.White,
            )
            ModalPill("RESTORE PREVIOUS", palette, true) {
                showPrevious = false
                state.stop()
                recoveryController.restorePrevious()
            }
            ModalPill("CANCEL", palette, false) { showPrevious = false }
        }
    }
    if (showAnimation) {
        GlassAnimationDialog(
            state = state,
            palette = palette,
            onRender = { canvasView?.requestRender() },
            onOpenHistory = {
                showAnimation = false
                showHistory = true
            },
            onDismiss = { showAnimation = false },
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
                        state.setBusy(false)
                        state.statusMessage = result.fold(
                            onSuccess = { "OPENED ${it.name.uppercase()}" },
                            onFailure = { "OPEN FAILED · ${it.message ?: "ERROR"}" },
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

private data class PendingArtworkEdit(
    val kind: ArtworkEdit,
    val decision: ArtworkEditDecision.Confirm,
    val project: Project,
    val layerId: String,
    val frame: Int,
)
