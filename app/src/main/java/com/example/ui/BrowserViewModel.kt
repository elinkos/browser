package com.example.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.speech.tts.TextToSpeech
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CsciApp
import com.example.common.AdBlockSettings
import com.example.common.BuiltInSearchEngines
import com.example.common.NetscapeBookmarksCodec
import com.example.common.PermissionState
import com.example.common.SitePermissionType
import com.example.common.SiteSettings
import com.example.common.SpaceData
import com.example.common.SyncProviderType
import com.example.common.UrlUtils
import com.example.common.UserScript
import com.example.core.reader.ReaderExtractor
import com.example.core.reader.ReaderTheme
import com.example.core.web.AiSelectionWebView
import com.example.core.web.InPageTranslator
import com.example.core.web.JsDialogRequest
import com.example.core.web.PageErrorInfo
import com.example.core.web.SelectionAction
import com.example.core.web.TranslationUrls
import com.example.core.web.WebEventListener
import com.example.data.repository.AiSettingsState
import com.example.data.repository.BrowserSettings
import com.example.data.repository.SpacesState
import com.example.data.repository.TranslationSettings
import com.example.data.room.BookmarkEntity
import com.example.data.room.DownloadRecordEntity
import com.example.data.room.TabSessionEntity
import com.example.services.ai.AiChatClient
import com.example.services.ai.AiChatMessage
import com.example.services.ai.AiStreamEvent
import com.example.services.capture.PageCaptureService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

class BrowserViewModel(application: Application) : AndroidViewModel(application), WebEventListener {

    val runtime = (application as CsciApp).runtime

    val settings: StateFlow<BrowserSettings> = runtime.settingsRepo.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, BrowserSettings())

    val spacesState: StateFlow<SpacesState> = runtime.spaceRepo.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SpacesState())

    val aiSettings: StateFlow<AiSettingsState> = runtime.aiSettingsRepo.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiSettingsState())

    val translationSettings: StateFlow<TranslationSettings> = runtime.translationRepo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TranslationSettings())

    val adBlockSettings: StateFlow<AdBlockSettings> = runtime.adBlockRepo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AdBlockSettings())

    val userscripts: StateFlow<List<UserScript>> = runtime.userscriptRepo.scripts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val siteSettingsMap: StateFlow<Map<String, SiteSettings>> = runtime.siteConfigRepo.siteSettingsMap
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val sitePermissions = runtime.siteConfigRepo.sitePermissions
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val shortcuts = runtime.shortcutRepo.shortcuts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookmarks = runtime.bookmarkRepo.activeBookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookmarkTags = runtime.bookmarkTagsRepo.tagsMap

    val readingList = runtime.readingListRepo.items
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads = runtime.downloadRepo.records
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val multiThreadDownloads = runtime.multiThreadDownloader.tasks

    val savedCredentials = runtime.passwordVaultRepo.credentials
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val syncConfig = runtime.syncConfigRepo.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.common.SyncConfig())

    private val _uiState = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val allSpaceTabs = LinkedHashMap<String, MutableList<BrowserTab>>()
    private val activeTabPerSpace = HashMap<String, String>()
    private val pendingSslHandlers = HashMap<String, SslErrorHandler>()
    private val translationCache = LinkedHashMap<String, Map<Int, String>>()
    private val dismissedAutofillKeys = HashSet<String>()
    private val dismissedSaveSigs = HashSet<String>()
    private var lastPromptedClipboard: String? = null
    private var suggestionJob: Job? = null
    private var aiStreamJob: Job? = null
    private var translationJob: Job? = null
    private var persistTabsJob: Job? = null
    private var tts: TextToSpeech? = null

    init {
        viewModelScope.launch {
            withContext(Dispatchers.Main) {
                runtime.webRegistry.warmUpWebView()
            }
            val initialState = runtime.spaceRepo.state.first()
            restoreTabsForSpace(initialState.activeSpaceId)
        }
        viewModelScope.launch {
            combine(runtime.settingsRepo.settings, runtime.siteConfigRepo.siteSettingsMap) { s, sites ->
                s to sites
            }.collect { (s, sites) ->
                val spaceMap = spacesState.value.spaces.associateBy { it.id }
                runtime.webRegistry.applyGlobalSettings(s, sites, spaceMap)
            }
        }
        viewModelScope.launch {
            runtime.adBlockRepo.settings.collect { ad ->
                runtime.webRegistry.updateAdBlockSettings(ad)
                runtime.adBlockEngine.reloadFromDisk(ad)
            }
        }
    }

    private val activeTabPrefs by lazy {
        application.getSharedPreferences("csci_active_tabs", Context.MODE_PRIVATE)
    }

    private fun saveActiveTabId(spaceId: String, tabId: String) {
        activeTabPrefs.edit().putString("active_$spaceId", tabId).apply()
    }

    private fun loadSavedActiveTabId(spaceId: String): String? {
        return activeTabPrefs.getString("active_$spaceId", null)?.takeIf { it.isNotBlank() }
    }

    fun saveStateOnBackground() {
        val spaceId = spacesState.value.activeSpaceId
        val activeId = activeTabPerSpace[spaceId]
        activeId?.let { saveActiveTabId(spaceId, it) }
        persistCurrentSpaceTabs(immediate = true)
        runCatching { runtime.webRegistry.saveAllStates(activeId) }
        val keepIds = allSpaceTabs.values.flatten().map { it.id }.toSet()
        runtime.stateStore.pruneOldFiles(keepIds, maxFiles = 40)
    }

    private suspend fun restoreTabsForSpace(spaceId: String) {
        val existing = allSpaceTabs[spaceId]
        if (existing != null && existing.isNotEmpty()) {
            publishSpaceTabs(spaceId)
            return
        }
        val saved = runtime.tabSessionRepo.getTabsForSpace(spaceId)
        val restored = if (saved.isNotEmpty()) {
            saved.map {
                BrowserTab(
                    id = it.id,
                    spaceId = it.spaceId,
                    url = it.url,
                    title = it.title,
                    isHome = it.isHome,
                    isPinned = it.isPinned,
                    groupName = it.groupName,
                    desktopMode = it.desktopMode
                )
            }.toMutableList()
        } else {
            mutableListOf(
                BrowserTab(id = UUID.randomUUID().toString(), spaceId = spaceId, isHome = true)
            )
        }
        allSpaceTabs[spaceId] = restored
        val savedActiveId = loadSavedActiveTabId(spaceId)
        activeTabPerSpace[spaceId] = savedActiveId?.takeIf { id -> restored.any { it.id == id } }
            ?: restored.lastOrNull { !it.isHome }?.id
            ?: restored.first().id
        publishSpaceTabs(spaceId)
    }

    private fun publishSpaceTabs(spaceId: String) {
        val list = allSpaceTabs[spaceId].orEmpty().toList()
        val prevActiveId = _uiState.value.activeTabId
        val activeId = activeTabPerSpace[spaceId]?.takeIf { id -> list.any { it.id == id } }
            ?: list.firstOrNull()?.id.orEmpty()
        activeTabPerSpace[spaceId] = activeId
        saveActiveTabId(spaceId, activeId)
        runtime.currentActiveTabId = activeId
        val activeTab = list.find { it.id == activeId }
        val switchedTab = prevActiveId != activeId
        if (switchedTab) {
            translationJob?.cancel()
        }
        _uiState.update {
            it.copy(
                tabs = list,
                activeTabId = activeId,
                addressInput = if (it.isAddressEditing && !switchedTab) it.addressInput else (if (activeTab == null || activeTab.isHome) "" else activeTab.url),
                blockedOnPageCount = if (switchedTab) 0 else it.blockedOnPageCount,
                sniffedMedia = if (switchedTab) emptyList() else it.sniffedMedia,
                vaultAutofillOffer = if (switchedTab) null else it.vaultAutofillOffer,
                translationState = if (switchedTab) TranslationUiState() else it.translationState,
                findInPageVisible = if (switchedTab) false else it.findInPageVisible,
                findQuery = if (switchedTab) "" else it.findQuery
            )
        }
        refreshBookmarkFlag(activeTab?.url.orEmpty())
    }

    private fun persistCurrentSpaceTabs(immediate: Boolean = false) {
        val spaceId = spacesState.value.activeSpaceId
        val entities = allSpaceTabs[spaceId].orEmpty()
            .filterNot { it.isIncognito }
            .mapIndexed { idx, tab ->
                TabSessionEntity(
                    id = tab.id,
                    spaceId = spaceId,
                    url = tab.url,
                    title = tab.title,
                    isHome = tab.isHome,
                    isPinned = tab.isPinned,
                    groupName = tab.groupName,
                    desktopMode = tab.desktopMode,
                    position = idx
                )
            }
        persistTabsJob?.cancel()
        persistTabsJob = viewModelScope.launch {
            if (!immediate) delay(250)
            runtime.tabSessionRepo.saveTabsForSpace(spaceId, entities)
        }
    }

    fun switchSpace(spaceId: String) {
        viewModelScope.launch {
            runtime.spaceRepo.setActiveSpace(spaceId)
            restoreTabsForSpace(spaceId)
        }
    }

    fun deleteSpace(space: SpaceData) {
        if (space.id == SpaceData.DEFAULT_SPACE_ID) return
        viewModelScope.launch {
            val wasActive = spacesState.value.activeSpaceId == space.id
            allSpaceTabs[space.id].orEmpty().forEach { tab ->
                pendingSslHandlers.remove(tab.id)?.cancel()
                translationCache.remove(tab.id)
            }
            runtime.webRegistry.deleteSpaceData(space.id, space.profileName)
            allSpaceTabs.remove(space.id)
            activeTabPerSpace.remove(space.id)
            runtime.tabSessionRepo.clearSpaceTabs(space.id)
            runtime.tabSessionRepo.clearSpaceRecentlyClosed(space.id)
            runtime.historyRepo.clearSpaceHistory(space.id)
            runtime.spaceRepo.deleteSpace(space.id)
            if (wasActive) {
                switchSpace(SpaceData.DEFAULT_SPACE_ID)
            }
            showBanner("已删除空间「${space.name}」并清理全部隔离数据")
        }
    }

    fun activeSearchUrlTemplate(): String {
        val space = spacesState.value.activeSpace
        val engineId = space?.searchEngineIdOverride?.takeIf { it.isNotBlank() } ?: settings.value.searchEngineId
        return BuiltInSearchEngines.findById(engineId, settings.value.customSearchEngines).searchUrlTemplate
    }

    fun createNewTab(url: String? = null, incognito: Boolean = false, select: Boolean = true): String {
        val spaceId = spacesState.value.activeSpaceId
        val tabId = UUID.randomUUID().toString()
        val targetUrl = url?.trim().orEmpty()
        val isHome = targetUrl.isEmpty()
        val newTab = BrowserTab(
            id = tabId,
            spaceId = spaceId,
            url = targetUrl,
            title = if (isHome) "" else UrlUtils.extractHost(targetUrl),
            isHome = isHome,
            isIncognito = incognito
        )
        val list = allSpaceTabs.getOrPut(spaceId) { mutableListOf() }
        list.add(newTab)
        if (select) {
            activeTabPerSpace[spaceId] = tabId
        }
        publishSpaceTabs(spaceId)
        persistCurrentSpaceTabs()
        if (!isHome && select) {
            loadUrlInTab(tabId, targetUrl)
        }
        return tabId
    }

    fun selectTab(tabId: String) {
        val spaceId = spacesState.value.activeSpaceId
        activeTabPerSpace[spaceId] = tabId
        saveActiveTabId(spaceId, tabId)
        publishSpaceTabs(spaceId)
    }

    fun switchAdjacentTab(delta: Int): Boolean {
        val spaceId = spacesState.value.activeSpaceId
        val list = allSpaceTabs[spaceId] ?: return false
        if (list.size <= 1) return false
        val currentIdx = list.indexOfFirst { it.id == activeTabPerSpace[spaceId] }.coerceAtLeast(0)
        val nextIdx = (currentIdx + delta).coerceIn(0, list.lastIndex)
        if (nextIdx == currentIdx) return false
        activeTabPerSpace[spaceId] = list[nextIdx].id
        saveActiveTabId(spaceId, list[nextIdx].id)
        publishSpaceTabs(spaceId)
        return true
    }

    fun closeTab(tabId: String) {
        val spaceId = spacesState.value.activeSpaceId
        val list = allSpaceTabs[spaceId] ?: return
        val idx = list.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val victim = list.removeAt(idx)
        pendingSslHandlers.remove(tabId)?.cancel()
        translationCache.remove(tabId)
        runtime.webRegistry.destroyTab(tabId, victim.isIncognito, settings.value.clearCookiesOnIncognitoExit)
        if (!victim.isIncognito && !victim.isHome && victim.url.isNotBlank()) {
            viewModelScope.launch {
                runtime.tabSessionRepo.pushRecentlyClosed(spaceId, victim.url, victim.title)
            }
        }
        val undoRecord = if (!victim.isHome && victim.url.isNotBlank()) ClosedTabUndo(victim, idx) else null
        if (list.isEmpty()) {
            list.add(BrowserTab(id = UUID.randomUUID().toString(), spaceId = spaceId, isHome = true))
        }
        if (activeTabPerSpace[spaceId] == tabId) {
            val nextIdx = (idx - 1).coerceAtLeast(0).coerceAtMost(list.lastIndex)
            activeTabPerSpace[spaceId] = list[nextIdx].id
        }
        publishSpaceTabs(spaceId)
        persistCurrentSpaceTabs()
        if (undoRecord != null) {
            _uiState.update { it.copy(recentlyClosedUndoTab = undoRecord) }
        }
    }

    fun undoLastClosedTab() {
        val undo = _uiState.value.recentlyClosedUndoTab ?: return
        _uiState.update { it.copy(recentlyClosedUndoTab = null) }
        val spaceId = undo.tab.spaceId
        if (spaceId != spacesState.value.activeSpaceId) {
            switchSpace(spaceId)
        }
        val list = allSpaceTabs.getOrPut(spaceId) { mutableListOf() }
        if (list.size == 1 && list.first().isHome && list.first().url.isBlank()) {
            list.clear()
        }
        val insertAt = undo.index.coerceIn(0, list.size)
        val restored = undo.tab.copy(id = UUID.randomUUID().toString(), error = null, isLoading = false, progress = 0)
        list.add(insertAt, restored)
        activeTabPerSpace[spaceId] = restored.id
        publishSpaceTabs(spaceId)
        persistCurrentSpaceTabs()
        if (!restored.isHome && restored.url.isNotBlank()) {
            loadUrlInTab(restored.id, restored.url)
        }
    }

    fun dismissClosedTabUndo() {
        _uiState.update { it.copy(recentlyClosedUndoTab = null) }
    }

    fun closeAllTabs() {
        val spaceId = spacesState.value.activeSpaceId
        val list = allSpaceTabs[spaceId].orEmpty().toList()
        list.forEach { tab ->
            pendingSslHandlers.remove(tab.id)?.cancel()
            translationCache.remove(tab.id)
            runtime.webRegistry.destroyTab(tab.id, tab.isIncognito, settings.value.clearCookiesOnIncognitoExit)
        }
        allSpaceTabs[spaceId] = mutableListOf(
            BrowserTab(id = UUID.randomUUID().toString(), spaceId = spaceId, isHome = true)
        )
        activeTabPerSpace[spaceId] = allSpaceTabs[spaceId]!!.first().id
        publishSpaceTabs(spaceId)
        persistCurrentSpaceTabs()
    }

    fun togglePinTab(tabId: String) {
        updateTab(tabId) { it.copy(isPinned = !it.isPinned) }
        val spaceId = spacesState.value.activeSpaceId
        allSpaceTabs[spaceId]?.sortByDescending { it.isPinned }
        publishSpaceTabs(spaceId)
        persistCurrentSpaceTabs()
    }

    fun setTabGroup(tabId: String, groupName: String?) {
        updateTab(tabId) { it.copy(groupName = groupName?.trim()?.ifEmpty { null }) }
        persistCurrentSpaceTabs()
    }

    fun ungroupAllTabs() {
        val spaceId = spacesState.value.activeSpaceId
        allSpaceTabs[spaceId]?.replaceAll { it.copy(groupName = null) }
        publishSpaceTabs(spaceId)
        persistCurrentSpaceTabs()
    }

    fun getOrCreateWebViewForTab(tab: BrowserTab, uiContext: Context? = null): AiSelectionWebView {
        val space = spacesState.value.spaces.find { it.id == tab.spaceId }
        val host = UrlUtils.extractHost(tab.url)
        val wv = runtime.webRegistry.getOrCreateWebView(
            tabId = tab.id,
            space = space,
            isIncognito = tab.isIncognito,
            desktopMode = tab.desktopMode,
            settings = settings.value,
            siteSettings = siteSettingsMap.value[host],
            adBlockSettings = adBlockSettings.value,
            userscripts = userscripts.value,
            listener = this,
            uiContext = uiContext
        )
        val wasRestored = runtime.webRegistry.consumeRestoredFlag(tab.id)
        if (!wasRestored && !tab.isHome && tab.url.isNotBlank() && wv.url.isNullOrBlank()) {
            runtime.webRegistry.loadUrlWithSpaceHeaders(wv, tab.url, space)
        }
        return wv
    }

    fun submitAddressInput(rawInput: String, forceSearch: Boolean = false, forceUrl: Boolean = false) {
        val tab = _uiState.value.activeTab ?: return
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return
        val template = activeSearchUrlTemplate()
        val resolved = when {
            forceSearch -> UrlUtils.buildSearchUrl(trimmed, template)
            forceUrl -> UrlUtils.normalizeExplicitUrl(trimmed)
            else -> UrlUtils.resolveInput(trimmed, template)
        }
        if (resolved.isBlank()) return
        val lower = resolved.lowercase()
        val isHttpLike = lower.startsWith("http://") || lower.startsWith("https://") ||
            lower.startsWith("about:") || lower.startsWith("data:") || lower.startsWith("blob:") ||
            lower.startsWith("file:")
        if (!isHttpLike) {
            _uiState.update { it.copy(isAddressEditing = false, suggestions = emptyList()) }
            val launched = runtime.webRegistry.launchExternalAppIntent(resolved)
            if (!launched) {
                showBanner("当前设备未安装支持该协议的应用：$resolved")
            }
            return
        }
        if (!tab.isIncognito && (forceSearch || !UrlUtils.looksLikeUrl(trimmed))) {
            viewModelScope.launch { runtime.historyRepo.recordSearchQuery(tab.spaceId, trimmed) }
        }
        _uiState.update { it.copy(isAddressEditing = false, suggestions = emptyList()) }
        loadUrlInTab(tab.id, resolved)
    }

    suspend fun loadTabThumbnail(tabId: String): Bitmap? = withContext(Dispatchers.IO) {
        runtime.stateStore.loadThumbnail(tabId)
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            runtime.settingsRepo.update { it.copy(hasCompletedOnboarding = true) }
        }
    }

    fun loadUrlInTab(tabId: String, rawUrl: String) {
        val upgraded = UrlUtils.upgradeToHttpsIfNeeded(rawUrl.trim(), settings.value.httpsOnly)
        updateTab(tabId) {
            it.copy(
                url = upgraded,
                isHome = false,
                error = null,
                hasVideo = false,
                videoSpeed = 1.0f
            )
        }
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(addressInput = upgraded, isAddressEditing = false, suggestions = emptyList()) }
        }
        val tab = findTab(tabId) ?: return
        val wv = getOrCreateWebViewForTab(tab)
        val space = spacesState.value.spaces.find { it.id == tab.spaceId }
        runtime.webRegistry.loadUrlWithSpaceHeaders(wv, upgraded, space)
        persistCurrentSpaceTabs()
    }

    fun goHome() {
        val tab = _uiState.value.activeTab ?: return
        val customHome = settings.value.customHomepage.trim()
        if (customHome.isNotBlank()) {
            val url = if (customHome.startsWith("http://") || customHome.startsWith("https://")) customHome else "https://$customHome"
            loadUrlInTab(tab.id, url)
        } else {
            updateTab(tab.id) { it.copy(isHome = true, url = "", title = "", error = null, isLoading = false) }
            _uiState.update { it.copy(addressInput = "", isAddressEditing = false, suggestions = emptyList()) }
            persistCurrentSpaceTabs()
        }
    }

    fun goBack() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id)
        if (!tab.isHome && wv != null && wv.canGoBack()) {
            wv.goBack()
        } else if (!tab.isHome) {
            updateTab(tab.id) { it.copy(isHome = true, url = "", title = "", error = null) }
            _uiState.update { it.copy(addressInput = "") }
        }
    }

    fun goForward() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id)
        if (wv != null && wv.canGoForward()) {
            if (tab.isHome) updateTab(tab.id) { it.copy(isHome = false) }
            wv.goForward()
        }
    }

    fun reloadOrStop() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        if (tab.isLoading) wv.stopLoading() else wv.reload()
    }

    fun onAddressTextChanged(text: String) {
        _uiState.update { it.copy(addressInput = text, isAddressEditing = true) }
        scheduleAddressSuggestions(text)
    }

    fun fillAddressSuggestion(text: String) {
        _uiState.update { it.copy(addressInput = text, addressFillSeq = it.addressFillSeq + 1, isAddressEditing = true) }
        scheduleAddressSuggestions(text)
    }

    private fun scheduleAddressSuggestions(text: String) {
        suggestionJob?.cancel()
        suggestionJob = viewModelScope.launch {
            delay(80)
            val q = text.trim()
            val spaceId = spacesState.value.activeSpaceId
            val activeUrl = _uiState.value.activeTab?.url.orEmpty().trim()
            val list = mutableListOf<AddressSuggestion>()

            // When empty or freshly focused on the current page URL, surface recent unique history + bookmarks directly!
            if (q.isEmpty() || q.equals(activeUrl, ignoreCase = true)) {
                runtime.historyRepo.getRecentUniqueVisits(spaceId, limit = 10).forEach { hist ->
                    if (list.none { it.target.equals(hist.url, ignoreCase = true) }) {
                        list.add(AddressSuggestion(hist.title.ifBlank { hist.url }, hist.url, hist.url, SuggestionKind.HISTORY))
                    }
                }
                runtime.historyRepo.suggestSearchQueries(spaceId, "").forEach { sh ->
                    if (list.none { it.kind == SuggestionKind.SEARCH_HISTORY && it.target == sh.query }) {
                        list.add(AddressSuggestion(sh.query, "最近搜索", sh.query, SuggestionKind.SEARCH_HISTORY))
                    }
                }
                runtime.bookmarkRepo.searchBookmarks("").take(6).forEach { bm ->
                    if (list.none { it.target.equals(bm.url, ignoreCase = true) }) {
                        list.add(AddressSuggestion(bm.title.ifBlank { bm.url }, "书签 · ${bm.url}", bm.url, SuggestionKind.BOOKMARK))
                    }
                }
                _uiState.update { it.copy(suggestions = list.take(14)) }
                return@launch
            }

            val isUrlLike = UrlUtils.looksLikeUrl(q)
            val explicitUrl = UrlUtils.normalizeExplicitUrl(q)
            val openUrlSuggestion = AddressSuggestion(
                title = "进入网址：$explicitUrl",
                subtitle = "按网址/协议直接打开（支持 http / https / ftp 等）",
                target = explicitUrl,
                kind = SuggestionKind.OPEN_URL
            )
            val searchSuggestion = AddressSuggestion(
                title = "搜索：$q",
                subtitle = "使用 ${settings.value.activeSearchEngine.name} 搜索",
                target = q,
                kind = SuggestionKind.SEARCH_QUERY
            )
            if (isUrlLike) {
                list.add(openUrlSuggestion)
                list.add(searchSuggestion)
            } else {
                list.add(searchSuggestion)
                if (!q.contains(" ")) {
                    list.add(openUrlSuggestion)
                }
            }
            if (aiSettings.value.isConfigured) {
                list.add(AddressSuggestion("问 AI：$q", "在内置 AI 助手中对话", q, SuggestionKind.ASK_AI))
            }
            runtime.historyRepo.searchHistory(spaceId, q).forEach { hist ->
                if (list.none { it.target.equals(hist.url, ignoreCase = true) }) {
                    list.add(AddressSuggestion(hist.title.ifBlank { hist.url }, hist.url, hist.url, SuggestionKind.HISTORY))
                }
            }
            runtime.bookmarkRepo.searchBookmarks(q).forEach { bm ->
                if (list.none { it.target.equals(bm.url, ignoreCase = true) }) {
                    list.add(AddressSuggestion(bm.title.ifBlank { bm.url }, "书签 · ${bm.url}", bm.url, SuggestionKind.BOOKMARK))
                }
            }
            runtime.historyRepo.suggestSearchQueries(spaceId, q).forEach { sh ->
                if (list.none { it.kind == SuggestionKind.SEARCH_HISTORY && it.target == sh.query }) {
                    list.add(AddressSuggestion(sh.query, "搜索历史", sh.query, SuggestionKind.SEARCH_HISTORY))
                }
            }
            runtime.bookmarkRepo.searchArchiveFts(q).forEach { arch ->
                if (list.none { it.target.equals(arch.url, ignoreCase = true) }) {
                    list.add(AddressSuggestion(arch.title, "书签全文匹配 · ${arch.url}", arch.url, SuggestionKind.ARCHIVE_FTS))
                }
            }
            _uiState.update { it.copy(suggestions = list.take(14)) }
        }
    }

    fun setAddressEditing(editing: Boolean) {
        val active = _uiState.value.activeTab
        val nextInput = if (editing) (active?.url.orEmpty()) else (if (active?.isHome == true) "" else active?.url.orEmpty())
        _uiState.update {
            it.copy(
                isAddressEditing = editing,
                addressInput = nextInput,
                suggestions = if (!editing) emptyList() else it.suggestions
            )
        }
        if (editing) {
            scheduleAddressSuggestions(nextInput)
        } else {
            suggestionJob?.cancel()
        }
    }

    fun checkClipboardOnResume(context: Context) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(context)?.toString()
        val found = UrlUtils.extractHttpUrlFromText(text)
        if (found != null && found != lastPromptedClipboard && found != _uiState.value.activeTab?.url) {
            lastPromptedClipboard = found
            _uiState.update { it.copy(clipboardUrlPrompt = found) }
        }
    }

    fun dismissClipboardPrompt() {
        _uiState.update { it.copy(clipboardUrlPrompt = null) }
    }

    fun markSyncPendingIfEnabled() {
        val cfg = syncConfig.value
        if (cfg.providerType != SyncProviderType.NONE && cfg.bookmarkSyncEnabled) {
            viewModelScope.launch {
                runtime.syncConfigRepo.update { it.copy(hasPendingChanges = true) }
            }
        }
    }

    fun toggleBookmarkForActiveTab() {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome || tab.url.isBlank()) return
        val wv = runtime.webRegistry.getExisting(tab.id)
        val shouldArchive = settings.value.archiveBookmarkBody
        if (shouldArchive && wv != null) {
            wv.evaluateJavascript("(function(){return (document.body&&document.body.innerText)||'';})()") { raw ->
                val text = AiSelectionWebView.decodeJsString(raw)
                viewModelScope.launch {
                    val added = runtime.bookmarkRepo.toggleBookmark(tab.title, tab.url, extractedText = text)
                    markSyncPendingIfEnabled()
                    _uiState.update {
                        it.copy(
                            isActiveBookmarked = added,
                            statusBannerMessage = if (added) "已加入书签并归档正文" else "已从书签移除"
                        )
                    }
                }
            }
        } else {
            viewModelScope.launch {
                val added = runtime.bookmarkRepo.toggleBookmark(tab.title, tab.url)
                markSyncPendingIfEnabled()
                _uiState.update {
                    it.copy(
                        isActiveBookmarked = added,
                        statusBannerMessage = if (added) "已加入书签" else "已从书签移除"
                    )
                }
            }
        }
    }

    fun toggleDesktopModeForActiveTab() {
        val tab = _uiState.value.activeTab ?: return
        val host = UrlUtils.extractHost(tab.url)
        val currentEffective = siteSettingsMap.value[host]?.desktopMode ?: tab.desktopMode
        setDesktopModeForActiveTab(!currentEffective)
    }

    fun setDesktopModeForActiveTab(enabled: Boolean) {
        val tab = _uiState.value.activeTab ?: return
        updateTab(tab.id) { it.copy(desktopMode = enabled) }
        val host = UrlUtils.extractHost(tab.url)
        val updatedSite = (siteSettingsMap.value[host] ?: SiteSettings(host = host)).copy(desktopMode = enabled)
        if (host.isNotBlank()) {
            viewModelScope.launch {
                runtime.siteConfigRepo.updateSiteSettings(host) { it.copy(desktopMode = enabled) }
            }
        }
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        val space = spacesState.value.spaces.find { it.id == tab.spaceId }
        runtime.webRegistry.applyRuntimeSettings(wv, space, tab.isIncognito, enabled, settings.value, updatedSite)
        wv.reload()
    }

    fun resetSiteSettingsForActiveTab() {
        val tab = _uiState.value.activeTab ?: return
        val host = UrlUtils.extractHost(tab.url)
        if (host.isBlank()) return
        updateTab(tab.id) { it.copy(desktopMode = false) }
        viewModelScope.launch {
            runtime.siteConfigRepo.resetSiteSettings(host)
        }
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        val space = spacesState.value.spaces.find { it.id == tab.spaceId }
        runtime.webRegistry.applyRuntimeSettings(wv, space, tab.isIncognito, false, settings.value, null)
        wv.reload()
    }

    fun openFindInPage(visible: Boolean) {
        val tab = _uiState.value.activeTab
        val wv = tab?.let { runtime.webRegistry.getExisting(it.id) }
        if (!visible) {
            wv?.clearMatches()
            _uiState.update { it.copy(findInPageVisible = false, findQuery = "", findMatchIndex = 0, findMatchTotal = 0) }
        } else {
            _uiState.update { it.copy(findInPageVisible = true) }
        }
    }

    fun updateFindQuery(query: String) {
        _uiState.update { it.copy(findQuery = query) }
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        var jumped = false
        wv.setFindListener { activeOrdinal, numberOfMatches, isDoneCounting ->
            _uiState.update {
                it.copy(
                    findMatchIndex = if (numberOfMatches > 0) activeOrdinal + 1 else 0,
                    findMatchTotal = numberOfMatches
                )
            }
            if (isDoneCounting && numberOfMatches > 0 && !jumped) {
                jumped = true
                wv.findNext(true)
            }
        }
        if (query.isEmpty()) wv.clearMatches() else wv.findAllAsync(query)
    }

    fun findNext(forward: Boolean) {
        val tab = _uiState.value.activeTab ?: return
        runtime.webRegistry.getExisting(tab.id)?.findNext(forward)
    }

    fun openReaderMode() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        val savedTheme = ReaderTheme.fromId(settings.value.readerTheme)
        val savedSize = settings.value.readerFontSizeSp
        _uiState.update {
            it.copy(
                readerState = it.readerState.copy(
                    visible = true,
                    loading = true,
                    theme = savedTheme,
                    fontSizeSp = savedSize
                )
            )
        }
        wv.evaluateJavascript(ReaderExtractor.extractionJs) { raw ->
            val article = ReaderExtractor.parseResult(raw)
            _uiState.update {
                it.copy(readerState = it.readerState.copy(loading = false, article = article))
            }
        }
    }

    fun closeReaderMode() {
        stopTts()
        _uiState.update { it.copy(readerState = it.readerState.copy(visible = false)) }
    }

    fun cycleReaderTheme() {
        val nextTheme = _uiState.value.readerState.theme.next()
        _uiState.update { it.copy(readerState = it.readerState.copy(theme = nextTheme)) }
        viewModelScope.launch {
            runtime.settingsRepo.update { it.copy(readerTheme = nextTheme.id) }
        }
    }

    fun adjustReaderFontSize(delta: Int) {
        val next = (_uiState.value.readerState.fontSizeSp + delta).coerceIn(12, 28)
        _uiState.update { it.copy(readerState = it.readerState.copy(fontSizeSp = next)) }
        viewModelScope.launch {
            runtime.settingsRepo.update { it.copy(readerFontSizeSp = next) }
        }
    }

    fun toggleReaderTts() {
        val reader = _uiState.value.readerState
        if (reader.isSpeaking) {
            stopTts()
            return
        }
        val text = reader.article?.let { "${it.title}。\n${it.paragraphs.joinToString("\n")}" }.orEmpty()
        if (text.isBlank()) return
        if (tts == null) {
            tts = TextToSpeech(getApplication()) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.getDefault()
                    tts?.speak(text.take(3800), TextToSpeech.QUEUE_FLUSH, null, "csci_reader")
                    _uiState.update { it.copy(readerState = it.readerState.copy(isSpeaking = true)) }
                }
            }
        } else {
            tts?.speak(text.take(3800), TextToSpeech.QUEUE_FLUSH, null, "csci_reader")
            _uiState.update { it.copy(readerState = it.readerState.copy(isSpeaking = true)) }
        }
    }

    private fun stopTts() {
        tts?.stop()
        _uiState.update { it.copy(readerState = it.readerState.copy(isSpeaking = false)) }
    }

    fun viewPageSource() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        wv.evaluateJavascript("(function(){return document.documentElement?document.documentElement.outerHTML:'';})()") { raw ->
            val html = AiSelectionWebView.decodeJsString(raw).take(400_000)
            _uiState.update { it.copy(pageSourceModalText = html.ifBlank { "<!-- empty -->" }) }
        }
    }

    fun dismissPageSource() {
        _uiState.update { it.copy(pageSourceModalText = null) }
    }

    fun openPageDiagnostics() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id)
        val wvPkg = runCatching {
            androidx.webkit.WebViewCompat.getCurrentWebViewPackage(getApplication())
        }.getOrNull()
        val logs = runtime.webRegistry.getConsoleLogs(tab.id)
        val header = buildString {
            appendLine("=== 思页浏览器页面诊断 ===")
            appendLine("URL: ${tab.url}")
            appendLine("Space: ${tab.spaceId}")
            appendLine("WebView: ${wvPkg?.packageName ?: "unknown"} ${wvPkg?.versionName ?: "unknown"}")
            appendLine("Android: SDK ${Build.VERSION.SDK_INT} (${Build.MODEL})")
            appendLine("Tab desktopMode: ${tab.desktopMode}")
            appendLine("Global UA mode: ${settings.value.globalUserAgentMode}")
            appendLine("AdBlock enabled: ${adBlockSettings.value.masterEnabled}")
            appendLine("JS enabled: ${wv?.settings?.javaScriptEnabled}")
            appendLine("UA: ${wv?.settings?.userAgentString}")
            appendLine("MixedContent: ${wv?.settings?.mixedContentMode}")
            appendLine("--- Console / HTTP Errors (${logs.size}) ---")
            if (logs.isEmpty()) appendLine("(none)") else logs.forEach { appendLine(it) }
        }
        if (wv != null) {
            wv.evaluateJavascript(
                """
                (function(){
                  try {
                    var rs = document.readyState;
                    var w = window.innerWidth, sw = document.documentElement.scrollWidth;
                    var skel = document.querySelectorAll('[data-component="SkeletonText"], include-fragment').length;
                    var headings = Array.prototype.slice.call(document.querySelectorAll('h2')).map(function(h){ return (h.innerText||'').trim(); }).filter(Boolean).slice(0,12).join(', ');
                    return 'readyState=' + rs + ' | innerW=' + w + ' scrollW=' + sw + ' | skeletons=' + skel + ' | h2=[' + headings + ']';
                  } catch (e) { return 'domErr=' + e.message; }
                })();
                """.trimIndent()
            ) { raw ->
                val dom = AiSelectionWebView.decodeJsString(raw)
                _uiState.update { it.copy(pageSourceModalText = "$header--- DOM ---\n$dom") }
            }
        } else {
            _uiState.update { it.copy(pageSourceModalText = header) }
        }
    }

    fun translateActivePage(
        mode: TranslationMode = _uiState.value.translationState.mode,
        overrideProviderId: String? = null,
        continueExisting: Boolean = false,
        autoPipelineStep: Int = 0
    ) {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isHome || tab.url.isBlank()) return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        translationJob?.cancel()

        val providerId = overrideProviderId ?: translationSettings.value.selectedProviderId
        val useAi = providerId == "ai"
        val aiCfg = aiSettings.value.isConfigured
        val engineLabel = when (providerId) {
            "bing" -> "微软翻译"
            "google" -> "Google"
            "mymemory" -> "MyMemory"
            "ai" -> "AI (${aiSettings.value.activeProvider.name})"
            else -> "微软翻译"
        }

        if (!continueExisting) {
            translationCache.remove(tab.id)
            wv.evaluateJavascript(InPageTranslator.restoreOriginalJs, null)
        }
        wv.evaluateJavascript(InPageTranslator.buildEnsureStyleJs(mode), null)
        wv.evaluateJavascript(InPageTranslator.enableScrollAutoTranslateJs, null)

        val prevDone = if (continueExisting) (translationCache[tab.id]?.size ?: 0) else 0
        _uiState.update {
            it.copy(
                translationState = TranslationUiState(
                    active = true,
                    loading = true,
                    mode = mode,
                    providerId = providerId,
                    doneCount = prevDone,
                    totalCount = prevDone,
                    remainingCount = 0,
                    engineLabel = engineLabel,
                    errorMessage = null
                )
            )
        }

        val extractDelayMs = if (continueExisting) 0L else 40L
        val maxBatch = if (providerId == "ai") 18 else 24
        viewModelScope.launch {
            if (extractDelayMs > 0) delay(extractDelayMs)
            withContext(Dispatchers.Main) {
                wv.evaluateJavascript(InPageTranslator.buildExtractSegmentsJs(maxBatch = maxBatch)) { raw ->
                    val extraction = InPageTranslator.parseExtractionResult(raw)
                    val segments = extraction.segments
                    if (segments.isEmpty()) {
                        _uiState.update {
                            it.copy(
                                translationState = it.translationState.copy(
                                    loading = false,
                                    remainingCount = 0,
                                    errorMessage = if (continueExisting) null else "未检测到需要翻译的外文段落"
                                )
                            )
                        }
                        return@evaluateJavascript
                    }
                    _uiState.update {
                        it.copy(
                            translationState = it.translationState.copy(
                                totalCount = prevDone + segments.size,
                                remainingCount = extraction.remaining
                            )
                        )
                    }

                    translationJob = viewModelScope.launch {
                        val results = LinkedHashMap<Int, String>(translationCache[tab.id].orEmpty())
                        val succeededIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
                        var anyError: String? = null
                        // Smart character-budget batching so one huge paragraph never stalls a batch
                        val batches = InPageTranslator.packBatches(segments, providerId)

                        coroutineScope {
                            batches.map { batch ->
                                async(Dispatchers.IO) {
                                    val res = InPageTranslator.translateBatchStreaming(
                                        providerId = providerId,
                                        segments = batch,
                                        aiClient = runtime.aiClient,
                                        aiProvider = aiSettings.value.activeProvider,
                                        aiConfigured = aiCfg,
                                        isIncognito = tab.isIncognito,
                                        onSegmentReady = { segId, trText, usedLabel ->
                                            succeededIds.add(segId)
                                            val currentSize = synchronized(results) {
                                                results[segId] = trText
                                                results.size
                                            }
                                            val applyJs = InPageTranslator.buildApplyBatchJs(mapOf(segId to trText))
                                            withContext(Dispatchers.Main) {
                                                if (applyJs.isNotEmpty()) wv.evaluateJavascript(applyJs, null)
                                                _uiState.update { st ->
                                                    if (!st.translationState.active) st
                                                    else st.copy(
                                                        translationState = st.translationState.copy(
                                                            doneCount = currentSize,
                                                            engineLabel = usedLabel.ifBlank { st.translationState.engineLabel }
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    )
                                    res.onFailure { err ->
                                        anyError = err.message ?: "翻译请求失败"
                                    }
                                }
                            }.awaitAll()
                        }

                        // Release inflight flag on any failed/dropped segment so scroll or next pass retries it!
                        val failedIds = segments.map { it.id }.filterNot { it in succeededIds }
                        if (failedIds.isNotEmpty()) {
                            val releaseJs = InPageTranslator.buildReleaseInflightJs(failedIds)
                            withContext(Dispatchers.Main) {
                                wv.evaluateJavascript(releaseJs, null)
                            }
                        }

                        if (results.isNotEmpty()) {
                            translationCache[tab.id] = results
                        }
                        val progressed = results.size > prevDone
                        val errText = if (!progressed && autoPipelineStep == 0) {
                            anyError ?: (if (useAi && !aiCfg) "请先配置 AI 渠道" else "翻译失败，请尝试切换翻译引擎")
                        } else null
                        _uiState.update {
                            if (!it.translationState.active) it
                            else it.copy(
                                translationState = it.translationState.copy(
                                    loading = false,
                                    doneCount = results.size,
                                    errorMessage = errText
                                )
                            )
                        }

                        // Auto-pipeline up to 6 batches seamlessly so the whole readable page gets translated!
                        if (progressed && extraction.remaining > 0 && autoPipelineStep < 6 &&
                            _uiState.value.translationState.active &&
                            _uiState.value.activeTabId == tab.id
                        ) {
                            delay(180)
                            withContext(Dispatchers.Main) {
                                if (_uiState.value.translationState.active && _uiState.value.activeTabId == tab.id) {
                                    translateActivePage(
                                        mode = _uiState.value.translationState.mode,
                                        overrideProviderId = providerId,
                                        continueExisting = true,
                                        autoPipelineStep = autoPipelineStep + 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun switchTranslationProvider(providerId: String) {
        viewModelScope.launch {
            runtime.translationRepo.selectProvider(providerId)
        }
        translateActivePage(
            mode = _uiState.value.translationState.mode,
            overrideProviderId = providerId,
            continueExisting = false
        )
    }

    fun translateMoreSegments() {
        translateActivePage(
            mode = _uiState.value.translationState.mode,
            overrideProviderId = _uiState.value.translationState.providerId,
            continueExisting = true
        )
    }

    fun switchTranslationMode(mode: TranslationMode) {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        _uiState.update { it.copy(translationState = it.translationState.copy(mode = mode)) }
        if (translationCache[tab.id].isNullOrEmpty()) {
            translateActivePage(mode)
            return
        }
        // Instant 0ms CSS class toggle (never rebuilds DOM!)
        wv.evaluateJavascript(InPageTranslator.buildSwitchModeJs(mode), null)
    }

    fun restoreOriginalPage() {
        translationJob?.cancel()
        val tab = _uiState.value.activeTab
        tab?.let {
            translationCache.remove(it.id)
            runtime.webRegistry.getExisting(it.id)?.evaluateJavascript(InPageTranslator.restoreOriginalJs, null)
        }
        _uiState.update { it.copy(translationState = TranslationUiState()) }
    }

    fun toggleForceLandscape() {
        _uiState.update { it.copy(forceLandscape = !it.forceLandscape) }
    }

    fun exitForceLandscape() {
        _uiState.update { it.copy(forceLandscape = false) }
    }

    fun saveOfflinePage() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        viewModelScope.launch {
            val saved = PageCaptureService.saveOfflineArchive(getApplication(), wv, tab.title)
            showBanner(if (saved != null) "已保存离线网页：$saved" else "保存失败")
        }
    }

    fun saveToReadingList() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        viewModelScope.launch {
            val path = PageCaptureService.saveOfflineArchive(
                getApplication(), wv, tab.title, runtime.readingListRepo.snapshotsDir
            )
            if (path != null) {
                runtime.readingListRepo.saveItem(tab.url, tab.title, tab.url, path)
                showBanner("已加入稍后阅读（离线快照已就绪）")
            } else {
                showBanner("保存稍后阅读失败")
            }
        }
    }

    fun openReadingListItem(snapshotPath: String, fallbackUrl: String) {
        val fileName = java.io.File(snapshotPath).name
        val target = if (fileName.isNotBlank() && java.io.File(snapshotPath).exists()) {
            "https://${com.example.core.web.WebRuntimeRegistry.READING_VIRTUAL_HOST}/$fileName"
        } else {
            fallbackUrl
        }
        createNewTab(target, select = true)
    }

    fun captureScreenshot(longCapture: Boolean = false) {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        viewModelScope.launch {
            val file = PageCaptureService.saveScreenshot(getApplication(), wv, tab.title, longCapture)
            showBanner(if (file != null) "${if (longCapture) "长截图" else "截图"}已保存：$file" else "截图失败")
        }
    }

    fun printCurrentPage() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        PageCaptureService.printWebPage(getApplication(), wv, tab.title)
    }

    fun pinCurrentPageToHome() {
        val tab = _uiState.value.activeTab ?: return
        if (tab.url.isBlank()) return
        val requested = PageCaptureService.pinShortcutToHomeScreen(getApplication(), tab.url, tab.title, tab.favicon)
        showBanner(if (requested) "已发起桌面快捷方式创建请求" else "已添加到应用动态快捷方式")
    }

    fun shareUrl(context: Context, rawUrl: String, title: String = "") {
        val safeRaw = rawUrl.take(40_000)
        val finalUrl = if (settings.value.stripTrackingParamsOnShare && (safeRaw.startsWith("http://", true) || safeRaw.startsWith("https://", true))) {
            UrlUtils.stripTrackingParameters(safeRaw)
        } else {
            safeRaw
        }
        val text = if (title.isNotBlank()) "$title\n$finalUrl" else finalUrl
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showBanner("当前设备无法唤起分享菜单")
        }
    }

    fun setVideoPlaybackSpeed(speed: Float) {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        updateTab(tab.id) { it.copy(videoSpeed = speed) }
        wv.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.playbackRate=$speed;});", null)
    }

    fun continueHttpAfterHttpsOnly(url: String) {
        val tab = _uiState.value.activeTab ?: return
        val httpUrl = if (url.startsWith("https://")) "http://${url.removePrefix("https://")}" else url
        updateTab(tab.id) { it.copy(error = null, url = httpUrl) }
        val space = spacesState.value.spaces.find { it.id == tab.spaceId }
        runtime.webRegistry.getExisting(tab.id)?.let { wv ->
            runtime.webRegistry.loadUrlWithSpaceHeaders(wv, httpUrl, space)
        }
    }

    // --- AI Features ---

    fun openAiSheet(initialPrompt: String? = null, speedRead: Boolean = false) {
        _uiState.update {
            it.copy(
                aiSheet = it.aiSheet.copy(
                    visible = true,
                    isSpeedReadTab = speedRead,
                    errorMessage = null
                )
            )
        }
        if (speedRead) {
            runSpeedReadOnActivePage()
        } else if (!initialPrompt.isNullOrBlank()) {
            sendAiMessage(initialPrompt, includePageContext = true)
        }
    }

    fun closeAiSheet() {
        aiStreamJob?.cancel()
        _uiState.update { it.copy(aiSheet = it.aiSheet.copy(visible = false, isStreaming = false)) }
    }

    fun stopAiStreaming() {
        aiStreamJob?.cancel()
        _uiState.update { it.copy(aiSheet = it.aiSheet.copy(isStreaming = false)) }
    }

    fun sendAiMessage(userText: String, includePageContext: Boolean = true) {
        val text = userText.trim()
        if (text.isEmpty()) return
        val state = aiSettings.value
        if (!state.enabled) {
            _uiState.update { it.copy(aiSheet = it.aiSheet.copy(errorMessage = "请先在「设置 → AI 助手」开启并配置服务商")) }
            return
        }

        val tab = _uiState.value.activeTab
        val wv = if (includePageContext && tab != null && !tab.isHome) runtime.webRegistry.getExisting(tab.id) else null
        if (wv != null) {
            wv.evaluateJavascript("(function(){return (document.body&&document.body.innerText)||'';})()") { raw ->
                val pageText = AiSelectionWebView.decodeJsString(raw).take(12_000)
                launchAiStream(text, tab?.title.orEmpty(), tab?.url.orEmpty(), pageText)
            }
        } else {
            launchAiStream(text, "", "", "")
        }
    }

    private fun launchAiStream(userText: String, pageTitle: String, pageUrl: String, pageBody: String) {
        aiStreamJob?.cancel()
        val provider = aiSettings.value.activeProvider
        val contextPrefix = if (pageBody.isNotBlank()) {
            "【当前网页上下文】\n标题：$pageTitle\n链接：$pageUrl\n正文摘录：\n$pageBody\n\n【用户请求】\n"
        } else ""

        val currentMessages = _uiState.value.aiSheet.messages.toMutableList()
        currentMessages.add(AiChatMessage("user", userText))
        val requestMessages = buildList {
            add(AiChatMessage("system", AiChatClient.SYSTEM_PROMPT))
            addAll(currentMessages.dropLast(1))
            add(AiChatMessage("user", contextPrefix + userText))
        }
        currentMessages.add(AiChatMessage("assistant", ""))

        _uiState.update {
            it.copy(
                aiSheet = it.aiSheet.copy(
                    messages = currentMessages,
                    isStreaming = true,
                    errorMessage = null
                )
            )
        }

        aiStreamJob = viewModelScope.launch {
            val acc = StringBuilder()
            runtime.aiClient.streamChat(provider, requestMessages).collect { ev ->
                when (ev) {
                    is AiStreamEvent.Delta -> {
                        acc.append(ev.text)
                        _uiState.update { st ->
                            val updated = st.aiSheet.messages.toMutableList()
                            if (updated.isNotEmpty()) {
                                updated[updated.lastIndex] = AiChatMessage("assistant", acc.toString())
                            }
                            st.copy(aiSheet = st.aiSheet.copy(messages = updated))
                        }
                    }
                    is AiStreamEvent.Done -> {
                        _uiState.update { it.copy(aiSheet = it.aiSheet.copy(isStreaming = false)) }
                    }
                    is AiStreamEvent.Error -> {
                        _uiState.update {
                            it.copy(aiSheet = it.aiSheet.copy(isStreaming = false, errorMessage = ev.message))
                        }
                    }
                }
            }
        }
    }

    private fun runSpeedReadOnActivePage() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        if (!aiSettings.value.isConfigured) {
            _uiState.update { it.copy(aiSheet = it.aiSheet.copy(errorMessage = "请先配置 AI 服务商后再使用速读")) }
            return
        }
        _uiState.update { it.copy(aiSheet = it.aiSheet.copy(speedReadLoading = true, errorMessage = null)) }
        wv.evaluateJavascript("(function(){return (document.body&&document.body.innerText)||'';})()") { raw ->
            val text = AiSelectionWebView.decodeJsString(raw).take(12_000)
            viewModelScope.launch {
                val res = runtime.aiClient.completeOnce(
                    aiSettings.value.activeProvider,
                    AiChatClient.SPEED_READ_PROMPT,
                    "标题：${tab.title}\n网址：${tab.url}\n正文：\n$text"
                )
                res.onSuccess { reply ->
                    val parsed = runtime.aiClient.parseSpeedReadJson(reply)
                    _uiState.update { it.copy(aiSheet = it.aiSheet.copy(speedReadLoading = false, speedRead = parsed)) }
                }.onFailure { err ->
                    _uiState.update { it.copy(aiSheet = it.aiSheet.copy(speedReadLoading = false, errorMessage = err.message)) }
                }
            }
        }
    }

    fun aiGroupCurrentTabs() {
        val spaceId = spacesState.value.activeSpaceId
        val tabs = allSpaceTabs[spaceId].orEmpty().filter { !it.isHome }
        if (tabs.size < 3) {
            showBanner("至少需要 3 个网页标签才能使用 AI 分组")
            return
        }
        if (!aiSettings.value.isConfigured) {
            showBanner("请先在设置中启用并配置 AI")
            return
        }
        viewModelScope.launch {
            val prompt = tabs.joinToString("\n") { "${it.id} | ${it.title} | ${it.url}" }
            val sys = "将下列标签页按主题分为 2-4 个简短中文分组，每行输出格式为 `标签ID=分组名`，不要其他文字。"
            val res = runtime.aiClient.completeOnce(aiSettings.value.activeProvider, sys, prompt)
            res.onSuccess { output ->
                output.lines().forEach { line ->
                    val parts = line.split("=", limit = 2)
                    if (parts.size == 2) {
                        val id = parts[0].trim()
                        val grp = parts[1].trim()
                        if (grp.isNotEmpty()) updateTab(id) { it.copy(groupName = grp) }
                    }
                }
                persistCurrentSpaceTabs()
                showBanner("AI 已完成标签分组")
            }.onFailure {
                showBanner("AI 分组失败：${it.message}")
            }
        }
    }

    fun aiOrganizeBookmarks() {
        val items = bookmarks.value.filter { !it.isFolder && it.parentId == BookmarkEntity.ROOT_ID }
        if (items.isEmpty()) {
            showBanner("根目录暂无待整理的书签")
            return
        }
        if (!aiSettings.value.isConfigured) {
            showBanner("请先在设置中启用并配置 AI")
            return
        }
        viewModelScope.launch {
            val prompt = items.take(40).joinToString("\n") { "${it.id} | ${it.title} | ${it.url}" }
            val sys = "将下列书签归类为简短中文文件夹名，每行输出 `书签ID=文件夹名`，不要多余解释。"
            val res = runtime.aiClient.completeOnce(aiSettings.value.activeProvider, sys, prompt)
            res.onSuccess { out ->
                val folderCache = HashMap<String, String>()
                bookmarks.value.filter { it.isFolder }.forEach { folderCache[it.title] = it.id }
                out.lines().forEach { line ->
                    val parts = line.split("=", limit = 2)
                    if (parts.size == 2) {
                        val bmId = parts[0].trim()
                        val folderName = parts[1].trim()
                        if (folderName.isNotEmpty()) {
                            val folderId = folderCache.getOrPut(folderName) {
                                runtime.bookmarkRepo.createFolder(folderName).id
                            }
                            runtime.bookmarkRepo.moveBookmark(bmId, folderId)
                        }
                    }
                }
                markSyncPendingIfEnabled()
                showBanner("AI 已完成书签归类整理")
            }.onFailure {
                showBanner("AI 整理失败：${it.message}")
            }
        }
    }

    fun aiTagUntaggedBookmarks() {
        val all = bookmarks.value.filter { !it.isFolder }
        val tagsNow = bookmarkTags.value
        val targets = all.filter { tagsNow[it.id].isNullOrEmpty() }.take(30)
        if (targets.isEmpty()) {
            showBanner("所有书签都已有标签")
            return
        }
        if (!aiSettings.value.isConfigured) {
            showBanner("请先在设置中启用并配置 AI")
            return
        }
        viewModelScope.launch {
            val pool = runtime.bookmarkTagsRepo.getAllUniqueTags().take(40)
            val poolHint = if (pool.isNotEmpty()) {
                "优先复用已有标签：${pool.joinToString("、")}；确无合适标签再新建简洁中文标签。"
            } else {
                "请生成简洁通用的中文分类标签（2-4字）。"
            }
            val sys = "为每条书签分配 1-3 个标签。$poolHint 严格按行输出 `书签ID=标签1,标签2`，禁止其他解释。"
            val prompt = targets.joinToString("\n") { "${it.id} | ${it.title} | ${it.url}" }
            val res = runtime.aiClient.completeOnce(aiSettings.value.activeProvider, sys, prompt, temperature = 0.2)
            res.onSuccess { out ->
                var tagged = 0
                out.lines().forEach { line ->
                    val parts = line.split("=", limit = 2)
                    if (parts.size == 2) {
                        val bmId = parts[0].trim()
                        val tags = parts[1].split(",", "，", "、", ";")
                            .map { it.trim().removePrefix("#") }
                            .filter { it.isNotEmpty() && it.length <= 12 }
                            .distinct()
                            .take(3)
                        if (tags.isNotEmpty() && targets.any { it.id == bmId }) {
                            runtime.bookmarkTagsRepo.setTags(bmId, tags)
                            tagged++
                        }
                    }
                }
                if (tagged > 0) markSyncPendingIfEnabled()
                showBanner("AI 已为 $tagged 条书签打好标签")
            }.onFailure {
                showBanner("AI 打标签失败：${it.message}")
            }
        }
    }

    fun importBookmarksFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val raw = runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }.getOrNull().orEmpty()
            val existingUrls = runtime.bookmarkRepo.getAllActive().map { it.url }.toSet()
            val isXbel = raw.contains("<xbel", ignoreCase = true) ||
                uri.toString().endsWith(".xbel", ignoreCase = true)
            if (isXbel) {
                val decoded = com.example.common.XbelBookmarksCodec.decode(raw, existingUrls)
                runtime.bookmarkRepo.importBookmarks(decoded.bookmarks)
                runtime.bookmarkTagsRepo.mergeTags(decoded.tagsById)
                val count = decoded.bookmarks.count { !it.isFolder }
                withContext(Dispatchers.Main) {
                    if (count > 0) markSyncPendingIfEnabled()
                    showBanner("已从 XBEL 导入 $count 条新书签")
                }
            } else {
                val parsed = NetscapeBookmarksCodec.decode(raw, existingUrls)
                runtime.bookmarkRepo.importBookmarks(parsed)
                withContext(Dispatchers.Main) {
                    if (parsed.isNotEmpty()) markSyncPendingIfEnabled()
                    showBanner("已导入 ${parsed.size} 条新书签")
                }
            }
        }
    }

    fun exportBookmarksToUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val html = NetscapeBookmarksCodec.encode(runtime.bookmarkRepo.getAllActive())
            val ok = runCatching {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(html.toByteArray(Charsets.UTF_8))
                }
                true
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                showBanner(if (ok) "书签导出成功 (HTML)" else "导出失败")
            }
        }
    }

    fun exportBookmarksXbelToUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val xml = com.example.common.XbelBookmarksCodec.encode(
                runtime.bookmarkRepo.getAllActive(),
                runtime.bookmarkTagsRepo.tagsMap.value
            )
            val ok = runCatching {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(xml.toByteArray(Charsets.UTF_8))
                }
                true
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                showBanner(if (ok) "XBEL 导出成功（兼容 Floccus）" else "导出失败")
            }
        }
    }

    fun clearBrowsingData(
        clearHistory: Boolean,
        clearCache: Boolean,
        clearCookies: Boolean,
        clearPermissions: Boolean,
        clearArchives: Boolean
    ) {
        viewModelScope.launch {
            if (clearHistory) runtime.historyRepo.clearAllHistory()
            if (clearPermissions) runtime.siteConfigRepo.clearAllPermissions()
            if (clearArchives) runtime.bookmarkRepo.clearArchives()
            withContext(Dispatchers.Main) {
                runtime.webRegistry.clearBrowsingData(clearCache, clearCookies)
            }
            showBanner("已清理所选浏览数据")
        }
    }

    // --- WebEventListener callbacks ---

    override fun onPageStarted(tabId: String, url: String) {
        pendingSslHandlers.remove(tabId)?.cancel()
        val host = UrlUtils.extractHost(url).lowercase()
        dismissedAutofillKeys.removeAll { it.startsWith("$tabId|") && !it.endsWith("|$host") }
        updateTab(tabId) { it.copy(url = url, isLoading = true, progress = 10, error = null) }
        if (tabId == _uiState.value.activeTabId) {
            translationJob?.cancel()
            translationCache.remove(tabId)
            _uiState.update {
                it.copy(
                    addressInput = if (it.isAddressEditing) it.addressInput else url,
                    blockedOnPageCount = 0,
                    sniffedMedia = emptyList(),
                    vaultAutofillOffer = null,
                    translationState = TranslationUiState()
                )
            }
        }
        refreshBookmarkFlag(url)
    }

    override fun onPageFinished(tabId: String, url: String, title: String) {
        updateTab(tabId) {
            it.copy(
                url = url,
                title = title.ifBlank { it.title },
                isLoading = false,
                progress = 100
            )
        }
        val tab = findTab(tabId)
        if (tab != null && !tab.isIncognito) {
            viewModelScope.launch { runtime.historyRepo.recordVisit(tab.spaceId, url, title) }
            persistCurrentSpaceTabs()
        }
    }

    override fun onProgressChanged(tabId: String, progress: Int) {
        val cur = findTab(tabId)?.progress ?: -1
        if (cur == progress) return
        // Throttle list copying & Compose diffs when 100+ tabs are open
        if (progress < 100 && cur >= 0 && progress > cur && (progress - cur) < 5) return
        updateTab(tabId) { it.copy(progress = progress, isLoading = progress < 100) }
    }

    override fun onTitleChanged(tabId: String, title: String) {
        updateTab(tabId) { it.copy(title = title) }
    }

    override fun onFaviconReceived(tabId: String, icon: Bitmap?) {
        if (icon != null) updateTab(tabId) { it.copy(favicon = icon) }
    }

    override fun onNavigationStateChanged(tabId: String, canGoBack: Boolean, canGoForward: Boolean, url: String) {
        updateTab(tabId) { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }
    }

    override fun onPageError(tabId: String, error: PageErrorInfo) {
        updateTab(tabId) { it.copy(isLoading = false, error = error) }
    }

    override fun onSslErrorPrompt(tabId: String, error: PageErrorInfo, handler: SslErrorHandler) {
        pendingSslHandlers.remove(tabId)?.cancel()
        pendingSslHandlers[tabId] = handler
        updateTab(tabId) { it.copy(isLoading = false, error = error) }
    }

    fun proceedSslError(tabId: String) {
        val tab = findTab(tabId) ?: return
        val host = UrlUtils.extractHost(tab.error?.url ?: tab.url)
        runtime.webRegistry.allowSslHostForSession(host)
        val handler = pendingSslHandlers.remove(tabId)
        updateTab(tabId) { it.copy(error = null, isLoading = true) }
        if (handler != null) {
            runCatching { handler.proceed() }.onFailure { runtime.webRegistry.getExisting(tabId)?.reload() }
        } else {
            runtime.webRegistry.getExisting(tabId)?.reload()
        }
    }

    fun cancelSslError(tabId: String) {
        runCatching { pendingSslHandlers.remove(tabId)?.cancel() }
        updateTab(tabId) { it.copy(error = null) }
        goBack()
    }

    override fun onExternalAppLaunchRequested(
        tabId: String,
        url: String,
        appLabel: String,
        scheme: String,
        fallbackUrl: String?
    ) {
        _uiState.update {
            it.copy(
                pendingExternalApp = PendingExternalAppRequest(
                    tabId = tabId,
                    url = url,
                    appLabel = appLabel,
                    scheme = scheme,
                    fallbackUrl = fallbackUrl
                )
            )
        }
    }

    fun resolveExternalAppLaunch(allow: Boolean, rememberSession: Boolean) {
        val pending = _uiState.value.pendingExternalApp ?: return
        _uiState.update { it.copy(pendingExternalApp = null) }
        if (rememberSession) {
            runtime.webRegistry.rememberExternalSchemeDecision(pending.scheme, allow)
        }
        if (allow) {
            val launched = runtime.webRegistry.launchExternalAppIntent(pending.url, pending.fallbackUrl)
            if (!launched) {
                if (!pending.fallbackUrl.isNullOrBlank()) {
                    loadUrlInTab(pending.tabId, pending.fallbackUrl)
                } else {
                    showBanner("无法打开应用：${pending.appLabel}")
                }
            }
        } else if (!pending.fallbackUrl.isNullOrBlank()) {
            loadUrlInTab(pending.tabId, pending.fallbackUrl)
        }
    }

    override fun onAdBlocked(tabId: String) {
        if (tabId == _uiState.value.activeTabId) {
            _uiState.update { it.copy(blockedOnPageCount = it.blockedOnPageCount + 1) }
        }
        viewModelScope.launch { runtime.adBlockRepo.recordBlockedHit() }
    }

    override fun onPopupBlocked(tabId: String) {
        showBanner("已拦截可疑弹窗")
    }

    override fun onJsDialog(request: JsDialogRequest) {
        _uiState.update { it.copy(jsDialog = request) }
    }

    fun dismissJsDialog() {
        _uiState.update { it.copy(jsDialog = null) }
    }

    override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        _uiState.value.fullscreenCallback?.onCustomViewHidden()
        _uiState.update { it.copy(fullscreenView = view, fullscreenCallback = callback) }
    }

    override fun onHideCustomView() {
        _uiState.value.fullscreenCallback?.onCustomViewHidden()
        _uiState.update { it.copy(fullscreenView = null, fullscreenCallback = null) }
    }

    override fun onGeolocationPrompt(tabId: String, origin: String, callback: GeolocationPermissions.Callback) {
        val tab = findTab(tabId)
        val spaceId = tab?.spaceId ?: SpaceData.DEFAULT_SPACE_ID
        val host = UrlUtils.extractHost(origin).ifBlank { origin.lowercase().trimEnd('/') }
        viewModelScope.launch {
            val savedList = sitePermissions.value.ifEmpty { runtime.siteConfigRepo.sitePermissions.first() }
            val saved = savedList.find {
                it.spaceId == spaceId && (it.host == host || it.host == origin.lowercase().trimEnd('/'))
            }?.location ?: PermissionState.ASK
            when (saved) {
                PermissionState.ALLOW -> callback.invoke(origin, true, true)
                PermissionState.DENY -> callback.invoke(origin, false, true)
                PermissionState.ASK -> _uiState.update {
                    it.copy(
                        pendingPermission = PendingWebPermission(
                            host = host,
                            types = listOf(SitePermissionType.LOCATION),
                            geoOrigin = origin,
                            geoCallback = callback
                        )
                    )
                }
            }
        }
    }

    override fun onWebPermissionRequest(tabId: String, request: PermissionRequest) {
        val mapped = request.resources.mapNotNull { res ->
            when (res) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> SitePermissionType.CAMERA
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> SitePermissionType.MICROPHONE
                else -> null
            }
        }
        if (mapped.isEmpty()) {
            request.deny()
            return
        }
        val tab = findTab(tabId)
        val spaceId = tab?.spaceId ?: SpaceData.DEFAULT_SPACE_ID
        val host = UrlUtils.extractHost(request.origin?.toString()).ifBlank { "unknown" }
        viewModelScope.launch {
            val savedList = sitePermissions.value.ifEmpty { runtime.siteConfigRepo.sitePermissions.first() }
            val entry = savedList.find { it.spaceId == spaceId && it.host == host }
            val states = mapped.map { t ->
                when (t) {
                    SitePermissionType.CAMERA -> entry?.camera ?: PermissionState.ASK
                    SitePermissionType.MICROPHONE -> entry?.microphone ?: PermissionState.ASK
                    else -> PermissionState.ASK
                }
            }
            when {
                states.all { it == PermissionState.ALLOW } -> request.grant(request.resources)
                states.any { it == PermissionState.DENY } -> request.deny()
                else -> _uiState.update {
                    it.copy(
                        pendingPermission = PendingWebPermission(
                            host = host,
                            types = mapped,
                            webRequest = request
                        )
                    )
                }
            }
        }
    }

    fun resolvePendingPermission(allow: Boolean, remember: Boolean) {
        val pending = _uiState.value.pendingPermission ?: return
        _uiState.update { it.copy(pendingPermission = null) }
        val spaceId = spacesState.value.activeSpaceId
        if (remember) {
            val state = if (allow) PermissionState.ALLOW else PermissionState.DENY
            viewModelScope.launch {
                pending.types.forEach { t ->
                    runtime.siteConfigRepo.setPermission(spaceId, pending.host, t, state)
                }
            }
        }
        pending.geoCallback?.invoke(pending.geoOrigin, allow, remember)
        pending.webRequest?.let { req ->
            if (allow) req.grant(req.resources) else req.deny()
        }
    }

    override fun onFileChooser(callback: ValueCallback<Array<Uri>>, acceptTypes: Array<String>, multiple: Boolean) {
        _uiState.update { it.copy(pendingFileChooser = PendingFileChooser(callback, acceptTypes, multiple)) }
    }

    fun deliverFileChooserResult(uris: Array<Uri>?) {
        val pending = _uiState.value.pendingFileChooser ?: return
        _uiState.update { it.copy(pendingFileChooser = null) }
        pending.callback.onReceiveValue(uris)
    }

    override fun onDownloadRequested(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        val suggested = runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }
            .getOrDefault("download")
            .ifBlank { "download" }
        _uiState.update {
            it.copy(
                pendingDownload = PendingDownloadRequest(
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    suggestedFileName = suggested
                )
            )
        }
    }

    fun dismissPendingDownload() {
        _uiState.update { it.copy(pendingDownload = null) }
    }

    fun confirmPendingDownload(customFileName: String, bypassWifiCheck: Boolean = false) {
        val pending = _uiState.value.pendingDownload ?: return
        if (!bypassWifiCheck && settings.value.downloadWifiOnly && isOnMeteredNetwork()) {
            _uiState.update {
                it.copy(
                    pendingDownload = null,
                    pendingWifiDownloadConfirm = pending to customFileName
                )
            }
            return
        }
        _uiState.update { it.copy(pendingDownload = null, pendingWifiDownloadConfirm = null) }
        executeDownload(pending, customFileName)
    }

    fun confirmWifiDownloadBypass() {
        val pair = _uiState.value.pendingWifiDownloadConfirm ?: return
        _uiState.update { it.copy(pendingWifiDownloadConfirm = null) }
        executeDownload(pair.first, pair.second)
    }

    fun dismissWifiDownloadConfirm() {
        _uiState.update { it.copy(pendingWifiDownloadConfirm = null) }
    }

    private fun isOnMeteredNetwork(): Boolean {
        return runCatching {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(false)
    }

    override fun onBlobDataDownloaded(dataUrl: String, fileName: String, mimeType: String) {
        runtime.multiThreadDownloader.saveDataUrlToDownloads(
            dataUrl = dataUrl,
            suggestedName = fileName,
            fallbackMimeType = mimeType
        ) { ok, info ->
            showBanner(if (ok) "已保存：$info" else "保存失败：$info")
        }
    }

    private fun executeDownload(pending: PendingDownloadRequest, customFileName: String) {
        val resolvedUrl = runtime.multiThreadDownloader.parseDownloadUrl(pending.url)
        if (resolvedUrl.startsWith("data:", ignoreCase = true)) {
            onBlobDataDownloaded(resolvedUrl, customFileName, pending.mimeType)
            return
        }
        if (resolvedUrl.startsWith("blob:", ignoreCase = true)) {
            val activeTab = _uiState.value.activeTab
            val wv = activeTab?.let { runtime.webRegistry.getExisting(it.id) }
            if (wv != null) {
                val uJson = org.json.JSONObject.quote(resolvedUrl)
                val nJson = org.json.JSONObject.quote(customFileName)
                val mJson = org.json.JSONObject.quote(pending.mimeType)
                wv.evaluateJavascript(
                    """
                    (function(){
                      fetch($uJson).then(function(r){ return r.blob(); }).then(function(b){
                        var fr = new FileReader();
                        fr.onloadend = function(){
                          if (window.CsciDownloadBridge && typeof fr.result === 'string') {
                            window.CsciDownloadBridge.saveDataUrl(fr.result, $nJson, b.type || $mJson);
                          }
                        };
                        fr.readAsDataURL(b);
                      }).catch(function(){});
                    })();
                    """.trimIndent(),
                    null
                )
                showBanner("正在保存网页导出文件：$customFileName")
            } else {
                showBanner("无法读取 blob 链接，请留在原页面重试")
            }
            return
        }
        if (resolvedUrl.startsWith("http://", true) || resolvedUrl.startsWith("https://", true)) {
            val activeTab = _uiState.value.activeTab
            val cookie = if (activeTab?.isIncognito == true) "" else {
                runCatching { android.webkit.CookieManager.getInstance().getCookie(resolvedUrl).orEmpty() }.getOrDefault("")
            }
            val task = runtime.multiThreadDownloader.enqueue(
                rawUrl = resolvedUrl,
                overrideFileName = customFileName,
                mimeType = pending.mimeType,
                threads = settings.value.downloadThreadCount,
                userAgent = pending.userAgent,
                cookie = cookie,
                referer = activeTab?.url.orEmpty()
            )
            if (task != null) {
                showBanner("已开启多线程下载：${task.fileName}")
                return
            }
        }
        val enqueued = PageCaptureService.enqueueSystemDownload(
            context = getApplication(),
            url = resolvedUrl,
            userAgent = pending.userAgent,
            contentDisposition = pending.contentDisposition,
            mimeType = pending.mimeType,
            overrideFileName = customFileName
        )
        if (enqueued != null) {
            viewModelScope.launch {
                runtime.downloadRepo.addRecord(enqueued.first, resolvedUrl, enqueued.second, pending.mimeType)
            }
            showBanner("开始下载：${enqueued.second}")
        } else {
            showBanner("无法启动下载任务（请检查链接协议或应用）")
        }
    }

    fun retryDownload(record: DownloadRecordEntity) {
        val enqueued = PageCaptureService.enqueueSystemDownload(
            context = getApplication(),
            url = record.url,
            userAgent = "",
            contentDisposition = "",
            mimeType = record.mimeType,
            overrideFileName = record.fileName
        )
        if (enqueued != null) {
            viewModelScope.launch {
                runtime.downloadRepo.deleteRecord(record.systemDownloadId)
                runtime.downloadRepo.addRecord(enqueued.first, record.url, enqueued.second, record.mimeType)
            }
            showBanner("已重新加入下载：${enqueued.second}")
        } else {
            showBanner("重试下载失败")
        }
    }

    override fun onOpenNewTabRequested(url: String, inBackground: Boolean) {
        val incognito = _uiState.value.activeTab?.isIncognito ?: false
        createNewTab(url, incognito = incognito, select = !inBackground)
    }

    override fun onSelectionAction(action: SelectionAction, selectedText: String) {
        val clipped = selectedText.take(4000)
        when (action) {
            SelectionAction.ASK_AI -> openAiSheet("请解释或解答以下选中内容：\n$clipped")
            SelectionAction.AI_TRANSLATE -> openAiSheet("请将以下文字翻译为中文（若原文已是中文则译为英文）：\n$clipped")
            SelectionAction.WEB_TRANSLATE -> {
                val url = TranslationUrls.buildTextTranslationUrl(translationSettings.value.activeProvider, clipped)
                createNewTab(url, incognito = _uiState.value.activeTab?.isIncognito ?: false)
            }
            SelectionAction.SEARCH -> {
                val url = UrlUtils.buildSearchUrl(clipped, activeSearchUrlTemplate())
                createNewTab(url, incognito = _uiState.value.activeTab?.isIncognito ?: false)
            }
            SelectionAction.SHARE -> shareUrl(getApplication(), clipped)
        }
    }

    override fun onLongPressHit(type: Int, extra: String) {
        _uiState.update { it.copy(longPressTarget = LongPressTarget(type, extra)) }
    }

    fun dismissLongPress() {
        _uiState.update { it.copy(longPressTarget = null) }
    }

    override fun onVideoDetected(tabId: String, hasVideo: Boolean) {
        updateTab(tabId) { it.copy(hasVideo = hasVideo) }
    }

    override fun onMediaSniffed(tabId: String, url: String, mimeHint: String) {
        if (!settings.value.mediaSnifferEnabled) return
        if (tabId != _uiState.value.activeTabId) return
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val ext = cleanUrl.substringBefore("?").substringBefore("#").substringAfterLast('.', "").lowercase().take(6)
        val kind = when {
            ext in setOf("m3u8", "mpd") -> MediaKind.STREAM
            ext in setOf("mp3", "m4a", "aac", "flac", "ogg", "wav") -> MediaKind.AUDIO
            else -> MediaKind.VIDEO
        }
        _uiState.update { st ->
            if (st.sniffedMedia.any { it.url == cleanUrl } || st.sniffedMedia.size >= 60) st
            else st.copy(sniffedMedia = st.sniffedMedia + SniffedMediaItem(cleanUrl, kind, ext.ifBlank { "media" }))
        }
    }

    fun setMediaSnifferEnabled(enabled: Boolean) {
        viewModelScope.launch {
            runtime.settingsRepo.update { it.copy(mediaSnifferEnabled = enabled) }
        }
        if (enabled) {
            rescanMediaInActiveTab()
        } else {
            _uiState.update { it.copy(sniffedMedia = emptyList()) }
        }
    }

    fun rescanMediaInActiveTab() {
        val tab = _uiState.value.activeTab ?: return
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return
        wv.evaluateJavascript(
            """
            (function(){
              var out = [];
              document.querySelectorAll('video, video > source, audio, audio > source').forEach(function(el){
                var s = el.currentSrc || el.src || '';
                if (s && /^https?:\/\//i.test(s)) out.push(s);
              });
              return JSON.stringify(out);
            })();
            """.trimIndent()
        ) { raw ->
            val decoded = AiSelectionWebView.decodeJsString(raw)
            Regex(""""(https?://[^"]+)"""").findAll(decoded).forEach { m ->
                onMediaSniffed(tab.id, m.groupValues[1])
            }
        }
    }

    fun clearSniffedMedia() {
        _uiState.update { it.copy(sniffedMedia = emptyList()) }
    }

    fun setPasswordVaultEnabled(enabled: Boolean) {
        runtime.webRegistry.setPasswordVaultEnabled(enabled)
        viewModelScope.launch {
            runtime.settingsRepo.update { it.copy(passwordVaultEnabled = enabled) }
        }
        if (enabled) {
            _uiState.value.activeTab?.let { tab ->
                if (!tab.isIncognito && !tab.isHome) {
                    runtime.webRegistry.injectPasswordVaultHook(tab.id)
                }
            }
        } else {
            _uiState.update { it.copy(vaultAutofillOffer = null, pendingSavePassword = null) }
        }
    }

    fun neverSavePasswordForHost(host: String) {
        val clean = host.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        _uiState.update { it.copy(pendingSavePassword = null) }
        viewModelScope.launch {
            runtime.settingsRepo.update { s ->
                s.copy(passwordNeverSaveHosts = s.passwordNeverSaveHosts + clean)
            }
            showBanner("已将 $clean 加入不保存密码列表")
        }
    }

    fun removeNeverSavePasswordHost(host: String) {
        val clean = host.trim().lowercase().removePrefix("www.")
        viewModelScope.launch {
            runtime.settingsRepo.update { s ->
                s.copy(passwordNeverSaveHosts = s.passwordNeverSaveHosts - clean)
            }
            showBanner("已恢复 $clean 的密码保存提示")
        }
    }

    private fun registrableSuffix(host: String): String {
        val clean = host.trim().lowercase().removePrefix("www.")
        val parts = clean.split(".").filter { it.isNotBlank() }
        if (parts.size <= 2) return clean
        val secondLevel = setOf("co", "com", "net", "org", "gov", "edu", "ac")
        return if (parts.last().length == 2 && parts[parts.size - 2] in secondLevel && parts.size >= 3) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    private fun vaultHostsMatch(savedHost: String, currentHost: String): Boolean {
        val s = savedHost.trim().lowercase().removePrefix("www.")
        val c = currentHost.trim().lowercase().removePrefix("www.")
        if (s.isEmpty() || c.isEmpty()) return false
        if (s == c) return true
        return registrableSuffix(s) == registrableSuffix(c)
    }

    override fun onPasswordSubmitted(tabId: String, host: String, username: String, password: String) {
        if (!settings.value.passwordVaultEnabled) return
        val tab = findTab(tabId)
        if (tab?.isIncognito == true) return
        val cleanHost = host.trim().lowercase()
        if (cleanHost.isBlank() || password.isEmpty()) return
        if (settings.value.passwordNeverSaveHosts.any { vaultHostsMatch(it, cleanHost) }) return
        val cleanUser = username.trim()
        val sig = "$cleanHost|$cleanUser|$password"
        if (sig in dismissedSaveSigs) return
        val exact = savedCredentials.value.find {
            vaultHostsMatch(it.host, cleanHost) && it.username.equals(cleanUser, ignoreCase = true) && it.decryptedPassword() == password
        }
        if (exact != null) return
        val isUpdate = savedCredentials.value.any {
            vaultHostsMatch(it.host, cleanHost) && it.username.equals(cleanUser, ignoreCase = true)
        }
        _uiState.update {
            it.copy(
                vaultAutofillOffer = null,
                pendingSavePassword = PendingSavePasswordPrompt(cleanHost, cleanUser, password, isUpdate = isUpdate)
            )
        }
    }

    fun confirmSavePassword(usernameOverride: String? = null, passwordOverride: String? = null) {
        val pending = _uiState.value.pendingSavePassword ?: return
        val finalUser = (usernameOverride ?: pending.username).trim()
        val finalPass = passwordOverride?.takeIf { it.isNotEmpty() } ?: pending.plainPassword
        _uiState.update { it.copy(pendingSavePassword = null) }
        viewModelScope.launch {
            runtime.passwordVaultRepo.saveCredential(pending.host, finalUser, finalPass)
            showBanner(if (pending.isUpdate) "已更新 ${pending.host} 的保存密码" else "已加密保存到内置密码保险箱")
        }
    }

    fun dismissSavePassword() {
        val pending = _uiState.value.pendingSavePassword
        if (pending != null) {
            dismissedSaveSigs.add("${pending.host}|${pending.username}|${pending.plainPassword}")
        }
        _uiState.update { it.copy(pendingSavePassword = null) }
    }

    override fun onPasswordFieldDetected(tabId: String, host: String, userInitiated: Boolean) {
        if (!settings.value.passwordVaultEnabled) return
        if (tabId != _uiState.value.activeTabId) return
        val tab = findTab(tabId)
        if (tab?.isIncognito == true) return
        val cleanHost = host.trim().lowercase()
        val dismissKey = "$tabId|$cleanHost"
        if (!userInitiated && dismissKey in dismissedAutofillKeys) return
        val matches = savedCredentials.value.filter { vaultHostsMatch(it.host, cleanHost) }
        if (matches.isEmpty()) return
        val first = matches.first()
        val items = matches.map { VaultOfferItem(it.id, it.host, it.username) }
        _uiState.update {
            it.copy(
                vaultAutofillOffer = VaultAutofillOffer(
                    host = first.host,
                    username = first.username,
                    credentialId = first.id,
                    matchCount = matches.size,
                    matchIds = matches.map { m -> m.id },
                    items = items,
                    // Never hijack focus with a modal dialog while the user is tapping an input;
                    // show the non-blocking floating bar instead and open the picker on tap!
                    showPicker = false
                )
            )
        }
    }

    fun openVaultAutofillPicker() {
        _uiState.update { state ->
            val offer = state.vaultAutofillOffer ?: return@update state
            state.copy(vaultAutofillOffer = offer.copy(showPicker = true))
        }
    }

    fun closeVaultAutofillPicker() {
        _uiState.update { state ->
            val offer = state.vaultAutofillOffer ?: return@update state
            state.copy(vaultAutofillOffer = offer.copy(showPicker = false))
        }
    }

    fun applyVaultAutofillById(credentialId: String) {
        _uiState.update { it.copy(vaultAutofillOffer = null) }
        val cred = savedCredentials.value.find { it.id == credentialId } ?: return
        applyCredentialDirectly(cred)
    }

    fun cycleVaultAutofillOffer() {
        val offer = _uiState.value.vaultAutofillOffer ?: return
        if (offer.matchIds.size <= 1) return
        val idx = offer.matchIds.indexOf(offer.credentialId)
        val nextId = offer.matchIds[(idx + 1) % offer.matchIds.size]
        val nextCred = savedCredentials.value.find { it.id == nextId } ?: return
        _uiState.update {
            it.copy(
                vaultAutofillOffer = offer.copy(
                    host = nextCred.host,
                    username = nextCred.username,
                    credentialId = nextCred.id
                )
            )
        }
    }

    fun applyCredentialDirectly(cred: com.example.data.repository.SavedCredential): Boolean {
        val plainPass = cred.decryptedPassword()
        if (plainPass.isEmpty()) {
            showBanner("无法解密该条密码（密钥可能已变更），请删除后重新保存")
            return false
        }
        val tab = _uiState.value.activeTab ?: return false
        if (tab.isHome) {
            showBanner("请先打开需要登录的网页")
            return false
        }
        val wv = runtime.webRegistry.getExisting(tab.id) ?: return false
        val uJson = org.json.JSONObject.quote(cred.username)
        val pJson = org.json.JSONObject.quote(plainPass)
        wv.evaluateJavascript(
            """
            (function(){
              window.__csciJustFilledAt = Date.now();
              var nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
              function setNativeValue(el, val) {
                if (!el) return;
                el.focus();
                if (nativeSetter && nativeSetter.set) {
                  nativeSetter.set.call(el, val);
                } else {
                  el.value = val;
                }
                if (el._valueTracker && typeof el._valueTracker.setValue === 'function') {
                  try { el._valueTracker.setValue(''); } catch (_) {}
                }
                el.dispatchEvent(new Event('input', {bubbles:true, composed:true}));
                el.dispatchEvent(new Event('change', {bubbles:true, composed:true}));
              }
              function collectRoots(){
                var roots = [document];
                for (var i = 0; i < roots.length && roots.length < 20; i++) {
                  var els;
                  try { els = roots[i].querySelectorAll('*'); } catch (_) { continue; }
                  for (var j = 0; j < els.length && roots.length < 20; j++) {
                    if (els[j].shadowRoot) roots.push(els[j].shadowRoot);
                  }
                }
                return roots;
              }
              function queryAllDeep(sel, scope){
                var out = [];
                if (scope && scope !== document && scope.querySelectorAll) {
                  try {
                    var sc = scope.querySelectorAll(sel);
                    for (var s = 0; s < sc.length; s++) out.push(sc[s]);
                  } catch (_) {}
                  if (out.length) return out;
                }
                var roots = collectRoots();
                for (var i = 0; i < roots.length; i++) {
                  try {
                    var list = roots[i].querySelectorAll(sel);
                    for (var j = 0; j < list.length; j++) out.push(list[j]);
                  } catch (_) {}
                }
                return out;
              }
              function isVisible(el){
                if (!el) return false;
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0 && getComputedStyle(el).visibility !== 'hidden' && getComputedStyle(el).display !== 'none';
              }
              var pws = queryAllDeep('input[type="password"],input[data-csci-pw="1"]');
              var pw = null;
              for (var i = 0; i < pws.length; i++){ if (isVisible(pws[i]) && !pws[i].disabled && !pws[i].readOnly) { pw = pws[i]; break; } }
              if (!pw && pws.length) pw = pws[0];
              var uVal = $uJson;
              var pVal = $pJson;
              var root = (pw && pw.form) ? pw.form : document;
              var userSelectors = [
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
                'input[type="tel"]',
                'input[type="text"]'
              ];
              var uEl = null;
              for (var s = 0; s < userSelectors.length && !uEl; s++){
                var list = queryAllDeep(userSelectors[s], root);
                for (var j = 0; j < list.length; j++){
                  var cand = list[j];
                  if (cand.getAttribute('data-csci-pw') === '1') continue;
                  var h = ((cand.name || '') + ' ' + (cand.id || '') + ' ' + (cand.placeholder || '')).toLowerCase();
                  if (/search|query|captcha|otp|sms|搜索|验证码/.test(h)) continue;
                  if (isVisible(cand) && !cand.disabled && !cand.readOnly) { uEl = cand; break; }
                }
              }
              if (uEl && uVal) {
                setNativeValue(uEl, uVal);
                window.__csciLastUser = uVal;
                window.__csciLastUserHost = location.hostname || '';
              }
              if (pw && isVisible(pw)) {
                setNativeValue(pw, pVal);
                window.__csciLastSavedSig = (location.hostname || '') + '|' + (uVal || '') + '|' + pVal;
              }
            })();
            """.trimIndent(),
            null
        )
        showBanner("已向当前网页填入 ${cred.username.ifBlank { cred.host }} 的账号密码")
        return true
    }

    fun applyVaultAutofill() {
        val offer = _uiState.value.vaultAutofillOffer ?: return
        _uiState.update { it.copy(vaultAutofillOffer = null) }
        val cred = savedCredentials.value.find { it.id == offer.credentialId } ?: return
        applyCredentialDirectly(cred)
    }

    fun dismissVaultAutofillOffer() {
        val tabId = _uiState.value.activeTabId
        val activeHost = UrlUtils.extractHost(_uiState.value.activeTab?.url.orEmpty()).lowercase()
        val offerHost = _uiState.value.vaultAutofillOffer?.host?.lowercase().orEmpty()
        if (activeHost.isNotBlank()) dismissedAutofillKeys.add("$tabId|$activeHost")
        if (offerHost.isNotBlank()) dismissedAutofillKeys.add("$tabId|$offerHost")
        _uiState.update { it.copy(vaultAutofillOffer = null) }
    }

    override fun onScrollTranslateRequested(tabId: String) {
        if (tabId != _uiState.value.activeTabId) return
        val ts = _uiState.value.translationState
        if (ts.active && !ts.loading) {
            translateMoreSegments()
        }
    }

    override fun onRendererCrashed(tabId: String, didCrash: Boolean) {
        if (!didCrash) {
            // System reclaimed background renderer (OOM): silently restore active tab if visible
            updateTab(tabId) { it.copy(isLoading = false) }
            val tab = findTab(tabId)
            if (tab != null && !tab.isHome && tab.url.isNotBlank() && tab.id == _uiState.value.activeTabId) {
                loadUrlInTab(tabId, tab.url)
            }
        } else {
            updateTab(tabId) {
                it.copy(
                    isLoading = false,
                    error = PageErrorInfo(it.url, "渲染进程异常终止，点击重新加载恢复")
                )
            }
        }
    }

    fun showBanner(message: String) {
        _uiState.update { it.copy(statusBannerMessage = message) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    private fun refreshBookmarkFlag(url: String) {
        if (url.isBlank()) {
            _uiState.update { it.copy(isActiveBookmarked = false) }
            return
        }
        viewModelScope.launch {
            val saved = runtime.bookmarkRepo.isBookmarked(url)
            _uiState.update { it.copy(isActiveBookmarked = saved) }
        }
    }

    private fun findTab(tabId: String): BrowserTab? {
        val spaceId = spacesState.value.activeSpaceId
        return allSpaceTabs[spaceId]?.find { it.id == tabId }
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        for ((spaceId, list) in allSpaceTabs) {
            val idx = list.indexOfFirst { it.id == tabId }
            if (idx >= 0) {
                list[idx] = transform(list[idx])
                if (spaceId == spacesState.value.activeSpaceId) {
                    val activeId = activeTabPerSpace[spaceId]
                    val active = list.find { it.id == activeId }
                    _uiState.update {
                        it.copy(
                            tabs = list.toList(),
                            addressInput = if (it.isAddressEditing) it.addressInput else (if (active?.isHome == true) "" else active?.url.orEmpty())
                        )
                    }
                }
                break
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        tts?.shutdown()
    }
}
