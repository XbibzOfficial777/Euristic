package com.app.euristic.util

import org.junit.Assert.assertEquals
import org.junit.Test

class IntegrityPolicyTest {
    private val pkg = "com.app.euristic"
    private val cert = "598f6f8fca8a13b55d56da1bcef376393f882a27fbf2fa582ed9efb41f59ab5c"
    private val previewCert =
        "29cfa4d4789d961e33308fe3848981255b729a7f8100d5b580b2e80f5508b22d"

    private fun verdict(
        debug: Boolean = false,
        packageName: String = pkg,
        certs: Collection<String> = listOf(cert),
        debuggable: Boolean = false,
    ) = IntegrityPolicy.evaluate(
        debug, packageName, certs, debuggable, pkg, cert, previewCert,
    )

    @Test
    fun officialReleasePasses() {
        assertEquals(IntegrityPolicy.Verdict.OK, verdict())
        // Colon/uppercase formatted certs still match.
        assertEquals(
            IntegrityPolicy.Verdict.OK,
            verdict(certs = listOf(cert.uppercase().chunked(2).joinToString(":"))),
        )
    }

    @Test
    fun modifiedSignatureBlocked() {
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(certs = listOf("00".repeat(32))),
        )
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(certs = emptyList()),
        )
    }

    @Test
    fun repackagedOrDebuggableBlocked() {
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(packageName = "com.app.euristic.mod"),
        )
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(debuggable = true),
        )
    }

    @Test
    fun officialPreviewPassesResignedPreviewBlocked() {
        // Our preview: .debug package + the one preview cert.
        assertEquals(
            IntegrityPolicy.Verdict.OK,
            verdict(
                debug = true,
                packageName = "com.app.euristic.debug",
                certs = listOf(previewCert),
                debuggable = true,
            ),
        )
        // Modded + re-signed preview (any other cert) blocks,
        // exactly like a modded release.
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(
                debug = true,
                packageName = "com.app.euristic.debug",
                certs = listOf("aa".repeat(32)),
                debuggable = true,
            ),
        )
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(
                debug = true,
                packageName = "com.app.euristic.debug",
                certs = emptyList(),
                debuggable = true,
            ),
        )
        // Preview cert on the release package does not pass either.
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            verdict(debug = true, certs = listOf(previewCert)),
        )
    }

    @Test fun serverMatchAllowsAndMismatchBlocks() {
        assertEquals(
            IntegrityPolicy.Verdict.OK,
            IntegrityPolicy.resolveServer(IntegrityPolicy.Verdict.BLOCKED, true),
        )
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            IntegrityPolicy.resolveServer(IntegrityPolicy.Verdict.OK, false),
        )
        // Offline: embedded verdict stands, official user not blocked.
        assertEquals(
            IntegrityPolicy.Verdict.OK,
            IntegrityPolicy.resolveServer(IntegrityPolicy.Verdict.OK, null),
        )
        assertEquals(
            IntegrityPolicy.Verdict.BLOCKED,
            IntegrityPolicy.resolveServer(IntegrityPolicy.Verdict.BLOCKED, null),
        )
    }
}
