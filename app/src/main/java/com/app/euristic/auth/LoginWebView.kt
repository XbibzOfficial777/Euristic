package com.app.euristic.auth

import androidx.core.net.toUri

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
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
        loginUrl = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F",
        cookieUrls = listOf("https://open.spotify.com", "https://accounts.spotify.com"),
        allowedHosts = setOf(
            "open.spotify.com", "accounts.spotify.com", "www.spotify.com",
            "spotify.com", "challenge.spotify.com", "www.google.com",
            "www.gstatic.com", "www.recaptcha.net", "hcaptcha.com",
            // "Continue with Google / Facebook / Apple" identity providers.
            "accounts.google.com", "www.facebook.com", "m.facebook.com",
            "appleid.apple.com", "idmsa.apple.com",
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
 * Match the UA client hints to [chromeMobileUserAgent]: by default the
 * Sec-CH-UA header still brands the browser "Android WebView", which
 * Google's sign-in checks even when the UA string looks like Chrome.
 */
private fun applyChromeClientHints(webView: WebView, chromeVersion: String) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
    val major = chromeVersion.substringBefore(".")
    fun brand(name: String, majorVersion: String, fullVersion: String) =
        UserAgentMetadata.BrandVersion.Builder()
            .setBrand(name).setMajorVersion(majorVersion)
            .setFullVersion(fullVersion).build()
    val _ = runCatching {
        WebSettingsCompat.setUserAgentMetadata(
            webView.settings,
            UserAgentMetadata.Builder()
                .setBrandVersionList(
                    listOf(
                        brand("Chromium", major, chromeVersion),
                        brand("Google Chrome", major, chromeVersion),
                        brand("Not-A.Brand", "99", "99.0.0.0"),
                    ),
                )
                .setFullVersion(chromeVersion)
                .setPlatform("Android")
                .setPlatformVersion(Build.VERSION.RELEASE.orEmpty())
                .setModel(Build.MODEL.orEmpty())
                .setMobile(true)
                .setWow64(false)
                .build(),
        )
    }
}

/**
 * Hardened login WebView: JavaScript only because the login pages need it,
 * file/content access off, mixed content off, navigation pinned to the
 * service's own hosts (plus its identity provider), no JS bridges at all.
 * Popup windows get a real child WebView (same profile/settings/clients)
 * handed to [onChildWindow] for display; reusing the opener WebView as
 * its own popup left Spotify on a blank black about:blank page.
 */
@SuppressLint("SetJavaScriptEnabled")
fun createLoginWebView(
    context: Context,
    service: MusicService,
    onPageFinished: (String) -> Unit,
    onBlockedNavigation: (String) -> Unit = {},
    onRenderProcessGone: () -> Unit = {},
    onLoadError: () -> Unit = {},
    onPageStarted: (String) -> Unit = {},
    onProgress: (Int) -> Unit = {},
    onChildWindow: (WebView) -> Unit = {},
    onCloseChildWindow: () -> Unit = {},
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
        offscreenPreRaster = true
        userAgentString = chromeMobileUserAgent(userAgentString)
    }
    val chromeVersion = Regex("""Chrome/([0-9.]+)""")
        .find(webView.settings.userAgentString.orEmpty())?.groupValues?.get(1)
        ?: "120.0.0.0"
    applyChromeClientHints(webView, chromeVersion)
    val cookies = AccountSessions.cookieManagerFor(context, service)
    cookies.setAcceptCookie(true)
    cookies.setAcceptThirdPartyCookies(webView, true)
    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            val allowed = isAllowedLoginNavigation(
                service, url.scheme, url.host, request.isForMainFrame,
            )
            if (!allowed && request.isForMainFrame) onBlockedNavigation(url.toString())
            return !allowed
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            // Never let a stray http page render inside the login view,
            // but about:blank (popup/React bootstrap) must not be stopped.
            val uri = url.toUri()
            if (uri.scheme != "https" && uri.scheme != "about") {
                view.stopLoading()
                onLoadError()
                return
            }
            onPageStarted(url)
        }

        override fun onPageFinished(view: WebView, url: String) {
            onPageFinished(url)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: android.webkit.WebResourceError,
        ) {
            // ERR_ABORTED fires for ordinary redirect chains; it is not a
            // failed page and must not replace the form with an error.
            if (request.isForMainFrame && error.errorCode != -3 // WebViewClient ERR_ABORTED) {
                onLoadError()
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
            onLoadError()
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
                onPageFinished = onPageFinished,
                onBlockedNavigation = onBlockedNavigation,
                onRenderProcessGone = onCloseChildWindow,
                onLoadError = onLoadError,
                onPageStarted = onPageStarted,
                onProgress = onProgress,
                onChildWindow = onChildWindow,
                onCloseChildWindow = onCloseChildWindow,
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
