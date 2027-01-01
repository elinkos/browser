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
import com.example.common.ExternalAppLaunchMode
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
    fun onExternalAppLaunchRequested(tabId: String, url: String, appLabel: String, scheme: String, fallbackUrl: String?)
    fun onAdBlocked(tabId: String)
    fun onPopupBlocked(tabId: String)
    fun onJsDialog(request: JsDialogRequest)
    fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback)
    fun onHideCustomView()
    fun onGeolocationPrompt(tabId: String, origin: String, callback: GeolocationPermissions.Callback)
    fun onWebPermissionRequest(tabId: String, request: PermissionRequest)
    fun onFileChooser(callback: ValueCallback<Array<Uri>>, acceptTypes: Array<String>, multiple: Boolean)
    fun onDownloadRequested(url: String, userAgent: String, contentDisposition: String, mimeType: String)
    fun onBlobDataDownloaded(dataUrl: String, fileName: String, mimeType: String) {}
    fun onOpenNewTabRequested(url: String, inBackground: Boolean = false)
    fun onSelectionAction(action: SelectionAction, selectedText: String)
    fun onLongPressHit(type: Int, extra: String)
    fun onVideoDetected(tabId: String, hasVideo: Boolean)
    fun onMediaSniffed(tabId: String, url: String, mimeHint: String = "")
    fun onPasswordSubmitted(tabId: String, host: String, username: String, password: String)
    fun onPasswordFieldDetected(tabId: String, host: String, userInitiated: Boolean = false)
    fun onScrollTranslateRequested(tabId: String)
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
    private val appliedSettingsSignature = java.util.concurrent.ConcurrentHashMap<WebView, String>()
    private val restoredTabIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val consoleLogs = HashMap<String, ArrayDeque<String>>()
    @Volatile private var activityRef: java.lang.ref.WeakReference<android.app.Activity>? = null

    fun attachActivity(activity: android.app.Activity) {
        activityRef = java.lang.ref.WeakReference(activity)
    }

    fun saveAllStates(activeTabId: String? = null) {
        // Save active tab + at most 1 most-recently-used tab to keep onStop() fast (<100ms, zero ANR!)
        val snapshot = synchronized(lock) {
            val ordered = liveViews.entries.toList().reversed()
            ordered.mapNotNull { (id, wv) ->
                val meta = tabMeta[id]
                if (meta != null && !meta.isIncognito && meta.currentUrl.isNotBlank() && !meta.currentUrl.startsWith("about:")) {
                    Triple(id, wv, id == activeTabId)
                } else null
            }.sortedByDescending { it.third }.take(2)
        }
        snapshot.forEach { (id, wv, _) ->
            runCatching { stateStore.saveState(id, wv) }
            runCatching { stateStore.saveThumbnail(id, wv) }
        }
    }

    fun detachActivity(activity: android.app.Activity, isFinishing: Boolean) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
        if (isFinishing) {
            // Persist active WebView state & thumbnails BEFORE destroying views so reopening restores exact pages!
            saveAllStates()
            val toDestroy = synchronized(lock) {
                val entries = liveViews.entries.map { it.key to it.value }
                liveViews.clear()
                tabMeta.clear()
                consoleLogs.clear()
                entries
            }
            toDestroy.forEach { (_, wv) ->
                appliedSettingsSignature.remove(wv)
                runCatching {
                    (wv.parent as? ViewGroup)?.removeView(wv)
                    wv.stopLoading()
                    wv.destroy()
                }
            }
        }
    }
    private val allowedSslHosts = HashSet<String>()
    private val allowedExternalSchemes = HashSet<String>()
    private val blockedExternalSchemes = HashSet<String>()
    @Volatile private var currentExternalAppMode: ExternalAppLaunchMode = ExternalAppLaunchMode.ASK
    @Volatile private var currentMediaSnifferEnabled: Boolean = false
    @Volatile private var currentPasswordVaultEnabled: Boolean = true
    @Volatile private var currentAdBlockEnabled: Boolean = false
    @Volatile private var currentAdBlockExceptions: Set<String> = emptySet()
    private var defaultUserAgent: String = ""

    fun updateAdBlockSettings(adBlockSettings: AdBlockSettings) {
        val wasEnabled = currentAdBlockEnabled
        currentAdBlockEnabled = adBlockSettings.masterEnabled
        currentAdBlockExceptions = adBlockSettings.exceptionHosts.toSet()
        if (wasEnabled && !adBlockSettings.masterEnabled) {
            // Clear any cached 0-byte blocked responses on the Main thread so turning AdBlock OFF restores sites immediately!
            val views = synchronized(lock) { liveViews.values.toList() }
            android.os.Handler(Looper.getMainLooper()).post {
                views.forEach { runCatching { it.clearCache(false) } }
            }
        }
    }

    fun getConsoleLogs(tabId: String): List<String> = synchronized(lock) {
        consoleLogs[tabId]?.toList().orEmpty()
    }

    private fun recordConsoleLog(tabId: String, line: String) {
        synchronized(lock) {
            val deque = consoleLogs.getOrPut(tabId) { ArrayDeque() }
            if (deque.size >= 40) deque.removeFirst()
            deque.addLast(line)
        }
    }

    fun allowSslHostForSession(host: String) {
        if (host.isNotBlank()) {
            synchronized(lock) { allowedSslHosts.add(host.lowercase()) }
        }
    }

    fun rememberExternalSchemeDecision(scheme: String, allow: Boolean) {
        val key = scheme.lowercase()
        if (key.isBlank()) return
        synchronized(lock) {
            if (allow) {
                allowedExternalSchemes.add(key)
                blockedExternalSchemes.remove(key)
            } else {
                blockedExternalSchemes.add(key)
                allowedExternalSchemes.remove(key)
            }
        }
    }

    fun launchExternalAppIntent(url: String, fallbackUrl: String? = null): Boolean {
        return runCatching {
            val intent = if (url.startsWith("intent:", ignoreCase = true)) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                    component = null
                    selector = null
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                true
            } else if (!fallbackUrl.isNullOrBlank()) {
                false
            } else {
                false
            }
        }.getOrDefault(false)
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
            synchronized(lock) { consoleLogs.remove(id) }
            wv?.let {
                appliedSettingsSignature.remove(it)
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
        listener: WebEventListener,
        uiContext: Context? = null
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
                listener = listener,
                uiContext = uiContext
            )
            liveViews[tabId] = webView
            tabMeta[tabId] = TabRuntimeMeta(
                tabId = tabId,
                spaceId = space?.id ?: SpaceData.DEFAULT_SPACE_ID,
                isIncognito = isIncognito,
                seedHex = space?.seedHex.orEmpty(),
                desktopMode = desktopMode
            )
            val restored = stateStore.restoreState(tabId, webView)
            if (restored) {
                restoredTabIds.add(tabId)
            } else {
                restoredTabIds.remove(tabId)
            }
            return webView
        }
    }

    fun consumeRestoredFlag(tabId: String): Boolean = restoredTabIds.remove(tabId)

    fun getExisting(tabId: String): AiSelectionWebView? = synchronized(lock) { liveViews[tabId] }

    fun setPasswordVaultEnabled(enabled: Boolean) {
        currentPasswordVaultEnabled = enabled
    }

    fun injectPasswordVaultHook(tabId: String) {
        val (wv, incog) = synchronized(lock) { liveViews[tabId] to (tabMeta[tabId]?.isIncognito ?: true) }
        if (wv != null && !incog && currentPasswordVaultEnabled) {
            android.os.Handler(Looper.getMainLooper()).post {
                wv.evaluateJavascript(PASSWORD_VAULT_HOOK_JS, null)
            }
        }
    }

    fun trimToCapacity(capacity: Int, activeTabId: String?) {
        synchronized(lock) {
            evictIfNeededLocked(capacity, exceptTabId = activeTabId)
        }
    }

    fun destroyTab(tabId: String, isIncognito: Boolean, clearCookiesOnIncognitoExit: Boolean) {
        val removed = synchronized(lock) {
            tabMeta.remove(tabId)
            consoleLogs.remove(tabId)
            liveViews.remove(tabId)
        }
        removed?.let { wv ->
            appliedSettingsSignature.remove(wv)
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
        currentExternalAppMode = settings.externalAppLaunchMode
        currentMediaSnifferEnabled = settings.mediaSnifferEnabled
        currentPasswordVaultEnabled = settings.passwordVaultEnabled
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
            consoleLogs.remove(victimId)
            appliedSettingsSignature.remove(victimView)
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
        listener: WebEventListener,
        uiContext: Context? = null
    ): AiSelectionWebView {
        // Prefer live Activity context so Android Autofill, <select> dropdowns & dialogs never hit BadTokenException!
        val liveActivity = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        val webViewContext = uiContext ?: liveActivity ?: context
        val webView = AiSelectionWebView(webViewContext) { action, text ->
            listener.onSelectionAction(action, text)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            webView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        }
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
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
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            cacheMode = WebSettings.LOAD_DEFAULT
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = settings.safeBrowsingEnabled
            }
        }
        // Keep initial live AdBlock flags synced before first request fires
        currentAdBlockEnabled = adBlockSettings.masterEnabled
        currentAdBlockExceptions = adBlockSettings.exceptionHosts.toSet()
        // Leave layer type at default NONE: Chromium WebView is already hardware-accelerated,
        // and LAYER_TYPE_HARDWARE adds an extra offscreen FBO layer that hurts scrolling on heavy pages.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
            }
        }

        applyRuntimeSettings(webView, space, isIncognito, desktopMode, settings, siteSettings)

        // Inject ES2024/ES2025 polyfills BEFORE any page JS runs (fixes GitHub React 18/19 on older WebViews like Huawei 114!)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                WebCompatPolyfills.DOCUMENT_START_POLYFILL_JS,
                setOf("*")
            )
            if (space != null && space.id != SpaceData.DEFAULT_SPACE_ID && space.seedHex.isNotBlank()) {
                WebViewCompat.addDocumentStartJavaScript(
                    webView,
                    SpaceFingerprint.buildFingerprintScript(space.seedHex, space.blockWebRtc, defaultUserAgent),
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

        webView.addJavascriptInterface(
            object {
                @android.webkit.JavascriptInterface
                fun saveCred(host: String, user: String, pass: String) {
                    if (currentPasswordVaultEnabled && !isIncognito && pass.isNotBlank()) {
                        android.os.Handler(Looper.getMainLooper()).post {
                            listener.onPasswordSubmitted(tabId, host, user, pass)
                        }
                    }
                }

                @android.webkit.JavascriptInterface
                fun foundPasswordField(host: String, userInitiated: Boolean) {
                    if (currentPasswordVaultEnabled && !isIncognito) {
                        android.os.Handler(Looper.getMainLooper()).post {
                            listener.onPasswordFieldDetected(tabId, host, userInitiated)
                        }
                    }
                }
            },
            "CsciVaultBridge"
        )
        webView.addJavascriptInterface(
            object {
                @android.webkit.JavascriptInterface
                fun requestMore() {
                    android.os.Handler(Looper.getMainLooper()).post {
                        listener.onScrollTranslateRequested(tabId)
                    }
                }
            },
            "CsciTranslateBridge"
        )
        webView.addJavascriptInterface(
            object {
                @android.webkit.JavascriptInterface
                fun saveDataUrl(dataUrl: String, fileName: String, mimeType: String) {
                    if (dataUrl.startsWith("data:", ignoreCase = true)) {
                        android.os.Handler(Looper.getMainLooper()).post {
                            listener.onBlobDataDownloaded(dataUrl, fileName, mimeType)
                        }
                    }
                }
            },
            "CsciDownloadBridge"
        )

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
                handleExternalScheme(tabId, view, url, settings, listener)
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val isReadingHost = request.url.host == READING_VIRTUAL_HOST
                if (!isReadingHost && !currentMediaSnifferEnabled && !currentAdBlockEnabled) {
                    return null
                }
                val reqUrl = request.url.toString()
                if (isReadingHost) {
                    val fileName = request.url.lastPathSegment ?: return null
                    val file = File(readingSnapshotsDir, fileName)
                    if (file.exists() && file.canonicalPath.startsWith(readingSnapshotsDir.canonicalPath)) {
                        return runCatching {
                            WebResourceResponse("multipart/related", "UTF-8", file.inputStream())
                        }.getOrNull()
                    }
                }
                if (currentMediaSnifferEnabled && !request.isForMainFrame && isLikelyMediaUrl(reqUrl)) {
                    listener.onMediaSniffed(tabId, reqUrl)
                }
                if (currentAdBlockEnabled && !request.isForMainFrame) {
                    val pageHost = synchronized(lock) { UrlUtils.extractHost(tabMeta[tabId]?.currentUrl) }
                    val reqHost = request.url.host?.lowercase().orEmpty()
                    // Never block GitHub's own companion asset/API hosts (breaks React Suspense Releases/Packages/Contributors)
                    val isGithubCompanion = pageHost.endsWith("github.com") && (
                        reqHost.endsWith("github.com") ||
                            reqHost.endsWith("githubassets.com") ||
                            reqHost.endsWith("githubusercontent.com")
                        )
                    if (!isGithubCompanion) {
                        val blocked = adBlockEngine.compiledRules.shouldBlock(
                            requestUrl = reqUrl,
                            pageHost = pageHost,
                            exceptionHosts = currentAdBlockExceptions,
                            preParsedHost = reqHost
                        )
                        if (blocked) {
                            listener.onAdBlocked(tabId)
                            val lowerPath = request.url.path?.lowercase().orEmpty()
                            val mime = when {
                                lowerPath.endsWith(".js") || lowerPath.endsWith(".mjs") -> "application/javascript"
                                lowerPath.endsWith(".css") -> "text/css"
                                else -> "text/plain"
                            }
                            return WebResourceResponse(mime, "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (errorResponse.statusCode >= 400) {
                    recordConsoleLog(tabId, "HTTP ${errorResponse.statusCode} ${request.url.host}${request.url.path}")
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                synchronized(lock) {
                    tabMeta[tabId]?.currentUrl = url
                    consoleLogs[tabId]?.clear()
                }
                listener.onPageStarted(tabId, url)
                listener.onNavigationStateChanged(tabId, view.canGoBack(), view.canGoForward(), url)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (currentPasswordVaultEnabled && !isIncognito && url.startsWith("http", ignoreCase = true)) {
                    view.evaluateJavascript(PASSWORD_VAULT_HOOK_JS, null)
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (currentPasswordVaultEnabled && !isIncognito && url.startsWith("http", ignoreCase = true)) {
                    view.evaluateJavascript(PASSWORD_VAULT_HOOK_JS, null)
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                synchronized(lock) {
                    tabMeta[tabId]?.currentUrl = url
                }
                val title = view.title.orEmpty().ifBlank { url }
                listener.onPageFinished(tabId, url, title)
                listener.onNavigationStateChanged(tabId, view.canGoBack(), view.canGoForward(), url)

                // Fallback polyfill injection on WebViews without DOCUMENT_START_SCRIPT
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                    view.evaluateJavascript(WebCompatPolyfills.DOCUMENT_START_POLYFILL_JS, null)
                }

                // Inject cosmetic AdBlock rules using live state (NOT stale closure!)
                if (currentAdBlockEnabled) {
                    val host = UrlUtils.extractHost(url)
                    if (!host.endsWith("github.com")) {
                        adBlockEngine.compiledRules.buildElementHidingScript(host, currentAdBlockExceptions)?.let { js ->
                            view.evaluateJavascript(js, null)
                        }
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

                // Optional lightweight local password vault hook (never in incognito)
                if (currentPasswordVaultEnabled && !isIncognito) {
                    view.evaluateJavascript(PASSWORD_VAULT_HOOK_JS, null)
                }

                // Detect <video> tags for playback speed menu & keep videos playable inline/fullscreen
                view.evaluateJavascript(
                    """
                    (function(){
                      var vids = document.querySelectorAll('video');
                      var found = [];
                      vids.forEach(function(v){
                        try {
                          v.setAttribute('playsinline', '');
                          v.setAttribute('webkit-playsinline', '');
                          if (v.getAttribute('controlsList')) {
                            v.setAttribute('controlsList', v.getAttribute('controlsList').replace(/nofullscreen/gi, '').trim());
                          }
                          if ($currentMediaSnifferEnabled) {
                            var s = v.currentSrc || v.src || '';
                            if (s && /^https?:\/\//i.test(s)) found.push(s);
                            v.querySelectorAll('source').forEach(function(srcEl){
                              var ss = srcEl.src || '';
                              if (ss && /^https?:\/\//i.test(ss)) found.push(ss);
                            });
                          }
                        } catch(_) {}
                      });
                      if ($currentMediaSnifferEnabled) {
                        document.querySelectorAll('audio, audio > source').forEach(function(a){
                          var sa = a.currentSrc || a.src || '';
                          if (sa && /^https?:\/\//i.test(sa)) found.push(sa);
                        });
                      }
                      return JSON.stringify({count: vids.length, media: found});
                    })();
                    """.trimIndent()
                ) { res ->
                    val decoded = AiSelectionWebView.decodeJsString(res)
                    val count = Regex(""""count"\s*:\s*(\d+)""").find(decoded)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    listener.onVideoDetected(tabId, count > 0)
                    if (currentMediaSnifferEnabled) {
                        Regex(""""(https?://[^"]+)"""").findAll(decoded).forEach { m ->
                            listener.onMediaSniffed(tabId, m.groupValues[1])
                        }
                    }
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

            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                if (consoleMessage != null && consoleMessage.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    recordConsoleLog(tabId, "JS ERROR: ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                }
                return false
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
                    if (currentAdBlockEnabled && adBlockEngine.compiledRules.shouldBlock(href, pageHost, currentAdBlockExceptions)) {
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
        val effectiveDesktop = (siteSettings?.desktopMode == true) || desktopMode ||
            (settings.globalUserAgentMode == GlobalUserAgentMode.DESKTOP)
        val effectiveJs = siteSettings?.javascriptEnabled ?: true
        val effectiveImages = if (settings.lowMemoryMode) {
            siteSettings?.loadsImages ?: false
        } else {
            siteSettings?.loadsImages ?: true
        }
        val effectiveAutoplay = siteSettings?.autoplayOverride ?: settings.autoplayAllowed
        val block3p = siteSettings?.blockThirdPartyCookiesOverride ?: settings.blockThirdPartyCookies
        currentExternalAppMode = settings.externalAppLaunchMode
        currentMediaSnifferEnabled = settings.mediaSnifferEnabled
        currentPasswordVaultEnabled = settings.passwordVaultEnabled

        val rawBaseUa = defaultUserAgent.ifBlank { webView.settings.userAgentString }
        // Strip "; wv" and "Version/4.0 " WebView markers so strict modern sites treat it as standard Chrome Mobile
        val baseUa = rawBaseUa
            .replace("; wv)", ")")
            .replace("; wv;", ";")
            .replace(Regex("""Version/\d+\.\d+\s+"""), "")
        val resolvedUa = when {
            !siteSettings?.customUserAgent.isNullOrBlank() -> siteSettings?.customUserAgent.orEmpty()
            effectiveDesktop -> DESKTOP_UA
            settings.globalUserAgentMode == GlobalUserAgentMode.CUSTOM && settings.customUserAgent.isNotBlank() -> settings.customUserAgent
            space != null && space.id != SpaceData.DEFAULT_SPACE_ID && space.seedHex.isNotBlank() ->
                SpaceFingerprint.spaceUserAgent(baseUa, space.seedHex)
            else -> baseUa
        }
        val mixedMode = if (settings.httpsOnly) {
            WebSettings.MIXED_CONTENT_NEVER_ALLOW
        } else {
            WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        val signature = "$effectiveJs|$effectiveImages|$effectiveAutoplay|${settings.pageZoomPercent}|$mixedMode|$resolvedUa|${settings.forceDarkWeb}|$block3p|$isIncognito"
        if (appliedSettingsSignature[webView] == signature) {
            return
        }
        appliedSettingsSignature[webView] = signature

        webView.settings.apply {
            javaScriptEnabled = effectiveJs
            loadsImagesAutomatically = effectiveImages
            mediaPlaybackRequiresUserGesture = !effectiveAutoplay
            textZoom = settings.pageZoomPercent
            mixedContentMode = mixedMode
            userAgentString = resolvedUa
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

    private fun handleExternalScheme(
        tabId: String,
        view: WebView,
        url: String,
        settings: BrowserSettings,
        listener: WebEventListener
    ) {
        val lower = url.lowercase()
        // Always allow direct communication schemes to open system dialer / mail / SMS
        if (lower.startsWith("tel:") || lower.startsWith("mailto:") || lower.startsWith("sms:")) {
            launchExternalAppIntent(url)
            return
        }

        val parsedIntent = if (lower.startsWith("intent:")) {
            runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull()
        } else {
            runCatching {
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            }.getOrNull()
        }

        val fallbackUrl = parsedIntent?.getStringExtra("browser_fallback_url")?.takeIf {
            it.startsWith("http://", true) || it.startsWith("https://", true)
        }
        val schemeKey = (parsedIntent?.scheme ?: Uri.parse(url).scheme ?: "external").lowercase()
        val resolvedInfo = parsedIntent?.let {
            runCatching {
                it.component = null
                it.selector = null
                context.packageManager.resolveActivity(it, 0)
            }.getOrNull()
        }
        val appLabel = resolvedInfo?.loadLabel(context.packageManager)?.toString()?.takeIf { it.isNotBlank() }
            ?: schemeKey

        val sessionDecision: Boolean? = synchronized(lock) {
            when {
                schemeKey in allowedExternalSchemes -> true
                schemeKey in blockedExternalSchemes -> false
                else -> null
            }
        }

        when {
            sessionDecision == true || currentExternalAppMode == ExternalAppLaunchMode.ALLOW -> {
                val launched = launchExternalAppIntent(url, fallbackUrl)
                if (!launched && fallbackUrl != null) {
                    view.loadUrl(fallbackUrl)
                }
            }
            sessionDecision == false || currentExternalAppMode == ExternalAppLaunchMode.BLOCK -> {
                if (fallbackUrl != null) {
                    view.loadUrl(fallbackUrl)
                }
            }
            else -> {
                // ASK mode: only prompt if an app can actually handle it; otherwise stay in-page cleanly
                if (resolvedInfo != null) {
                    listener.onExternalAppLaunchRequested(tabId, url, appLabel, schemeKey, fallbackUrl)
                } else if (fallbackUrl != null) {
                    view.loadUrl(fallbackUrl)
                }
            }
        }
    }

    companion object {
        const val INCOGNITO_PROFILE_NAME = "csci-incognito-ephemeral"
        const val READING_VIRTUAL_HOST = "csci-reading.local"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val MEDIA_EXT_REGEX = Regex(
            """\.(mp4|m3u8|mpd|webm|flv|mkv|mov|mp3|m4a|aac|flac|ogg|wav)(\?|$|#)""",
            RegexOption.IGNORE_CASE
        )

        fun isLikelyMediaUrl(url: String): Boolean {
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
            return MEDIA_EXT_REGEX.containsMatchIn(url)
        }

        private val PASSWORD_VAULT_HOOK_JS = """
            (function(){
              try {
                if (!window.CsciVaultBridge) return;
                function collectRoots(maxRoots){
                  var roots = [document];
                  var cap = maxRoots || 24;
                  for (var i = 0; i < roots.length && roots.length < cap; i++) {
                    var r = roots[i];
                    var els;
                    try { els = r.querySelectorAll('*'); } catch (_) { continue; }
                    for (var j = 0; j < els.length && roots.length < cap; j++) {
                      var el = els[j];
                      var tn = el.tagName;
                      if (tn === 'SVG' || tn === 'PATH' || tn === 'SCRIPT' || tn === 'STYLE') continue;
                      if (el.shadowRoot) roots.push(el.shadowRoot);
                    }
                  }
                  return roots;
                }
                function queryAllDeep(selector, scope){
                  var out = [];
                  if (scope && scope !== document && scope.querySelectorAll) {
                    try {
                      var scoped = scope.querySelectorAll(selector);
                      for (var s = 0; s < scoped.length; s++) out.push(scoped[s]);
                    } catch (_) {}
                    if (out.length) return out;
                  }
                  var roots = collectRoots(20);
                  for (var i = 0; i < roots.length; i++) {
                    try {
                      var list = roots[i].querySelectorAll(selector);
                      for (var j = 0; j < list.length; j++) out.push(list[j]);
                    } catch (_) {}
                  }
                  return out;
                }
                function isVisible(el){
                  if (!el) return false;
                  var r = el.getBoundingClientRect();
                  if (r.width <= 0 || r.height <= 0) return false;
                  var st = getComputedStyle(el);
                  return st.visibility !== 'hidden' && st.display !== 'none';
                }
                function isPasswordInput(el){
                  if (!el || el.tagName !== 'INPUT') return false;
                  var isPw = (el.type || '').toLowerCase() === 'password';
                  if (isPw) {
                    try { el.setAttribute('data-csci-pw', '1'); } catch (_) {}
                    return true;
                  }
                  return el.getAttribute('data-csci-pw') === '1';
                }
                function isLoginUsernameInput(el){
                  if (!el || el.tagName !== 'INPUT' || el.disabled || el.readOnly) return false;
                  if (el.getAttribute('data-csci-pw') === '1') return false;
                  var type = (el.type || 'text').toLowerCase();
                  if (type !== 'text' && type !== 'email' && type !== 'tel' && type !== '') return false;
                  var ac = (el.getAttribute('autocomplete') || '').toLowerCase();
                  if (ac.indexOf('username') >= 0 || ac.indexOf('email') >= 0 || type === 'email') return true;
                  var hint = ((el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                  if (/search|query|keyword|coupon|captcha|otp|sms|verify|搜索|验证码/.test(hint)) return false;
                  return /user|login|account|mail|email|phone|mobile|member|passport|uid|acct|账号|帐号|用户名|手机|邮箱|登录名/.test(hint);
                }
                function findUserInput(scope){
                  var selectors = [
                    'input[autocomplete*="username" i]',
                    'input[autocomplete*="email" i]',
                    'input[type="email"]',
                    'input[name*="user" i]',
                    'input[name*="login" i]',
                    'input[name*="mail" i]',
                    'input[name*="phone" i]',
                    'input[name*="mobile" i]',
                    'input[name*="account" i]',
                    'input[id*="user" i]',
                    'input[id*="login" i]',
                    'input[id*="mail" i]',
                    'input[id*="phone" i]',
                    'input[type="tel"]',
                    'input[type="text"]'
                  ];
                  for (var i = 0; i < selectors.length; i++){
                    var els = queryAllDeep(selectors[i], scope);
                    for (var j = 0; j < els.length; j++){
                      var el = els[j];
                      if (isVisible(el) && !el.disabled && !el.readOnly && (el.value || '').trim().length >= 0) {
                        var h = ((el.name || '') + ' ' + (el.id || '') + ' ' + (el.placeholder || '')).toLowerCase();
                        if (/search|query|captcha|otp|sms|搜索|验证码/.test(h)) continue;
                        return el;
                      }
                    }
                  }
                  return null;
                }
                function findActivePassword(scope){
                  var pws = queryAllDeep('input[type="password"],input[data-csci-pw="1"]', scope);
                  for (var i = 0; i < pws.length; i++){
                    if (isVisible(pws[i]) && !pws[i].disabled && !pws[i].readOnly) {
                      if ((pws[i].type || '').toLowerCase() === 'password') {
                        try { pws[i].setAttribute('data-csci-pw', '1'); } catch (_) {}
                      }
                      return pws[i];
                    }
                  }
                  return pws.length ? pws[0] : null;
                }
                function findVisibleLoginUsername(){
                  var inputs = queryAllDeep('input[autocomplete*="username" i],input[autocomplete*="email" i],input[type="email"],input[type="text"],input[type="tel"]');
                  for (var i = 0; i < inputs.length; i++){
                    if (isVisible(inputs[i]) && isLoginUsernameInput(inputs[i])) return inputs[i];
                  }
                  return null;
                }
                function reportField(userInitiated){
                  var host = location.hostname || '';
                  if (!host) return;
                  var now = Date.now();
                  if (now - (window.__csciJustFilledAt || 0) < 1200) return;
                  var pw = findActivePassword();
                  var hasVisiblePw = !!(pw && isVisible(pw));
                  var hasVisibleUser = !hasVisiblePw && !!findVisibleLoginUsername();
                  if (!hasVisiblePw && !hasVisibleUser) return;
                  if (userInitiated) {
                    if (now - (window.__csciLastUserTriggerAt || 0) < 900) return;
                    window.__csciLastUserTriggerAt = now;
                    window.CsciVaultBridge.foundPasswordField(host, true);
                  } else {
                    var key = host + '|' + location.pathname + '|' + (hasVisiblePw ? 'pw' : 'u');
                    if (window.__csciVaultReportedKey !== key) {
                      window.__csciVaultReportedKey = key;
                      window.CsciVaultBridge.foundPasswordField(host, false);
                    }
                  }
                }
                function resolveUser(scope, pw){
                  var userEl = findUserInput(scope || (pw && pw.form) || document);
                  var u = userEl ? (userEl.value || '').trim() : '';
                  if (!u && window.__csciLastUser && window.__csciLastUserHost === (location.hostname || '')) {
                    u = window.__csciLastUser;
                  }
                  return u;
                }
                function capturePending(pw){
                  try {
                    if (!pw || !pw.value || pw.value.length < 1) return;
                    if (Date.now() - (window.__csciJustFilledAt || 0) < 900) return;
                    var host = location.hostname || '';
                    if (!host) return;
                    var user = resolveUser(pw.form || document, pw);
                    window.__csciPendingCred = { host: host, user: user, pass: pw.value };
                  } catch (_) {}
                }
                function sendCred(host, user, pass){
                  if (!host || !pass || pass.length < 1) return;
                  var sig = host + '|' + user + '|' + pass;
                  if (window.__csciLastSavedSig === sig) return;
                  window.__csciLastSavedSig = sig;
                  window.__csciPendingCred = null;
                  window.CsciVaultBridge.saveCred(host, user || '', pass);
                }
                function reportCred(scope){
                  try {
                    var host = location.hostname || '';
                    if (!host) return;
                    var pw = findActivePassword(scope) || findActivePassword();
                    if (pw && pw.value && pw.value.length >= 1) {
                      var user = resolveUser(scope || pw.form || document, pw);
                      sendCred(host, user, pw.value);
                      return;
                    }
                    flushPending();
                  } catch (_) {}
                }
                function flushPending(){
                  try {
                    var p = window.__csciPendingCred;
                    if (!p || !p.pass) return;
                    var host = location.hostname || '';
                    if (p.host && p.host === host) {
                      sendCred(p.host, p.user, p.pass);
                    }
                  } catch (_) {}
                }
                function getEventTarget(e){
                  if (e && e.composedPath) {
                    var path = e.composedPath();
                    if (path && path.length) return path[0];
                  }
                  return e ? e.target : null;
                }
                if (window.__csciVaultHooked) {
                  reportField(false);
                  return;
                }
                window.__csciVaultHooked = true;
                reportField(false);

                function onUserDraft(e){
                  var t = getEventTarget(e);
                  if (!t || t.tagName !== 'INPUT') return;
                  if (isPasswordInput(t)) {
                    capturePending(t);
                  } else if (isLoginUsernameInput(t) || ((t.type === 'text' || t.type === 'email' || t.type === 'tel') && t.form && t.form.querySelector('input[type="password"]'))) {
                    var v = (t.value || '').trim();
                    if (v && v.length <= 128) {
                      window.__csciLastUser = v;
                      window.__csciLastUserHost = location.hostname || '';
                    }
                  }
                }
                document.addEventListener('input', onUserDraft, true);
                document.addEventListener('change', onUserDraft, true);
                document.addEventListener('blur', onUserDraft, true);

                document.addEventListener('submit', function(e){
                  reportCred(e.target);
                }, true);
                document.addEventListener('focusin', function(e){
                  var t = getEventTarget(e);
                  if (isPasswordInput(t) || isLoginUsernameInput(t)) {
                    reportField(true);
                  }
                }, true);
                document.addEventListener('keydown', function(e){
                  var t = getEventTarget(e);
                  var isEnter = (e.key === 'Enter' || e.keyCode === 13 || e.which === 13);
                  if (isEnter && isPasswordInput(t)) {
                    reportCred(t.form || document);
                  }
                }, true);
                document.addEventListener('click', function(e){
                  var t = getEventTarget(e);
                  if (!t) return;
                  if (isPasswordInput(t) || isLoginUsernameInput(t)) {
                    reportField(true);
                    return;
                  }
                  var btn = t.closest ? t.closest('button,input[type="submit"],input[type="button"],[role="button"],a[class*="login" i],a[class*="submit" i],div[class*="login" i],div[class*="submit" i],div[class*="btn" i]') : null;
                  if (!btn) return;
                  var label = ((btn.innerText || btn.value || btn.getAttribute('aria-label') || '')).trim().toLowerCase();
                  var aria = (btn.getAttribute('aria-label') || '').toLowerCase();
                  if (label.length > 40) return;
                  if (/show|hide|eye|reveal|visibility|toggle|clear|delete|cancel|close|reset|forgot|captcha|terms|privacy|sms|code|显示|隐藏|切换|查看|清除|清空|删除|取消|关闭|重置|忘记|验证码|协议|隐私|条款|获取/.test(label + ' ' + aria)) return;
                  var btnType = (btn.getAttribute('type') || '').toLowerCase();
                  if (btn.tagName === 'BUTTON' && btnType === 'button' && !/sign\s*in|log\s*in|login|signin|submit|continue|next|verify|confirm|done|go|ok|登录|登陆|登入|提交|注册|继续|下一步|确定|确认|进入|验证|完成/.test(label)) return;
                  var isSubmitText = label.length > 0 && /sign\s*in|log\s*in|login|signin|submit|continue|next|verify|confirm|done|go|登录|登陆|登入|提交|注册|继续|下一步|确定|确认|进入|验证|完成/.test(label);
                  var isImplicitFormSubmit = !!(btn.tagName === 'BUTTON' && btnType === '' && btn.form && btn.form.querySelector('input[type="password"],input[data-csci-pw="1"]') && label.length > 0);
                  if (btnType === 'submit' || isSubmitText || isImplicitFormSubmit) {
                    reportCred(btn.form || document);
                  }
                }, true);
                window.addEventListener('pagehide', flushPending, true);
                window.addEventListener('beforeunload', flushPending, true);

                var lastHref = location.href;
                function onRouteMaybeChanged(){
                  if (location.href === lastHref) return;
                  lastHref = location.href;
                  window.__csciVaultReportedKey = '';
                  setTimeout(function(){
                    var pw = findActivePassword();
                    if (!pw || !isVisible(pw)) flushPending();
                    reportField(false);
                  }, 500);
                }
                window.addEventListener('popstate', onRouteMaybeChanged, true);
                ['pushState', 'replaceState'].forEach(function(fn){
                  var orig = history[fn];
                  if (typeof orig === 'function' && !orig.__csciWrapped) {
                    var wrapped = function(){
                      var ret = orig.apply(this, arguments);
                      onRouteMaybeChanged();
                      return ret;
                    };
                    wrapped.__csciWrapped = true;
                    history[fn] = wrapped;
                  }
                });

                var timer = null;
                var obs = new MutationObserver(function(muts){
                  if (timer) return;
                  var maybeHasInput = false;
                  for (var i = 0; i < muts.length && !maybeHasInput; i++) {
                    var added = muts[i].addedNodes;
                    if (!added || !added.length) continue;
                    for (var j = 0; j < added.length; j++) {
                      var n = added[j];
                      if (n.nodeType === 1 && (n.tagName === 'INPUT' || n.tagName === 'FORM' || (n.querySelector && n.querySelector('input[type="password"],input[autocomplete*="username" i],input[type="email"]')))) {
                        maybeHasInput = true;
                        break;
                      }
                    }
                  }
                  if (!maybeHasInput) return;
                  timer = setTimeout(function(){
                    timer = null;
                    reportField(false);
                  }, 600);
                });
                if (document.documentElement) {
                  obs.observe(document.documentElement, { childList: true, subtree: true });
                }
              } catch (_) {}
            })();
        """.trimIndent()
    }
}
