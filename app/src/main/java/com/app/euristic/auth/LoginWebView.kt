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
        // Accounts root, NOT /login?continue=open.spotify.com: the
        // continue target is the heavy web-player shell, which renders
        // as an empty black page inside a WebView (and a half-finished
        // session cookie in the profile redirects straight into it,
        // before any form). The root lands on the login form, or on
        // the account/status page when already signed in; either way
        // sp_dc is set on accounts.spotify.com and capture sees it.
        // This is also the entry point Spotube's working Android
        // Spotify login uses.
        loginUrl = "https://accounts.spotify.com/",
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
        clearWebViewCookies(context, service)
    }

    /**
     * Expire every cookie in the service's WebView profile. Also the
     * recovery for a poisoned half-session (partial cookies that make
     * Spotify redirect past the form into a blank page on every retry):
     * the login error state offers it as "hapus sesi tersimpan".
     */
    fun clearWebViewCookies(context: Context, service: MusicService) {
        val _ = runCatching {
            val manager = cookieManagerFor(context, service)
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

internal fun loginUserAgent(service: MusicService, defaultUserAgent: String?): String =
    if (service == MusicService.SPOTIFY) {
        chromeDesktopUserAgent(defaultUserAgent)
    } else {
        chromeMobileUserAgent(defaultUserAgent)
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
    NETWORK, HOST_LOOKUP, TIMEOUT, SSL, HTTP, BLOCKED, RENDERER_GONE, BLANK_PAGE, UNKNOWN,
}

/** [code] is the WebView/HTTP error code, [host] the failing host only. */
data class LoginLoadError(
    val kind: LoginErrorKind,
    val code: Int = 0,
    val host: String = "",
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
 * weight per interactive element. Counts only — never form values.
 * Spotify's login is script-built, so a finished page whose body stays
 * near-empty is the reported "kosong hitam", not a slow form.
 */
internal const val LOGIN_BLANK_PROBE_JS: String =
    "(function(){try{var b=document.body;if(!b)return 0;" +
        "var t=(b.innerText||'').trim().length;" +
        "var n=b.querySelectorAll('input,button,a,[role=\"button\"]').length;" +
        "return t+n*40;}catch(e){return -1;}})()"

/** evaluateJavascript hands back e.g. "123", "null", or null. */
internal fun parseLoginProbeScore(raw: String?): Int =
    raw?.trim()?.trim('"')?.toIntOrNull() ?: -1

/** -1 means the probe itself failed; never punish the page for that. */
internal fun isLoginPageBlank(score: Int): Boolean = score in 0..20

enum class LoginBlankAction { WAIT, RELOAD, FAIL }

/**
 * [emptyProbes] consecutive blank probes (1s apart, after a grace
 * delay): reload once bypassing cache, then give up into the visible
 * error + retry state instead of black forever.
 */
internal fun loginBlankAction(emptyProbes: Int, alreadyReloaded: Boolean): LoginBlankAction =
    when {
        emptyProbes < 8 -> LoginBlankAction.WAIT
        !alreadyReloaded -> LoginBlankAction.RELOAD
        emptyProbes < 16 -> LoginBlankAction.WAIT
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
    onPageFinished: (String) -> Unit,
    onBlockedNavigation: (String) -> Unit = {},
    onRenderProcessGone: () -> Unit = {},
    onLoadError: (LoginLoadError) -> Unit = {},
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
        // Chrome's own default: active mixed content still blocked, but
        // a passive http subresource no longer silently kills the whole
        // script-built login form into a blank page (NEVER_ALLOW did).
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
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
        userAgentString = loginUserAgent(service, userAgentString)
    }
    // Login pages paint their own background; never algorithmically
    // darken them (a light form darkened to near-black reads as blank),
    // and start from white instead of a black flash before first paint.
    if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
        val _ = runCatching {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
        }
    }
    webView.setBackgroundColor(android.graphics.Color.WHITE)
    val chromeVersion = Regex("""Chrome/([0-9.]+)""")
        .find(webView.settings.userAgentString.orEmpty())?.groupValues?.get(1)
        ?: "120.0.0.0"
    applyChromeClientHints(
        webView, chromeVersion, desktop = service == MusicService.SPOTIFY,
    )
    val cookies = AccountSessions.cookieManagerFor(context, service)
    cookies.setAcceptCookie(true)
    cookies.setAcceptThirdPartyCookies(webView, true)
    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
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
            val _ = runCatching {
                AccountSessions.cookieManagerFor(view.context, service).flush()
            }
            onPageFinished(url)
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
