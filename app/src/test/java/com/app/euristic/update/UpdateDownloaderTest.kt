package com.app.euristic.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Resume/retry/verification behaviour against a fake transport: no network,
 * no MockWebServer dependency, sleeps recorded instead of performed.
 */
class UpdateDownloaderTest {

    private class FakeTransport(
        private val handlers: ArrayDeque<(Map<String, String>) -> TransportResponse>,
    ) : UpdateTransport {
        val requests = mutableListOf<Map<String, String>>()

        override fun get(
            url: String,
            headers: Map<String, String>,
            allowedHosts: Set<String>,
        ): TransportResponse {
            requests += headers
            check(handlers.isNotEmpty()) { "Unexpected request: $url $headers" }
            return handlers.removeFirst()(headers)
        }

        override fun cancelInFlight() = Unit
    }

    private fun response(
        status: Int,
        body: ByteArray,
        headers: Map<String, String> = emptyMap(),
    ): TransportResponse =
        TransportResponse(status, headers, ByteArrayInputStream(body))

    private val payload: ByteArray = ByteArray(10_000) { (it % 251).toByte() }

    private fun testInfo(bytes: ByteArray = payload, sha256: String = UpdateLogic.sha256Hex(bytes)) =
        UpdateInfo(
            versionName = "1.1.2",
            changelog = "",
            assetName = "Euristic-1.1.2-arm64-v8a.apk",
            abi = "arm64-v8a",
            sizeBytes = bytes.size.toLong(),
            sha256 = sha256,
            downloadUrl =
            "https://euristic.xbibzsubdo.web.id/euristic/1.1.2/" +
                "Euristic-1.1.2-arm64-v8a.apk",
            versionCode = 1122L,
        )

    private fun partFile(): File {
        val dir = Files.createTempDirectory("euristic-update-test").toFile()
        return File(dir, "Euristic-1.1.2-arm64-v8a.apk.part")
    }

    private fun download(
        transport: FakeTransport,
        part: File,
        info: UpdateInfo = testInfo(),
        etag: String? = null,
        stop: () -> DownloadStop = { DownloadStop.NONE },
        sleeps: MutableList<Long> = mutableListOf(),
    ): DownloadOutcome = UpdateDownloader(transport, sleeper = { sleeps += it }).download(
        info = info,
        partFile = part,
        initialEtag = etag,
        stopSignal = stop,
        onEtag = {},
        onProgress = { _, _ -> },
    )

    @Test
    fun `fresh download completes and verifies`() {
        val part = partFile()
        val transport = FakeTransport(
            ArrayDeque(listOf({ response(200, payload, mapOf("etag" to "\"v1\"")) })),
        )
        val outcome = download(transport, part)
        assertEquals(DownloadOutcome.Completed("\"v1\""), outcome)
        assertTrue(part.readBytes().contentEquals(payload))
        assertEquals(null, transport.requests.single()["Range"])
    }

    @Test
    fun `resume sends range and if-range and appends`() {
        val part = partFile()
        part.writeBytes(payload.copyOfRange(0, 4_000))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    { headers: Map<String, String> ->
                        assertEquals("bytes=4000-", headers["Range"])
                        assertEquals("\"v1\"", headers["If-Range"])
                        response(
                            206,
                            payload.copyOfRange(4_000, payload.size),
                            mapOf(
                                "etag" to "\"v1\"",
                                "content-range" to "bytes 4000-9999/10000",
                            ),
                        )
                    },
                ),
            ),
        )
        val outcome = download(transport, part, etag = "\"v1\"")
        assertTrue(outcome is DownloadOutcome.Completed)
        assertTrue(part.readBytes().contentEquals(payload))
    }

    @Test
    fun `server answering 200 to a range request restarts from zero`() {
        val part = partFile()
        part.writeBytes(ByteArray(4_000) { 0x7f })
        val transport = FakeTransport(
            ArrayDeque(listOf({ response(200, payload, mapOf("etag" to "\"v2\"")) })),
        )
        val outcome = download(transport, part, etag = "\"v1\"")
        assertEquals(DownloadOutcome.Completed("\"v2\""), outcome)
        assertTrue(part.readBytes().contentEquals(payload))
    }

    @Test
    fun `content-range mismatch restarts from zero`() {
        val part = partFile()
        part.writeBytes(payload.copyOfRange(0, 4_000))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    {
                        response(
                            206,
                            payload.copyOfRange(0, 6_000),
                            mapOf("content-range" to "bytes 0-5999/10000"),
                        )
                    },
                    { response(200, payload) },
                ),
            ),
        )
        val outcome = download(transport, part)
        assertTrue(outcome is DownloadOutcome.Completed)
        assertEquals(2, transport.requests.size)
        assertEquals(null, transport.requests[1]["Range"])
        assertTrue(part.readBytes().contentEquals(payload))
    }

    @Test
    fun `etag change on a 206 restarts from zero`() {
        val part = partFile()
        part.writeBytes(payload.copyOfRange(0, 4_000))
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    {
                        response(
                            206,
                            payload.copyOfRange(4_000, payload.size),
                            mapOf(
                                "etag" to "\"v2\"",
                                "content-range" to "bytes 4000-9999/10000",
                            ),
                        )
                    },
                    { response(200, payload, mapOf("etag" to "\"v2\"")) },
                ),
            ),
        )
        val outcome = download(transport, part, etag = "\"v1\"")
        assertEquals(DownloadOutcome.Completed("\"v2\""), outcome)
        assertTrue(part.readBytes().contentEquals(payload))
    }

    @Test
    fun `early eof resumes and retry backoff is exponential`() {
        val part = partFile()
        val sleeps = mutableListOf<Long>()
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    { throw IOException("connection reset") },
                    { response(200, payload.copyOfRange(0, 6_000)) },
                    {
                        response(
                            206,
                            payload.copyOfRange(6_000, payload.size),
                            mapOf("content-range" to "bytes 6000-9999/10000"),
                        )
                    },
                ),
            ),
        )
        val outcome = download(transport, part, sleeps = sleeps)
        assertTrue(outcome is DownloadOutcome.Completed)
        assertEquals(listOf(2_000L, 4_000L), sleeps)
        assertEquals("bytes=6000-", transport.requests[2]["Range"])
    }

    @Test
    fun `attempts exhaust to resumable network failure keeping the part`() {
        val part = partFile()
        part.writeBytes(payload.copyOfRange(0, 100))
        val sleeps = mutableListOf<Long>()
        val transport = FakeTransport(
            ArrayDeque(List(8) { { throw IOException("offline") } }),
        )
        val outcome = download(transport, part, sleeps = sleeps)
        assertEquals(DownloadOutcome.Failed(UpdateError.NETWORK, resumable = true), outcome)
        assertEquals(100L, part.length())
        assertEquals(
            listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L),
            sleeps,
        )
    }

    @Test
    fun `hash mismatch deletes the part and is not resumable`() {
        val part = partFile()
        val transport = FakeTransport(ArrayDeque(listOf({ response(200, payload) })))
        val outcome = download(transport, part, info = testInfo(sha256 = "0".repeat(64)))
        assertEquals(
            DownloadOutcome.Failed(UpdateError.HASH_MISMATCH, resumable = false),
            outcome,
        )
        assertFalse(part.exists())
    }

    @Test
    fun `oversize body is a size mismatch and deletes the part`() {
        val part = partFile()
        val transport = FakeTransport(
            ArrayDeque(listOf({ response(200, payload + byteArrayOf(1)) })),
        )
        val outcome = download(transport, part)
        assertEquals(
            DownloadOutcome.Failed(UpdateError.SIZE_MISMATCH, resumable = false),
            outcome,
        )
        assertFalse(part.exists())
    }

    @Test
    fun `pause keeps the part and reports progress`() {
        val part = partFile()
        var calls = 0
        val transport = FakeTransport(ArrayDeque(listOf({ response(200, payload) })))
        val outcome = download(
            transport,
            part,
            stop = {
                calls++
                if (calls > 1) DownloadStop.PAUSE else DownloadStop.NONE
            },
        )
        assertTrue(outcome is DownloadOutcome.Paused)
        assertTrue(part.exists())
    }

    @Test
    fun `cancel outcome leaves cleanup to the caller`() {
        val part = partFile()
        part.writeBytes(payload.copyOfRange(0, 10))
        val transport = FakeTransport(ArrayDeque())
        val outcome = download(transport, part, stop = { DownloadStop.CANCEL })
        assertEquals(DownloadOutcome.Cancelled, outcome)
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun `complete part verifies without any request`() {
        val part = partFile()
        part.writeBytes(payload)
        val transport = FakeTransport(ArrayDeque())
        val outcome = download(transport, part, etag = "\"v1\"")
        assertEquals(DownloadOutcome.Completed("\"v1\""), outcome)
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun `gone asset and untrusted host fail specifically`() {
        val gone = FakeTransport(ArrayDeque(listOf({ response(404, ByteArray(0)) })))
        assertEquals(
            DownloadOutcome.Failed(UpdateError.NO_RELEASE, resumable = false),
            download(gone, partFile()),
        )
        val untrusted = FakeTransport(
            ArrayDeque(listOf({ throw UntrustedHostException("https://evil.example/x") })),
        )
        assertEquals(
            DownloadOutcome.Failed(UpdateError.UNTRUSTED_HOST, resumable = false),
            download(untrusted, partFile()),
        )
    }

    @Test
    fun `persisted state round trips and corrupt state reads empty`() {
        val dir = Files.createTempDirectory("euristic-update-store").toFile()
        val file = File(dir, "state.json")
        val store = UpdateStateStore(file)
        val state = PersistedUpdate(
            info = testInfo().copy(changelog = "line1\nline2 \"quoted\""),
            etag = "\"v1\"",
            status = "paused",
            lastCheckMs = 123_456L,
            lastOfferedVersion = "1.1.2",
        )
        store.save(state)
        assertEquals(state, store.load())

        file.writeText("{corrupt")
        assertEquals(PersistedUpdate(), store.load())

        // A persisted info pointing at an untrusted host is dropped.
        store.save(state.copy(info = state.info!!.copy(downloadUrl = "https://evil.example/x")))
        assertEquals(null, store.load().info)

        // assetName becomes a path under updates/: traversal, a .part
        // name, or disagreement with versionName/abi drops the info.
        for (bad in listOf(
            state.info.copy(assetName = "../evil.apk"),
            state.info.copy(assetName = "Euristic-1.1.2-arm64-v8a.apk.part"),
            state.info.copy(assetName = "Euristic-9.9.9-arm64-v8a.apk"),
            state.info.copy(assetName = "Euristic-1.1.2-x86_64.apk"),
            state.info.copy(abi = "x86_64"),
            // versionCode ABI offset disagrees with the stored abi, and a
            // download URL on the trusted host but at the wrong path.
            state.info.copy(versionCode = 1124L),
            state.info.copy(
                downloadUrl = "https://euristic.xbibzsubdo.web.id/euristic/9.9.9/" +
                    "Euristic-1.1.2-arm64-v8a.apk",
            ),
        )) {
            store.save(state.copy(info = bad))
            assertEquals(null, store.load().info)
        }
    }

    @Test
    fun `state json from before the manifest updater loads without its offer`() {
        val dir = Files.createTempDirectory("euristic-update-store-legacy").toFile()
        val file = File(dir, "state.json")
        // Shape written by the GitHub-Releases updater: tag field, GitHub
        // download URL, no versionCode. The offer must be dropped (host no
        // longer trusted, versionCode unknown) while the check bookkeeping
        // survives, so the next check simply re-offers from the manifest.
        val legacyUrl = "https://github.com/XbibzOfficial777/Euristic/" +
            "releases/download/v1.1.2/Euristic-1.1.2-arm64-v8a.apk"
        file.writeText(
            """
            {
              "info": {
                "versionName": "1.1.2",
                "tag": "v1.1.2",
                "changelog": "notes",
                "assetName": "Euristic-1.1.2-arm64-v8a.apk",
                "abi": "arm64-v8a",
                "sizeBytes": 10000,
                "sha256": "${"a".repeat(64)}",
                "downloadUrl": "$legacyUrl"
              },
              "etag": "\"v1\"",
              "status": "paused",
              "lastCheckMs": 123456,
              "lastOfferedVersion": "1.1.2"
            }
            """.trimIndent(),
        )
        val loaded = UpdateStateStore(file).load()
        assertEquals(null, loaded.info)
        assertEquals(123_456L, loaded.lastCheckMs)
        assertEquals("1.1.2", loaded.lastOfferedVersion)
    }
}
