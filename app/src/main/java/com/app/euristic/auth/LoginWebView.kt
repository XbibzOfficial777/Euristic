package com.app.euristic.auth

import androidx.core.net.toUri

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.app.euristic.util.SecureStore

/**
 * In-app account login. Android cannot read another app's login, so each
 * service is signed in inside Euristic's own WebView and only the resulting
 * session-cookie *presence* is detected (never passwords, never form data).
 * Cookies are captured only for the service's own domains, stored encrypted
 * via [SecureStore], and for YouTube Music only ever sent to the WEB_REMIX
 * InnerTube client (never to the native player / stream resolver).
 */
enum class MusicService(
    val displayName: String,
    val loginUrl: String,
    val cookieUrls: List<String>,
    val allowedHosts: Set<String>,
    val sessionCookies: List<String>,
    val secureKey: String,
) {
    YOUTUBE_MUSIC(
        displayName = "YouTube Music",
        loginUrl = "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F",
        cookieUrls = listOf("https://music.youtube.com", "https://www.youtube.com"),
        allowedHosts = setOf(
            "music.youtube.com", "www.youtube.com", "youtube.com", "accounts.google.com",
            "accounts.youtube.com", "myaccount.google.com", "consent.youtube.com",
            "consent.google.com", "www.google.com", "www.gstatic.com",
            "ssl.gstatic.com", "fonts.gstatic.com",
        ),
        sessionCookies = listOf("SAPISID", "__Secure-3PAPISID"),
        secureKey = "ytm_cookie",
    ),
    SPOTIFY(
        displayName = "Spotify",
        // Direct login form (user order 2026-12-30), NOT
        // /login?continue=open.spotify.com: the
        // continue target is the heavy web-player shell, which renders
        // as an empty black page inside a WebView (and a half-finished
        // session cookie in the profile redirects straight into it,
        // before any form). The root lands on the login form, or on
        // the account/status page when already signed in; either way
        // sp_dc is set on accounts.spotify.com and capture sees it.
        // This is also the entry point Spotube's working Android
        // Spotify login uses.
        loginUrl = "https://accounts.spotify.com/en/login",
        cookieUrls = listOf("https://open.spotify.com", "https://accounts.spotify.com"),
        allowedHosts = setOf(
            "open.spotify.com", "accounts.spotify.com", "www.spotify.com",
            "spotify.com", "challenge.spotify.com", "www.google.com",
            "www.gstatic.com", "www.recaptcha.net", "hcaptcha.com",
            // Bot-challenge providers Spotify may redirect the main
            // frame through; blocking one left a silent black page.
            "arkoselabs.com", "captcha-delivery.com",
            // "Continue with Google / Facebook / Apple" identity providers.
            // facebook.com (suffix match) covers www/m/web/business/l.
            "accounts.google.com", "myaccount.google.com", "facebook.com",
            "appleid.apple.com", "idmsa.apple.com",
        ),
        // sp_dc is the session; sp_key alone is a device/key cookie
        // that survives logout and must never read as "connected"
        // (it is still kept by filterCookies for the token exchange).
        sessionCookies = listOf("sp_dc"),
        secureKey = "spotify_cookie",
    ),
    APPLE_MUSIC(
        displayName = "Apple Music",
        loginUrl = "https://music.apple.com/login",
        cookieUrls = listOf("https://music.apple.com", "https://idmsa.apple.com"),
        allowedHosts = setOf(
            "music.apple.com", "idmsa.apple.com", "appleid.apple.com",
            "www.apple.com", "auth.music.apple.com", "apple.com",
            "icloud.com", "appleid.cdn-apple.com",
        ),
        sessionCookies = listOf("media-user-token", "itspod", "myacinfo"),
        secureKey = "apple_cookie",
    ),
}

enum class AccountStatus { CONNECTED, EXPIRED, NOT_CONNECTED }

object AccountSessions {
    /** Parse a Cookie header into name->value without logging values. */
    fun cookieNames(cookieHeader: String?): Set<String> =
        cookieHeader.orEmpty().split(";")
            .map { it.substringBefore("=").trim() }
            .filter { it.isNotBlank() }
            .toSet()

    fun hasSession(service: MusicService, cookieHeader: String?): Boolean {
        val names = cookieNames(cookieHeader)
        return service.sessionCookies.any { it in names }
    }

    /** Keep only the cookies the service needs; drop everything else. */
    fun filterCookies(service: MusicService, cookieHeader: String): String {
        val keep = service.sessionCookies.toSet() + setOf(
            "HSID", "SSID", "APISID", "__Secure-1PAPISID", "__Secure-3PSID",
            "SID", "LOGIN_INFO", "PREF", "VISITOR_INFO1_LIVE", "YSC",
            "sp_key", "sp_t", "sp_landing", "sp_m", "OptanonConsent",
            "itctx", "dslang", "geo", "acn",
        )
        return cookieHeader.split(";")
            .map { it.trim() }
            .filter { part -> part.substringBefore("=").trim() in keep }
            .joinToString("; ")
    }

    fun status(store: SecureStore, service: MusicService, verified: Boolean?): AccountStatus {
        val cookie = store.get(service.secureKey)
        if (!hasSession(service, cookie)) return AccountStatus.NOT_CONNECTED
        // A stored session that failed a live library/browse check is expired.
        return if (verified == false) AccountStatus.EXPIRED else AccountStatus.CONNECTED
    }

    fun disconnect(context: Context, store: SecureStore, service: MusicService) {
        store.remove(service.secureKey)
        store.remove(service.secureKey + "_name")
        store.remove(service.secureKey + "_avatar")
        clearWebViewCookies(context, service)
    }

    /**
     * Expire every cookie in the service's WebView profile (and the
     * default profile: see [allCookieManagers]). Also the recovery
     * for a poisoned half-session (partial cookies that make Spotify
     * redirect past the form into a blank page on every retry): the
     * login error state offers it as "hapus sesi tersimpan".
     */
    fun clearWebViewCookies(context: Context, service: MusicService) {
        // Web storage too, not just cookies: a poisoned localStorage /
        // IndexedDB (half-finished consent or session state from an
        // older build) survives cookie clearing and can keep the
        // login form blank on every retry — the device has that
        // history, a fresh emulator profile does not. Profile jar
        // plus the default jar, same reasoning as allCookieManagers;
        // other services' session *cookies* are untouched, only
        // storage their login pages rebuild on next open.
        // Per-origin, NEVER deleteAllData: that call is async in
        // the browser process and can land AFTER the rebuilt
        // WebView's fresh page has written its bootstrap storage,
        // wiping it mid-load and blanking the very retry the user
        // was told to try ("hapus sesi" verdict 2027-01-01: still
        // blank). Deleting only the service's own origins, before
        // the rebuild, removes the poison without the race.
        val origins = service.cookieUrls + service.allowedHosts
            .map { "https://$it" }
        val _ = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val storage = androidx.webkit.ProfileStore.getInstance()
                    .getOrCreateProfile("euristic_" + service.name.lowercase())
                    .webStorage
                origins.forEach { origin ->
                    val _ = runCatching { storage.deleteOrigin(origin) }
                }
            }
            @Suppress("DEPRECATION")
            origins.forEach { origin ->
                val _ = runCatching {
                    WebStorage.getInstance().deleteOrigin(origin)
                }
            }
        }
        allCookieManagers(context, service).forEach { manager ->
            val _ = runCatching {
                service.cookieUrls.forEach { url ->
                    val host = url.toUri().host.orEmpty()
                    manager.getCookie(url)?.split(";")?.forEach { part ->
                        val name = part.substringBefore("=").trim()
                        if (name.isNotBlank()) {
                            cookieExpiryHeaders(name, host).forEach { header ->
                                manager.setCookie(url, header)
                            }
                        }
                    }
                }
                manager.flush()
            }
        }
    }

    /**
     * Per-service WebView profile cookie manager when MULTI_PROFILE is
     * supported (isolated cookies/storage per account), else the default.
     */
    fun cookieManagerFor(context: Context, service: MusicService): CookieManager {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val _ = runCatching {
                val store = androidx.webkit.ProfileStore.getInstance()
                val profile = store.getOrCreateProfile("euristic_" + service.name.lowercase())
                return profile.cookieManager
            }
        }
        return CookieManager.getInstance()
    }

    /**
     * Every cookie jar the login WebView might actually have written
     * to: the per-service profile AND the default profile.
     * WebViewCompat.setProfile can fail silently (runCatching in
     * createLoginWebView), in which case the page's cookies land in
     * the default jar while capture used to read only the profile
     * jar — login completed on the page, session never detected,
     * dialog sat on the signed-in page forever. Reading/clearing
     * both jars removes that whole failure class; the profile jar
     * is merged last so it wins on duplicate names.
     */
    fun allCookieManagers(context: Context, service: MusicService): List<CookieManager> {
        val profile = cookieManagerFor(context, service)
        val default = CookieManager.getInstance()
        return if (profile === default) listOf(default) else listOf(default, profile)
    }

    /** Merged cookie header for the service domains, both jars. */
    fun mergedCookieHeader(context: Context, service: MusicService): String {
        val merged = linkedMapOf<String, String>()
        allCookieManagers(context, service).forEach { manager ->
            val _ = runCatching { manager.flush() }
            service.cookieUrls.forEach { url ->
                manager.getCookie(url)?.split(";")?.forEach { part ->
                    val name = part.substringBefore("=").trim()
                    val value = part.substringAfter("=", "").trim()
                    if (name.isNotBlank() && value.isNotBlank()) merged[name] = value
                }
            }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /**
     * Fingerprint (SHA-256, never the value) of the session cookies
     * currently in the WebView jars, "" when there is no session.
     * The login dialog snapshots this before loading: a stale
     * half-session left in the profile must not auto-close the
     * dialog before the form is even shown (the user reopened login
     * precisely because that session no longer works).
     */
    fun sessionFingerprint(context: Context, service: MusicService): String =
        sessionFingerprintOf(service, mergedCookieHeader(context, service))

    /**
     * Capture session cookies for the service domains only. True only if a
     * session was found AND stored; a failed write must not read as a
     * successful login.
     */
    fun capture(context: Context, store: SecureStore, service: MusicService): Boolean {
        val header = mergedCookieHeader(context, service)
        if (!hasSession(service, header)) return false
        return store.put(service.secureKey, filterCookies(service, header))
    }
}

/** SHA-256 of the session-cookie name=value pairs in [header]. */
internal fun sessionFingerprintOf(service: MusicService, header: String?): String {
    val pairs = header.orEmpty().split(";")
        .map { it.trim() }
        .filter { part ->
            part.substringBefore("=").trim() in service.sessionCookies &&
                part.substringAfter("=", "").isNotBlank()
        }
        .sorted()
    if (pairs.isEmpty()) return ""
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(pairs.joinToString(";").toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/**
 * Whether the login dialog may treat the current page as a completed
 * login. A session cookie that CHANGED since the dialog opened is a
 * fresh login wherever it landed. An unchanged (stale) cookie only
 * counts on a post-login surface — the accounts status/overview
 * page or the web player — never on the form itself, so reopening
 * login with a dead session shows the form instead of instantly
 * closing and re-marking the dead session "connected".
 */
internal fun shouldCaptureSession(
    service: MusicService,
    snapshotFingerprint: String,
    currentFingerprint: String,
    host: String?,
    path: String?,
): Boolean {
    if (currentFingerprint.isBlank()) return false
    if (currentFingerprint != snapshotFingerprint) return true
    val h = host?.lowercase().orEmpty()
    val p = path?.lowercase().orEmpty()
    return when (service) {
        MusicService.SPOTIFY ->
            h == "open.spotify.com" ||
                (h == "accounts.spotify.com" &&
                    ("/status" in p || "/account" in p || "/overview" in p))
        MusicService.YOUTUBE_MUSIC -> h == "music.youtube.com"
        MusicService.APPLE_MUSIC -> h == "music.apple.com" && "/login" !in p
    }
}

/**
 * A plain Chrome-for-Android user agent built from the WebView's own Chrome
 * version. The default WebView UA carries two markers Google (and Spotify's
 * bot checks) reject with a blank / "browser not secure" page: "; wv" and
 * "Version/4.0". Stripping only "; wv" (the old code) left "Version/4.0"
 * behind, so the login pages still saw an embedded WebView.
 */
internal fun chromeMobileUserAgent(defaultUserAgent: String?): String {
    val chromeVersion = Regex("""Chrome/([0-9]+(?:\.[0-9]+){3})""")
        .find(defaultUserAgent.orEmpty())?.groupValues?.get(1) ?: "120.0.0.0"
    val androidVersion = Regex("""Android ([0-9]+(?:\.[0-9]+)?)""")
        .find(defaultUserAgent.orEmpty())?.groupValues?.get(1) ?: "14"
    return "Mozilla/5.0 (Linux; Android $androidVersion; K) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/$chromeVersion Mobile Safari/537.36"
}

/**
 * Desktop Chrome UA (same Chrome version as the WebView) for Spotify.
 * With a mobile UA, accounts.spotify.com serves the mobile flow that
 * tries to hand off to the Spotify app / mobile web player and stays
 * an empty black page in an embedded WebView; the desktop flow renders
 * the plain login form. Spotube's Android Spotify login ships exactly
 * this recipe (desktop UA + accounts root). Google/Apple keep the
 * mobile UA above, which their sign-in pages accept.
 */
internal fun chromeDesktopUserAgent(defaultUserAgent: String?): String {
    val chromeVersion = Regex("""Chrome/([0-9]+(?:\.[0-9]+){3})""")
        .find(defaultUserAgent.orEmpty())?.groupValues?.get(1) ?: "120.0.0.0"
    return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/$chromeVersion Safari/537.36"
}

/**
 * Primary UA is a plain mobile Chrome UA for every service
 * (verdict 2027-01-01: Spotify's desktop UA served a non-responsive
 * desktop layout on the phone, and Google rejected the embedded
 * sign-in as an insecure browser). The mobile UA carries no "; wv"
 * / "Version/4.0" WebView markers and matches the Android client
 * hints, so accounts.spotify.com serves its responsive form and
 * the email/password path fits the screen. Spotify's fallback
 * (blank-page escalation) switches to the desktop UA as the second
 * rendering path; the software layer already guarantees paint.
 */
internal fun loginUserAgent(
    service: MusicService,
    defaultUserAgent: String?,
    fallback: Boolean = false,
): String =
    if (service == MusicService.SPOTIFY && fallback) {
        chromeDesktopUserAgent(defaultUserAgent)
    } else {
        chromeMobileUserAgent(defaultUserAgent)
    }

/** Desktop UA (and Windows client hints) only on Spotify fallback. */
internal fun loginUsesDesktopUa(service: MusicService, fallback: Boolean): Boolean =
    service == MusicService.SPOTIFY && fallback

/**
 * Google OAuth must not run inside a WebView: Google blocks it
 * ("browser tidak aman" / disallowed_useragent) no matter how the
 * UA is dressed, because the request still comes from an embedded
 * view. Spotify's "Continue with Google" navigation is therefore
 * handed to a Custom Tab (the real browser) via [createLoginWebView]'s
 * onExternalOAuth callback. Honest limit: a Custom Tab's cookies
 * live in the browser's jar and Android gives the app no way to
 * read them, so finishing Google sign-in there cannot auto-connect
 * Spotify here -- the dialog explains that and keeps the
 * email/password form (responsive, in-app) as the working path.
 * YouTube Music keeps its in-app Google page: its session cookie
 * is only capturable from this WebView, and the mobile Chrome UA
 * above is the configuration that page accepts.
 */
internal fun shouldOpenOAuthInCustomTab(
    service: MusicService,
    scheme: String?,
    host: String?,
): Boolean =
    service == MusicService.SPOTIFY &&
        scheme == "https" &&
        host?.lowercase() == "accounts.google.com"

/**
 * Paint path per attempt: primary leaves the layer type alone
 * (hardware-accelerated compositor); fallback forces software
 * rendering, the standard workaround for WebViews that commit a
 * black frame on OEM GPU stacks (HyperOS/Mali included) while the
 * DOM underneath is fine.
 */
internal fun loginLayerType(fallback: Boolean): Int =
    if (fallback) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_NONE

/**
 * Provider-aware paint path: Spotify's script-built login form inside a
 * Compose Dialog hits a known black-frame compositor bug on OEM GPU stacks
 * (HyperOS/Adreno 610/Mali) when left on LAYER_TYPE_NONE, even while the DOM
 * finishes loading (score=609). Defaulting Spotify to software rendering
 * guarantees the frame visibly paints; other providers keep hardware unless
 * fallback triggers.
 */
internal fun loginLayerTypeForService(service: MusicService, fallback: Boolean): Int =
    if (fallback || service == MusicService.SPOTIFY) View.LAYER_TYPE_SOFTWARE
    else View.LAYER_TYPE_NONE

/**
 * Mixed-content policy per provider — never ALWAYS_ALLOW, and not one
 * global mode for all three. Google (YTM) and Apple sign-in pages are
 * fully https (main frame is pinned to https allowed hosts), so any
 * http subresource on a credential page is a downgrade/tracker and
 * stays blocked: NEVER_ALLOW. Spotify keeps COMPATIBILITY (Chrome's
 * own default: active mixed content blocked, passive allowed) — its
 * login/captcha bootstrap is the one with the blank-form history
 * where a blocked passive subresource silently killed the script-
 * built form, so it is not tightened blind. Child popup windows go
 * through createLoginWebView with the same service, so they inherit
 * exactly this policy.
 */
internal fun loginMixedContentMode(service: MusicService): Int = when (service) {
    MusicService.SPOTIFY -> WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    MusicService.YOUTUBE_MUSIC,
    MusicService.APPLE_MUSIC,
    -> WebSettings.MIXED_CONTENT_NEVER_ALLOW
}

/**
 * Resources a login page may be granted. Spotify's page probes
 * Widevine/EME (protected media) while bootstrapping; with no
 * onPermissionRequest override the request is denied and the
 * bootstrap can stall on an empty black page — on a real device
 * with a Widevine CDM, while an emulator without one takes the
 * fast-fail path and renders the form. Grant protected-media only,
 * only on the service's own registrable domain (derived from its
 * cookie URLs, so identity-provider/captcha hosts get nothing);
 * camera/mic/MIDI and every other resource stay denied.
 */
internal fun grantedLoginResources(
    service: MusicService,
    scheme: String?,
    host: String?,
    resources: Array<String>,
): List<String> {
    if (scheme != "https") return emptyList()
    val normalized = host?.lowercase().orEmpty()
    val ownDomain = service.cookieUrls.any { url ->
        // String parsing, not Uri: this stays JVM-unit-testable.
        val parent = url.substringAfter("://").substringBefore("/")
            .split(".").takeLast(2).joinToString(".")
        parent.isNotBlank() &&
            (normalized == parent || normalized.endsWith(".$parent"))
    }
    return if (ownDomain) {
        resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
    } else {
        emptyList()
    }
}

/**
 * Set-Cookie expiry variants for [name] on [host]: host-only, the host
 * as Domain, and the registrable parent as Domain. Session cookies
 * like sp_dc are set for .spotify.com, so expiring only the host-only
 * variant (the old code) left them alive.
 */
internal fun cookieExpiryHeaders(name: String, host: String): List<String> {
    val base = "$name=; Max-Age=0; Path=/"
    if (host.isBlank()) return listOf(base)
    val parent = host.split(".").takeLast(2).joinToString(".")
    return listOf(base, "$base; Domain=$host", "$base; Domain=.$parent").distinct()
}

/** Why a login page failed, for a visible Indonesian diagnostic. */
enum class LoginErrorKind {
    NETWORK, HOST_LOOKUP, TIMEOUT, SSL, HTTP, BLOCKED, RENDERER_GONE, BLANK_PAGE,
    REDIRECT_LOOP, UNKNOWN,
}

/** [code] is the WebView/HTTP error code, [host] the failing host only. */
data class LoginLoadError(
    val kind: LoginErrorKind,
    val code: Int = 0,
    val host: String = "",
    // Counts/config only (probe score, readyState, fallback,
    // provider version): shown in the diagnostic so a user
    // screenshot names the actual failure instead of "kode 0".
    val detail: String = "",
)

/** WebViewClient ERROR_* code -> diagnostic kind. */
internal fun loginErrorKindForWebViewCode(code: Int): LoginErrorKind = when (code) {
    -2 -> LoginErrorKind.HOST_LOOKUP // ERROR_HOST_LOOKUP
    -8 -> LoginErrorKind.TIMEOUT // ERROR_TIMEOUT
    -11 -> LoginErrorKind.SSL // ERROR_FAILED_SSL_HANDSHAKE
    -6, -7 -> LoginErrorKind.NETWORK // ERROR_CONNECT, ERROR_IO
    else -> LoginErrorKind.UNKNOWN
}

/**
 * Main-frame HTTP statuses worth surfacing: a bot-wall 403/429 or a
 * server 5xx renders as an empty (black) body with onPageFinished and
 * no onReceivedError, so without this it looked like a silent blank.
 * Other 4xx can accompany a usable form, so they are not flagged.
 */
internal fun isLoginHttpError(statusCode: Int): Boolean =
    statusCode == 403 || statusCode == 429 || statusCode >= 500

/**
 * Only blocked https main-frame navigations are a user-visible problem
 * (an unlisted identity/captcha host). Blocked spotify://-style deep
 * links are the page trying to open its app: expected, stay silent.
 */
internal fun shouldReportBlockedNavigation(
    scheme: String?,
    isForMainFrame: Boolean,
    allowed: Boolean,
): Boolean = !allowed && isForMainFrame && scheme == "https"

/**
 * Blank-page probe, read in the page: visible text length plus a
 * weight per VISIBLE interactive element (a script-built page that
 * died before paint still has hidden inputs in the DOM; counting
 * those read as "content" while the user stared at black).
 * Counts only — never form values.
 * Spotify's login is script-built, so a finished page whose body stays
 * near-empty is the reported "kosong hitam", not a slow form.
 */
internal const val LOGIN_BLANK_PROBE_JS: String =
    "(function(){try{var b=document.body;if(!b)return '0|nobody|0|0';" +
        "var t=(b.innerText||'').trim().length;" +
        "var els=b.querySelectorAll('input,button,a,[role=\"button\"]');" +
        "var n=0;for(var i=0;i<els.length&&i<200;i++){var e=els[i];" +
        "var r=e.getBoundingClientRect();if(r.width<2||r.height<2)continue;" +
        "var cs=getComputedStyle(e);" +
        "if(cs.display==='none'||cs.visibility==='hidden'||" +
        "parseFloat(cs.opacity||'1')<0.05)continue;n++;}" +
        "return (t+n*40)+'|'+document.readyState+'|'+" +
        "b.childElementCount+'|'+" +
        "document.scripts.length;}catch(e){return '-1|error|0|0';}})()"

/**
 * Probe result: visible-content [score] plus the facts that
 * separate the blank causes — readyState "loading" is a slow
 * network, "complete" with scripts but no children is JS that
 * died/was blocked, children with score 0 is hidden content.
 */
data class LoginProbe(
    val score: Int,
    val readyState: String = "",
    val bodyChildren: Int = 0,
    val scripts: Int = 0,
)

/** evaluateJavascript hands back e.g. "\"542|complete|3|12\"". */
internal fun parseLoginProbe(raw: String?): LoginProbe {
    val parts = raw?.trim()?.trim('"')?.split("|").orEmpty()
    return LoginProbe(
        score = parts.getOrNull(0)?.toIntOrNull() ?: -1,
        readyState = parts.getOrNull(1).orEmpty(),
        bodyChildren = parts.getOrNull(2)?.toIntOrNull() ?: 0,
        scripts = parts.getOrNull(3)?.toIntOrNull() ?: 0,
    )
}

internal fun parseLoginProbeScore(raw: String?): Int =
    parseLoginProbe(raw).score

/** -1 means the probe itself failed; never punish the page for that. */
internal fun isLoginPageBlank(score: Int): Boolean = score in 0..20

enum class LoginBlankAction { WAIT, RELOAD, FALLBACK, FAIL }

/**
 * [emptyProbes] consecutive blank probes (1s apart, after a grace
 * delay): reload once bypassing cache, then switch once to the
 * fallback rendering path ([loginUserAgent]/[loginLayerType]) in a
 * fresh WebView, and only then give up into the visible error +
 * retry state instead of black forever. Retrying the identical
 * config reproduced the identical blank page on the phone.
 */
internal fun loginBlankAction(
    emptyProbes: Int,
    alreadyReloaded: Boolean,
    alreadyFallback: Boolean = false,
): LoginBlankAction =
    when {
        // Patience is the fix, not a nicety: even on CI's fast
        // network the Spotify form needed ~13s to commit, and
        // the old 5-probe reload (with cache cleared) restarted
        // the JS bundle download on the phone's slow link every
        // few seconds, so the form could never finish. Reload
        // once at ~12s blank, escalate at ~30s.
        emptyProbes < 12 -> LoginBlankAction.WAIT
        !alreadyReloaded -> LoginBlankAction.RELOAD
        emptyProbes < 30 -> LoginBlankAction.WAIT
        !alreadyFallback -> LoginBlankAction.FALLBACK
        else -> LoginBlankAction.FAIL
    }

internal fun isAllowedLoginHost(service: MusicService, host: String?): Boolean {
    val normalized = host?.lowercase().orEmpty()
    return normalized in service.allowedHosts ||
        service.allowedHosts.any { normalized.endsWith(".$it") }
}

/**
 * Main-frame navigations stay pinned to the service + its identity
 * providers. Subframes (captcha, Apple/Google auth iframes) only need to
 * be https: pinning them to the same host list silently blocked the
 * captcha/auth iframe and left a blank page. about:blank is how
 * window.open popups and React apps start, so it is never blocked.
 */
internal fun isAllowedLoginNavigation(
    service: MusicService,
    scheme: String?,
    host: String?,
    isForMainFrame: Boolean,
): Boolean = when {
    scheme == "about" -> host.isNullOrBlank() || host == "blank"
    scheme != "https" -> false
    !isForMainFrame -> true
    else -> isAllowedLoginHost(service, host)
}

/**
 * Match the UA client hints to the UA string ([loginUserAgent]): by
 * default Sec-CH-UA still brands the browser "Android WebView", which
 * Google's and Spotify's bot checks read even when the UA looks like
 * Chrome. The hints must agree with the UA — desktop UA with Android /
 * mobile hints (or the reverse) is itself a bot signal, so Spotify's
 * desktop UA gets Windows, non-mobile hints with no model.
 */
private fun applyChromeClientHints(webView: WebView, chromeVersion: String, desktop: Boolean) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
    val major = chromeVersion.substringBefore(".")
    fun brand(name: String, majorVersion: String, fullVersion: String) =
        UserAgentMetadata.BrandVersion.Builder()
            .setBrand(name).setMajorVersion(majorVersion)
            .setFullVersion(fullVersion).build()
    val _ = runCatching {
        val builder = UserAgentMetadata.Builder()
            .setBrandVersionList(
                listOf(
                    brand("Chromium", major, chromeVersion),
                    brand("Google Chrome", major, chromeVersion),
                    brand("Not-A.Brand", "99", "99.0.0.0"),
                ),
            )
            .setFullVersion(chromeVersion)
            .setWow64(false)
        if (desktop) {
            builder.setPlatform("Windows")
                .setPlatformVersion("15.0.0")
                .setMobile(false)
        } else {
            builder.setPlatform("Android")
                .setPlatformVersion(Build.VERSION.RELEASE.orEmpty())
                .setModel(Build.MODEL.orEmpty())
                .setMobile(true)
        }
        WebSettingsCompat.setUserAgentMetadata(webView.settings, builder.build())
    }
}

/**
 * Hardened login WebView: JavaScript only because the login pages need it,
 * file/content access off, navigation pinned to the service's own hosts
 * (plus its identity provider), no JS bridges at all. Popup windows get
 * a real child WebView (same profile/settings/clients) handed to
 * [onChildWindow] for display; reusing the opener WebView as its own
 * popup left Spotify on a blank black about:blank page. Every failure
 * path (network, HTTP bot-wall, SSL, blocked host, renderer death)
 * reports a [LoginLoadError] so the host can show a diagnostic + retry
 * instead of a silent blank page.
 */
@SuppressLint("SetJavaScriptEnabled")
fun createLoginWebView(
    context: Context,
    service: MusicService,
    fallbackConfig: Boolean = false,
    onPageFinished: (String) -> Unit,
    onBlockedNavigation: (String) -> Unit = {},
    onRenderProcessGone: () -> Unit = {},
    onLoadError: (LoginLoadError) -> Unit = {},
    onPageStarted: (String) -> Unit = {},
    onProgress: (Int) -> Unit = {},
    onChildWindow: (WebView) -> Unit = {},
    onCloseChildWindow: () -> Unit = {},
    onExternalOAuth: (String) -> Unit = {},
): WebView {
    val webView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        visibility = View.VISIBLE
        alpha = 1f
        isFocusable = true
        isFocusableInTouchMode = true
    }
    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        val _ = runCatching {
            WebViewCompat.setProfile(webView, "euristic_" + service.name.lowercase())
        }
    }
    with(webView.settings) {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        // Per provider (see loginMixedContentMode): Spotify
        // COMPATIBILITY, Google/Apple NEVER_ALLOW, never ALWAYS_ALLOW.
        mixedContentMode = loginMixedContentMode(service)
        // Spotify's login (and its captcha challenge) opens windows and
        // stays a blank black page without multiple-window support.
        setSupportMultipleWindows(true)
        javaScriptCanOpenWindowsAutomatically = true
        @Suppress("DEPRECATION") // WebSQL storage flag; harmless on new WebView, kept for login persistence
        databaseEnabled = true
        // Responsive viewport: wide viewport meta support without
        // overview shrink, so the mobile login form lays out at
        // device width instead of a zoomed-out desktop page.
        loadWithOverviewMode = false
        useWideViewPort = true
        textZoom = 100
        mediaPlaybackRequiresUserGesture = false
        cacheMode = WebSettings.LOAD_DEFAULT
        // Explicit, same for every provider: nothing here may silently
        // turn a login page blank (blocked images/network, safe-browsing
        // interstitials are shown by the WebView itself, zoom for forms).
        setSafeBrowsingEnabled(true)
        loadsImagesAutomatically = true
        blockNetworkImage = false
        blockNetworkLoads = false
        setSupportZoom(true)
        builtInZoomControls = false
        displayZoomControls = false
        setGeolocationEnabled(false)
        // Pre-raster off for Spotify and on fallback: offscreen
        // pre-raster is a known black-frame cause on OEM GPU
        // stacks for script-built pages, and Spotify's form is
        // exactly that; the login dialog is foreground anyway.
        offscreenPreRaster = !fallbackConfig &&
            service != MusicService.SPOTIFY
        @Suppress("DEPRECATION") // form-data persistence off: credentials never stored
        saveFormData = false
        userAgentString = loginUserAgent(service, userAgentString, fallbackConfig)
    }
    webView.setLayerType(loginLayerTypeForService(service, fallbackConfig), null)
    // Ensure timers and rendering pipeline are active even if another WebView paused them.
    val _ = runCatching {
        webView.onResume()
        webView.resumeTimers()
    }
    // Foreground login dialog: keep the renderer important so an
    // aggressive OEM memory manager does not kill it mid-form
    // (waived as soon as the view is not visible).
    val _ = runCatching {
        webView.setRendererPriorityPolicy(
            WebView.RENDERER_PRIORITY_IMPORTANT, true,
        )
    }
    // Login pages paint their own background; never algorithmically
    // darken them (a light form darkened to near-black reads as blank),
    // and start from white instead of a black flash before first paint.
    // Older WebView providers lack ALGORITHMIC_DARKENING; fall back to
    // the legacy force-dark switch so the guarantee holds there too
    // (an outdated HyperOS WebView provider is exactly that case).
    if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
        val _ = runCatching {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
        }
    } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
        val _ = runCatching {
            @Suppress("DEPRECATION")
            WebSettingsCompat.setForceDark(
                webView.settings, WebSettingsCompat.FORCE_DARK_OFF,
            )
        }
    }
    webView.setBackgroundColor(android.graphics.Color.WHITE)
    val chromeVersion = Regex("""Chrome/([0-9.]+)""")
        .find(webView.settings.userAgentString.orEmpty())?.groupValues?.get(1)
        ?: "120.0.0.0"
    applyChromeClientHints(
        webView, chromeVersion,
        desktop = loginUsesDesktopUa(service, fallbackConfig),
    )
    // Accept on BOTH jars (profile + default): if setProfile failed
    // above, the page writes to the default jar and capture reads
    // both, so third-party (captcha/IdP) cookies must be allowed
    // in whichever jar is actually in use.
    AccountSessions.allCookieManagers(context, service).forEach { cookies ->
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)
    }
    // Provider package + version is the first thing that differs
    // between an emulator that renders the form and a phone that
    // does not; log it (and the attempt config) so a device log
    // names the actual WebView instead of guessing.
    val provider = runCatching {
        WebViewCompat.getCurrentWebViewPackage(context)
    }.getOrNull()
    val appliedProfile = if (
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    ) {
        runCatching { WebViewCompat.getProfile(webView) }.getOrNull()
    } else {
        null
    }
    android.util.Log.i(
        "EuristicLogin",
        "service=${service.name} fallback=$fallbackConfig " +
            "profile=${appliedProfile ?: "default-fallback"} " +
            "provider=${provider?.packageName ?: "?"} " +
            "providerVersion=${provider?.versionName ?: "?"} " +
            "chrome=$chromeVersion",
    )
    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            // Google OAuth leaves the WebView (see
            // shouldOpenOAuthInCustomTab): the host opens it in a
            // Custom Tab and shows guidance; the form behind stays.
            if (shouldOpenOAuthInCustomTab(service, url.scheme, url.host)) {
                onExternalOAuth(url.toString())
                return true
            }
            val allowed = isAllowedLoginNavigation(
                service, url.scheme, url.host, request.isForMainFrame,
            )
            // Host only, never the full URL (it can carry auth params).
            if (shouldReportBlockedNavigation(url.scheme, request.isForMainFrame, allowed)) {
                onBlockedNavigation(url.host.orEmpty())
            }
            return !allowed
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // Never let a stray http page render inside the login view,
            // but about:blank (popup/React bootstrap) must not be stopped.
            // Other schemes (spotify:// app hand-off) stop silently: the
            // form behind them is still usable. An http downgrade of the
            // login itself is a real failure, so it is reported.
            val uri = url.toUri()
            if (uri.scheme != "https" && uri.scheme != "about") {
                view.stopLoading()
                if (uri.scheme == "http") {
                    onLoadError(
                        LoginLoadError(LoginErrorKind.BLOCKED, host = uri.host.orEmpty()),
                    )
                }
                return
            }
            onPageStarted(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            // Persist session cookies before the host tries to capture
            // them; without the flush sp_dc could still be in memory
            // only and capture/polling missed a completed login.
            AccountSessions.allCookieManagers(view.context, service)
                .forEach { manager -> val _ = runCatching { manager.flush() } }
            view.visibility = View.VISIBLE
            view.postInvalidate()
            onPageFinished(url)
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            // First paint committed (host only): separates "DOM
            // never built" from "painted but black" in a device log.
            view.visibility = View.VISIBLE
            view.postInvalidate()
            android.util.Log.i(
                "EuristicLogin",
                "service=${service.name} commitVisible " +
                    "host=${runCatching { url.toUri().host.orEmpty() }.getOrDefault("")}",
            )
        }

        @Deprecated("Deprecated in Java")
        override fun onTooManyRedirects(
            view: WebView,
            cancelMsg: Message?,
            continueMsg: Message?,
        ) {
            // Default cancels silently and leaves a blank page; a
            // redirect loop (poisoned half-session bouncing between
            // accounts and the player) is a visible diagnostic.
            cancelMsg?.sendToTarget()
            onLoadError(
                LoginLoadError(
                    LoginErrorKind.REDIRECT_LOOP,
                    host = runCatching { view.url?.toUri()?.host.orEmpty() }
                        .getOrDefault(""),
                ),
            )
        }

        @androidx.annotation.RequiresApi(27)
        override fun onSafeBrowsingHit(
            view: WebView,
            request: WebResourceRequest,
            threatType: Int,
            callback: SafeBrowsingResponse,
        ) {
            // Explicit interstitial (never silently proceed, never
            // silently blank): safe browsing is on, so its warning
            // page must actually be shown.
            android.util.Log.w(
                "EuristicLogin",
                "service=${service.name} safeBrowsing threat=$threatType " +
                    "host=${request.url.host.orEmpty()}",
            )
            // onSafeBrowsingHit itself is API 27+, so this is never
            // invoked on API 26.
            callback.showInterstitial(true)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: android.webkit.WebResourceError,
        ) {
            // ERR_ABORTED fires for ordinary redirect chains; it is not a
            // failed page and must not replace the form with an error.
            if (request.isForMainFrame && error.errorCode != -3) { // ERR_ABORTED
                onLoadError(
                    LoginLoadError(
                        kind = loginErrorKindForWebViewCode(error.errorCode),
                        code = error.errorCode,
                        host = request.url.host.orEmpty(),
                    ),
                )
            } else if (!request.isForMainFrame && error.errorCode != -3) {
                // A blocked/failed JS bundle host is exactly how a
                // script-built form stays blank with a clean main
                // frame; host + code only, never the URL.
                android.util.Log.w(
                    "EuristicLogin",
                    "service=${service.name} subresourceError " +
                        "code=${error.errorCode} " +
                        "host=${request.url.host.orEmpty()}",
                )
            }
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: android.webkit.WebResourceResponse,
        ) {
            // Bot-wall / server error on the main frame: the body is
            // typically empty black and onPageFinished still fires, so
            // this is the only signal that anything went wrong.
            if (request.isForMainFrame && isLoginHttpError(errorResponse.statusCode)) {
                onLoadError(
                    LoginLoadError(
                        kind = LoginErrorKind.HTTP,
                        code = errorResponse.statusCode,
                        host = request.url.host.orEmpty(),
                    ),
                )
            }
        }

        override fun onReceivedSslError(
            view: WebView,
            handler: SslErrorHandler,
            error: SslError,
        ) {
            // Never proceed past a bad certificate; surface the same
            // error + retry state instead of a silent blank page.
            handler.cancel()
            onLoadError(
                LoginLoadError(
                    kind = LoginErrorKind.SSL,
                    code = error.primaryError,
                    host = runCatching { error.url.toUri().host.orEmpty() }
                        .getOrDefault(""),
                ),
            )
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Renderer crashed / was killed (OOM): returning true keeps the app
            // alive. The WebView is unusable now, so detach it; destroy() stays
            // with the host (AndroidView onRelease) to avoid a double destroy.
            val _ = runCatching { view.stopLoading() }
            (view.parent as? ViewGroup)?.removeView(view)
            onRenderProcessGone()
            return true
        }
    }
    webView.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            onProgress(newProgress)
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            // See grantedLoginResources: Spotify probes Widevine
            // while bootstrapping and a denied/absent answer can
            // stall it on black. Grant protected-media to the
            // service's own https hosts only; deny everything else
            // explicitly so no request is left hanging.
            val granted = grantedLoginResources(
                service, request.origin.scheme, request.origin.host,
                request.resources,
            )
            android.util.Log.i(
                "EuristicLogin",
                "service=${service.name} permission " +
                    "host=${request.origin.host.orEmpty()} " +
                    "requested=${request.resources.joinToString(",")} " +
                    "granted=${granted.joinToString(",")}",
            )
            if (granted.isNotEmpty()) {
                request.grant(granted.toTypedArray())
            } else {
                request.deny()
            }
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
            // Errors only, source host only — never the message body
            // (it can carry page/auth details). A script that dies
            // before paint is otherwise indistinguishable from a
            // paint failure in a device log.
            if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                android.util.Log.w(
                    "EuristicLogin",
                    "service=${service.name} consoleError host=" +
                        runCatching {
                            consoleMessage.sourceId().toUri().host.orEmpty()
                        }.getOrDefault(""),
                )
            }
            return true
        }

        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport
                ?: return false
            // A real child window with the same profile/settings/clients;
            // the host shows it as an overlay with its own Tutup button.
            val child = createLoginWebView(
                context = view.context,
                service = service,
                fallbackConfig = fallbackConfig,
                onPageFinished = onPageFinished,
                onBlockedNavigation = onBlockedNavigation,
                onRenderProcessGone = onCloseChildWindow,
                onLoadError = onLoadError,
                onPageStarted = onPageStarted,
                onProgress = onProgress,
                onChildWindow = onChildWindow,
                onCloseChildWindow = onCloseChildWindow,
                onExternalOAuth = onExternalOAuth,
            )
            transport.webView = child
            resultMsg.sendToTarget()
            onChildWindow(child)
            return true
        }

        override fun onCloseWindow(view: WebView) {
            onCloseChildWindow()
        }
    }
    return webView
}
