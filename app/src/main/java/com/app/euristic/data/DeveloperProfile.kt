package com.app.euristic.data

import androidx.core.content.edit
import android.content.Context
import com.app.euristic.util.Http
import com.app.euristic.util.readTextLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Public GitHub profile shown on the About screen. */
data class DeveloperProfile(
    val login: String,
    val name: String,
    val bio: String,
    val avatarUrl: String,
    val htmlUrl: String,
    val followers: Int,
    val following: Int,
    val publicRepos: Int,
    val blog: String = "",
)

data class CachedDeveloperProfile(
    val profile: DeveloperProfile,
    val fetchedAtMs: Long,
)

/**
 * Developer identity for the About screen: Xbibz Official Technology ID,
 * GitHub @XbibzOfficial777. The profile comes from the public GitHub REST
 * API without any token; the last good response is cached in
 * SharedPreferences so the card still renders offline, and callers fall
 * back to a plain placeholder when there is no cache and no network.
 */
object DeveloperProfileStore {
    const val DEVELOPER_NAME = "Xbibz Official Technology ID"
    const val GITHUB_LOGIN = "XbibzOfficial777"
    const val PROFILE_URL = "https://github.com/XbibzOfficial777"
    const val REPO_URL = "https://github.com/XbibzOfficial777/Euristic"
    const val LICENSE_URL = "https://github.com/XbibzOfficial777/Euristic/blob/main/LICENSE"
    // Sociabuzz link from the GitHub profile's blog field
    // (gh api users/XbibzOfficial777 -> blog), verified 2026-12-28.
    const val DONATE_URL = "https://sociabuzz.com/xbibzofficial"
    private const val API_URL = "https://api.github.com/users/XbibzOfficial777"
    private const val PREFS = "euristic_about"
    private const val KEY_JSON = "developer_profile_json"
    private const val KEY_FETCHED_AT = "developer_profile_fetched_at"

    /** Refresh at most every 6 hours; the profile changes rarely. */
    const val CACHE_TTL_MS = 6L * 60 * 60 * 1000

    /**
     * Donate target: the profile's Sociabuzz link when the API provides
     * one, otherwise the verified constant (offline / no cache).
     */
    fun donateUrl(blog: String?): String =
        blog?.trim()?.takeIf { it.startsWith("https://sociabuzz.com/") } ?: DONATE_URL

    fun isStale(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs <= 0L || nowMs - fetchedAtMs > CACHE_TTL_MS

    fun parse(json: JSONObject): DeveloperProfile? {
        val login = json.optNullableString("login")
        if (login.isBlank()) return null
        return DeveloperProfile(
            login = login,
            name = json.optNullableString("name").ifBlank { login },
            bio = json.optNullableString("bio"),
            avatarUrl = json.optNullableString("avatar_url"),
            htmlUrl = json.optNullableString("html_url").ifBlank { PROFILE_URL },
            followers = json.optInt("followers", 0).coerceAtLeast(0),
            following = json.optInt("following", 0).coerceAtLeast(0),
            publicRepos = json.optInt("public_repos", 0).coerceAtLeast(0),
            blog = json.optNullableString("blog"),
        )
    }

    /** Last cached profile, or null when never fetched / cache unreadable. */
    fun cached(context: Context): CachedDeveloperProfile? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_JSON, null) ?: return null
        val profile = runCatching { parse(JSONObject(raw)) }.getOrNull() ?: return null
        return CachedDeveloperProfile(profile, prefs.getLong(KEY_FETCHED_AT, 0L))
    }

    /**
     * Fetch the public profile (no token). On success the raw JSON replaces
     * the cache; on any failure returns null and the cache is left intact
     * so the UI keeps showing it.
     */
    suspend fun fetch(context: Context): DeveloperProfile? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(API_URL)
                .header("User-Agent", Http.USER_AGENT)
                .header("Accept", "application/vnd.github+json")
                .build()
            Http.fastClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val raw = response.body?.readTextLimited(256L * 1024) ?: return@use null
                val profile = parse(JSONObject(raw)) ?: return@use null
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit {
                        putString(KEY_JSON, raw)
                        putLong(KEY_FETCHED_AT, System.currentTimeMillis())
                    }
                profile
            }
        }.getOrNull()
    }

    private fun JSONObject.optNullableString(key: String): String =
        if (isNull(key)) "" else optString(key).trim()
}
