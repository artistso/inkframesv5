package com.inkframe.engine.gl

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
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
    initialCanvasWidth: Int,
    initialCanvasHeight: Int,
    private val sceneProvider: () -> List<PaintEngine.LayerDrawSpec>,
    private val backgroundColorProvider: () -> RgbaColor,
    private val onEngineReady: (PaintEngine) -> Unit,
    /** Survives GL-context loss; used to re-upload artwork when the context is recreated. */
    private val backupStore: SurfaceBackupStore,
    /** Invoked (on the GL thread) after surfaces are restored following context loss. */
    private val onContextRestored: () -> Unit = {},
    val telemetry: DrawingTelemetry = DrawingTelemetry(),
    private val switching: () -> Boolean = { false },
) : GLSurfaceView.Renderer {

    /**
     * Canvas dimensions used when a fresh [PaintEngine] is built on EGL context creation.
     * They follow the live engine after a loaded document re-dimensions it (see
     * [updateCanvasSize]) so context-loss recovery never reverts to the previous
     * document's canvas size.
     */
    @Volatile private var canvasWidth: Int = initialCanvasWidth
    @Volatile private var canvasHeight: Int = initialCanvasHeight

    private var engine: PaintEngine? = null
    @Volatile var contextEpoch: Long = 0L
        private set
    private val events = ConcurrentLinkedQueue<EngineEvent>()
    @Volatile private var screenW = 1
    @Volatile private var screenH = 1
    @Volatile var showChecker = false
    @Volatile var isCircular = false

    /** True once at least one GL context has been created (to detect *re*-creation). */
    @Volatile private var hadContext = false

    /** Current canvas→view transform; updated from the UI thread on pan/zoom/rotate. */
    @Volatile var viewport: ViewportTransform = ViewportTransform.IDENTITY

    @Volatile var placement: CelPlacement? = null
    @Volatile var onPreviewError: (Throwable) -> Unit = {}

    sealed interface EngineEvent {
        data class Begin(val surfaceId: Long, val brush: Brush, val color: RgbaColor, val sample: InputSample) : EngineEvent
        data class Extend(val sample: InputSample) : EngineEvent
        data class End(val onComplete: ((Boolean) -> Unit)? = null) : EngineEvent
        data object Undo : EngineEvent
        data object Redo : EngineEvent
        data class Run(val block: (PaintEngine) -> Unit) : EngineEvent
    }

    fun post(event: EngineEvent) {
        if (!switching()) events.add(event)
    }

    /** Loads and checked I/O must always complete their callbacks, even during publication. */
    fun postControl(block: (PaintEngine) -> Unit) {
        events.add(EngineEvent.Run(block))
    }

    /**
     * Rebinds the canvas dimensions used if this renderer must build a new engine after
     * EGL context loss. Called by the host after a loaded document re-dimensions the live
     * engine. Safe from any thread.
     */
    fun updateCanvasSize(width: Int, height: Int) {
        canvasWidth = width
        canvasHeight = height
    }

    @Synchronized override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        telemetry.recordGlInfo(
            GLES30.glGetString(GLES30.GL_RENDERER),
            GLES30.glGetString(GLES30.GL_VERSION),
        )
        // A new EGL context: every prior GL surface/texture is now invalid, so always
        // build a fresh engine. The old one's GL handles are gone — nothing to release.
        val e = PaintEngine(context, canvasWidth, canvasHeight, telemetry = telemetry)
        engine = e
        contextEpoch += 1L
        telemetry.recordEngineCanvas(e.canvasWidth, e.canvasHeight)

        val isRecreation = hadContext && backupStore.size > 0
        if (isRecreation) {
            // Context was lost and recreated: re-upload artwork from the CPU-side backup
            // instead of starting blank. The document/model state is untouched in the UI
            // layer, so only GPU pixels need restoring.
            e.restoreSurfaces(backupStore)
            onContextRestored()
        }
        hadContext = true
        // Always notify the host so it can (re)bind callbacks to the new engine instance.
        onEngineReady(e)
        pollGlError("onSurfaceCreated")
    }

    /**
     * Backs up all live GPU surfaces into the store. Posted via the event queue so it
     * runs on the GL thread before the context is torn down (call from the View's pause).
     */
    fun backupSurfaces() {
        postControl { e -> e.backupSurfaces(backupStore) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = width.coerceAtLeast(1)
        screenH = height.coerceAtLeast(1)
    }

    @Synchronized override fun onDrawFrame(gl: GL10?) {
        val e = engine ?: return
        drainEvents(e)
        if (switching()) return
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
            placement,
            onPreviewError,
        )
        telemetry.recordFrame(specs.size)
        pollGlError("onDrawFrame")
    }

    private fun drainEvents(e: PaintEngine) {
        while (true) {
            val ev = events.poll() ?: break
            when (ev) {
                is EngineEvent.Begin -> {
                    e.beginStroke(ev.surfaceId, ev.brush, ev.color, ev.sample)
                    pollGlError("beginStroke")
                }
                is EngineEvent.Extend -> {
                    e.extendStroke(ev.sample)
                    pollGlError("extendStroke")
                }
                is EngineEvent.End -> {
                    ev.onComplete?.invoke(e.endStroke())
                    pollGlError("endStroke")
                }
                EngineEvent.Undo -> e.undo()
                EngineEvent.Redo -> e.redo()
                is EngineEvent.Run -> ev.block(e)
            }
        }
    }

    private fun pollGlError(op: String) {
        val err = GLES30.glGetError()
        if (err != GLES30.GL_NO_ERROR) {
            telemetry.recordGlError(op, err)
        }
    }
}
