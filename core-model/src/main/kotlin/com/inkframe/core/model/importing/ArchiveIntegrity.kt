package com.inkframe.core.model.importing

import com.inkframe.core.common.JsonParseException
import com.inkframe.core.common.JsonValue
import com.inkframe.core.common.parseJson
import com.inkframe.core.model.ProjectCodec
import com.inkframe.core.model.ProjectPackage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Checks an imported `.inkframe` archive before it can replace the open project.
 *
 * A damaged, truncated, or tampered file is quarantined: the caller keeps the
 * original bytes and the current project, and reports [Decision.Quarantine.reason].
 */
object ArchiveIntegrity {
    const val JSON_CHECKSUM_FIELD = "inkframeSha256"
    const val ZIP_CHECKSUM_ENTRY = "checksum.sha256"
    const val MAX_DECOMPRESSED_ENTRY_BYTES: Int = ArchiveSniffer.MAX_BYTES
    const val MAX_DECOMPRESSED_TOTAL_BYTES: Int = ArchiveSniffer.MAX_BYTES * 2
    private const val PLACEHOLDER = "0000000000000000000000000000000000000000000000000000000000000000"
    private const val LOCAL_HEADER = 0x04034b50
    private const val CENTRAL_HEADER = 0x02014b50
    private const val EOCD_SIGNATURE = 0x06054b50

    sealed class Decision {
        data class Accept(val kind: ArchiveSniffer.Kind) : Decision()
        data class Quarantine(val reason: String) : Decision()
    }

    fun inspect(bytes: ByteArray): Decision {
        if (bytes.isEmpty()) return Decision.Quarantine("Archive is empty")
        if (bytes.size > ArchiveSniffer.MAX_BYTES) {
            return Decision.Quarantine("Archive exceeds ${ArchiveSniffer.MAX_BYTES} bytes")
        }
        return when (ArchiveSniffer.sniff(bytes)) {
            ArchiveSniffer.Kind.WEB_JSON -> jsonDecision(bytes)
            ArchiveSniffer.Kind.NATIVE_ZIP -> zipDecision(bytes)
            ArchiveSniffer.Kind.UNKNOWN -> Decision.Quarantine("Unrecognized archive")
        }
    }

    /** Wraps a web-archive JSON object with a SHA-256 of the placeholder form. */
    fun sealJson(body: String): String {
        val trimmed = body.trim()
        require(trimmed.startsWith("{") && trimmed.endsWith("}")) { "JSON archive must be an object" }
        val sealed = "{" + "\"$JSON_CHECKSUM_FIELD\":\"$PLACEHOLDER\"," + trimmed.removePrefix("{")
        val hash = sha256(sealed.toByteArray(Charsets.UTF_8))
        return sealed.replace("\"$JSON_CHECKSUM_FIELD\":\"$PLACEHOLDER\"", "\"$JSON_CHECKSUM_FIELD\":\"$hash\"")
    }

    /** Writes a native package plus a SHA-256 manifest of every other entry. */
    fun sealZip(entries: Map<String, ByteArray>): ByteArray {
        val payload = entries.filterKeys { it != ZIP_CHECKSUM_ENTRY }
        val manifest = payload.keys.sorted().joinToString("\n") { name ->
            "${sha256(payload.getValue(name))}  $name"
        }
        return zipBytes(payload + (ZIP_CHECKSUM_ENTRY to manifest.toByteArray(Charsets.UTF_8)))
    }

    fun zipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in entries.keys.sorted()) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(entries.getValue(name))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun jsonDecision(bytes: ByteArray): Decision {
        val text = bytes.toString(Charsets.UTF_8)
        checksumProblem(text)?.let { return Decision.Quarantine(it) }
        structureProblem(text)?.let { return Decision.Quarantine(it) }
        return Decision.Accept(ArchiveSniffer.Kind.WEB_JSON)
    }

    private fun checksumProblem(text: String): String? {
        val match = CHECKSUM_REGEX.find(text) ?: return null
        val claimed = match.groupValues[1]
        val normalized = text.replaceRange(match.groups[1]!!.range, PLACEHOLDER)
        val actual = sha256(normalized.toByteArray(Charsets.UTF_8))
        return if (actual.equals(claimed, ignoreCase = true)) null else "Checksum does not match"
    }

    private fun structureProblem(text: String): String? {
        val value = try {
            parseJson(text)
        } catch (error: JsonParseException) {
            return "Malformed JSON: ${error.message}"
        }
        val obj = value as? JsonValue.Obj ?: return "Archive JSON must be an object"
        val projects = obj.entries["projects"]
        val legacy = obj.entries["project"]
        val hasProjects = projects is JsonValue.Arr && projects.items.isNotEmpty()
        val hasLegacy = legacy != null && legacy !is JsonValue.Null
        if (!hasProjects && !hasLegacy) return "Archive structure is missing projects"
        return null
    }

    private fun zipDecision(bytes: ByteArray): Decision {
        val entries = LinkedHashMap<String, ByteArray>()
        var decompressedTotal = 0
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if (name.isBlank() || name.startsWith("/") || name.contains('\\') || name.split('/').contains("..")) {
                        return Decision.Quarantine("Unsafe archive path")
                    }
                    if (name in entries) return Decision.Quarantine("Duplicate archive entry $name")
                    val data = readBoundedEntry(zip, MAX_DECOMPRESSED_TOTAL_BYTES - decompressedTotal)
                    decompressedTotal += data.size
                    entries[name] = data
                    zip.closeEntry()
                }
            }
        } catch (error: DecompressedLimitException) {
            return Decision.Quarantine(error.message ?: "Archive exceeds decompressed size limit")
        } catch (error: ZipException) {
            return Decision.Quarantine("Truncated or damaged archive")
        } catch (error: IOException) {
            return Decision.Quarantine("Truncated or damaged archive")
        } catch (error: IllegalArgumentException) {
            return Decision.Quarantine("Truncated or damaged archive")
        }
        zipCompletenessProblem(bytes, entries.keys)?.let { return Decision.Quarantine(it) }
        if ("document.json" !in entries) return Decision.Quarantine("Archive structure is missing document.json")
        val document = entries.getValue("document.json").toString(Charsets.UTF_8)
        val project = try {
            ProjectCodec.fromJsonString(document)
        } catch (error: Exception) {
            return Decision.Quarantine("Project document is invalid")
        }
        if (project.scenes.isEmpty() || project.activeScene == null) {
            return Decision.Quarantine("Project has no scenes")
        }
        if (project.scenes.any { it.layers.isEmpty() }) {
            return Decision.Quarantine("Project scene has no layers")
        }
        for (surfaceId in ProjectPackage.referencedSurfaceIds(project)) {
            val celName = "${ProjectPackage.CELS_DIR}$surfaceId.png"
            if (celName !in entries) return Decision.Quarantine("Archive is missing cel $celName")
        }
        for ((name, data) in entries) {
            if (name.startsWith("cels/") && name.endsWith(".png") && !isPng(data)) {
                return Decision.Quarantine("Damaged image $name")
            }
        }
        entries[ZIP_CHECKSUM_ENTRY]?.let { manifest ->
            checksumZipProblem(entries, manifest.toString(Charsets.UTF_8))?.let {
                return Decision.Quarantine(it)
            }
        }
        return Decision.Accept(ArchiveSniffer.Kind.NATIVE_ZIP)
    }

    private fun readBoundedEntry(zip: ZipInputStream, remainingTotal: Int): ByteArray {
        if (remainingTotal <= 0) {
            throw DecompressedLimitException("Archive exceeds decompressed size limit")
        }
        val entryLimit = minOf(MAX_DECOMPRESSED_ENTRY_BYTES, remainingTotal)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = zip.read(buffer)
            if (read < 0) break
            if (read > entryLimit - total) {
                val reason = if (total + read > MAX_DECOMPRESSED_ENTRY_BYTES) {
                    "Archive entry exceeds decompressed size limit"
                } else {
                    "Archive exceeds decompressed size limit"
                }
                throw DecompressedLimitException(reason)
            }
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    /**
     * ZipInputStream stops at the last readable local header and does not require the
     * central directory. A file cut between entries can therefore look complete.
     * The end-of-central-directory record and every listed local header must be present,
     * and the local names must match the central directory exactly.
     */
    private fun zipCompletenessProblem(bytes: ByteArray, localNames: Set<String>): String? {
        val eocd = findEocd(bytes) ?: return "Truncated or damaged archive"
        val disk = u16(bytes, eocd + 4)
        val centralDisk = u16(bytes, eocd + 6)
        val entriesOnDisk = u16(bytes, eocd + 8)
        val totalEntries = u16(bytes, eocd + 10)
        val centralSize = u32(bytes, eocd + 12)
        val centralOffset = u32(bytes, eocd + 16)
        if (disk != 0 || centralDisk != 0 || entriesOnDisk != totalEntries) {
            return "Truncated or damaged archive"
        }
        if (totalEntries == 0xffff || centralSize == 0xffffffffL || centralOffset == 0xffffffffL) {
            return "Truncated or damaged archive"
        }
        if (centralOffset < 0 || centralSize < 0 || centralOffset + centralSize != eocd.toLong()) {
            return "Truncated or damaged archive"
        }
        val centralNames = LinkedHashSet<String>()
        var cursor = centralOffset.toInt()
        val centralEnd = eocd
        repeat(totalEntries) {
            if (cursor + 46 > centralEnd || u32(bytes, cursor).toInt() != CENTRAL_HEADER) {
                return "Truncated or damaged archive"
            }
            val nameLen = u16(bytes, cursor + 28)
            val extraLen = u16(bytes, cursor + 30)
            val commentLen = u16(bytes, cursor + 32)
            val localOffset = u32(bytes, cursor + 42)
            val nameStart = cursor + 46
            val next = nameStart + nameLen + extraLen + commentLen
            if (nameLen <= 0 || next > centralEnd) return "Truncated or damaged archive"
            val name = bytes.copyOfRange(nameStart, nameStart + nameLen).toString(Charsets.UTF_8)
            if (!centralNames.add(name)) return "Truncated or damaged archive"
            if (!localHeaderMatches(bytes, localOffset, name, centralOffset)) {
                return "Truncated or damaged archive"
            }
            cursor = next
        }
        if (cursor != centralEnd) return "Truncated or damaged archive"
        if (centralNames != localNames) return "Truncated or damaged archive"
        return null
    }

    private fun localHeaderMatches(bytes: ByteArray, offset: Long, name: String, centralOffset: Long): Boolean {
        if (offset < 0 || offset + 30 > centralOffset || offset + 30 > bytes.size) return false
        val start = offset.toInt()
        if (u32(bytes, start).toInt() != LOCAL_HEADER) return false
        val nameLen = u16(bytes, start + 26)
        val nameStart = start + 30
        if (nameLen != name.length || nameStart + nameLen > bytes.size) return false
        val localName = bytes.copyOfRange(nameStart, nameStart + nameLen).toString(Charsets.UTF_8)
        return localName == name
    }

    private fun findEocd(bytes: ByteArray): Int? {
        if (bytes.size < 22) return null
        val min = maxOf(0, bytes.size - 22 - 65535)
        for (index in bytes.size - 22 downTo min) {
            if (u32(bytes, index).toInt() != EOCD_SIGNATURE) continue
            val commentLen = u16(bytes, index + 20)
            if (index + 22 + commentLen == bytes.size) return index
        }
        return null
    }

    private fun u16(bytes: ByteArray, index: Int): Int =
        (bytes[index].toInt() and 0xff) or ((bytes[index + 1].toInt() and 0xff) shl 8)

    private fun u32(bytes: ByteArray, index: Int): Long =
        (bytes[index].toLong() and 0xff) or
            ((bytes[index + 1].toLong() and 0xff) shl 8) or
            ((bytes[index + 2].toLong() and 0xff) shl 16) or
            ((bytes[index + 3].toLong() and 0xff) shl 24)

    private fun checksumZipProblem(entries: Map<String, ByteArray>, manifest: String): String? {
        val declared = LinkedHashMap<String, String>()
        for (line in manifest.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split("  ", limit = 2)
            if (parts.size != 2 || parts[0].length != 64) return "Checksum manifest is malformed"
            declared[parts[1]] = parts[0]
        }
        val payload = entries.keys.filter { it != ZIP_CHECKSUM_ENTRY }.toSet()
        if (declared.keys != payload) return "Checksum does not match archive structure"
        for ((name, hash) in declared) {
            val actual = sha256(entries.getValue(name))
            if (!actual.equals(hash, ignoreCase = true)) return "Checksum does not match"
        }
        return null
    }

    private fun isPng(data: ByteArray): Boolean {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        return data.size >= sig.size && sig.indices.all { data[it] == sig[it] }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private class DecompressedLimitException(message: String) : IOException(message)

    private val CHECKSUM_REGEX = Regex(""""inkframeSha256"\s*:\s*"([0-9a-fA-F]{64})"""")
}
