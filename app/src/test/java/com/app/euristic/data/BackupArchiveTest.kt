package com.app.euristic.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.euristic` backup archive: max-compression ZIP with manifest + data,
 * strict import validation, and legacy plain-JSON compatibility.
 */
class BackupArchiveTest {

    private fun payload(version: Int = 3, songs: Int = 3): JSONObject {
        val favorites = JSONArray()
        repeat(songs) { i ->
            favorites.put(
                JSONObject()
                    .put("id", "song-$i")
                    .put("title", "Lagu contoh nomor $i")
                    .put("artist", "Artis Contoh")
                    .put("album", "Album Contoh")
                    .put("durationMs", 210_000)
                    .put("artworkUrl", "https://example.invalid/art/$i.jpg"),
            )
        }
        val root = JSONObject()
            .put("app", "Euristic")
            .put("version", version)
            .put("exportedAt", 1_700_000_000_000L)
            .put("playlists", JSONArray())
            .put("favorites", favorites)
            .put("downloads", JSONArray())
            .put("history", JSONArray())
            .put("stats", JSONArray())
            .put("streak", JSONObject().put("days", JSONArray()).put("recoveryTokens", 1))
        if (version >= 3) {
            root.put("settings", JSONObject().put("languageTag", "id"))
        }
        return root
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun entriesOf(archive: ByteArray): List<Pair<ZipEntry, ByteArray>> {
        val out = mutableListOf<Pair<ZipEntry, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                out += entry to zip.readBytes()
                zip.closeEntry()
            }
        }
        return out
    }

    /** Hand-craft an archive so validation failures can be isolated. */
    private fun craftArchive(
        manifest: JSONObject?,
        data: ByteArray?,
        extra: Pair<String, ByteArray>? = null,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.setLevel(Deflater.BEST_COMPRESSION)
            fun add(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
                zip.write(bytes)
                zip.closeEntry()
            }
            if (manifest != null) add(BackupArchive.MANIFEST_ENTRY, manifest.toString().toByteArray())
            if (data != null) add(BackupArchive.DATA_ENTRY, data)
            if (extra != null) add(extra.first, extra.second)
        }
        return out.toByteArray()
    }

    private fun manifestFor(data: ByteArray): JSONObject = JSONObject()
        .put("app", "Euristic")
        .put("format", BackupArchive.FORMAT)
        .put("formatVersion", BackupArchive.FORMAT_VERSION)
        .put("backupVersion", 3)
        .put("exportedAt", 1_700_000_000_000L)
        .put("dataEntry", BackupArchive.DATA_ENTRY)
        .put("dataBytes", data.size)
        .put("sha256", sha256Hex(data))

    @Test
    fun `archive round trip keeps payload and reports metadata`() {
        val pretty = payload().toString(2)
        val archive = BackupArchive.encode(pretty, exportedAt = 1_700_000_000_000L)

        assertTrue(BackupArchive.isArchive(archive))
        assertTrue(BackupArchive.FILE_NAME.endsWith(".euristic"))

        val decoded = BackupArchive.decode(archive)
        assertNotNull(decoded)
        assertTrue(decoded!!.fromArchive)
        assertEquals(1_700_000_000_000L, decoded.exportedAt)
        val restored = JSONObject(decoded.jsonText)
        assertEquals(3, restored.getInt("version"))
        assertEquals(3, restored.getJSONArray("favorites").length())
        assertEquals("id", restored.getJSONObject("settings").getString("languageTag"))
    }

    @Test
    fun `archive layout is manifest plus compact data, deflated`() {
        val archive = BackupArchive.encode(payload().toString(2), exportedAt = 1_700_000_000_000L)
        val entries = entriesOf(archive)

        assertEquals(
            listOf(BackupArchive.MANIFEST_ENTRY, BackupArchive.DATA_ENTRY),
            entries.map { it.first.name },
        )
        entries.forEach { (entry, _) ->
            assertEquals(ZipEntry.DEFLATED, entry.method)
            // DOS timestamps have 2-second granularity.
            assertTrue(kotlin.math.abs(entry.time - 1_700_000_000_000L) <= 2_000L)
        }
        val manifest = JSONObject(entries[0].second.decodeToString())
        val data = entries[1].second
        assertEquals("Euristic", manifest.getString("app"))
        assertEquals(BackupArchive.FORMAT, manifest.getString("format"))
        assertEquals(BackupArchive.FORMAT_VERSION, manifest.getInt("formatVersion"))
        assertEquals(3, manifest.getInt("backupVersion"))
        assertEquals(data.size, manifest.getInt("dataBytes"))
        assertEquals(sha256Hex(data), manifest.getString("sha256"))
        // Compact payload: no pretty-print whitespace survives.
        assertFalse(data.decodeToString().contains("\n"))
    }

    @Test
    fun `ultra compression beats pretty and compact json on a real library`() {
        val root = payload(songs = 400)
        val pretty = root.toString(2).toByteArray()
        val compact = root.toString().toByteArray()
        val archive = BackupArchive.encode(root.toString(2), exportedAt = 1L)
        assertTrue(
            "archive ${archive.size} !< compact ${compact.size}",
            archive.size < compact.size,
        )
        assertTrue(archive.size < pretty.size / 2)
    }

    @Test
    fun `legacy plain json backups still decode`() {
        // v3 pretty-printed export from the previous format.
        val v3 = BackupArchive.decode(payload(version = 3).toString(2).toByteArray())
        assertNotNull(v3)
        assertFalse(v3!!.fromArchive)
        assertEquals(1_700_000_000_000L, v3.exportedAt)

        // v2 export: no settings section.
        val v2 = BackupArchive.decode(payload(version = 2).toString().toByteArray())
        assertNotNull(v2)
        assertFalse(v2!!.fromArchive)

        // BOM + leading whitespace from a hand-copied file.
        val bom = "\uFEFF\n  " + payload().toString()
        assertNotNull(BackupArchive.decode(bom.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `encode rejects a payload that is not a backup`() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.encode("{}", exportedAt = 1L)
        }
        assertThrows(Exception::class.java) {
            BackupArchive.encode("not json", exportedAt = 1L)
        }
    }

    @Test
    fun `decode rejects garbage and wrong json`() {
        assertNull(BackupArchive.decode(ByteArray(0)))
        assertNull(BackupArchive.decode("hello".toByteArray()))
        assertNull(BackupArchive.decode("{}".toByteArray()))
        assertNull(BackupArchive.decode("[]".toByteArray()))
        // Another app's backup.
        val wrongApp = payload().put("app", "OtherApp")
        assertNull(BackupArchive.decode(wrongApp.toString().toByteArray()))
        // Future payload version must not be half-restored.
        val future = payload().put("version", BackupArchive.MAX_PAYLOAD_VERSION + 1)
        assertNull(BackupArchive.decode(future.toString().toByteArray()))
        // Section of the wrong type.
        val wrongType = payload().put("favorites", JSONObject())
        assertNull(BackupArchive.decode(wrongType.toString().toByteArray()))
        // Invalid UTF-8.
        assertNull(BackupArchive.decode(byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D)))
    }

    @Test
    fun `decode rejects tampered or malformed archives`() {
        val data = payload().toString().toByteArray()

        // Hash mismatch (payload swapped after manifest was written).
        val tampered = payload(songs = 4).toString().toByteArray()
        assertNull(BackupArchive.decode(craftArchive(manifestFor(data), tampered)))

        // Size mismatch.
        val badSize = manifestFor(data).put("dataBytes", data.size + 1)
        assertNull(BackupArchive.decode(craftArchive(badSize, data)))

        // Wrong format marker / future format version.
        val wrongFormat = manifestFor(data).put("format", "something-else")
        assertNull(BackupArchive.decode(craftArchive(wrongFormat, data)))
        val futureFormat = manifestFor(data)
            .put("formatVersion", BackupArchive.FORMAT_VERSION + 1)
        assertNull(BackupArchive.decode(craftArchive(futureFormat, data)))

        // Manifest/payload version disagreement.
        val versionClash = manifestFor(data).put("backupVersion", 2)
        assertNull(BackupArchive.decode(craftArchive(versionClash, data)))

        // Missing entries and unexpected extra entries.
        assertNull(BackupArchive.decode(craftArchive(null, data)))
        assertNull(BackupArchive.decode(craftArchive(manifestFor(data), null)))
        assertNull(
            BackupArchive.decode(
                craftArchive(manifestFor(data), data, "../evil.txt" to byteArrayOf(1)),
            ),
        )
        assertNull(
            BackupArchive.decode(
                craftArchive(manifestFor(data), data, "extra.json" to byteArrayOf(1)),
            ),
        )

        // Hash is honest but the payload itself is not a backup.
        val junk = "{}".toByteArray()
        assertNull(BackupArchive.decode(craftArchive(manifestFor(junk), junk)))

        // Truncated archive.
        val good = BackupArchive.encode(payload().toString(), exportedAt = 1L)
        assertNull(BackupArchive.decode(good.copyOf(good.size / 2)))
    }

    @Test
    fun `oversized manifest entry is rejected`() {
        val data = payload().toString().toByteArray()
        val manifest = manifestFor(data)
            .put("padding", "x".repeat(BackupArchive.MAX_MANIFEST_BYTES))
        assertNull(BackupArchive.decode(craftArchive(manifest, data)))
    }

    @Test
    fun `readBounded enforces its cap`() {
        val bytes = ByteArray(100) { it.toByte() }
        assertEquals(100, BackupArchive.readBounded(ByteArrayInputStream(bytes), 100)?.size)
        assertNull(BackupArchive.readBounded(ByteArrayInputStream(bytes), 99))
        assertEquals(0, BackupArchive.readBounded(ByteArrayInputStream(ByteArray(0)), 10)?.size)
    }

    @Test
    fun `validatePayload accepts old shapes and rejects empty ones`() {
        assertTrue(BackupArchive.validatePayload(payload(version = 2)))
        assertTrue(BackupArchive.validatePayload(payload(version = 3)))
        assertFalse(BackupArchive.validatePayload(JSONObject()))
        assertFalse(
            BackupArchive.validatePayload(
                JSONObject().put("app", "Euristic").put("version", 3),
            ),
        )
        assertFalse(
            BackupArchive.validatePayload(payload().put("version", "3")),
        )
    }
}
