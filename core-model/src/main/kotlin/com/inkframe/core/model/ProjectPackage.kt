package com.inkframe.core.model

import com.inkframe.core.model.importing.ArchiveSniffer
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Reads and writes the `.inkframe` project package: a ZIP archive laid out as
 *
 * ```
 *   document.json          structural model (ProjectCodec JSON)
 *   cels/<surfaceId>.png    one image per cel surface (RGBA)
 * ```
 *
 * Pixel encoding/decoding is delegated to a [CelImageIO] so this class stays
 * platform-independent (the Android implementation bridges GPU surfaces <-> PNG, while
 * tests can supply an in-memory fake). The packaging/zip logic here is plain JVM and is
 * unit-tested directly.
 */
object ProjectPackage {

    const val DOCUMENT_ENTRY = "document.json"
    const val CELS_DIR = "cels/"
    const val EXTENSION = "inkframe"
    private const val SEALED_MARKER = "inkframe-format-2"
    private const val IMAGE_MANIFEST = "cel-images.txt"

    /** Bridges cel surface ids to/from encoded image bytes (PNG). */
    interface CelImageIO {
        /** Returns PNG bytes for the cel [surfaceId], or null to skip writing it. */
        fun encode(surfaceId: Long): ByteArray?
        /** Restores a cel surface from PNG [bytes] under the given [surfaceId]. */
        fun decode(surfaceId: Long, bytes: ByteArray)
    }

    /** The set of cel surface ids referenced anywhere in [project]. */
    fun referencedSurfaceIds(project: Project): Set<Long> =
        project.scenes
            .flatMap { it.layers }
            .flatMap { it.cels.values }
            .map { it.surfaceId }
            .toSet()

    /**
     * Writes [project] and all of its referenced cel images to [out] as a ZIP.
     * The stream is NOT closed (caller owns it).
     */
    fun write(project: Project, io: CelImageIO, out: OutputStream) {
        val zip = ZipOutputStream(out)

        zip.putNextEntry(ZipEntry(SEALED_MARKER))
        zip.closeEntry()

        // 1) document.json
        zip.putNextEntry(ZipEntry(DOCUMENT_ENTRY))
        zip.write(ProjectCodec.toJsonString(project, pretty = true).toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        // 2) cels/<surfaceId>.png
        val encoded = mutableListOf<Long>()
        for (surfaceId in referencedSurfaceIds(project).sorted()) {
            val bytes = io.encode(surfaceId) ?: continue
            zip.putNextEntry(ZipEntry("$CELS_DIR$surfaceId.png"))
            zip.write(bytes)
            zip.closeEntry()
            encoded += surfaceId
        }

        // Declares explicitly which cels had actual image data. A missing image must
        // not be interpreted as an intentional empty cel in a new-format archive.
        zip.putNextEntry(ZipEntry(IMAGE_MANIFEST))
        zip.write(encoded.joinToString("\n").toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.finish()
    }

    /**
     * Reads a project from a ZIP [input], restoring cel images via [io]. The stream is
     * NOT closed (caller owns it). Returns the decoded [Project]; cel pixels are pushed
     * into [io] as they are read.
     *
     * [onDocumentParsed] runs once, after `document.json` has been decoded and **before**
     * any cel pixels are pushed into [io]. Hosts use it to bind their pixel target to the
     * loaded document — for example resizing the GL engine to the document's canvas — so
     * decoded cels land at the document's dimensions instead of the previously open
     * project's. If it throws, reading aborts before any pixel work.
     */
    fun read(
        io: CelImageIO,
        input: InputStream,
        onDocumentParsed: ((Project) -> Unit)? = null,
    ): Project {
        var document: Project? = null
        val pendingCels = LinkedHashMap<Long, ByteArray>()
        var sealed = false
        var manifest: ByteArray? = null
        // Charge the expanded payloads, including duplicate entries. Leave space for
        // the growing stream buffer, its copy and the parsed model before staging.
        var remaining = Runtime.getRuntime().run {
            ((maxMemory() - totalMemory() + freeMemory()) / 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        fun payload(stream: InputStream): ByteArray {
            check(remaining > 0) { "Archive exceeds available memory" }
            return ArchiveSniffer.readBounded(stream, remaining).also { remaining -= it.size }
        }

        val zip = ZipInputStream(input)
        while (true) {
            val entry = zip.nextEntry ?: break
            val name = entry.name
            when {
                name == SEALED_MARKER -> {
                    check(!sealed) { "Duplicate archive marker" }
                    sealed = true
                }
                name == IMAGE_MANIFEST -> {
                    check(manifest == null) { "Duplicate cel image manifest" }
                    manifest = payload(zip)
                }
                name == DOCUMENT_ENTRY -> {
                    check(document == null) { "Duplicate document" }
                    document = ProjectCodec.fromJsonString(payload(zip).toString(Charsets.UTF_8))
                }
                name.startsWith(CELS_DIR) && name.endsWith(".png") -> {
                    val id = name.removePrefix(CELS_DIR).removeSuffix(".png").toLongOrNull()
                    if (id != null) {
                        check(id !in pendingCels) { "Duplicate image for cel $id" }
                        pendingCels[id] = payload(zip)
                    }
                }
            }
            zip.closeEntry()
        }

        val project = document ?: error("Package is missing $DOCUMENT_ENTRY")
        val referenced = referencedSurfaceIds(project)
        if (sealed || manifest != null) {
            val manifestText = checkNotNull(manifest) { "Missing cel image manifest" }.toString(Charsets.UTF_8)
            val declared = if (manifestText.isEmpty()) emptyList() else manifestText.lines().map(String::toLong)
            check(declared.size == declared.toSet().size &&
                declared.all { it in referenced } && declared.toSet() == pendingCels.keys) {
                "Cel images do not match the manifest"
            }
        }
        onDocumentParsed?.invoke(project)
        // Push pixels for cels the document actually references (ignore legacy orphans).
        for ((id, bytes) in pendingCels) {
            if (id in referenced) io.decode(id, bytes)
        }
        return project
    }

    /** Reads only the document (skips images) — handy for project browser previews. */
    fun readDocumentOnly(input: InputStream): Project {
        val zip = ZipInputStream(input)
        while (true) {
            val entry = zip.nextEntry ?: break
            if (entry.name == DOCUMENT_ENTRY) {
                return ProjectCodec.fromJsonString(ArchiveSniffer.readBounded(zip).toString(Charsets.UTF_8))
            }
            zip.closeEntry()
        }
        error("Package is missing $DOCUMENT_ENTRY")
    }
}
