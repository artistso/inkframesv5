package com.inkframe.engine.gl

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.inkframe.core.common.SelectionMask
import com.inkframe.core.common.SymmetryMode
import com.inkframe.core.common.Vec2
import com.inkframe.core.common.ViewportTransform
import com.inkframe.core.model.Brush
import com.inkframe.core.model.RgbaColor
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * GLSurfaceView.Renderer that runs the paint engine on the GL thread.
 *
 * UI/input events are posted as [EngineEvent]s onto a lock-free queue and drained at
 * the start of each frame, guaranteeing all GL calls happen on the render thread.
 *
 * The renderer uses RENDERMODE_WHEN_DIRTY; [requestFrame] (via the host view) triggers
 * a redraw after input or document changes.
 */
class CanvasRenderer(
    private val context: Context,
    canvasWidth: Int,
    canvasHeight: Int,
    private val sceneProvider: () -> List<PaintEngine.LayerDrawSpec>,
    private val backgroundColorProvider: () -> RgbaColor,
    private val onEngineReady: (PaintEngine) -> Unit,
    /** Survives GL-context loss; used to re-upload artwork when the context is recreated. */
    private val backupStore: SurfaceBackupStore,
    /** Invoked (on the GL thread) after surfaces are restored following context loss. */
    private val onContextRestored: () -> Unit = {},
    val telemetry: DrawingTelemetry = DrawingTelemetry(),
) : GLSurfaceView.Renderer {

    @Volatile private var canvasWidth: Int = canvasWidth.coerceAtLeast(1)
    @Volatile private var canvasHeight: Int = canvasHeight.coerceAtLeast(1)
    private var engine: PaintEngine? = null
    private val events = ConcurrentLinkedQueue<EngineEvent>()
    private val coalescedSamples = ArrayList<InputSample>(32)
    @Volatile private var screenW = 1
    @Volatile private var screenH = 1
    @Volatile var showChecker = false
    @Volatile var isCircular = false

    /** True once at least one GL context has been created (to detect *re*-creation). */
    @Volatile private var hadContext = false

    /** Current canvas→view transform; updated from the UI thread on pan/zoom/rotate. */
    @Volatile var viewport: ViewportTransform = ViewportTransform.IDENTITY

    sealed interface EngineEvent {
        data class Begin(
            val surfaceId: Long,
            val brush: Brush,
            val color: RgbaColor,
            val sample: InputSample,
            val symmetryMode: SymmetryMode = SymmetryMode.NONE,
            val symmetryCenter: Vec2 = Vec2(0f, 0f),
            val radialCopies: Int = 8,
            val selectionMask: SelectionMask? = null,
            val alphaLock: Boolean = false,
            val quickShape: Boolean = false,
        ) : EngineEvent
        data class Extend(val sample: InputSample) : EngineEvent
        data class ExtendBatch(val samples: List<InputSample>) : EngineEvent
        data class End(val onComplete: ((Boolean) -> Unit)? = null) : EngineEvent
        /** [onComplete] receives true only when a history step was actually applied. */
        data class Undo(val onComplete: ((Boolean) -> Unit)? = null) : EngineEvent
        data class Redo(val onComplete: ((Boolean) -> Unit)? = null) : EngineEvent
        data class Run(val block: (PaintEngine) -> Unit) : EngineEvent
    }

    fun post(event: EngineEvent) { events.add(event) }

    fun updateCanvasSize(width: Int, height: Int) {
        canvasWidth = width.coerceAtLeast(1)
        canvasHeight = height.coerceAtLeast(1)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        telemetry.recordGlInfo(
            GLES30.glGetString(GLES30.GL_RENDERER),
            GLES30.glGetString(GLES30.GL_VERSION),
        )
        // A new EGL context: every prior GL surface/texture is now invalid, so always
        // build a fresh engine. The old one's GL handles are gone — nothing to release.
        val e = PaintEngine(context, canvasWidth, canvasHeight, telemetry = telemetry)
        engine = e

        val isRecreation = hadContext && backupStore.size > 0
        if (isRecreation) {
            // Context was lost and recreated: re-upload artwork from the CPU-side backup
            // instead of starting blank. The document/model state is untouched in the UI
            // layer, so only GPU pixels need restoring.
            e.restoreSurfaces(backupStore)
            onContextRestored()
        }
        hadContext = true
        e.prewarm()
        // Always notify the host so it can (re)bind callbacks to the new engine instance.
        onEngineReady(e)
        pollGlError("onSurfaceCreated")
    }

    /**
     * Backs up all live GPU surfaces into the store. Posted via the event queue so it
     * runs on the GL thread before the context is torn down (call from the View's pause).
     */
    fun backupSurfaces() {
        post(EngineEvent.Run { e -> e.backupSurfaces(backupStore) })
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = width.coerceAtLeast(1)
        screenH = height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        val e = engine ?: return
        val startNs = System.nanoTime()
        // A pass that threw midway last frame may have left clipping on.
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        val latestInputTimeMs = drainEvents(e)
        val specs = sceneProvider()
        val background = backgroundColorProvider()
        // Always re-bind the default window framebuffer before clearing; drainEvents() binds
        // offscreen cel/scratch FBOs (for stamping, compositing, and readPixels), so clearing
        // without re-binding FBO 0 would wipe the just-drawn cel/scratch to solid paper color.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glClearColor(0.09f, 0.01f, 0.07f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        e.composeAndPresent(
            specs,
            screenW,
            screenH,
            showChecker,
            background,
            viewport.inverseCoeffs(),
            isCircular,
        )
        val durationUs = ((System.nanoTime() - startNs) / 1_000L).coerceAtLeast(1L)
        telemetry.recordFrame(specs.size, durationUs)
        if (latestInputTimeMs > 0L) {
            val nowUptimeMs = android.os.SystemClock.uptimeMillis()
            val latencyMs = nowUptimeMs - latestInputTimeMs
            if (latencyMs in 0L..1_000L) {
                telemetry.recordInputLatencyUs((latencyMs * 1_000L).coerceAtLeast(durationUs))
            }
        }
        pollGlError("onDrawFrame")
    }

    private fun drainEvents(e: PaintEngine): Long {
        coalescedSamples.clear()
        var latestEventTimeMs = 0L
        fun noteSample(sample: InputSample) {
            if (sample.timeMs > latestEventTimeMs) latestEventTimeMs = sample.timeMs
        }
        fun flushCoalescedSamples() {
            if (coalescedSamples.isNotEmpty()) {
                e.extendStrokeBatch(coalescedSamples)
                coalescedSamples.clear()
            }
        }
        var didMutateGl = false
        while (true) {
            val ev = events.poll() ?: break
            didMutateGl = true
            when (ev) {
                is EngineEvent.Extend -> {
                    noteSample(ev.sample)
                    coalescedSamples.add(ev.sample)
                }
                is EngineEvent.ExtendBatch -> {
                    for (i in ev.samples.indices) noteSample(ev.samples[i])
                    coalescedSamples.addAll(ev.samples)
                }
                is EngineEvent.Begin -> {
                    flushCoalescedSamples()
                    noteSample(ev.sample)
                    e.beginStroke(
                        ev.surfaceId, ev.brush, ev.color, ev.sample,
                        symmetryMode = ev.symmetryMode,
                        symmetryCenter = ev.symmetryCenter,
                        radialCopies = ev.radialCopies,
                        selectionMask = ev.selectionMask,
                        alphaLock = ev.alphaLock,
                        quickShape = ev.quickShape,
                    )
                }
                is EngineEvent.End -> {
                    flushCoalescedSamples()
                    ev.onComplete?.invoke(e.endStroke())
                }
                is EngineEvent.Undo -> {
                    flushCoalescedSamples()
                    val applied = e.undo()
                    ev.onComplete?.invoke(applied)
                }
                is EngineEvent.Redo -> {
                    flushCoalescedSamples()
                    val applied = e.redo()
                    ev.onComplete?.invoke(applied)
                }
                is EngineEvent.Run -> {
                    flushCoalescedSamples()
                    ev.block(e)
                }
            }
        }
        flushCoalescedSamples()
        if (didMutateGl) pollGlError("drainEvents")
        return latestEventTimeMs
    }

    private fun pollGlError(op: String) {
        val err = GLES30.glGetError()
        if (err != GLES30.GL_NO_ERROR) {
            telemetry.recordGlError(op, err)
        }
    }
}
