package com.app.euristic.auth

import com.app.euristic.util.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Spotify profile (display name + avatar) from the user's own in-app
 * session. The sp_dc cookie captured at login is exchanged for a
 * web-player access token, then /v1/me is read. Token and cookie are
 * never logged or persisted; only the resulting name/avatar URL are
 * stored by the caller. The same token exchange backs account
 * playlist sync (AccountSync).
 *
 * Every outcome is classified, because the three failures need
 * different UI: a session Spotify no longer honours is EXPIRED
 * (show "kedaluwarsa", offer re-login), while a token endpoint that
 * changed shape / a network failure is UNAVAILABLE — the session may
 * still be fine, so it must neither be marked verified (the old
 * code did: any sp_dc present read as connected with no name/photo)
 * nor expired. The reason code is logged (never the cookie/token)
 * so a device logcat names the exact failing step.
 */
object SpotifyProfile {
    data class Profile(val name: String, val avatarUrl: String)

    sealed interface Result {
        data class Success(val profile: Profile) : Result
        /** Spotify answered but does not honour this session. */
        data object Expired : Result
        /** Could not verify either way; [code] is a stable reason. */
        data class Unavailable(val code: String) : Result
    }

    sealed interface TokenResult {
        data class Success(val token: String) : TokenResult
        data object Expired : TokenResult
        data class Unavailable(val code: String) : TokenResult
    }

    /**
     * Desktop Chrome UA for every Spotify web call. The app UA
     * ("Euristic/1.0.0 (Android; ...)") is not a browser Spotify's
     * web-player endpoints recognise; the login WebView already
     * presents desktop Chrome, so the token exchange must agree
     * with the persona that minted the session.
     */
    internal const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** sp_dc value from a Cookie header, or null. Never logged. */
    fun spDc(cookieHeader: String?): String? = cookieHeader.orEmpty().split(";")
        .map { it.trim() }
        .firstOrNull { it.startsWith("sp_dc=") }
        ?.substringAfter("=")?.takeIf { it.isNotBlank() }

    /**
     * Only the cookies Spotify's web player itself sends, from the
     * stored header. Sending sp_dc alone (the old code) dropped
     * sp_key/sp_t, which the token exchange expects alongside it.
     */
    internal fun webCookieHeader(cookieHeader: String?): String {
        val keep = setOf("sp_dc", "sp_key", "sp_t")
        return cookieHeader.orEmpty().split(";")
            .map { it.trim() }
            .filter { part ->
                part.substringBefore("=").trim() in keep &&
                    part.substringAfter("=", "").isNotBlank()
            }
            .joinToString("; ")
    }

    // In-memory token cache: verify + sync + profile in one app run
    // share one exchange instead of minting a token per call. Keyed
    // by a hash of sp_dc so a re-login as another account can never
    // reuse the previous account's token. Never persisted.
    @Volatile private var cachedToken: String = ""
    @Volatile private var cachedTokenExpiryMs: Long = 0L
    @Volatile private var cachedTokenOwner: String = ""

    private fun ownerHash(spDc: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(spDc.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    internal fun invalidateTokenCache() {
        cachedToken = ""
        cachedTokenExpiryMs = 0L
        cachedTokenOwner = ""
    }

    /**
     * Web-player access token for the stored session, classified.
     * Two exchanges are tried, both with the user's own cookies:
     * the session JSON the web player page itself embeds (the
     * current shape), then the legacy get_access_token endpoint.
     * An anonymous token from either means Spotify does not honour
     * the session (expired); HTTP/parse failures mean the endpoint
     * changed or the network failed (unavailable, not expired).
     */
    suspend fun accessTokenResult(cookieHeader: String?): TokenResult =
        withContext(Dispatchers.IO) {
            val spDc = spDc(cookieHeader)
                ?: return@withContext TokenResult.Expired
            val owner = ownerHash(spDc)
            val now = System.currentTimeMillis()
            if (cachedToken.isNotBlank() && cachedTokenOwner == owner &&
                now < cachedTokenExpiryMs - 60_000L
            ) {
                return@withContext TokenResult.Success(cachedToken)
            }
            val cookies = webCookieHeader(cookieHeader)
            var sawAnonymous = false
            var lastCode = "token_no_exchange"
            for (exchange in listOf(::embeddedSessionToken, ::legacyToken)) {
                when (val outcome = exchange(cookies)) {
                    is TokenResult.Success -> {
                        // Expiry is recorded by the exchange parsers
                        // via the cache fields below.
                        cachedToken = outcome.token
                        cachedTokenOwner = owner
                        if (cachedTokenExpiryMs <= now) {
                            cachedTokenExpiryMs = now + 30 * 60_000L
                        }
                        return@withContext outcome
                    }
                    TokenResult.Expired -> sawAnonymous = true
                    is TokenResult.Unavailable -> lastCode = outcome.code
                }
            }
            android.util.Log.w(
                "EuristicLogin",
                "spotify token exchange failed code=$lastCode anonymous=$sawAnonymous",
            )
            if (sawAnonymous) TokenResult.Expired
            else TokenResult.Unavailable(lastCode)
        }

    /** Token only, for callers that treat every failure alike. */
    suspend fun accessToken(cookieHeader: String?): String? =
        (accessTokenResult(cookieHeader) as? TokenResult.Success)?.token

    /**
     * GET open.spotify.com with the session cookies and read the
     * access token out of the session JSON the page embeds for its
     * own player. The body is capped: only the head of the document
     * is needed and a multi-MB page must not be held whole.
     */
    private fun embeddedSessionToken(cookies: String): TokenResult {
        return runCatching {
            val request = Request.Builder()
                .url("https://open.spotify.com/")
                .header("Cookie", cookies)
                .header("User-Agent", WEB_USER_AGENT)
                .header("Accept", "text/html")
                .build()
            Http.fastClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use TokenResult.Unavailable(
                        "token_page_http_${response.code}",
                    )
                }
                val body = response.body ?: return@use TokenResult.Unavailable(
                    "token_page_empty",
                )
                val head = body.byteStream().use { stream ->
                    val buffer = ByteArray(MAX_PAGE_HEAD_BYTES)
                    var read = 0
                    while (read < buffer.size) {
                        val n = stream.read(buffer, read, buffer.size - read)
                        if (n < 0) break
                        read += n
                    }
                    String(buffer, 0, read, Charsets.UTF_8)
                }
                parseEmbeddedSession(head)
                    ?: TokenResult.Unavailable("token_page_no_session")
            }
        }.getOrElse { TokenResult.Unavailable("token_page_network") }
    }

    /** Legacy token endpoint; kept as the second exchange. */
    private fun legacyToken(cookies: String): TokenResult {
        return runCatching {
            val request = Request.Builder()
                .url(
                    "https://open.spotify.com/get_access_token" +
                        "?reason=transport&productType=web_player",
                )
                .header("Cookie", cookies)
                .header("User-Agent", WEB_USER_AGENT)
                .header("Accept", "application/json")
                .build()
            Http.fastClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use TokenResult.Unavailable(
                        "token_legacy_http_${response.code}",
                    )
                }
                parseTokenJson(response.body?.string().orEmpty())
                    ?: TokenResult.Unavailable("token_legacy_parse")
            }
        }.getOrElse { TokenResult.Unavailable("token_legacy_network") }
    }

    /**
     * Session JSON embedded in the web-player page:
     * {"accessToken":"...","accessTokenExpirationTimestampMs":...,
     * "isAnonymous":false}. Anonymous = session not honoured.
     */
    internal fun parseEmbeddedSession(html: String): TokenResult? {
        val token = Regex(""""accessToken"\s*:\s*"([^"]+)"""")
            .find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            ?: return null
        val anonymous = Regex(""""isAnonymous"\s*:\s*(true|false)""")
            .find(html)?.groupValues?.get(1) == "true"
        if (anonymous) return TokenResult.Expired
        Regex(""""accessTokenExpirationTimestampMs"\s*:\s*(\d+)""")
            .find(html)?.groupValues?.get(1)?.toLongOrNull()
            ?.let { cachedTokenExpiryMs = it }
        return TokenResult.Success(token)
    }

    /** get_access_token JSON, same fields as the embedded session. */
    internal fun parseTokenJson(body: String): TokenResult? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (json.optBoolean("isAnonymous", true)) return TokenResult.Expired
        val token = json.optString("accessToken").takeIf { it.isNotBlank() }
            ?: return null
        json.optLong("accessTokenExpirationTimestampMs", 0L)
            .takeIf { it > 0L }?.let { cachedTokenExpiryMs = it }
        return TokenResult.Success(token)
    }

    /** /v1/me JSON -> profile; largest image wins, not just first. */
    internal fun parseProfile(body: String): Profile? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val name = json.optString("display_name")
            .ifBlank { json.optString("id") }
        val images = json.optJSONArray("images")
        var avatar = ""
        var bestWidth = -1
        if (images != null) {
            for (i in 0 until images.length()) {
                val image = images.optJSONObject(i) ?: continue
                val url = image.optString("url")
                if (url.isBlank()) continue
                val width = image.optInt("width", 0)
                if (width >= bestWidth) {
                    bestWidth = width
                    avatar = url
                }
            }
        }
        return if (name.isBlank() && avatar.isBlank()) null
        else Profile(name = name, avatarUrl = avatar)
    }

    suspend fun fetchResult(cookieHeader: String?): Result =
        withContext(Dispatchers.IO) {
            val token = when (val outcome = accessTokenResult(cookieHeader)) {
                is TokenResult.Success -> outcome.token
                TokenResult.Expired -> return@withContext Result.Expired
                is TokenResult.Unavailable ->
                    return@withContext Result.Unavailable(outcome.code)
            }
            runCatching {
                val request = Request.Builder()
                    .url("https://api.spotify.com/v1/me")
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", WEB_USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                Http.fastClient.newCall(request).execute().use { response ->
                    when {
                        response.code == 401 -> {
                            invalidateTokenCache()
                            Result.Expired
                        }
                        !response.isSuccessful -> Result.Unavailable(
                            "profile_http_${response.code}",
                        )
                        else -> parseProfile(response.body?.string().orEmpty())
                            ?.let { Result.Success(it) }
                            ?: Result.Unavailable("profile_parse")
                    }
                }
            }.getOrElse { Result.Unavailable("profile_network") }
        }

    suspend fun fetch(cookieHeader: String?): Profile? =
        (fetchResult(cookieHeader) as? Result.Success)?.profile

    private const val MAX_PAGE_HEAD_BYTES = 2 * 1024 * 1024
}
