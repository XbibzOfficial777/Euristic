package com.app.euristic.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginWebViewTest {
    @Test
    fun `user agent drops webview markers keeps chrome version`() {
        val ua = chromeMobileUserAgent(
            "Mozilla/5.0 (Linux; Android 14; 23124RA7EO Build/UP1A.231005.007; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/124.0.6367.82 Mobile Safari/537.36",
        )
        assertEquals(
            "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.6367.82 Mobile Safari/537.36",
            ua,
        )
        assertFalse(ua.contains("wv"))
        assertFalse(ua.contains("Version/4.0"))
    }

    @Test
    fun `user agent falls back when default is missing`() {
        val ua = chromeMobileUserAgent(null)
        assertTrue(ua.contains("Chrome/120.0.0.0"))
        assertFalse(ua.contains("wv"))
    }

    @Test
    fun `main frame pinned subframe https and about blank allowed`() {
        // Captcha/auth iframes on other hosts must load (blank-page bug).
        assertTrue(
            isAllowedLoginNavigation(
                MusicService.YOUTUBE_MUSIC, "https", "newassets.hcaptcha.com", false,
            ),
        )
        assertTrue(
            isAllowedLoginNavigation(MusicService.APPLE_MUSIC, "about", null, true),
        )
        // Main frame stays on the service / identity provider hosts.
        assertTrue(
            isAllowedLoginNavigation(
                MusicService.YOUTUBE_MUSIC, "https", "accounts.google.com", true,
            ),
        )
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.YOUTUBE_MUSIC, "https", "evil.example.com", true,
            ),
        )
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.YOUTUBE_MUSIC, "http", "accounts.google.com", true,
            ),
        )
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.APPLE_MUSIC, "http", "idmsa.apple.com", false,
            ),
        )
    }

    @Test
    fun `no spotify login service and mobile ua for all`() {
        // Spotify login removed 2027-01-01; URL playlist import only.
        assertTrue(MusicService.entries.none { it.name.contains("SPOTIFY") })
        val defaultUa = "Mozilla/5.0 (Linux; Android 14; 23124RA7EO Build/UP1A; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
            "Chrome/124.0.6367.82 Mobile Safari/537.36"
        MusicService.entries.forEach { service ->
            val ua = loginUserAgent(service, defaultUa)
            assertTrue(service.name, ua.contains("Mobile"))
            assertFalse(service.name, ua.contains("wv"))
            assertFalse(service.name, ua.contains("Version/4.0"))
        }
    }

    @Test
    fun `blocked reporting only for https main frame`() {
        assertTrue(shouldReportBlockedNavigation("https", true, allowed = false))
        // App hand-off schemes and subframes stay silent.
        assertFalse(shouldReportBlockedNavigation("app", true, allowed = false))
        assertFalse(shouldReportBlockedNavigation("https", false, allowed = false))
        assertFalse(shouldReportBlockedNavigation("https", true, allowed = true))
    }

    @Test
    fun `http bot wall and server errors are reported usable 4xx are not`() {
        assertTrue(isLoginHttpError(403))
        assertTrue(isLoginHttpError(429))
        assertTrue(isLoginHttpError(500))
        assertTrue(isLoginHttpError(503))
        assertFalse(isLoginHttpError(200))
        assertFalse(isLoginHttpError(400))
        assertFalse(isLoginHttpError(401))
        assertFalse(isLoginHttpError(404))
    }

    @Test
    fun `webview error codes map to diagnostic kinds`() {
        assertEquals(LoginErrorKind.HOST_LOOKUP, loginErrorKindForWebViewCode(-2))
        assertEquals(LoginErrorKind.TIMEOUT, loginErrorKindForWebViewCode(-8))
        assertEquals(LoginErrorKind.SSL, loginErrorKindForWebViewCode(-11))
        assertEquals(LoginErrorKind.NETWORK, loginErrorKindForWebViewCode(-6))
        assertEquals(LoginErrorKind.NETWORK, loginErrorKindForWebViewCode(-7))
        assertEquals(LoginErrorKind.UNKNOWN, loginErrorKindForWebViewCode(-1))
    }

    @Test
    fun `blank probe parse threshold and reload then fail`() {
        assertEquals(123, parseLoginProbeScore("\"123|complete|2|9\""))
        assertEquals(0, parseLoginProbeScore("\"0|loading|0|3\""))
        assertEquals(-1, parseLoginProbeScore("null"))
        assertEquals(-1, parseLoginProbeScore(null))
        val probe = parseLoginProbe("\"542|complete|3|12\"")
        assertEquals(542, probe.score)
        assertEquals("complete", probe.readyState)
        assertEquals(3, probe.bodyChildren)
        assertEquals(12, probe.scripts)
        assertTrue(isLoginPageBlank(0))
        assertTrue(isLoginPageBlank(20))
        assertFalse(isLoginPageBlank(21))
        // Probe failure must not count as blank.
        assertFalse(isLoginPageBlank(-1))
        assertEquals(LoginBlankAction.WAIT, loginBlankAction(1, alreadyReloaded = false))
        // Patience: form needed ~13s even on fast CI network.
        assertEquals(LoginBlankAction.WAIT, loginBlankAction(11, alreadyReloaded = false))
        assertEquals(LoginBlankAction.RELOAD, loginBlankAction(12, alreadyReloaded = false))
        assertEquals(LoginBlankAction.WAIT, loginBlankAction(12, alreadyReloaded = true))
        assertEquals(LoginBlankAction.WAIT, loginBlankAction(29, alreadyReloaded = true))
        // Primary config blank after reload: switch rendering path
        // once before erroring; only the fallback may FAIL.
        assertEquals(
            LoginBlankAction.FALLBACK,
            loginBlankAction(30, alreadyReloaded = true, alreadyFallback = false),
        )
        assertEquals(
            LoginBlankAction.FAIL,
            loginBlankAction(30, alreadyReloaded = true, alreadyFallback = true),
        )
    }

    @Test
    fun `fallback config is software layer only`() {
        assertEquals(android.view.View.LAYER_TYPE_NONE, loginLayerType(fallback = false))
        assertEquals(
            android.view.View.LAYER_TYPE_SOFTWARE, loginLayerType(fallback = true),
        )
    }

    @Test
    fun `protected media granted only to service https hosts`() {
        val eme = android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        val mic = android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE
        // Service's own host probing Widevine: grant EME only.
        assertEquals(
            listOf(eme),
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "https", "music.youtube.com",
                arrayOf(eme, mic),
            ),
        )
        assertEquals(
            listOf(eme),
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "https", "www.youtube.com", arrayOf(eme),
            ),
        )
        // Captcha/IdP hosts and unknown hosts get nothing, even
        // though navigation to them is allowed.
        assertTrue(
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "https", "accounts.google.com", arrayOf(eme),
            ).isEmpty(),
        )
        assertTrue(
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "https", "music.youtube.com.evil.com",
                arrayOf(eme),
            ).isEmpty(),
        )
        assertTrue(
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "https", "evil.example.com", arrayOf(eme),
            ).isEmpty(),
        )
        assertTrue(
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "http", "accounts.google.com", arrayOf(eme),
            ).isEmpty(),
        )
        // Mic/camera are never granted, even on the service host.
        assertTrue(
            grantedLoginResources(
                MusicService.YOUTUBE_MUSIC, "https", "music.youtube.com",
                arrayOf(mic),
            ).isEmpty(),
        )
    }

    @Test
    fun `stale session does not capture on the form fresh or post-login does`() {
        val stale = sessionFingerprintOf(MusicService.YOUTUBE_MUSIC, "SAPISID=old; SID=x")
        assertTrue(stale.isNotBlank())
        // Same cookie, login form: keep showing the form.
        assertFalse(
            shouldCaptureSession(
                MusicService.YOUTUBE_MUSIC, stale, stale,
                "accounts.google.com", "/ServiceLogin",
            ),
        )
        assertFalse(
            shouldCaptureSession(
                MusicService.YOUTUBE_MUSIC, stale, stale,
                "accounts.google.com", "/",
            ),
        )
        // Same cookie, post-login surface: session is alive.
        assertTrue(
            shouldCaptureSession(
                MusicService.YOUTUBE_MUSIC, stale, stale,
                "music.youtube.com", "/",
            ),
        )
        // Changed cookie anywhere: fresh login.
        val fresh = sessionFingerprintOf(MusicService.YOUTUBE_MUSIC, "SAPISID=new")
        assertTrue(
            shouldCaptureSession(
                MusicService.YOUTUBE_MUSIC, stale, fresh,
                "accounts.google.com", "/ServiceLogin",
            ),
        )
        // No session never captures; fingerprint ignores non-session cookies.
        assertFalse(
            shouldCaptureSession(
                MusicService.YOUTUBE_MUSIC, "", "", "music.youtube.com", "/",
            ),
        )
        assertEquals(
            stale,
            sessionFingerprintOf(MusicService.YOUTUBE_MUSIC, "SAPISID=old; _ga=zzz"),
        )
        assertEquals(
            "",
            sessionFingerprintOf(MusicService.YOUTUBE_MUSIC, "SID=only"),
        )
    }

    @Test
    fun `cookie expiry covers domain cookies`() {
        val headers = cookieExpiryHeaders("SAPISID", "music.youtube.com")
        assertTrue(headers.contains("SAPISID=; Max-Age=0; Path=/"))
        assertTrue(headers.contains("SAPISID=; Max-Age=0; Path=/; Domain=music.youtube.com"))
        assertTrue(headers.contains("SAPISID=; Max-Age=0; Path=/; Domain=.youtube.com"))
        assertEquals(
            listOf("SAPISID=; Max-Age=0; Path=/"),
            cookieExpiryHeaders("SAPISID", ""),
        )
    }

    @Test
    fun `mixed content never always allow`() {
        // Google/Apple credential pages: fully https, block downgrade.
        assertEquals(
            android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW,
            loginMixedContentMode(MusicService.YOUTUBE_MUSIC),
        )
        assertEquals(
            android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW,
            loginMixedContentMode(MusicService.APPLE_MUSIC),
        )
        MusicService.entries.forEach { service ->
            assertFalse(
                service.name,
                loginMixedContentMode(service) ==
                    android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW,
            )
        }
    }

}
