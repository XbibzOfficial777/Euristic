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
}
