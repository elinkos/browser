package com.example.core.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Looper
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewRenderProcess
import androidx.webkit.WebViewRenderProcessClient
import com.example.common.AdBlockSettings
import com.example.common.GlobalUserAgentMode
import com.example.common.SiteSettings
import com.example.common.SpaceData
import com.example.common.UrlUtils
import com.example.common.UserScript
import com.example.core.adblock.AdBlockEngine
import com.example.data.repository.BrowserSettings
import java.io.ByteArrayInputStream
import java.io.File

sealed class JsDialogRequest {
    abstract val message: String
    data class Alert(override val message: String, val result: JsResult) : JsDialogRequest()
    data class Confirm(override val message: String, val result: JsResult) : JsDialogRequest()
    data class Prompt(override val message: String, val defaultValue: String, val result: JsPromptResult) : JsDialogRequest()
}

data class PageErrorInfo(
    val url: String,
    val description: String,
    val isSslError: Boolean = false,
    val isHttpsOnlyFallback: Boolean = false,
    val canProceedSsl: Boolean = false
)

interface WebEventListener {
    fun onPageStarted(tabId: String, url: String)
    fun onPageFinished(tabId: String, url: String, title: String)
    fun onProgressChanged(tabId: String, progress: Int)
    fun onTitleChanged(tabId: String, title: String)
    fun onFaviconReceived(tabId: String, icon: Bitmap?)
    fun onNavigationStateChanged(tabId: String, canGoBack: Boolean, canGoForward: Boolean, url: String)
    fun onPageError(tabId: String, error: PageErrorInfo)
    fun onSslErrorPrompt(tabId: String, error: PageErrorInfo, handler: SslErrorHandler)
    fun onAdBlocked(tabId: String)
    fun onPopupBlocked(tabId: String)
    fun onJsDialog(request: JsDialogRequest)
    fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onHideCustomView()
    fun onGeolocationPrompt(tabId: String, origin: String, callback: GeolocationPermissions.Callback)
    fun onWebPermissionRequest(tabId: String, request: PermissionRequest)
    fun onFileChooser(callback: ValueCallback<Array<Uri>>, acceptTypes: Array<String>, multiple: Boolean)
    fun onDownloadRequested(url: String, userAgent: String, contentDisposition: String, mimeType: String)
    fun onOpenNewTabRequested(url: String, inBackground: Boolean = false)
    fun onSelectionAction(action: SelectionAction, selectedText: String)
    fun onLongPressHit(type: Int, extra: String)
    fun onVideoDetected(tabId: String, hasVideo: Boolean)
    fun onRendererCrashed(tabId: String, didCrash: Boolean)
}

class WebRuntimeRegistry(
    private val context: Context,
    private val stateStore: WebViewStateStore,
    private val adBlockEngine: AdBlockEngine,
    private val readingSnapshotsDir: File
) {
    private val lock = Any()
    private val liveViews = LinkedHashMap<String, AiSelectionWebView>(8, 0.75f, true)
    private val tabMeta = HashMap<String, TabRuntimeMeta>()
    private val allowedSslHosts = HashSet<String>()
    private var defaultUserAgent: String = ""

    fun allowSslHostForSession(host: String) {
        if (host.isNotBlank()) {
            synchronized(lock) { allowedSslHosts.add(host.lowercase()) }
        }
    }

    data class TabRuntimeMeta(
        val tabId: String,
        val spaceId: String,
        val isIncognito: Boolean,
        val seedHex: String,
        val desktopMode: Boolean,
        var currentUrl: String = ""
    )

    val isMultiProfileSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    fun warmUpWebView() {
        runCatching {
            Looper.myQueue().addIdleHandler {
                runCatching {
                    if (defaultUserAgent.isEmpty()) {
                        defaultUserAgent = WebSettings.getDefaultUserAgent(context)
                    }
                    CookieManager.getInstance()
                }
                false
            }
        }
    }

    fun loadUrlWithSpaceHeaders(webView: WebView, url: String, space: SpaceData?) {
        if (space != null && space.id != SpaceData.DEFAULT_SPACE_ID && space.seedHex.isNotBlank() &&
            (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))
        ) {
            val headers = mapOf("Accept-Language" to SpaceFingerprint.acceptLanguageHeader(space.seedHex))
            webView.loadUrl(url, headers)
        } else {
            webView.loadUrl(url)
        }
    }

    fun deleteSpaceData(spaceId: String, profileName: String) {
        val victims = synchronized(lock) {
            val ids = tabMeta.values.filter { it.spaceId == spaceId }.map { it.tabId }
            ids.mapNotNull { id ->
                tabMeta.remove(id)
                id to liveViews.remove(id)
            }
        }
        victims.forEach { (id, wv) ->
            wv?.let {
                (it.parent as? ViewGroup)?.removeView(it)
                it.stopLoading()
                it.destroy()
            }
            stateStore.deleteState(id)
        }
        if (isMultiProfileSupported && profileName.isNotBlank() && profileName != SpaceData.DEFAULT_PROFILE_NAME) {
            runCatching { ProfileStore.getInstance().deleteProfile(profileName) }
        }
    }

    fun getOrCreateWebView(
        tabId: String,
        space: SpaceData?,
        isIncognito: Boolean,
        desktopMode: Boolean,
        settings: BrowserSettings,
        siteSettings: SiteSettings?,
        adBlockSettings: AdBlockSettings,
        userscripts: List<UserScript>,
        listener: WebEventListener
    ): AiSelectionWebView {
        synchronized(lock) {
            val existing = liveViews[tabId]
            if (existing != null) {
                applyRuntimeSettings(existing, space, isIncognito, desktopMode, settings, siteSettings)
                return existing
            }

            val maxCapacity = WebRuntimePolicy.maxLiveWebViews(context, settings.lowMemoryMode)
            evictIfNeededLocked(maxCapacity - 1, exceptTabId = tabId)

            val webView = createConfiguredWebView(
                tabId = tabId,
                space = space,
                isIncognito = isIncognito,
                desktopMode = desktopMode,
                settings = settings,
                siteSettings = siteSettings,
                adBlockSettings = adBlockSettings,
                userscripts = userscripts,
                listener = listener
            )
            liveViews[tabId] = webView
            tabMeta[tabId] = TabRuntimeMeta(
                tabId = tabId,
                spaceId = space?.id ?: SpaceData.DEFAULT_SPACE_ID,
                isIncognito = isIncognito,
                seedHex = space?.seedHex.orEmpty(),
                desktopMode = desktopMode
            )
            stateStore.restoreState(tabId, webView)
            return webView
        }
    }

    fun getExisting(tabId: String): AiSelectionWebView? = synchronized(lock) { liveViews[tabId] }

    fun trimToCapacity(capacity: Int, activeTabId: String?) {
        synchronized(lock) {
            evictIfNeededLocked(capacity, exceptTabId = activeTabId)
        }
    }

    fun destroyTab(tabId: String, isIncognito: Boolean, clearCookiesOnIncognitoExit: Boolean) {
        val removed = synchronized(lock) {
            tabMeta.remove(tabId)
            liveViews.remove(tabId)
        }
        removed?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        stateStore.deleteState(tabId)

        if (isIncognito) {
            val anyOtherIncognito = synchronized(lock) { tabMeta.values.any { it.isIncognito } }
            if (!anyOtherIncognito) {
                if (isMultiProfileSupported) {
                    runCatching { ProfileStore.getInstance().deleteProfile(INCOGNITO_PROFILE_NAME) }
                } else if (clearCookiesOnIncognitoExit) {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                }
            }
        }
    }

    fun applyGlobalSettings(
        settings: BrowserSettings,
        siteSettingsMap: Map<String, SiteSettings>,
        spaces: Map<String, SpaceData>
    ) {
        synchronized(lock) {
            val maxCap = WebRuntimePolicy.maxLiveWebViews(context, settings.lowMemoryMode)
            evictIfNeededLocked(maxCap, exceptTabId = null)
            for ((tabId, wv) in liveViews) {
                val meta = tabMeta[tabId] ?: continue
                val host = UrlUtils.extractHost(meta.currentUrl)
                applyRuntimeSettings(
                    webView = wv,
                    space = spaces[meta.spaceId],
                    isIncognito = meta.isIncognito,
                    desktopMode = meta.desktopMode,
                    settings = settings,
                    siteSettings = siteSettingsMap[host]
                )
            }
        }
    }

    fun clearBrowsingData(clearCache: Boolean, clearCookies: Boolean) {
        if (clearCache) {
            synchronized(lock) {
                liveViews.values.forEach { it.clearCache(true) }
            }
            WebStorage.getInstance().deleteAllData()
        }
        if (clearCookies) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    private fun evictIfNeededLocked(maxSize: Int, exceptTabId: String?) {
        val target = maxSize.coerceAtLeast(0)
        while (liveViews.size > target) {
            val victimEntry = liveViews.entries.firstOrNull { it.key != exceptTabId } ?: break
            val victimId = victimEntry.key
            val victimView = victimEntry.value
            val meta = tabMeta[victimId]
            if (meta != null && !meta.isIncognito) {
                stateStore.saveThumbnail(victimId, victimView)
                stateStore.saveState(victimId, victimView)
            }
            liveViews.remove(victimId)
            (victimView.parent as? ViewGroup)?.removeView(victimView)
            victimView.stopLoading()
            victimView.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(
        tabId: String,
        space: SpaceData?,
        isIncognito: Boolean,
        desktopMode: Boolean,
        settings: BrowserSettings,
        siteSettings: SiteSettings?,
        adBlockSettings: AdBlockSettings,
        userscripts: List<UserScript>,
        listener: WebEventListener
    ): AiSelectionWebView {
        val webView = AiSelectionWebView(context) { action, text ->
            listener.onSelectionAction(action, text)
        }
        if (defaultUserAgent.isEmpty()) {
            defaultUserAgent = webView.settings.userAgentString
        }

        // Isolate profile via Multi-Profile if supported
        if (isMultiProfileSupported) {
            val profileName = when {
                isIncognito -> INCOGNITO_PROFILE_NAME
                space != null && space.id != SpaceData.DEFAULT_SPACE_ID -> space.profileName
                else -> SpaceData.DEFAULT_PROFILE_NAME
            }
            runCatching {
                ProfileStore.getInstance().getOrCreateProfile(profileName)
                WebViewCompat.setProfile(webView, profileName)
            }
        }

        webView.settings.apply {
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = settings.safeBrowsingEnabled
            }
        }

        applyRuntimeSettings(webView, space, isIncognito, desktopMode, settings, siteSettings)

        // Inject pre-execution space fingerprint & document-start userscripts
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            if (space != null && space.id != SpaceData.DEFAULT_SPACE_ID && space.seedHex.isNotBlank()) {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    SpaceFingerprint.buildFingerprintScript(space.seedHex, space.blockWebRtc),
                    setOf("*")
                )
            }
            userscripts
                .filter { it.enabled && it.runAt == UserScript.RunAt.DOCUMENT_START && it.spaceId == (space?.id ?: SpaceData.DEFAULT_SPACE_ID) }
                .forEach { script ->
                    val guarded = wrapUserscriptWithPattern(script)
                    WebViewCompat.addDocumentStartJavaScript(webView, guarded, setOf("*"))
                }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE)) {
            WebViewCompat.setWebViewRenderProcessClient(
                webView,
                object : WebViewRenderProcessClient() {
                    override fun onRenderProcessUnresponsive(view: WebView, renderer: WebViewRenderProcess?) {}
                    override fun onRenderProcessResponsive(view: WebView, renderer: WebViewRenderProcess?) {}
                }
            )
        }

        webView.setOnLongClickListener {
            val hit = webView.hitTestResult
            if (hit.type != WebView.HitTestResult.UNKNOWN_TYPE && !hit.extra.isNullOrBlank()) {
                listener.onLongPressHit(hit.type, hit.extra.orEmpty())
                true
            } else {
                false
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            listener.onDownloadRequested(url, userAgent, contentDisposition, mimeType)
        }

        webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (url.startsWith("http://", true) || url.startsWith("https://", true) ||
                    url.startsWith("about:", true) || url.startsWith("data:", true) || url.startsWith("blob:", true)
                ) {
                    if (settings.httpsOnly && url.startsWith("http://", true)) {
                        val upgraded = UrlUtils.upgradeToHttpsIfNeeded(url, true)
                        if (upgraded != url) {
                            view.loadUrl(upgraded)
                            return true
                        }
                    }
                    return false
                }
                handleExternalScheme(view, url)
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val reqUrl = request.url.toString()
                if (request.url.host == READING_VIRTUAL_HOST) {
                    val fileName = request.url.lastPathSegment ?: return null
                    val file = File(readingSnapshotsDir, fileName)
                    if (file.exists() && file.canonicalPath.startsWith(readingSnapshotsDir.canonicalPath)) {
                        return runCatching {
                            WebResourceResponse("multipart/related", "UTF-8", file.inputStream())
                        }.getOrNull()
                    }
                }
                if (adBlockSettings.masterEnabled && !request.isForMainFrame) {
                    val pageHost = synchronized(lock) { UrlUtils.extractHost(tabMeta[tabId]?.currentUrl) }
                    val blocked = adBlockEngine.compiledRules.shouldBlock(
                        requestUrl = reqUrl,
                        pageHost = pageHost,
                        exceptionHosts = adBlockSettings.exceptionHosts.toSet()
                    )
                    if (blocked) {
                        listener.onAdBlocked(tabId)
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                synchronized(lock) {
                    tabMeta[tabId]?.currentUrl = url
                }
                listener.onPageStarted(tabId, url)
                listener.onNavigationStateChanged(tabId, view.canGoBack(), view.canGoForward(), url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                synchronized(lock) {
                    tabMeta[tabId]?.currentUrl = url
                }
                val title = view.title.orEmpty().ifBlank { url }
                listener.onPageFinished(tabId, url, title)
                listener.onNavigationStateChanged(tabId, view.canGoBack(), view.canGoForward(), url)

                // Inject cosmetic AdBlock rules
                if (adBlockSettings.masterEnabled) {
                    val host = UrlUtils.extractHost(url)
                    adBlockEngine.compiledRules.buildElementHidingScript(host, adBlockSettings.exceptionHosts.toSet())?.let { js ->
                        view.evaluateJavascript(js, null)
                    }
                }

                // Inject document-end userscripts for this space
                val spaceId = space?.id ?: SpaceData.DEFAULT_SPACE_ID
                userscripts
                    .filter { it.enabled && it.runAt == UserScript.RunAt.DOCUMENT_END && it.spaceId == spaceId }
                    .filter { UserScriptMatcher.matches(it.matchPattern, url) }
                    .forEach { script ->
                        view.evaluateJavascript(script.code, null)
                    }

                // Detect <video> tags for playback speed menu & keep videos playable inline/fullscreen
                view.evaluateJavascript(
                    """
                    (function(){
                      var vids = document.querySelectorAll('video');
                      vids.forEach(function(v){
                        try {
                          v.setAttribute('playsinline', '');
                          v.setAttribute('webkit-playsinline', '');
                          if (v.getAttribute('controlsList')) {
                            v.setAttribute('controlsList', v.getAttribute('controlsList').replace(/nofullscreen/gi, '').trim());
                          }
                        } catch(_) {}
                      });
                      return vids.length;
                    })();
                    """.trimIndent()
                ) { res ->
                    val count = res?.trim()?.toIntOrNull() ?: 0
                    listener.onVideoDetected(tabId, count > 0)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    val url = request.url.toString()
                    listener.onPageError(
                        tabId,
                        PageErrorInfo(
                            url = url,
                            description = error.description?.toString().orEmpty(),
                            isHttpsOnlyFallback = settings.httpsOnly && url.startsWith("https://")
                        )
                    )
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                val errUrl = error.url.orEmpty()
                val host = UrlUtils.extractHost(errUrl).lowercase()
                val alreadyAllowed = synchronized(lock) { host.isNotBlank() && host in allowedSslHosts }
                if (alreadyAllowed) {
                    handler.proceed()
                    return
                }
                val reason = when (error.primaryError) {
                    SslError.SSL_EXPIRED -> "证书已过期"
                    SslError.SSL_IDMISMATCH -> "域名不匹配"
                    SslError.SSL_UNTRUSTED -> "签发机构不受信任"
                    SslError.SSL_NOTYETVALID -> "证书尚未生效"
                    else -> "TLS 握手验证失败"
                }
                listener.onSslErrorPrompt(
                    tabId,
                    PageErrorInfo(
                        url = errUrl,
                        description = reason,
                        isSslError = true,
                        canProceedSsl = true
                    ),
                    handler
                )
            }

            override fun onSafeBrowsingHit(
                view: WebView,
                request: WebResourceRequest,
                threatType: Int,
                callback: SafeBrowsingResponse
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    callback.backToSafety(true)
                }
                listener.onPageError(
                    tabId,
                    PageErrorInfo(
                        url = request.url.toString(),
                        description = "安全浏览拦截：疑似钓鱼或恶意站点",
                        isSslError = true
                    )
                )
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                val didCrash = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) detail.didCrash() else true
                synchronized(lock) {
                    liveViews.remove(tabId)
                }
                (view.parent as? ViewGroup)?.removeView(view)
                runCatching { view.destroy() }
                listener.onRendererCrashed(tabId, didCrash)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                listener.onProgressChanged(tabId, newProgress)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) {
                    listener.onTitleChanged(tabId, title)
                }
            }

            override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
                listener.onFaviconReceived(tabId, icon)
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val href = view.hitTestResult.extra
                if (!href.isNullOrBlank()) {
                    val pageHost = synchronized(lock) { UrlUtils.extractHost(tabMeta[tabId]?.currentUrl) }
                    if (adBlockSettings.masterEnabled && adBlockEngine.compiledRules.shouldBlock(href, pageHost, adBlockSettings.exceptionHosts.toSet())) {
                        listener.onPopupBlocked(tabId)
                        return false
                    }
                    listener.onOpenNewTabRequested(href)
                    return true
                }
                return false
            }

            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                listener.onJsDialog(JsDialogRequest.Alert(message, result))
                return true
            }

            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                listener.onJsDialog(JsDialogRequest.Confirm(message, result))
                return true
            }

            override fun onJsPrompt(
                view: WebView,
                url: String,
                message: String,
                defaultValue: String,
                result: JsPromptResult
            ): Boolean {
                listener.onJsDialog(JsDialogRequest.Prompt(message, defaultValue, result))
                return true
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null && callback != null) {
                    listener.onShowCustomView(view, callback)
                }
            }

            override fun onHideCustomView() {
                listener.onHideCustomView()
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                if (origin != null && callback != null) {
                    listener.onGeolocationPrompt(tabId, origin, callback)
                }
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request != null) {
                    listener.onWebPermissionRequest(tabId, request)
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                val multiple = fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                listener.onFileChooser(filePathCallback, fileChooserParams.acceptTypes, multiple)
                return true
            }
        }

        return webView
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun applyRuntimeSettings(
        webView: WebView,
        space: SpaceData?,
        isIncognito: Boolean,
        desktopMode: Boolean,
        settings: BrowserSettings,
        siteSettings: SiteSettings?
    ) {
        val effectiveDesktop = siteSettings?.desktopMode ?: desktopMode ||
            (settings.globalUserAgentMode == GlobalUserAgentMode.DESKTOP)
        val effectiveJs = siteSettings?.javascriptEnabled ?: true
        val effectiveImages = if (settings.lowMemoryMode) {
            siteSettings?.loadsImages ?: false
        } else {
            siteSettings?.loadsImages ?: true
        }
        val effectiveAutoplay = siteSettings?.autoplayOverride ?: settings.autoplayAllowed
        val block3p = siteSettings?.blockThirdPartyCookiesOverride ?: settings.blockThirdPartyCookies

        webView.settings.apply {
            javaScriptEnabled = effectiveJs
            loadsImagesAutomatically = effectiveImages
            mediaPlaybackRequiresUserGesture = !effectiveAutoplay
            textZoom = settings.pageZoomPercent
            mixedContentMode = if (settings.httpsOnly) {
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
            } else {
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }

            val baseUa = defaultUserAgent.ifBlank { userAgentString }
            userAgentString = when {
                !siteSettings?.customUserAgent.isNullOrBlank() -> siteSettings?.customUserAgent
                effectiveDesktop -> DESKTOP_UA
                settings.globalUserAgentMode == GlobalUserAgentMode.CUSTOM && settings.customUserAgent.isNotBlank() -> settings.customUserAgent
                space != null && space.id != SpaceData.DEFAULT_SPACE_ID && space.seedHex.isNotBlank() ->
                    SpaceFingerprint.spaceUserAgent(baseUa, space.seedHex)
                else -> baseUa
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, settings.forceDarkWeb)
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, !block3p && !isIncognito)
    }

    private fun wrapUserscriptWithPattern(script: UserScript): String {
        val escapedPattern = script.matchPattern.replace("'", "\\'")
        return """
            (function(){
              try {
                var href = location.href || '';
                var pat = '$escapedPattern';
                if (pat === '<all_urls>' || pat === '*://*/*' || new RegExp('^' + pat.replace(/[.+?^${'$'}()|[\]\\]/g, '\\${'$'}&').replace(/\*/g, '.*') + '$', 'i').test(href)) {
                  ${script.code}
                }
              } catch (_) {}
            })();
        """.trimIndent()
    }

    private fun handleExternalScheme(view: WebView, url: String) {
        val lower = url.lowercase()
        // For intent:// links, prefer loading browser_fallback_url inside the WebView instead of forcing an app jump
        if (lower.startsWith("intent:")) {
            runCatching {
                val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                val fallback = intent.getStringExtra("browser_fallback_url")
                if (!fallback.isNullOrBlank() && (fallback.startsWith("http://", true) || fallback.startsWith("https://", true))) {
                    view.loadUrl(fallback)
                }
            }
            return
        }
        // Allow only explicit communication schemes to open system apps; block video/shopping app hijacks
        if (lower.startsWith("tel:") || lower.startsWith("mailto:") || lower.startsWith("sms:")) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                }
            }
        }
    }

    companion object {
        const val INCOGNITO_PROFILE_NAME = "csci-incognito-ephemeral"
        const val READING_VIRTUAL_HOST = "csci-reading.local"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
