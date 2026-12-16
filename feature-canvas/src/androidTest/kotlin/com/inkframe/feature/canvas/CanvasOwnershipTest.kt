package com.inkframe.feature.canvas

import android.app.Activity
import android.os.Bundle
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import com.inkframe.core.model.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class CanvasTestActivity : Activity() {
    val state = StudioState()
    val owners = LinkedBlockingQueue<Thread>()
    lateinit var host: FrameLayout
    lateinit var canvasView: CanvasView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("gestureFixture", false)) {
            state.replaceProject(Project(name = "Pixel", canvas = CanvasSpec(512, 512, 8),
                scenes = listOf(Scene(name = "Test", frameCount = 121,
                    holds = List(121) { if (it == 18) 2 else 1 },
                    layers = listOf(Layer(name = "Ink", cels = mapOf(18 to Cel(surfaceId = 19L))))))))
            state.setFrame(18)
        }
        host = FrameLayout(this)
        canvasView = CanvasView(
            this, state.project.canvas.widthPx, state.project.canvas.heightPx,
            sceneProvider = { state.drawSpecsSnapshot },
            strokeConfig = {
                CanvasView.StrokeConfig(state.ensureActiveCel(), state.brush, state.color)
            },
            onEngineReady = {
                state.bindEngine(it)
                owners.add(Thread.currentThread())
            },
            model = { state.project },
            activation = { state.activation },
            publishArchive = state::publishArchive,
        )
        host.addView(canvasView)
        setContentView(host)
    }
}

class CanvasOwnershipTest {
    @Test fun detachDuringSlowCleanupThenReattach() {
        ActivityScenario.launch(CanvasTestActivity::class.java).use { scenario ->
            lateinit var activity: CanvasTestActivity
            scenario.onActivity { activity = it }
            val old = checkNotNull(activity.owners.poll(20, TimeUnit.SECONDS))
            val cleaning = CountDownLatch(1)
            val release = CountDownLatch(1)
            val available = CountDownLatch(1)
            try {
                scenario.onActivity { a ->
                    a.canvasView.beforeEglCleanupForTest = {
                        cleaning.countDown()
                        release.await(30, TimeUnit.SECONDS)
                    }
                    a.host.removeView(a.canvasView)
                }
                assertTrue(cleaning.await(10, TimeUnit.SECONDS))
                scenario.onActivity { a ->
                    a.canvasView.beforeEglCleanupForTest = null
                    a.host.addView(a.canvasView)
                    fun checkSurface() {
                        if (a.canvasView.isAvailable) available.countDown()
                        else if (a.canvasView.isAttachedToWindow) {
                            a.canvasView.postOnAnimation { checkSurface() }
                        }
                    }
                    checkSurface()
                }
                assertTrue(available.await(10, TimeUnit.SECONDS))
                assertNull(activity.owners.poll(2, TimeUnit.SECONDS))
            } finally {
                release.countDown()
            }
            val next = checkNotNull(activity.owners.poll(20, TimeUnit.SECONDS))
            assertNotSame(old, next)
            old.join(2000)
            assertFalse(old.isAlive)
        }
    }

    @Test fun publicationExceptionRestoresUiAndAllowsRetry() {
        val incoming = Project(name = "Incoming", canvas = CanvasSpec(512, 512),
            scenes = listOf(Scene(name = "Scene", frameCount = 1, layers = listOf(Layer(name = "Ink")))))
        val bytes = ByteArrayOutputStream().also { out ->
            ProjectPackage.write(incoming, object : ProjectPackage.CelImageIO {
                override fun encode(surfaceId: Long): ByteArray = error("Empty layer")
                override fun decode(surfaceId: Long, bytes: ByteArray) = error("Write only")
            }, out)
        }.toByteArray()
        ActivityScenario.launch(CanvasTestActivity::class.java).use { scenario ->
            lateinit var activity: CanvasTestActivity
            scenario.onActivity { activity = it }
            checkNotNull(activity.owners.poll(20, TimeUnit.SECONDS))
            val results = LinkedBlockingQueue<Result<Project>>()
            val fault = IllegalStateException("Injected frame binding failure")
            val broken = object : AbstractList<String>() {
                override val size = 1
                override fun get(index: Int): String = throw fault
            }
            lateinit var original: Project
            lateinit var activation: Any
            lateinit var layer: String
            scenario.onActivity { a ->
                a.state.ensureActiveCel()
                a.state.copyCel()
                original = a.state.project
                activation = a.state.activation
                layer = a.state.activeLayerId
                a.canvasView.loadProjectFrom(bytes.inputStream(), broken) { results.add(it) }
            }
            assertSame(fault, checkNotNull(results.poll(20, TimeUnit.SECONDS)).exceptionOrNull())
            scenario.onActivity { a ->
                assertSame(original, a.state.project)
                assertSame(activation, a.state.activation)
                assertEquals(layer, a.state.activeLayerId)
                assertTrue(a.state.canPaste)
                assertFalse(a.state.archivePublishing)
                assertTrue(a.state.frameActiveLayerIds.isEmpty())
                a.canvasView.loadProjectFrom(bytes.inputStream()) { results.add(it) }
            }
            assertEquals(incoming.id, checkNotNull(results.poll(20, TimeUnit.SECONDS)).getOrThrow().id)
            scenario.onActivity { a ->
                assertEquals(incoming.id, a.state.project.id)
                assertFalse(a.state.archivePublishing)
                assertFalse(a.state.canPaste)
            }
        }
    }
}
