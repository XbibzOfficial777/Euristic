package com.app.euristic.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spotify session classification + profile parsing (no network). */
class SpotifyProfileTest {

    @Test
    fun `web cookie header keeps only spotify web cookies`() {
        assertEquals(
            "sp_dc=abc; sp_key=def; sp_t=ghi",
            SpotifyProfile.webCookieHeader(
                "sp_dc=abc; _ga=x; sp_key=def; OptanonConsent=y; sp_t=ghi",
            ),
        )
        assertEquals("", SpotifyProfile.webCookieHeader("sp_dc="))
        assertEquals("", SpotifyProfile.webCookieHeader(null))
    }

    @Test
    fun `embedded session token parsed anonymous means expired`() {
        val html = """<script id="session" type="application/json">""" +
            """{"accessToken":"tok123","accessTokenExpirationTimestampMs":9999999999999,""" +
            """"isAnonymous":false}</script>"""
        val outcome = SpotifyProfile.parseEmbeddedSession(html)
        assertTrue(outcome is SpotifyProfile.TokenResult.Success)
        assertEquals(
            "tok123",
            (outcome as SpotifyProfile.TokenResult.Success).token,
        )
        val anonymous = SpotifyProfile.parseEmbeddedSession(
            """{"accessToken":"anon","isAnonymous":true}""",
        )
        assertEquals(SpotifyProfile.TokenResult.Expired, anonymous)
        assertNull(SpotifyProfile.parseEmbeddedSession("<html>no session</html>"))
    }

    @Test
    fun `legacy token json parsed anonymous means expired`() {
        val outcome = SpotifyProfile.parseTokenJson(
            """{"accessToken":"tok","isAnonymous":false}""",
        )
        assertTrue(outcome is SpotifyProfile.TokenResult.Success)
        assertEquals(
            SpotifyProfile.TokenResult.Expired,
            SpotifyProfile.parseTokenJson(
                """{"accessToken":"anon","isAnonymous":true}""",
            ),
        )
        assertNull(SpotifyProfile.parseTokenJson("not json"))
        assertNull(SpotifyProfile.parseTokenJson("""{"isAnonymous":false}"""))
    }

    @Test
    fun `profile picks largest avatar and falls back to id`() {
        val profile = SpotifyProfile.parseProfile(
            """{"display_name":"Xbibz","id":"user1","images":[""" +
                """{"url":"https://i.scdn.co/small","width":64,"height":64},""" +
                """{"url":"https://i.scdn.co/big","width":300,"height":300}]}""",
        )
        assertEquals("Xbibz", profile?.name)
        assertEquals("https://i.scdn.co/big", profile?.avatarUrl)
        val noName = SpotifyProfile.parseProfile(
            """{"display_name":"","id":"user1","images":[]}""",
        )
        assertEquals("user1", noName?.name)
        assertEquals("", noName?.avatarUrl)
        assertNull(SpotifyProfile.parseProfile("""{"images":[]}"""))
        assertNull(SpotifyProfile.parseProfile("not json"))
    }
}
