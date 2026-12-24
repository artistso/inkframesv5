package com.inkframe.core.model.importing

import com.inkframe.core.model.BlendMode
import com.inkframe.core.model.CanvasSpec
import com.inkframe.core.model.Cel
import com.inkframe.core.model.Layer
import com.inkframe.core.model.Project
import com.inkframe.core.model.RgbaColor
import com.inkframe.core.model.Scene
import com.inkframe.core.model.web.Gallery
import java.util.UUID
import com.inkframe.core.model.web.BlendMode as WebBlendMode
import com.inkframe.core.model.web.Layer as WebLayer
import com.inkframe.core.model.web.Project as WebProject

/**
 * Read-only conversion from a historical frame-local web archive into the native project.
 *
 * A track continues only when the same stack slot still has the same name, visibility,
 * opacity, and blend. A differently named layer becomes its own track, and imported
 * tracks do not hold the previous frame's pixels. The original archive is never modified.
 */
object WebArchiveImporter {
    data class Imported(
        val project: Project,
        val rasters: Map<Long, IntArray>,
        val activeLayerIds: List<String>,
        val notes: List<String>,
    ) {
        fun statusLine(): String {
            val extra = if (notes.isEmpty()) "" else " · ${notes.size} NOTES"
            return "OPENED ${project.name.uppercase()}$extra"
        }
    }

    class UnsupportedArchiveException(message: String) : IllegalArgumentException(message)

    fun importActive(gallery: Gallery): Imported {
        if (gallery.projects.isEmpty()) {
            throw UnsupportedArchiveException("No projects in archive")
        }
        val index = gallery.active.coerceIn(0, gallery.projects.lastIndex)
        val imported = import(gallery.projects[index])
        val notes = imported.notes.toMutableList()
        if (gallery.projects.size > 1) {
            notes += "Opened project ${index + 1} of ${gallery.projects.size}; other gallery projects were left unread"
        }
        return imported.copy(notes = notes)
    }

    fun import(source: WebProject): Imported {
        val notes = mutableListOf<String>()
        val width = source.w.coerceIn(1, 16384)
        val height = source.h.coerceIn(1, 16384)
        val fps = source.fps.coerceIn(1, 120)
        if (width != source.w || height != source.h) notes += "Canvas size was clamped to ${width}x$height"
        if (fps != source.fps) notes += "Frame rate was clamped to $fps"
        val circular = source.canvasShape == com.inkframe.core.model.web.CanvasShape.CIRCLE
        if (circular) {
            notes += "Canvas shape circle is restored on the native stage"
        }

        val order = mutableListOf<Track>()
        val occupants = mutableListOf<Track?>()
        val activeLayerIds = ArrayList<String>(source.frames.size)
        val rasters = LinkedHashMap<Long, IntArray>()
        var nextSurface = 1L

        source.frames.forEachIndexed { frameIndex, frame ->
            val chosen = ArrayList<Track>(frame.layers.size)
            frame.layers.forEachIndexed { slot, webLayer ->
                val layerSignature = signature(webLayer)
                val occupant = occupants.getOrNull(slot)
                val track = if (
                    occupant != null &&
                    occupant.signature == layerSignature &&
                    occupant.lastFrame == frameIndex - 1
                ) {
                    occupant
                } else {
                    val created = Track(
                        id = "import-${order.size + 1}",
                        name = webLayer.name.ifBlank { "Layer ${order.size + 1}" },
                        signature = layerSignature,
                    )
                    val after = when {
                        occupant != null -> order.indexOf(occupant)
                        else -> (slot - 1 downTo 0)
                            .firstNotNullOfOrNull { occupants.getOrNull(it) }
                            ?.let { order.indexOf(it) }
                            ?: -1
                    }
                    order.add((after + 1).coerceIn(0, order.size), created)
                    created
                }
                while (occupants.size <= slot) occupants.add(null)
                occupants[slot] = track
                track.lastFrame = frameIndex
                val pixels = webLayer.pixels
                if (pixels != null && pixels.size == width * height && pixels.any { it != 0 }) {
                    val surface = nextSurface++
                    track.cels[frameIndex] = surface
                    rasters[surface] = pixels.copyOf()
                }
                chosen += track
            }
            val activeSlot = frame.active.coerceIn(0, (frame.layers.size - 1).coerceAtLeast(0))
            activeLayerIds += chosen.getOrNull(activeSlot)?.id ?: order.firstOrNull()?.id ?: "import-1"
        }

        val background = source.background
        val backgroundLayer = background?.pixels?.takeIf { it.size == width * height && it.any { pixel -> pixel != 0 } }?.let { pixels ->
            val surface = nextSurface++
            rasters[surface] = pixels.copyOf()
            Layer(
                id = "import-background",
                name = "Static Background",
                opacity = background.opacity.toFloat().coerceIn(0f, 1f),
                visible = background.visible,
                blendMode = toNativeBlend(background.blend),
                holdPrevious = true,
                cels = mapOf(0 to Cel(id = "cel-background", surfaceId = surface)),
            )
        }

        val layers = ArrayList<Layer>()
        if (backgroundLayer != null) layers += backgroundLayer
        for (track in order) {
            layers += Layer(
                id = track.id,
                name = track.name,
                opacity = track.signature.opacity,
                visible = track.signature.visible,
                blendMode = track.signature.blend,
                holdPrevious = false,
                cels = track.cels.mapValues { (_, surface) ->
                    Cel(id = "cel-$surface", surfaceId = surface)
                },
            )
        }
        if (layers.isEmpty()) {
            layers += Layer(id = "import-1", name = "Layer 1", holdPrevious = false)
        }

        val frameCount = source.frames.size.coerceAtLeast(1)
        val holds = List(frameCount) { index ->
            source.holds.getOrElse(index) { 1 }.coerceIn(Scene.MIN_HOLD, Scene.MAX_HOLD)
        }
        val scene = Scene(
            id = "import-scene",
            name = "Scene 1",
            frameCount = frameCount,
            layers = layers,
            playbackRange = 0 until frameCount,
            loop = true,
            holds = holds,
        )
        val project = Project(
            id = UUID.randomUUID().toString(),
            name = source.name.ifBlank { "Canvas" },
            canvas = CanvasSpec(
                widthPx = width,
                heightPx = height,
                fps = fps,
                backgroundColor = parsePaper(source.paper),
                isCircular = circular,
            ),
            scenes = listOf(scene),
            activeSceneId = scene.id,
        )
        return Imported(
            project = project,
            rasters = rasters,
            activeLayerIds = List(frameCount) { index -> activeLayerIds.getOrElse(index) { layers.first().id } },
            notes = notes,
        )
    }

    private data class Signature(
        val name: String,
        val visible: Boolean,
        val opacity: Float,
        val blend: BlendMode,
    )

    private class Track(
        val id: String,
        val name: String,
        val signature: Signature,
        var lastFrame: Int = -1,
        val cels: MutableMap<Int, Long> = linkedMapOf(),
    )

    private fun signature(layer: WebLayer): Signature = Signature(
        name = layer.name.ifBlank { "Layer" },
        visible = layer.visible,
        opacity = layer.opacity.toFloat().coerceIn(0f, 1f),
        blend = toNativeBlend(layer.blend),
    )

    private fun toNativeBlend(mode: WebBlendMode): BlendMode = when (mode) {
        WebBlendMode.SOURCE_OVER -> BlendMode.NORMAL
        WebBlendMode.MULTIPLY -> BlendMode.MULTIPLY
        WebBlendMode.SCREEN -> BlendMode.SCREEN
        WebBlendMode.OVERLAY -> BlendMode.OVERLAY
        WebBlendMode.DARKEN -> BlendMode.DARKEN
        WebBlendMode.LIGHTEN -> BlendMode.LIGHTEN
        WebBlendMode.DIFFERENCE -> BlendMode.DIFFERENCE
        // These four used to fail closed; the native compositor now implements the
        // full 19-mode W3C set (see BlendMath), so web archives keep their look.
        WebBlendMode.COLOR_DODGE -> BlendMode.COLOR_DODGE
        WebBlendMode.COLOR_BURN -> BlendMode.COLOR_BURN
        WebBlendMode.HARD_LIGHT -> BlendMode.HARD_LIGHT
        WebBlendMode.SOFT_LIGHT -> BlendMode.SOFT_LIGHT
    }

    private fun parsePaper(paper: String): RgbaColor {
        val hex = paper.trim().removePrefix("#")
        val rgb = hex.toIntOrNull(16)
        if (hex.length != 6 || rgb == null) return RgbaColor.fromArgb(0xFFFFF0F3.toInt())
        return RgbaColor.fromArgb((0xFF shl 24) or rgb)
    }
}
