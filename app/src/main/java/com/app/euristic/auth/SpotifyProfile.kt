package com.app.euristic.auth

import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Spotify profile (display name + avatar) from the user's own in-app
 * session. The sp_dc cookie captured at login is exchanged for a web-player
 * access token, then /v1/me is read. Token and cookie are never logged or
 * persisted; only the resulting name/avatar URL are stored by the caller.
 * The same token exchange backs account playlist sync (AccountSync).
 */
object SpotifyProfile {
    data class Profile(val name: String, val avatarUrl: String)

    /** sp_dc value from a Cookie header, or null. Never logged. */
    fun spDc(cookieHeader: String?): String? = cookieHeader.orEmpty().split(";")
        .map { it.trim() }
        .firstOrNull { it.startsWith("sp_dc=") }
        ?.substringAfter("=")?.takeIf { it.isNotBlank() }

    /**
     * Web-player access token for the stored session, or null when there
     * is no sp_dc cookie or Spotify refuses the exchange (expired login).
     * Callers must not persist or log the returned token.
     */
    suspend fun accessToken(cookieHeader: String?): String? = withContext(Dispatchers.IO) {
        val spDc = spDc(cookieHeader) ?: return@withContext null
        runCatching {
            val tokenRequest = Request.Builder()
                .url("https://open.spotify.com/get_access_token?reason=transport&productType=web_player")
                .header("Cookie", "sp_dc=$spDc")
                .header("User-Agent", Http.USER_AGENT)
                .header("Accept", "application/json")
                .build()
            Http.fastClient.newCall(tokenRequest).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = JSONObject(response.body?.string().orEmpty())
                if (json.optBoolean("isAnonymous", true)) null
                else json.optString("accessToken").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    suspend fun fetch(cookieHeader: String?): Profile? = withContext(Dispatchers.IO) {
        val token = accessToken(cookieHeader) ?: return@withContext null
        runCatching {
            val meRequest = Request.Builder()
                .url("https://api.spotify.com/v1/me")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", Http.USER_AGENT)
                .header("Accept", "application/json")
                .build()
            Http.fastClient.newCall(meRequest).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val json = JSONObject(response.body?.string().orEmpty())
                val name = json.optString("display_name")
                    .ifBlank { json.optString("id") }
                val images = json.optJSONArray("images")
                val avatar = if (images != null && images.length() > 0) {
                    images.optJSONObject(0)?.optString("url").orEmpty()
                } else {
                    ""
                }
                if (name.isBlank() && avatar.isBlank()) null
                else Profile(name = name, avatarUrl = avatar)
            }
        }.getOrNull()
    }
}
