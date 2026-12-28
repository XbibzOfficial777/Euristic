package com.app.euristic.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.euristic` backup file: a ZIP archive compressed at the maximum level
 * [java.util.zip] offers ([Deflater.BEST_COMPRESSION], level 9 — "ultra"
 * within the standard library, so no extra compression dependency bloats
 * the APK). The payload JSON is written compact (no pretty-print
 * whitespace) before compression, which is where most of the size win
 * over the old plain-JSON export comes from.
 *
 * Archive layout (exactly two entries, manifest first):
 *  - `manifest.json` — format marker, versions, payload size and the
 *    SHA-256 of the payload, so a truncated/tampered/wrong file is
 *    rejected before anything is merged into the library.
 *  - `data.json` — the same backup payload the legacy `.json` export
 *    carried (library + settings, payload version 3).
 *
 * Import accepts both this archive and a legacy plain-JSON backup:
 * [decode] sniffs the ZIP magic (`PK\x03\x04`) and otherwise treats the
 * bytes as legacy JSON, so backups exported by older builds keep
 * restoring. Everything is validated before it reaches the merge:
 * entry set, sizes (zip-bomb caps), manifest fields, payload hash,
 * strict UTF-8 and payload shape.
 */
object BackupArchive {
    const val FILE_NAME = "euristic-backup.euristic"

    /**
     * MIME type handed to the SAF create-document contract. The custom
     * `.euristic` extension has no registered MIME type; asking for
     * `application/zip` makes some providers append `.zip` to the file
     * name, while `application/octet-stream` keeps `.euristic` intact.
     */
    const val MIME_TYPE = "application/octet-stream"

    const val FORMAT = "euristic-backup"
    const val FORMAT_VERSION = 1
    const val MANIFEST_ENTRY = "manifest.json"
    const val DATA_ENTRY = "data.json"

    /** Highest payload (`version` field inside data.json) we can restore. */
    const val MAX_PAYLOAD_VERSION = 3

    // Zip-bomb / memory caps. A real library backup is metadata only
    // (history is capped at 500 entries), so even a huge library stays
    // far below these; anything past them is not a Euristic backup.
    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_DATA_BYTES = 64 * 1024 * 1024

    /** 1980-01-01T00:00:00Z, the earliest time a ZIP entry can carry. */
    private const val MIN_ZIP_TIME_MS = 315_532_800_000L

    /** Decoded backup: [jsonText] is the payload, ready for the merge. */
    data class Decoded(
        val jsonText: String,
        /** True for a `.euristic` archive, false for legacy plain JSON. */
        val fromArchive: Boolean,
        val exportedAt: Long,
    )

    /**
     * Pack [payloadJson] (any formatting; it is re-serialized compact)
     * into a `.euristic` archive. Throws if the payload is not a valid
     * Euristic backup — exporting garbage must fail loudly, not produce
     * an unrestorable file.
     */
    fun encode(payloadJson: String, exportedAt: Long): ByteArray {
        val root = JSONObject(payloadJson)
        require(validatePayload(root)) { "not a Euristic backup payload" }
        val data = root.toString().toByteArray(Charsets.UTF_8)
        require(data.size <= MAX_DATA_BYTES) { "backup payload too large" }
        val manifest = JSONObject()
            .put("app", "Euristic")
            .put("format", FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("backupVersion", root.optInt("version", MAX_PAYLOAD_VERSION))
            .put("exportedAt", exportedAt)
            .put("dataEntry", DATA_ENTRY)
            .put("dataBytes", data.size)
            .put("sha256", sha256Hex(data))
            .toString()
            .toByteArray(Charsets.UTF_8)

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // Ultra compression: level 9 for every entry.
            zip.setLevel(Deflater.BEST_COMPRESSION)
            zip.setMethod(ZipOutputStream.DEFLATED)
            zip.writeEntry(MANIFEST_ENTRY, manifest, exportedAt)
            zip.writeEntry(DATA_ENTRY, data, exportedAt)
        }
        return out.toByteArray()
    }

    private fun ZipOutputStream.writeEntry(name: String, bytes: ByteArray, time: Long) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.DEFLATED
            // Pin the timestamp to the export time: no per-entry clock
            // noise, and the archive stays reproducible for a payload.
            // Clamp to the ZIP (DOS) epoch so a bogus clock cannot
            // produce an entry time some unzip tools reject.
            this.time = maxOf(time, MIN_ZIP_TIME_MS)
        }
        putNextEntry(entry)
        write(bytes)
        closeEntry()
    }

    fun isArchive(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() &&
            bytes[2] == 3.toByte() && bytes[3] == 4.toByte()

    /**
     * Decode a backup file of either format, or null when the bytes are
     * not a valid Euristic backup (wrong file, corrupt archive, hash
     * mismatch, unsupported future version, oversized, bad payload).
     */
    fun decode(bytes: ByteArray): Decoded? {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return null
        return if (isArchive(bytes)) decodeArchive(bytes) else decodeLegacyJson(bytes)
    }

    private fun decodeArchive(bytes: ByteArray): Decoded? = runCatching {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                // Exactly the two known entries: no directories, no
                // duplicates, no path traversal names, no extras a
                // future format might add (that bumps formatVersion).
                require(!entry.isDirectory) { "directory entry" }
                require(entry.name == MANIFEST_ENTRY || entry.name == DATA_ENTRY) {
                    "unexpected entry ${entry.name}"
                }
                require(entry.name !in entries) { "duplicate entry ${entry.name}" }
                val cap = if (entry.name == MANIFEST_ENTRY) {
                    MAX_MANIFEST_BYTES
                } else {
                    MAX_DATA_BYTES
                }
                // Header size can lie; the streamed read enforces the cap.
                require(entry.size < 0 || entry.size <= cap) { "entry too large" }
                entries[entry.name] = readBounded(zip, cap)
                    ?: error("entry exceeds cap")
                zip.closeEntry()
            }
        }
        val manifestBytes = entries[MANIFEST_ENTRY] ?: error("missing manifest")
        val data = entries[DATA_ENTRY] ?: error("missing data")

        val manifest = JSONObject(strictUtf8(manifestBytes))
        require(manifest.optString("app") == "Euristic") { "wrong app" }
        require(manifest.optString("format") == FORMAT) { "wrong format" }
        val formatVersion = manifest.optInt("formatVersion", -1)
        require(formatVersion in 1..FORMAT_VERSION) { "unsupported formatVersion" }
        require(manifest.optString("dataEntry") == DATA_ENTRY) { "wrong dataEntry" }
        require(manifest.optLong("dataBytes", -1L) == data.size.toLong()) {
            "data size mismatch"
        }
        val expectedHash = manifest.optString("sha256").lowercase()
        require(expectedHash.length == 64) { "bad sha256" }
        require(
            MessageDigest.isEqual(
                expectedHash.toByteArray(Charsets.US_ASCII),
                sha256Hex(data).toByteArray(Charsets.US_ASCII),
            ),
        ) { "sha256 mismatch" }
        val exportedAt = manifest.optLong("exportedAt", 0L)
        require(exportedAt >= 0L) { "bad exportedAt" }

        val jsonText = strictUtf8(data)
        val root = JSONObject(jsonText)
        require(validatePayload(root)) { "invalid payload" }
        // Manifest and payload must agree on the payload version.
        val backupVersion = manifest.optInt("backupVersion", -1)
        require(backupVersion in 1..MAX_PAYLOAD_VERSION) { "bad backupVersion" }
        if (root.has("version")) {
            require(root.optInt("version") == backupVersion) { "version mismatch" }
        }
        Decoded(jsonText, fromArchive = true, exportedAt = exportedAt)
    }.getOrNull()

    private fun decodeLegacyJson(bytes: ByteArray): Decoded? = runCatching {
        // Legacy exports are plain UTF-8 JSON; tolerate a BOM and
        // leading whitespace from hand-copied files, nothing else.
        val text = strictUtf8(bytes).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        require(text.startsWith("{")) { "not a JSON object" }
        val root = JSONObject(text)
        require(validatePayload(root)) { "invalid payload" }
        Decoded(text, fromArchive = false, exportedAt = root.optLong("exportedAt", 0L))
    }.getOrNull()

    /**
     * Shape check shared by both formats. Old backups (payload v2, no
     * settings) stay valid; a random JSON file, a future payload
     * version, or sections of the wrong type do not.
     */
    fun validatePayload(root: JSONObject): Boolean {
        if (root.has("app") && root.optString("app") != "Euristic") return false
        if (root.has("version")) {
            val version = root.opt("version") as? Number ?: return false
            if (version.toInt() !in 1..MAX_PAYLOAD_VERSION) return false
            if (version.toDouble() != version.toInt().toDouble()) return false
        }
        var sections = 0
        for (key in ARRAY_SECTIONS) {
            val value = root.opt(key) ?: continue
            if (value == JSONObject.NULL) continue
            if (value !is JSONArray) return false
            sections++
        }
        for (key in OBJECT_SECTIONS) {
            val value = root.opt(key) ?: continue
            if (value == JSONObject.NULL) continue
            if (value !is JSONObject) return false
            sections++
        }
        // An empty object (or one with only app/version) restores
        // nothing; treat it as the wrong file instead of "success".
        return sections > 0
    }

    private val ARRAY_SECTIONS =
        listOf("playlists", "favorites", "downloads", "history", "stats")
    private val OBJECT_SECTIONS = listOf("streak", "settings")

    /**
     * Read at most [maxBytes] from [input]; null when the stream holds
     * more. Used for SAF import so a huge picked file cannot OOM the
     * app before validation even starts.
     */
    fun readBounded(input: InputStream, maxBytes: Int = MAX_ARCHIVE_BYTES): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /** UTF-8 decode that rejects malformed input instead of replacing it. */
    private fun strictUtf8(bytes: ByteArray): String =
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
