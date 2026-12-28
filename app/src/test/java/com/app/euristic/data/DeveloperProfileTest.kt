package com.app.euristic.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** About-screen developer profile: GitHub payload parsing + cache staleness. */
class DeveloperProfileTest {

    @Test
    fun `parses public github profile`() {
        val profile = DeveloperProfileStore.parse(
            JSONObject(
                """
                {"login":"XbibzOfficial777","name":"Xbibz Official",
                 "bio":"Writing Code at Night",
                 "avatar_url":"https://avatars.githubusercontent.com/u/1?v=4",
                 "html_url":"https://github.com/XbibzOfficial777",
                 "followers":72,"following":2,"public_repos":41,
                 "blog":"https://sociabuzz.com/xbibzofficial"}
                """.trimIndent(),
            ),
        )
        assertEquals("XbibzOfficial777", profile?.login)
        assertEquals("Xbibz Official", profile?.name)
        assertEquals("Writing Code at Night", profile?.bio)
        assertEquals(72, profile?.followers)
        assertEquals(2, profile?.following)
        assertEquals(41, profile?.publicRepos)
        assertEquals("https://sociabuzz.com/xbibzofficial", profile?.blog)
    }

    @Test
    fun `null fields fall back instead of literal null text`() {
        val profile = DeveloperProfileStore.parse(
            JSONObject(
                """{"login":"XbibzOfficial777","name":null,"bio":null,""" +
                    """"avatar_url":null,"html_url":null}""",
            ),
        )
        assertEquals("XbibzOfficial777", profile?.name)
        assertEquals("", profile?.bio)
        assertEquals("", profile?.avatarUrl)
        assertEquals(DeveloperProfileStore.PROFILE_URL, profile?.htmlUrl)
        assertEquals(0, profile?.followers)
    }

    @Test
    fun `missing login is rejected`() {
        assertNull(DeveloperProfileStore.parse(JSONObject("""{"name":"x"}""")))
        assertNull(DeveloperProfileStore.parse(JSONObject("""{"login":"  "}""")))
    }

    @Test
    fun `donate url prefers profile sociabuzz link else verified fallback`() {
        assertEquals(
            "https://sociabuzz.com/xbibzofficial",
            DeveloperProfileStore.donateUrl("https://sociabuzz.com/xbibzofficial"),
        )
        assertEquals(
            DeveloperProfileStore.DONATE_URL,
            DeveloperProfileStore.donateUrl(null),
        )
        assertEquals(
            DeveloperProfileStore.DONATE_URL,
            DeveloperProfileStore.donateUrl("https://example.com"),
        )
        assertEquals(
            DeveloperProfileStore.DONATE_URL,
            DeveloperProfileStore.donateUrl(""),
        )
    }

    @Test
    fun `cache staleness window`() {
        val now = 100L * DeveloperProfileStore.CACHE_TTL_MS
        assertTrue(DeveloperProfileStore.isStale(0L, now))
        assertTrue(
            DeveloperProfileStore.isStale(
                now - DeveloperProfileStore.CACHE_TTL_MS - 1, now,
            ),
        )
        assertFalse(
            DeveloperProfileStore.isStale(
                now - DeveloperProfileStore.CACHE_TTL_MS + 1, now,
            ),
        )
        assertFalse(DeveloperProfileStore.isStale(now, now))
    }
}
