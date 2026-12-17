package com.inkframe.engine.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import androidx.test.platform.app.InstrumentationRegistry
import com.inkframe.core.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Device only. Each invocation creates a new unshared EGL context. */
class ArchiveEglTest {
    private fun withGl(block: () -> Unit) {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display, IntArray(1), 0, IntArray(1), 0))
        val configs = arrayOfNulls<EGLConfig>(1)
        val configAttrs = intArrayOf(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, 0x40, EGL_NONE)
        check(eglChooseConfig(display, configAttrs, 0, configs, 0, 1, IntArray(1), 0))
        val config = checkNotNull(configs[0])
        val ctx = eglCreateContext(display, config, EGL_NO_CONTEXT,
            intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
        val surface = eglCreatePbufferSurface(display, config,
            intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0)
        try {
            check(eglMakeCurrent(display, surface, surface, ctx))
            block()
        } finally {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            eglDestroySurface(display, surface)
            eglDestroyContext(display, ctx)
            eglTerminate(display)
        }
    }

    private fun document(w: Int, h: Int) = Project(name = "Test", canvas = CanvasSpec(w, h),
        scenes = listOf(Scene(name = "Scene", frameCount = 2, layers = listOf(
            Layer(name = "Ink", cels = mapOf(0 to Cel(surfaceId = 10), 1 to Cel(surfaceId = 11))),
        ))))

    private fun archive(doc: Project, corrupt: Boolean, w: Int = doc.canvas.widthPx, h: Int = doc.canvas.heightPx): ByteArray {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.setPixel(0, 0, Color.RED)
        bitmap.setPixel(w - 1, h - 1, Color.BLUE)
        val png = ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return ByteArrayOutputStream().also { out ->
            ProjectPackage.write(doc, object : ProjectPackage.CelImageIO {
                override fun encode(surfaceId: Long) =
                    if (corrupt && surfaceId == 11L) byteArrayOf(1) else png.toByteArray()
                override fun decode(surfaceId: Long, bytes: ByteArray) = error("Write only")
            }, out)
        }.toByteArray()
    }

    private fun verify(engine: PaintEngine, first: Int, last: Int) {
        val bytes = checkNotNull(engine.celImageIO().encode(10))
        val image = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        try {
            assertEquals(engine.canvasWidth, image.width)
            assertEquals(engine.canvasHeight, image.height)
            assertEquals(first, image.getPixel(0, 0))
            assertEquals(last, image.getPixel(image.width - 1, image.height - 1))
        } finally {
            image.recycle()
        }
    }

    @Test fun rejectSecondCelThenSwitchAndRecreateBeforePause() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val backup = SurfaceBackupStore()
        val a = document(1024, 768)
        val b = document(512, 512)
        withGl {
            val engine = PaintEngine(context, 1024, 768)
            assertTrue(engine.floodFill(10, 0, 0, RgbaColor.WHITE))
            engine.backupSurfaces(backup)
            val old = backup.get(10)
            for (doc in listOf(a, b)) {
                val error = runCatching { engine.loadArchive(archive(doc, true).inputStream(), backup) }.exceptionOrNull()
                assertTrue(error?.message.orEmpty().contains("cel 11"))
                assertEquals(1024, engine.canvasWidth)
                assertEquals(768, engine.canvasHeight)
                assertSame(old, backup.get(10))
                verify(engine, Color.WHITE, Color.WHITE)
                assertTrue(engine.undo())
                verify(engine, 0, 0)
                assertTrue(engine.redo())
                verify(engine, Color.WHITE, Color.WHITE)
                ProjectPackage.write(a, engine.celImageIO(), ByteArrayOutputStream())
            }
            val staged = engine.stageArchive(archive(b, false).inputStream())
            assertEquals(512, staged.loaded.project.canvas.widthPx)
            assertEquals(1024, engine.canvasWidth)
            assertSame(old, backup.get(10))
            verify(engine, Color.WHITE, Color.WHITE)
            staged.abort(contextStillCurrent = true)
            assertSame(old, backup.get(10))
            assertTrue(engine.undo())
            verify(engine, 0, 0)
            assertTrue(engine.redo())
            verify(engine, Color.WHITE, Color.WHITE)
            val uploads = mutableListOf<Long>()
            engine.archiveUploadX = { id ->
                uploads += id
                // Force glTexSubImage2D itself to fail after executing the first upload.
                if (id == 11L) b.canvas.widthPx else 0
            }
            val uploadFailure = runCatching {
                engine.loadArchive(archive(b, false).inputStream(), backup)
            }.exceptionOrNull()
            assertEquals(listOf(10L, 11L), uploads)
            assertTrue(uploadFailure?.message.orEmpty().contains("GL upload failed for cel 11"))
            assertEquals(1024, engine.canvasWidth)
            assertEquals(768, engine.canvasHeight)
            assertSame(old, backup.get(10))
            verify(engine, Color.WHITE, Color.WHITE)
            assertTrue(engine.undo())
            verify(engine, 0, 0)
            assertTrue(engine.redo())
            verify(engine, Color.WHITE, Color.WHITE)
            engine.archiveUploadX = { 0 }
            for (doc in listOf(b, a, document(512, 768), document(768, 512), b)) {
                engine.loadArchive(archive(doc, false).inputStream(), backup)
                assertEquals(doc.canvas.widthPx, engine.canvasWidth)
                assertEquals(doc.canvas.heightPx, engine.canvasHeight)
                assertFalse(engine.canUndo)
                verify(engine, Color.RED, Color.BLUE)
            }
        }
        repeat(3) {
            withGl {
                val engine = PaintEngine(context, 512, 512)
                assertEquals(2, engine.restoreSurfaces(backup))
                verify(engine, Color.RED, Color.BLUE)
                engine.backupSurfaces(backup)
            }
        }
        withGl {
            val engine = PaintEngine(context, 512, 512)
            for ((w, h) in listOf(256 to 128, 1024 to 768)) {
                val loaded = engine.loadArchive(archive(b, false, w, h).inputStream(), backup)
                assertEquals(listOf(10L, 11L), loaded.normalized)
                verify(engine, Color.RED, Color.TRANSPARENT)
                if (w < 512) assertEquals(Color.BLUE, backup.get(10)!!.argb[(h - 1) * 512 + w - 1])
            }
        }
    }

    @Test fun widePaperUsesOneRadiusWithoutCroppingTheStoredCel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        withGl {
            val engine = PaintEngine(context, 128, 72)
            assertTrue(engine.floodFill(10, 0, 0, RgbaColor.WHITE))
            fun redAt(x: Float, y: Float, circle: Boolean): Int {
                // The one-pixel EGL surface samples the document at exactly (x, y).
                engine.composeAndPresent(listOf(PaintEngine.LayerDrawSpec(10, 1f, 0)),
                    1, 1, false, RgbaColor.WHITE, floatArrayOf(1f, 0f, x - .5f, y - .5f), circle)
                val pixel = java.nio.ByteBuffer.allocateDirect(4)
                android.opengl.GLES30.glReadPixels(0, 0, 1, 1, android.opengl.GLES30.GL_RGBA,
                    android.opengl.GLES30.GL_UNSIGNED_BYTE, pixel)
                return pixel.get(0).toInt() and 255
            }
            assertTrue(redAt(16f, 36f, false) > 240)
            assertTrue(redAt(16f, 36f, true) < 48)
            assertTrue(redAt(112f, 36f, true) < 48)
            assertTrue(redAt(29f, 36f, true) > 240)
            assertTrue(redAt(64f, 1f, true) > 240)
            assertTrue(redAt(16f, 36f, false) > 240)
            verify(engine, Color.WHITE, Color.WHITE)
            assertTrue(engine.undo())
            verify(engine, 0, 0)
        }
    }

    @Test fun movePreviewsAreTemporaryAndCommitRoundTrips() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        withGl {
            val engine = PaintEngine(context, 512, 512)
            val doc = document(512, 512)
            engine.loadArchive(archive(doc, false).inputStream(), SurfaceBackupStore())
            val area = com.inkframe.core.common.IntRect(0, 0, 1, 1)
            assertEquals(area, engine.inkBounds(10, area))
            val move = CelPlacement(10, area, dx = 131f, dy = 47f)
            fun bytes(id: Long) = checkNotNull(engine.celImageIO().encode(id))
            val original = bytes(10)
            val other = bytes(11)
            repeat(6) { engine.transformed(move.copy(dx = it * 7f)) }
            assertArrayEquals(original, bytes(10))
            assertFalse(engine.canUndo)
            assertTrue(runCatching { engine.applyPlacement(move.copy(dx = -1f)) }.isFailure)
            assertArrayEquals(original, bytes(10))
            assertTrue(engine.applyPlacement(move))
            val applied = bytes(10)
            val image = checkNotNull(BitmapFactory.decodeByteArray(applied, 0, applied.size))
            assertEquals(Color.TRANSPARENT, image.getPixel(0, 0))
            assertEquals(Color.RED, image.getPixel(131, 47))
            assertEquals(Color.BLUE, image.getPixel(511, 511))
            image.recycle()
            assertEquals(1, engine.undoStack.undoCount)
            assertTrue(engine.undo())
            assertArrayEquals(original, bytes(10))
            assertTrue(engine.redo())
            assertArrayEquals(applied, bytes(10))
            assertArrayEquals(other, bytes(11))
            val saved = ByteArrayOutputStream().also { ProjectPackage.write(doc, engine.celImageIO(), it) }
            engine.loadArchive(saved.toByteArray().inputStream(), SurfaceBackupStore())
            assertArrayEquals(applied, bytes(10))
            engine.release()
        }
    }
}
