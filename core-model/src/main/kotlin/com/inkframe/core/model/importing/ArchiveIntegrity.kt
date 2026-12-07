package com.inkframe.core.model.importing

import com.inkframe.core.common.JsonParseException
import com.inkframe.core.common.JsonValue
import com.inkframe.core.common.parseJson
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
    private const val PLACEHOLDER = "0000000000000000000000000000000000000000000000000000000000000000"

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
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if (name.isBlank() || name.startsWith("/") || name.contains('\\') || name.split('/').contains("..")) {
                        return Decision.Quarantine("Unsafe archive path")
                    }
                    if (name in entries) return Decision.Quarantine("Duplicate archive entry $name")
                    entries[name] = zip.readBytes()
                    zip.closeEntry()
                }
            }
        } catch (error: ZipException) {
            return Decision.Quarantine("Truncated or damaged archive")
        } catch (error: IOException) {
            return Decision.Quarantine("Truncated or damaged archive")
        } catch (error: IllegalArgumentException) {
            return Decision.Quarantine("Truncated or damaged archive")
        }
        if ("document.json" !in entries) return Decision.Quarantine("Archive structure is missing document.json")
        val document = entries.getValue("document.json").toString(Charsets.UTF_8)
        val parsed = try {
            parseJson(document)
        } catch (error: JsonParseException) {
            return Decision.Quarantine("Malformed project JSON")
        }
        val obj = parsed as? JsonValue.Obj ?: return Decision.Quarantine("Project document must be an object")
        if (obj.entries["scenes"] !is JsonValue.Arr) {
            return Decision.Quarantine("Project structure is missing scenes")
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

    private val CHECKSUM_REGEX = Regex(""""inkframeSha256"\s*:\s*"([0-9a-fA-F]{64})"""")
}
