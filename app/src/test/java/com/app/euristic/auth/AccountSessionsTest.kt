package com.app.euristic.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSessionsTest {
    @Test
    fun `cookie names parse from header`() {
        val names = AccountSessions.cookieNames("SAPISID=abc; HSID=def; SID=ghi")
        assertEquals(setOf("SAPISID", "HSID", "SID"), names)
        assertTrue(AccountSessions.cookieNames(null).isEmpty())
        assertTrue(AccountSessions.cookieNames("").isEmpty())
    }

    @Test
    fun `session detection per service`() {
        assertTrue(
            AccountSessions.hasSession(
                MusicService.YOUTUBE_MUSIC, "SAPISID=abc; SID=x",
            ),
        )
        assertFalse(
            AccountSessions.hasSession(MusicService.YOUTUBE_MUSIC, "VISITOR=abc"),
        )
        assertTrue(
            AccountSessions.hasSession(MusicService.SPOTIFY, "sp_dc=abc"),
        )
        assertTrue(
            AccountSessions.hasSession(
                MusicService.APPLE_MUSIC, "media-user-token=abc",
            ),
        )
        assertFalse(AccountSessions.hasSession(MusicService.SPOTIFY, null))
        // sp_key survives logout; alone it is not a session.
        assertFalse(
            AccountSessions.hasSession(MusicService.SPOTIFY, "sp_key=abc; sp_t=x"),
        )
    }

    @Test
    fun `spotify filter keeps sp_dc and sp_key drops the rest`() {
        val filtered = AccountSessions.filterCookies(
            MusicService.SPOTIFY,
            "sp_dc=abc; sp_key=def; sp_t=ghi; _ga=jkl",
        )
        assertTrue(filtered.contains("sp_dc=abc"))
        assertTrue(filtered.contains("sp_key=def"))
        assertFalse(filtered.contains("_ga"))
    }

    @Test
    fun `filter keeps only session cookies`() {
        val filtered = AccountSessions.filterCookies(
            MusicService.YOUTUBE_MUSIC,
            "SAPISID=abc; CONSENT=YES; SID=def",
        )
        assertTrue(filtered.contains("SAPISID=abc"))
        assertFalse(filtered.contains("CONSENT"))
    }
}
