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
                MusicService.SPOTIFY, "https", "newassets.hcaptcha.com", false,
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
        assertTrue(
            isAllowedLoginNavigation(
                MusicService.SPOTIFY, "https", "accounts.google.com", true,
            ),
        )
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.SPOTIFY, "https", "evil.example.com", true,
            ),
        )
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.SPOTIFY, "http", "accounts.spotify.com", true,
            ),
        )
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.APPLE_MUSIC, "http", "idmsa.apple.com", false,
            ),
        )
    }

    @Test
    fun `spotify uses responsive mobile ua and accounts root not web player`() {
        val defaultUa = "Mozilla/5.0 (Linux; Android 14; 23124RA7EO Build/UP1A; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
            "Chrome/124.0.6367.82 Mobile Safari/537.36"
        val ua = loginUserAgent(MusicService.SPOTIFY, defaultUa)
        // Responsive mobile Chrome UA, no WebView markers: the
        // desktop UA served a non-responsive layout on the phone.
        assertTrue(ua.contains("Mobile"))
        assertTrue(ua.contains("Android 14"))
        assertFalse(ua.contains("wv"))
        assertFalse(ua.contains("Version/4.0"))
        assertFalse(loginUsesDesktopUa(MusicService.SPOTIFY, fallback = false))
        // Google/Apple keep the mobile Chrome UA.
        assertTrue(loginUserAgent(MusicService.YOUTUBE_MUSIC, defaultUa).contains("Mobile"))
        assertTrue(loginUserAgent(MusicService.APPLE_MUSIC, defaultUa).contains("Mobile"))
        // Root entry: no continue into the black web-player shell.
        assertEquals("https://accounts.spotify.com/en/login", MusicService.SPOTIFY.loginUrl)
        assertFalse(MusicService.SPOTIFY.loginUrl.contains("open.spotify.com"))
    }

    @Test
    fun `spotify main frame allows idp and captcha challenge hosts`() {
        listOf(
            "accounts.spotify.com", "challenge.spotify.com",
            "accounts.google.com", "myaccount.google.com",
            "www.facebook.com", "m.facebook.com", "web.facebook.com",
            "l.facebook.com", "appleid.apple.com",
            "client-api.arkoselabs.com", "geo.captcha-delivery.com",
            "www.google.com", "www.recaptcha.net",
        ).forEach { host ->
            assertTrue(
                host,
                isAllowedLoginNavigation(MusicService.SPOTIFY, "https", host, true),
            )
        }
        assertFalse(
            isAllowedLoginNavigation(
                MusicService.SPOTIFY, "https", "evil.example.com", true,
            ),
        )
    }

    @Test
    fun `blocked reporting only for https main frame`() {
        assertTrue(shouldReportBlockedNavigation("https", true, allowed = false))
        // spotify:// app hand-off and subframes stay silent.
        assertFalse(shouldReportBlockedNavigation("spotify", true, allowed = false))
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
    fun `fallback config switches spotify to desktop ua and software layer`() {
        val defaultUa = "Mozilla/5.0 (Linux; Android 14; 23124RA7EO Build/UP1A; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
            "Chrome/124.0.6367.82 Mobile Safari/537.36"
        // Spotify fallback is the second rendering path: desktop UA.
        val fallbackUa = loginUserAgent(MusicService.SPOTIFY, defaultUa, fallback = true)
        assertTrue(fallbackUa.contains("Windows NT 10.0"))
        assertFalse(fallbackUa.contains("Mobile"))
        assertFalse(fallbackUa.contains("wv"))
        assertFalse(fallbackUa.contains("Version/4.0"))
        assertFalse(loginUsesDesktopUa(MusicService.SPOTIFY, fallback = false))
        assertTrue(loginUsesDesktopUa(MusicService.SPOTIFY, fallback = true))
        assertFalse(loginUsesDesktopUa(MusicService.YOUTUBE_MUSIC, fallback = false))
        // Other services keep the mobile UA on both paths.
        assertEquals(
            loginUserAgent(MusicService.YOUTUBE_MUSIC, defaultUa),
            loginUserAgent(MusicService.YOUTUBE_MUSIC, defaultUa, fallback = true),
        )
        // Paint path: primary untouched, fallback software.
        assertEquals(android.view.View.LAYER_TYPE_NONE, loginLayerType(fallback = false))
        assertEquals(
            android.view.View.LAYER_TYPE_SOFTWARE, loginLayerType(fallback = true),
        )
    }

    @Test
    fun `protected media granted only to service https hosts`() {
        val eme = android.webkit.PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        val mic = android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE
        // Spotify's own host probing Widevine: grant EME only.
        assertEquals(
            listOf(eme),
            grantedLoginResources(
                MusicService.SPOTIFY, "https", "accounts.spotify.com",
                arrayOf(eme, mic),
            ),
        )
        assertEquals(
            listOf(eme),
            grantedLoginResources(
                MusicService.SPOTIFY, "https", "open.spotify.com", arrayOf(eme),
            ),
        )
        // Captcha/IdP hosts and unknown hosts get nothing, even
        // though navigation to them is allowed.
        assertTrue(
            grantedLoginResources(
                MusicService.SPOTIFY, "https", "accounts.google.com", arrayOf(eme),
            ).isEmpty(),
        )
        assertTrue(
            grantedLoginResources(
                MusicService.SPOTIFY, "https", "challenge.spotify.com.evil.com",
                arrayOf(eme),
            ).isEmpty(),
        )
        assertTrue(
            grantedLoginResources(
                MusicService.SPOTIFY, "https", "evil.example.com", arrayOf(eme),
            ).isEmpty(),
        )
        assertTrue(
            grantedLoginResources(
                MusicService.SPOTIFY, "http", "accounts.spotify.com", arrayOf(eme),
            ).isEmpty(),
        )
        // Mic/camera are never granted, even on the service host.
        assertTrue(
            grantedLoginResources(
                MusicService.SPOTIFY, "https", "accounts.spotify.com",
                arrayOf(mic),
            ).isEmpty(),
        )
    }

    @Test
    fun `stale session does not capture on the form fresh or post-login does`() {
        val stale = sessionFingerprintOf(MusicService.SPOTIFY, "sp_dc=old; sp_t=x")
        assertTrue(stale.isNotBlank())
        // Same cookie, login form: keep showing the form.
        assertFalse(
            shouldCaptureSession(
                MusicService.SPOTIFY, stale, stale,
                "accounts.spotify.com", "/en/login",
            ),
        )
        assertFalse(
            shouldCaptureSession(
                MusicService.SPOTIFY, stale, stale,
                "accounts.spotify.com", "/",
            ),
        )
        // Same cookie, post-login surface: session is alive.
        assertTrue(
            shouldCaptureSession(
                MusicService.SPOTIFY, stale, stale,
                "accounts.spotify.com", "/en/status",
            ),
        )
        assertTrue(
            shouldCaptureSession(
                MusicService.SPOTIFY, stale, stale,
                "open.spotify.com", "/",
            ),
        )
        // Changed cookie anywhere: fresh login.
        val fresh = sessionFingerprintOf(MusicService.SPOTIFY, "sp_dc=new")
        assertTrue(
            shouldCaptureSession(
                MusicService.SPOTIFY, stale, fresh,
                "accounts.spotify.com", "/en/login",
            ),
        )
        // No session never captures; fingerprint ignores non-session cookies.
        assertFalse(
            shouldCaptureSession(
                MusicService.SPOTIFY, "", "", "open.spotify.com", "/",
            ),
        )
        assertEquals(
            stale,
            sessionFingerprintOf(MusicService.SPOTIFY, "sp_dc=old; _ga=zzz"),
        )
        assertEquals(
            "",
            sessionFingerprintOf(MusicService.SPOTIFY, "sp_key=only"),
        )
    }

    @Test
    fun `cookie expiry covers domain cookies like sp_dc`() {
        val headers = cookieExpiryHeaders("sp_dc", "accounts.spotify.com")
        assertTrue(headers.contains("sp_dc=; Max-Age=0; Path=/"))
        assertTrue(headers.contains("sp_dc=; Max-Age=0; Path=/; Domain=accounts.spotify.com"))
        assertTrue(headers.contains("sp_dc=; Max-Age=0; Path=/; Domain=.spotify.com"))
        assertEquals(
            listOf("sp_dc=; Max-Age=0; Path=/"),
            cookieExpiryHeaders("sp_dc", ""),
        )
    }

    @Test
    fun `mixed content is per provider and never always allow`() {
        // Spotify: Chrome-default compatibility (blank-form history).
        assertEquals(
            android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE,
            loginMixedContentMode(MusicService.SPOTIFY),
        )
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

    @Test
    fun `google oauth leaves spotify webview for custom tab`() {
        assertTrue(
            shouldOpenOAuthInCustomTab(
                MusicService.SPOTIFY, "https", "accounts.google.com",
            ),
        )
        // Spotify's own form stays in-app (email/password path).
        assertFalse(
            shouldOpenOAuthInCustomTab(
                MusicService.SPOTIFY, "https", "accounts.spotify.com",
            ),
        )
        // YouTube Music Google page stays in-app: its session cookie
        // is only capturable from this WebView.
        assertFalse(
            shouldOpenOAuthInCustomTab(
                MusicService.YOUTUBE_MUSIC, "https", "accounts.google.com",
            ),
        )
        assertFalse(
            shouldOpenOAuthInCustomTab(
                MusicService.SPOTIFY, "http", "accounts.google.com",
            ),
        )
    }
}
