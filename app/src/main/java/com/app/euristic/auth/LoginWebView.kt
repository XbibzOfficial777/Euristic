package com.app.euristic.auth

import androidx.core.net.toUri

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
            "consent.google.com",
        ),
        sessionCookies = listOf("SAPISID", "__Secure-3PAPISID"),
        secureKey = "ytm_cookie",
    ),
    SPOTIFY(
        displayName = "Spotify",
        loginUrl = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F",
        cookieUrls = listOf("https://open.spotify.com", "https://accounts.spotify.com"),
        allowedHosts = setOf(
            "open.spotify.com", "accounts.spotify.com", "www.spotify.com",
            "spotify.com", "challenge.spotify.com", "www.google.com",
            "www.gstatic.com", "www.recaptcha.net",
        ),
        sessionCookies = listOf("sp_dc", "sp_key"),
        secureKey = "spotify_cookie",
    ),
    APPLE_MUSIC(
        displayName = "Apple Music",
        loginUrl = "https://music.apple.com/login",
        cookieUrls = listOf("https://music.apple.com", "https://idmsa.apple.com"),
        allowedHosts = setOf(
            "music.apple.com", "idmsa.apple.com", "appleid.apple.com",
            "www.apple.com", "auth.music.apple.com",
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
            "sp_t", "sp_landing", "sp_m", "OptanonConsent",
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
        // Also clear the WebView profile cookies for this service's domains.
        val _ = runCatching {
            val manager = cookieManagerFor(context, service)
            service.cookieUrls.forEach { url ->
                manager.getCookie(url)?.split(";")?.forEach { part ->
                    val name = part.substringBefore("=").trim()
                    if (name.isNotBlank()) {
                        manager.setCookie(url, "$name=; Max-Age=0; Path=/")
                    }
                }
            }
            manager.flush()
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

    /** Capture session cookies for the service domains only. True if session found. */
    fun capture(context: Context, store: SecureStore, service: MusicService): Boolean {
        val manager = cookieManagerFor(context, service)
        manager.flush()
        val merged = linkedMapOf<String, String>()
        service.cookieUrls.forEach { url ->
            manager.getCookie(url)?.split(";")?.forEach { part ->
                val name = part.substringBefore("=").trim()
                val value = part.substringAfter("=", "").trim()
                if (name.isNotBlank() && value.isNotBlank()) merged[name] = value
            }
        }
        val header = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (!hasSession(service, header)) return false
        store.put(service.secureKey, filterCookies(service, header))
        return true
    }
}

/**
 * Hardened login WebView: JavaScript only because the login pages need it,
 * file/content access off, mixed content off, navigation pinned to the
 * service's own hosts (plus its identity provider), no JS bridges at all.
 */
@SuppressLint("SetJavaScriptEnabled")
fun createLoginWebView(
    context: Context,
    service: MusicService,
    onPageFinished: (String) -> Unit,
    onBlockedNavigation: (String) -> Unit = {},
    onRenderProcessGone: () -> Unit = {},
    onLoadError: () -> Unit = {},
): WebView {
    val webView = WebView(context)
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
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // Spotify's login (and its captcha challenge) opens windows and
        // stays a blank black page without multiple-window support.
        setSupportMultipleWindows(true)
        javaScriptCanOpenWindowsAutomatically = true
        @Suppress("DEPRECATION") // WebSQL storage flag; harmless on new WebView, kept for login persistence
        databaseEnabled = true
        loadWithOverviewMode = true
        useWideViewPort = true
        mediaPlaybackRequiresUserGesture = false
        cacheMode = WebSettings.LOAD_DEFAULT
        userAgentString = userAgentString?.replace("; wv", "") ?: userAgentString
    }
    val cookies = AccountSessions.cookieManagerFor(context, service)
    cookies.setAcceptCookie(true)
    cookies.setAcceptThirdPartyCookies(webView, true)
    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (url.scheme != "https") return true
            val host = url.host?.lowercase().orEmpty()
            val allowed = host in service.allowedHosts ||
                service.allowedHosts.any { host.endsWith(".$it") }
            if (!allowed) onBlockedNavigation(url.toString())
            return !allowed
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // Never let a stray http page render inside the login view.
            if ((url).toUri().scheme != "https") view.stopLoading()
        }

        override fun onPageFinished(view: WebView, url: String) {
            onPageFinished(url)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: android.webkit.WebResourceError,
        ) {
            if (request.isForMainFrame) onLoadError()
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
    webView.webChromeClient = object : android.webkit.WebChromeClient() {
        override fun onCreateWindow(
            view: WebView,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: android.os.Message?,
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport
                ?: return false
            transport.webView = view
            resultMsg.sendToTarget()
            return true
        }
    }
    return webView
}
