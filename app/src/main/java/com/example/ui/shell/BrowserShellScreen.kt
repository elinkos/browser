package com.example.ui.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.common.BuiltInSearchEngines
import com.example.common.SiteSettings
import com.example.common.SpaceData
import com.example.common.UrlUtils
import com.example.core.web.PageErrorInfo
import com.example.data.room.ShortcutEntity
import com.example.ui.AddressSuggestion
import com.example.ui.BrowserTab
import com.example.ui.BrowserViewModel
import com.example.ui.SuggestionKind
import com.example.ui.TranslationMode
import com.example.ui.TranslationUiState
import com.example.ui.components.BrowserAddressBar
import com.example.ui.components.BrowserBottomToolBar
import com.example.ui.theme.ThemeAccent
import kotlinx.coroutines.launch

@Composable
fun BrowserShellScreen(
    viewModel: BrowserViewModel,
    onVoiceSearch: () -> Unit,
    onNavigateTabs: () -> Unit,
    onNavigateSpaces: () -> Unit,
    onNavigateBookmarks: () -> Unit,
    onNavigateHistory: () -> Unit,
    onNavigateDownloads: () -> Unit,
    onNavigateReadingList: () -> Unit,
    onNavigateUserscripts: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateAdBlock: () -> Unit,
    onNavigateScanQr: () -> Unit = {},
    onNavigatePasswordVault: () -> Unit = {}
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val spacesState by viewModel.spacesState.collectAsStateWithLifecycle()
    val shortcuts by viewModel.shortcuts.collectAsStateWithLifecycle()
    val aiSettings by viewModel.aiSettings.collectAsStateWithLifecycle()
    val siteSettingsMap by viewModel.siteSettingsMap.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showMenuSheet by remember { mutableStateOf(false) }
    var showSiteSettingsSheet by remember { mutableStateOf(false) }
    var showSiteSecuritySheet by remember { mutableStateOf(false) }
    var showVideoSpeedSheet by remember { mutableStateOf(false) }
    var showMediaSnifferSheet by remember { mutableStateOf(false) }
    var showScreenshotChoiceDialog by remember { mutableStateOf(false) }
    var showAddShortcutDialog by remember { mutableStateOf(false) }

    val activeTab = ui.activeTab
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isImeVisible = imeBottomPx > 0

    // When the soft keyboard opens while typing inside a webpage (not the address bar),
    // scroll the focused HTML input into view so older WebViews / fixed modals never stay hidden behind IME.
    LaunchedEffect(isImeVisible, imeBottomPx, activeTab?.id, ui.isAddressEditing) {
        if (isImeVisible && !ui.isAddressEditing && activeTab != null && !activeTab.isHome) {
            kotlinx.coroutines.delay(140L)
            viewModel.runtime.webRegistry.getExisting(activeTab.id)?.evaluateJavascript(
                """
                (function(){
                  try {
                    var el = document.activeElement;
                    while (el && el.shadowRoot && el.shadowRoot.activeElement) {
                      el = el.shadowRoot.activeElement;
                    }
                    if (!el) return;
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag !== 'INPUT' && tag !== 'TEXTAREA' && tag !== 'SELECT' && !el.isContentEditable) return;
                    var r = el.getBoundingClientRect();
                    if (r.bottom > window.innerHeight - 28 || r.top < 16) {
                      try {
                        el.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'nearest' });
                      } catch (_) {
                        el.scrollIntoView(false);
                      }
                    }
                  } catch (_) {}
                })();
                """.trimIndent(),
                null
            )
        }
    }

    LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(ui.recentlyClosedUndoTab?.eventId) {
        val undo = ui.recentlyClosedUndoTab ?: return@LaunchedEffect
        val label = undo.tab.title.ifBlank { UrlUtils.extractHost(undo.tab.url) }.take(20)
        val res = snackbarHostState.showSnackbar(
            message = "已关闭：$label",
            actionLabel = "撤销",
            duration = SnackbarDuration.Short
        )
        if (res == SnackbarResult.ActionPerformed) {
            viewModel.undoLastClosedTab()
        } else {
            viewModel.dismissClosedTabUndo()
        }
    }

    // Coordinate BackHandler across overlays, find-in-page, address bar, and WebView history
    BackHandler(
        enabled = ui.fullscreenView != null ||
            ui.forceLandscape ||
            ui.readerState.visible ||
            ui.aiSheet.visible ||
            ui.findInPageVisible ||
            ui.isAddressEditing ||
            (activeTab != null && !activeTab.isHome)
    ) {
        when {
            ui.fullscreenView != null -> viewModel.onHideCustomView()
            ui.forceLandscape -> viewModel.exitForceLandscape()
            ui.readerState.visible -> viewModel.closeReaderMode()
            ui.aiSheet.visible -> viewModel.closeAiSheet()
            ui.findInPageVisible -> viewModel.openFindInPage(false)
            ui.isAddressEditing -> {
                focusManager.clearFocus()
                viewModel.setAddressEditing(false)
            }
            activeTab != null && !activeTab.isHome -> viewModel.goBack()
        }
    }

    val addressBarComposable: @Composable () -> Unit = {
        BrowserAddressBar(
            input = ui.addressInput,
            isEditing = ui.isAddressEditing,
            isHome = activeTab?.isHome ?: true,
            isIncognito = activeTab?.isIncognito ?: false,
            isLoading = activeTab?.isLoading ?: false,
            progress = activeTab?.progress ?: 0,
            isBookmarked = ui.isActiveBookmarked,
            blockedCount = ui.blockedOnPageCount,
            fillSequence = ui.addressFillSeq,
            onInputChange = viewModel::onAddressTextChanged,
            onFocusChange = { focused -> viewModel.setAddressEditing(focused) },
            onSubmit = { q ->
                focusManager.clearFocus()
                viewModel.submitAddressInput(q)
            },
            onSubmitSearch = { q ->
                focusManager.clearFocus()
                viewModel.submitAddressInput(q, forceSearch = true)
            },
            onToggleBookmark = {
                if (settings.hapticFeedbackEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.toggleBookmarkForActiveTab()
            },
            onVoiceSearch = onVoiceSearch,
            onReloadOrStop = viewModel::reloadOrStop,
            onSwitchTab = { delta ->
                if (viewModel.switchAdjacentTab(delta) && settings.hapticFeedbackEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            },
            onLeadingIconClick = {
                if (activeTab != null && !activeTab.isHome && activeTab.url.isNotBlank()) {
                    showSiteSecuritySheet = true
                }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            ) {
                // Hide redundant chrome while the keyboard is open for webpage inputs,
                // giving forms/passwords ~120dp+ extra room above the IME and avoiding double nav-bar insets.
                if (settings.bottomAddressBar && (!isImeVisible || ui.isAddressEditing)) {
                    addressBarComposable()
                }
                if (!isImeVisible) {
                    BrowserBottomToolBar(
                        canGoBack = activeTab?.canGoBack ?: false,
                        canGoForward = activeTab?.canGoForward ?: false,
                        isHome = activeTab?.isHome ?: true,
                        tabCount = ui.tabs.size,
                        onBack = viewModel::goBack,
                        onBackLongPress = onNavigateHistory,
                        onHome = viewModel::goHome,
                        onForward = viewModel::goForward,
                        onTabs = onNavigateTabs,
                        onTabsLongPress = { viewModel.createNewTab() },
                        onMenu = { showMenuSheet = true },
                        applyNavBarPadding = false
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (!settings.bottomAddressBar) {
                    addressBarComposable()
                }

                AnimatedVisibility(visible = ui.findInPageVisible) {
                    FindInPageBar(
                        query = ui.findQuery,
                        index = ui.findMatchIndex,
                        total = ui.findMatchTotal,
                        onQueryChange = viewModel::updateFindQuery,
                        onPrev = { viewModel.findNext(false) },
                        onNext = { viewModel.findNext(true) },
                        onClose = { viewModel.openFindInPage(false) }
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (activeTab == null || activeTab.isHome) {
                        BrowserHomeContent(
                            activeSpaceName = spacesState.activeSpace?.name ?: stringResource(R.string.spaces_default_name),
                            isIncognito = activeTab?.isIncognito ?: false,
                            shortcuts = shortcuts,
                            aiConfigured = aiSettings.isConfigured,
                            showOnboarding = !settings.hasCompletedOnboarding,
                            selectedEngineId = settings.searchEngineId,
                            selectedAccent = settings.themeAccent,
                            bottomAddressBar = settings.bottomAddressBar,
                            onSelectEngine = { id -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(searchEngineId = id) } } },
                            onSelectAccent = { acc -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(themeAccent = acc) } } },
                            onToggleBottomBar = { bottom -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(bottomAddressBar = bottom) } } },
                            onDismissOnboarding = viewModel::completeOnboarding,
                            onSearchClick = { viewModel.setAddressEditing(true) },
                            onShortcutClick = { url -> viewModel.loadUrlInTab(activeTab?.id ?: return@BrowserHomeContent, url) },
                            onDeleteShortcut = { id -> scope.launch { viewModel.runtime.shortcutRepo.deleteShortcut(id) } },
                            onAddShortcutClick = { showAddShortcutDialog = true },
                            onSpaceClick = onNavigateSpaces,
                            onSpeedReadOrAi = { viewModel.openAiSheet() },
                            onScanQr = onNavigateScanQr
                        )
                    } else {
                        WebViewContainer(
                            tab = activeTab,
                            viewModel = viewModel,
                            edgeGesturesEnabled = settings.edgeSwipeGestures,
                            hapticEnabled = settings.hapticFeedbackEnabled
                        )

                        activeTab.error?.let { err ->
                            PageErrorOverlay(
                                error = err,
                                onGoBack = {
                                    if (err.isSslError) viewModel.cancelSslError(activeTab.id) else viewModel.goBack()
                                },
                                onProceedSsl = { viewModel.proceedSslError(activeTab.id) },
                                onRetry = viewModel::reloadOrStop,
                                onContinueHttp = { viewModel.continueHttpAfterHttpsOnly(err.url) },
                                onSearchAddress = {
                                    val searchUrl = UrlUtils.buildSearchUrl(err.url, viewModel.activeSearchUrlTemplate())
                                    viewModel.loadUrlInTab(activeTab.id, searchUrl)
                                }
                            )
                        }

                        // Floating In-Page Translation Bar
                        if (ui.translationState.active) {
                            InPageTranslationBar(
                                state = ui.translationState,
                                onSwitchProvider = viewModel::switchTranslationProvider,
                                onSwitchMode = viewModel::switchTranslationMode,
                                onContinue = viewModel::translateMoreSegments,
                                onRetry = { viewModel.translateActivePage(ui.translationState.mode, ui.translationState.providerId) },
                                onRestore = viewModel::restoreOriginalPage,
                                modifier = Modifier
                                    .align(if (settings.bottomAddressBar) Alignment.BottomCenter else Alignment.TopCenter)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }

                        // Built-in Password Vault autofill bar (positioned above bottom bar / IME and avoids translation bar)
                        ui.vaultAutofillOffer?.let { offer ->
                            val topAlign = ui.translationState.active && settings.bottomAddressBar
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                tonalElevation = 6.dp,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .align(if (topAlign) Alignment.TopCenter else Alignment.BottomCenter)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VpnKey,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (offer.matchCount > 1) {
                                                "发现 ${offer.matchCount} 个已保存账号"
                                            } else {
                                                "自动填入密码：${offer.username.ifBlank { offer.host }}"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = offer.host,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    if (offer.matchCount > 1) {
                                        Button(
                                            onClick = viewModel::openVaultAutofillPicker,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Text("选择账号", style = MaterialTheme.typography.labelSmall)
                                        }
                                    } else {
                                        Button(
                                            onClick = viewModel::applyVaultAutofill,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Text("填入", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    IconButton(onClick = viewModel::dismissVaultAutofillOffer, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        // Draggable floating Immersive Translate orb (right edge)
                        if (settings.floatingTranslateBall && ui.fullscreenView == null && !ui.forceLandscape) {
                            var ballOffsetY by remember { mutableFloatStateOf(0f) }
                            Surface(
                                shape = CircleShape,
                                color = if (ui.translationState.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                                tonalElevation = 6.dp,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .offset { IntOffset(0, ballOffsetY.toInt()) }
                                    .padding(end = 10.dp)
                                    .size(44.dp)
                                    .pointerInput(Unit) {
                                        detectVerticalDragGestures { _, dragAmount ->
                                            ballOffsetY = (ballOffsetY + dragAmount).coerceIn(-520f, 520f)
                                        }
                                    }
                                    .clickable {
                                        if (ui.translationState.active) {
                                            viewModel.restoreOriginalPage()
                                        } else {
                                            viewModel.translateActivePage()
                                        }
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Translate,
                                        contentDescription = if (ui.translationState.active) "关闭翻译" else "沉浸式翻译",
                                        tint = if (ui.translationState.active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // Floating exit-landscape chip when manual full-screen landscape is active
                        if (ui.forceLandscape && ui.fullscreenView == null) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                                tonalElevation = 4.dp,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .clickable { viewModel.exitForceLandscape() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("退出横屏", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    // Address suggestions overlay
                    if (ui.isAddressEditing && ui.suggestions.isNotEmpty()) {
                        SuggestionsOverlay(
                            suggestions = ui.suggestions,
                            onSelect = { item ->
                                focusManager.clearFocus()
                                when (item.kind) {
                                    SuggestionKind.OPEN_URL -> {
                                        viewModel.setAddressEditing(false)
                                        viewModel.submitAddressInput(item.target, forceUrl = true)
                                    }
                                    SuggestionKind.SEARCH_QUERY -> {
                                        viewModel.setAddressEditing(false)
                                        viewModel.submitAddressInput(item.target, forceSearch = true)
                                    }
                                    SuggestionKind.ASK_AI -> {
                                        viewModel.setAddressEditing(false)
                                        viewModel.openAiSheet(item.target)
                                    }
                                    SuggestionKind.SEARCH_HISTORY -> viewModel.submitAddressInput(item.target, forceSearch = true)
                                    else -> viewModel.loadUrlInTab(activeTab?.id ?: return@SuggestionsOverlay, item.target)
                                }
                            },
                            onFillToInput = { item ->
                                viewModel.fillAddressSuggestion(item.target)
                            },
                            modifier = Modifier.align(
                                if (settings.bottomAddressBar) Alignment.BottomCenter else Alignment.TopCenter
                            )
                        )
                    }

                    // Clipboard URL bar
                    ui.clipboardUrlPrompt?.let { clipUrl ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            tonalElevation = 3.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                                .fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.clipboard_open), style = MaterialTheme.typography.labelMedium)
                                    Text(clipUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = {
                                    viewModel.dismissClipboardPrompt()
                                    activeTab?.let { viewModel.loadUrlInTab(it.id, clipUrl) }
                                }) {
                                    Text("打开")
                                }
                                IconButton(onClick = viewModel::dismissClipboardPrompt) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clipboard_dismiss), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Fullscreen video custom view
    ui.fullscreenView?.let { customView ->
        AndroidView(
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    (customView.parent as? ViewGroup)?.removeView(customView)
                    addView(customView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    if (showMenuSheet) {
        BrowserMenuSheet(
            isHome = activeTab?.isHome ?: true,
            desktopMode = activeTab?.let { t -> siteSettingsMap[UrlUtils.extractHost(t.url)]?.desktopMode ?: t.desktopMode } ?: false,
            forceLandscape = ui.forceLandscape,
            translationActive = ui.translationState.active,
            mediaSnifferEnabled = settings.mediaSnifferEnabled,
            sniffedMediaCount = ui.sniffedMedia.size,
            hasVideo = activeTab?.hasVideo ?: false,
            videoSpeed = activeTab?.videoSpeed ?: 1.0f,
            isBookmarked = ui.isActiveBookmarked,
            onDismiss = { showMenuSheet = false },
            onNewTab = { viewModel.createNewTab() },
            onNewIncognito = { viewModel.createNewTab(incognito = true) },
            onBookmarks = onNavigateBookmarks,
            onHistory = onNavigateHistory,
            onDownloads = onNavigateDownloads,
            onReadingList = onNavigateReadingList,
            onSpaces = onNavigateSpaces,
            onAdBlock = onNavigateAdBlock,
            onUserscripts = onNavigateUserscripts,
            onAiChat = { viewModel.openAiSheet() },
            onReaderMode = viewModel::openReaderMode,
            onFindInPage = { viewModel.openFindInPage(true) },
            onTranslate = {
                if (ui.translationState.active) viewModel.restoreOriginalPage()
                else viewModel.translateActivePage()
            },
            onToggleDesktop = viewModel::toggleDesktopModeForActiveTab,
            onToggleLandscape = viewModel::toggleForceLandscape,
            onOpenMediaSniffer = {
                showMediaSnifferSheet = true
                if (settings.mediaSnifferEnabled) viewModel.rescanMediaInActiveTab()
            },
            onScanQr = onNavigateScanQr,
            onPasswordVault = onNavigatePasswordVault,
            onSaveOffline = viewModel::saveOfflinePage,
            onSaveReadingList = viewModel::saveToReadingList,
            onScreenshot = { showScreenshotChoiceDialog = true },
            onViewSource = viewModel::viewPageSource,
            onPinShortcut = viewModel::pinCurrentPageToHome,
            onShare = { activeTab?.url?.let { viewModel.shareUrl(context, it, activeTab.title) } },
            onVideoSpeed = { showVideoSpeedSheet = true },
            onSiteSettings = { showSiteSettingsSheet = true },
            onSettings = onNavigateSettings
        )
    }

    if (ui.readerState.visible) {
        ReaderModeOverlay(
            state = ui.readerState,
            onClose = viewModel::closeReaderMode,
            onCycleTheme = viewModel::cycleReaderTheme,
            onDecreaseFont = { viewModel.adjustReaderFontSize(-2) },
            onIncreaseFont = { viewModel.adjustReaderFontSize(2) },
            onToggleTts = viewModel::toggleReaderTts,
            onSharePlainText = { cleanText ->
                viewModel.shareUrl(context, cleanText)
            }
        )
    }

    if (ui.aiSheet.visible) {
        AiAssistantSheet(
            state = ui.aiSheet,
            skills = aiSettings.skills,
            onDismiss = viewModel::closeAiSheet,
            onSwitchTab = { speedRead -> viewModel.openAiSheet(speedRead = speedRead) },
            onSendMessage = { q -> viewModel.sendAiMessage(q) },
            onStopStreaming = viewModel::stopAiStreaming,
            onRunSkill = { skill -> viewModel.sendAiMessage(skill.promptTemplate.replace("{{content}}", "当前页面")) }
        )
    }

    ui.pageSourceModalText?.let { src ->
        PageSourceDialog(
            sourceText = src,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("HTML", it))
                viewModel.showBanner("已复制源码")
            },
            onDismiss = viewModel::dismissPageSource
        )
    }

    ui.jsDialog?.let { req ->
        JsAlertDialog(request = req, onDismiss = viewModel::dismissJsDialog)
    }

    ui.pendingPermission?.let { pending ->
        WebPermissionDialog(pending = pending, onDecision = viewModel::resolvePendingPermission)
    }

    ui.vaultAutofillOffer?.takeIf { it.showPicker }?.let { offer ->
        AlertDialog(
            onDismissRequest = viewModel::closeVaultAutofillPicker,
            icon = { Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("选择要填入的账号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "在 ${offer.host} 检测到登录框，请选择以下已保存账号自动填入：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                        items(offer.items, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable { viewModel.applyVaultAutofillById(item.id) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VpnKey,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.username.ifBlank { "(未填用户名)" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.host,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "填入",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.closeVaultAutofillPicker()
                    onNavigatePasswordVault()
                }) { Text("管理密码箱") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::closeVaultAutofillPicker) { Text("取消") }
            }
        )
    }

    ui.pendingSavePassword?.let { save ->
        var editableUser by remember(save.host, save.username, save.plainPassword) { mutableStateOf(save.username) }
        var editablePass by remember(save.host, save.username, save.plainPassword) { mutableStateOf(save.plainPassword) }
        var showPassword by remember(save.host, save.username, save.plainPassword) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = viewModel::dismissSavePassword,
            icon = { Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(if (save.isUpdate) "更新已保存的密码？" else "记住账号密码？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "网站：${save.host}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = editableUser,
                        onValueChange = { editableUser = it },
                        label = { Text("账号 / 邮箱") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editablePass,
                        onValueChange = { editablePass = it },
                        label = { Text("密码") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showPassword) "隐藏密码" else "显示密码"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "将使用 Android Keystore 加密存储在本地密码箱中。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { viewModel.neverSavePasswordForHost(save.host) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text("此网站不再提示保存", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = editablePass.isNotEmpty(),
                    onClick = { viewModel.confirmSavePassword(editableUser, editablePass) }
                ) {
                    Text(if (save.isUpdate) "更新" else "保存")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissSavePassword) { Text("暂不") }
            }
        )
    }

    if (showScreenshotChoiceDialog) {
        AlertDialog(
            onDismissRequest = { showScreenshotChoiceDialog = false },
            title = { Text("选择截图方式") },
            text = { Text("整页长截图会截取完整网页内容（超长页面会自动限制最大高度以防内存溢出）。") },
            confirmButton = {
                Button(onClick = {
                    showScreenshotChoiceDialog = false
                    viewModel.captureScreenshot(longCapture = true)
                }) { Text("整页长截图") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showScreenshotChoiceDialog = false
                    viewModel.captureScreenshot(longCapture = false)
                }) { Text("当前屏幕") }
            }
        )
    }

    ui.pendingExternalApp?.let { pending ->
        var rememberChoice by remember(pending) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { viewModel.resolveExternalAppLaunch(allow = false, rememberSession = false) },
            title = { Text("是否打开外部应用？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "当前网页请求跳转到「${pending.appLabel}」（${pending.scheme}://）。\n你可以留在网页继续播放/浏览，或前往应用打开。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    com.example.ui.components.LabeledCheckbox(
                        label = "本次会话记住对此应用的选择",
                        checked = rememberChoice,
                        onCheckedChange = { rememberChoice = it }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.resolveExternalAppLaunch(allow = false, rememberSession = rememberChoice) }) {
                    Text("留在网页")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveExternalAppLaunch(allow = true, rememberSession = rememberChoice) }) {
                    Text("打开应用")
                }
            }
        )
    }

    ui.longPressTarget?.let { target ->
        LongPressMenuSheet(
            target = target,
            onDismiss = viewModel::dismissLongPress,
            onOpenNewTab = { url -> viewModel.createNewTab(url, incognito = activeTab?.isIncognito ?: false) },
            onOpenIncognito = { url -> viewModel.createNewTab(url, incognito = true) },
            onCopyUrl = { url ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("URL", url))
                viewModel.showBanner("已复制链接")
            },
            onDownload = { url -> viewModel.onDownloadRequested(url, "", "", "") },
            onShareImage = { url -> viewModel.shareUrl(context, url) }
        )
    }

    ui.pendingDownload?.let { pending ->
        DownloadConfirmDialog(
            pending = pending,
            onCopyUrl = { url ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("DownloadURL", url))
                viewModel.dismissPendingDownload()
                viewModel.showBanner("已复制下载链接")
            },
            onConfirm = { name -> viewModel.confirmPendingDownload(name) },
            onDismiss = viewModel::dismissPendingDownload
        )
    }

    ui.pendingWifiDownloadConfirm?.let { (_, fileName) ->
        AlertDialog(
            onDismissRequest = viewModel::dismissWifiDownloadConfirm,
            title = { Text("当前为移动数据网络") },
            text = { Text("您开启了「仅 Wi-Fi 下载提示」，是否仍使用移动数据下载「$fileName」？") },
            confirmButton = {
                Button(onClick = viewModel::confirmWifiDownloadBypass) { Text("继续下载") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissWifiDownloadConfirm) { Text("暂不下载") }
            }
        )
    }

    if (showSiteSecuritySheet && activeTab != null && activeTab.url.isNotBlank()) {
        val host = UrlUtils.extractHost(activeTab.url)
        val currentSite = siteSettingsMap[host] ?: SiteSettings(host = host)
        SiteSecuritySheet(
            url = activeTab.url,
            host = host,
            blockedCount = ui.blockedOnPageCount,
            siteSettings = currentSite,
            globalBlock3p = settings.blockThirdPartyCookies,
            onUpdate = { transform ->
                val updated = transform(currentSite)
                if (updated.desktopMode != currentSite.desktopMode) {
                    viewModel.setDesktopModeForActiveTab(updated.desktopMode)
                }
                scope.launch { viewModel.runtime.siteConfigRepo.updateSiteSettings(host, transform) }
            },
            onReset = {
                viewModel.resetSiteSettingsForActiveTab()
            },
            onOpenFullSettings = { showSiteSettingsSheet = true },
            onOpenDiagnostics = viewModel::openPageDiagnostics,
            onOpenPasswordVault = onNavigatePasswordVault,
            onDismiss = { showSiteSecuritySheet = false }
        )
    }

    if (showSiteSettingsSheet && activeTab != null && activeTab.url.isNotBlank()) {
        val host = UrlUtils.extractHost(activeTab.url)
        val currentSite = siteSettingsMap[host] ?: SiteSettings(host = host)
        SiteSettingsSheet(
            host = host,
            siteSettings = currentSite,
            globalBlock3p = settings.blockThirdPartyCookies,
            globalAutoplay = settings.autoplayAllowed,
            onUpdate = { transform ->
                val updated = transform(currentSite)
                if (updated.desktopMode != currentSite.desktopMode) {
                    viewModel.setDesktopModeForActiveTab(updated.desktopMode)
                }
                scope.launch { viewModel.runtime.siteConfigRepo.updateSiteSettings(host, transform) }
            },
            onReset = {
                viewModel.resetSiteSettingsForActiveTab()
            },
            onOpenDiagnostics = viewModel::openPageDiagnostics,
            onOpenPasswordVault = onNavigatePasswordVault,
            onDismiss = { showSiteSettingsSheet = false }
        )
    }

    if (showVideoSpeedSheet && activeTab != null) {
        VideoSpeedSheet(
            currentSpeed = activeTab.videoSpeed,
            onSelectSpeed = viewModel::setVideoPlaybackSpeed,
            onDismiss = { showVideoSpeedSheet = false }
        )
    }

    if (showMediaSnifferSheet) {
        MediaSnifferSheet(
            enabled = settings.mediaSnifferEnabled,
            items = ui.sniffedMedia,
            onToggleEnabled = viewModel::setMediaSnifferEnabled,
            onRescan = viewModel::rescanMediaInActiveTab,
            onClear = viewModel::clearSniffedMedia,
            onOpen = { url -> viewModel.createNewTab(url, incognito = activeTab?.isIncognito ?: false, select = true) },
            onCopy = { url ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("MediaURL", url))
                viewModel.showBanner("已复制媒体链接")
            },
            onDownload = { url -> viewModel.onDownloadRequested(url, "", "", "") },
            onDismiss = { showMediaSnifferSheet = false }
        )
    }

    if (showAddShortcutDialog) {
        AddShortcutDialog(
            onConfirm = { title, url ->
                scope.launch { viewModel.runtime.shortcutRepo.addShortcut(title, url) }
                showAddShortcutDialog = false
            },
            onDismiss = { showAddShortcutDialog = false }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun BrowserHomeContent(
    activeSpaceName: String,
    isIncognito: Boolean,
    shortcuts: List<ShortcutEntity>,
    aiConfigured: Boolean,
    showOnboarding: Boolean,
    selectedEngineId: String,
    selectedAccent: ThemeAccent,
    bottomAddressBar: Boolean,
    onSelectEngine: (String) -> Unit,
    onSelectAccent: (ThemeAccent) -> Unit,
    onToggleBottomBar: (Boolean) -> Unit,
    onDismissOnboarding: () -> Unit,
    onSearchClick: () -> Unit,
    onShortcutClick: (String) -> Unit,
    onDeleteShortcut: (String) -> Unit,
    onAddShortcutClick: () -> Unit,
    onSpaceClick: () -> Unit,
    onSpeedReadOrAi: () -> Unit,
    onScanQr: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isIncognito) 0.14f else 0.24f),
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssistChip(
                onClick = onSpaceClick,
                leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(stringResource(R.string.home_space_badge, activeSpaceName)) },
                modifier = Modifier.testTag("home_space_chip")
            )
            if (aiConfigured) {
                AssistChip(
                    onClick = onSpeedReadOrAi,
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("AI 助手") }
                )
            }
        }

        if (showOnboarding && !isIncognito) {
            Spacer(Modifier.height(12.dp))
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp).testTag("onboarding_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("欢迎使用思页浏览器", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = onDismissOnboarding) { Text("完成") }
                    }
                    Text("默认搜索引擎", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BuiltInSearchEngines.all.take(4).forEach { eng ->
                            val selected = selectedEngineId == eng.id
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectEngine(eng.id) },
                                leadingIcon = if (selected) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
                                colors = highContrastChipColors(),
                                label = { Text(eng.name, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                    Text("主题与布局", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemeAccent.entries.take(4).forEach { acc ->
                            val selected = selectedAccent == acc
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectAccent(acc) },
                                leadingIcon = if (selected) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
                                colors = highContrastChipColors(),
                                label = { Text(acc.labelZh, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                        FilterChip(
                            selected = bottomAddressBar,
                            onClick = { onToggleBottomBar(!bottomAddressBar) },
                            leadingIcon = if (bottomAddressBar) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
                            colors = highContrastChipColors(),
                            label = { Text(if (bottomAddressBar) "底栏模式" else "顶栏模式", fontWeight = if (bottomAddressBar) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // Jade Brand Mark
        Surface(
            shape = CircleShape,
            color = if (isIncognito) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(68.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isIncognito) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(32.dp))
                } else {
                    Text(
                        text = stringResource(R.string.brand_mark),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (isIncognito) stringResource(R.string.home_incognito_title) else stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (isIncognito) stringResource(R.string.home_incognito_desc) else stringResource(R.string.app_slogan),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(20.dp))

        // Home Search Pill
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .height(52.dp)
                .clickable(onClick = onSearchClick)
                .testTag("home_search_box")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.home_search_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onScanQr) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = "扫一扫",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.home_shortcuts), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onAddShortcutClick) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.home_add_shortcut))
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 76.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth().widthIn(max = 600.dp)
        ) {
            items(shortcuts, key = { it.id }) { sc ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .combinedClickable(
                            onClick = { onShortcutClick(sc.url) },
                            onLongClick = { onDeleteShortcut(sc.id) }
                        )
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = sc.title.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = sc.title,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun WebViewContainer(
    tab: BrowserTab,
    viewModel: BrowserViewModel,
    edgeGesturesEnabled: Boolean,
    hapticEnabled: Boolean
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    var pullProgress by remember(tab.id) { mutableFloatStateOf(0f) }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES
                    }
                }
            },
            update = { host ->
                // Only re-attach/re-configure when tab actually changes; avoids stalling video playback on progress ticks!
                if (host.tag != tab.id || host.childCount == 0) {
                    val targetWebView = viewModel.getOrCreateWebViewForTab(tab, context)
                    targetWebView.onWebViewTouched = {
                        // Only clear Compose focus when the address bar is actually being edited;
                        // clearing unconditionally on every tap steals focus from HTML <input>/<textarea> and IME!
                        if (viewModel.uiState.value.isAddressEditing) {
                            focusManager.clearFocus()
                            viewModel.setAddressEditing(false)
                        }
                    }
                    targetWebView.pullToRefreshListener = { progress, releaseTrigger ->
                        pullProgress = progress
                        if (releaseTrigger) {
                            if (hapticEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.reloadOrStop()
                        }
                    }
                    host.removeAllViews()
                    (targetWebView.parent as? ViewGroup)?.removeView(targetWebView)
                    host.addView(
                        targetWebView,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    )
                    host.tag = tab.id
                    host.requestLayout()
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (pullProgress > 0.15f) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (pullProgress >= 1f) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (12 + (pullProgress.coerceIn(0f, 1.1f) * 28).toInt()).dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (pullProgress >= 1f) "松开立即刷新" else "继续下拉刷新",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        if (edgeGesturesEnabled) {
            // Left 20dp edge swipe -> goBack
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(20.dp)
                    .fillMaxHeight()
                    .pointerInput(tab.id) {
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                            onDragEnd = { if (totalDrag > 60f) viewModel.goBack() }
                        )
                    }
            )
            // Right 20dp edge swipe -> goForward
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(20.dp)
                    .fillMaxHeight()
                    .pointerInput(tab.id) {
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                            onDragEnd = { if (totalDrag < -60f) viewModel.goForward() }
                        )
                    }
            )
        }
    }
}

@Composable
private fun FindInPageBar(
    query: String,
    index: Int,
    total: Int,
    onQueryChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("页内查找...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text("$index/$total", style = MaterialTheme.typography.labelMedium)
            IconButton(onClick = onPrev) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous") }
            IconButton(onClick = onNext) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next") }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close)) }
        }
    }
}

@Composable
private fun SuggestionsOverlay(
    suggestions: List<AddressSuggestion>,
    onSelect: (AddressSuggestion) -> Unit,
    onFillToInput: (AddressSuggestion) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
            items(suggestions) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(item) }
                        .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val icon = when (item.kind) {
                        SuggestionKind.OPEN_URL -> Icons.Default.Public
                        SuggestionKind.SEARCH_QUERY, SuggestionKind.SEARCH_HISTORY -> Icons.Default.Search
                        SuggestionKind.ASK_AI -> Icons.Default.AutoAwesome
                        SuggestionKind.BOOKMARK, SuggestionKind.ARCHIVE_FTS -> Icons.Default.Bookmark
                        SuggestionKind.HISTORY -> Icons.Default.History
                    }
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (item.kind != SuggestionKind.ASK_AI) {
                        IconButton(onClick = { onFillToInput(item) }) {
                            Icon(
                                imageVector = Icons.Default.NorthWest,
                                contentDescription = "填入地址栏",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun highContrastChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    labelColor = MaterialTheme.colorScheme.onSurface
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InPageTranslationBar(
    state: TranslationUiState,
    onSwitchProvider: (String) -> Unit,
    onSwitchMode: (TranslationMode) -> Unit,
    onContinue: () -> Unit,
    onRetry: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showEngines by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
        tonalElevation = 6.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        state.loading && state.totalCount > 0 -> "译 ${state.doneCount}/${state.totalCount}"
                        state.loading -> "翻译中…"
                        state.errorMessage != null -> "失败"
                        else -> "${state.engineLabel} · ${state.doneCount}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showEngines = !showEngines }
                )
                if (state.remainingCount > 0 && !state.loading) {
                    TextButton(onClick = onContinue, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("续译", style = MaterialTheme.typography.labelSmall)
                    }
                }
                FilterChip(
                    selected = state.mode == TranslationMode.BILINGUAL,
                    onClick = { onSwitchMode(TranslationMode.BILINGUAL) },
                    colors = highContrastChipColors(),
                    label = { Text("双语", style = MaterialTheme.typography.labelSmall, fontWeight = if (state.mode == TranslationMode.BILINGUAL) FontWeight.Bold else FontWeight.Normal) }
                )
                FilterChip(
                    selected = state.mode == TranslationMode.REPLACE,
                    onClick = { onSwitchMode(TranslationMode.REPLACE) },
                    colors = highContrastChipColors(),
                    label = { Text("译文", style = MaterialTheme.typography.labelSmall, fontWeight = if (state.mode == TranslationMode.REPLACE) FontWeight.Bold else FontWeight.Normal) }
                )
                IconButton(
                    onClick = onRestore,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "关闭翻译并恢复原文",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (showEngines || state.errorMessage != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "bing" to "微软",
                        "google" to "Google",
                        "mymemory" to "MyMemory",
                        "ai" to "AI"
                    ).forEach { (pid, label) ->
                        val active = state.providerId == pid || (pid == "bing" && state.providerId !in setOf("bing", "google", "mymemory", "ai"))
                        FilterChip(
                            selected = active,
                            onClick = {
                                showEngines = false
                                onSwitchProvider(pid)
                            },
                            leadingIcon = if (active) { { Icon(Icons.Default.Check, null, Modifier.size(14.dp)) } } else null,
                            colors = highContrastChipColors(),
                            label = { Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }
            }
            state.errorMessage?.let { msg ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = onRetry) { Text("重试") }
                }
            }
        }
    }
}

@Composable
private fun PageErrorOverlay(
    error: PageErrorInfo,
    onGoBack: () -> Unit,
    onProceedSsl: () -> Unit,
    onRetry: () -> Unit,
    onContinueHttp: () -> Unit,
    onSearchAddress: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = if (error.isSslError) Icons.Default.GppBad else Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = if (error.isSslError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(
                    when {
                        error.isSslError -> R.string.ssl_error_title
                        error.isHttpsOnlyFallback -> R.string.https_only_title
                        else -> R.string.error_page_title
                    }
                ),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (error.isSslError) {
                    stringResource(R.string.ssl_error_desc, UrlUtils.extractHost(error.url), error.description)
                } else {
                    "${error.url}\n${error.description}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            if (error.isSslError) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(onClick = onGoBack) {
                        Text(stringResource(R.string.ssl_error_go_back))
                    }
                    if (error.canProceedSsl) {
                        OutlinedButton(onClick = onProceedSsl) {
                            Text(stringResource(R.string.ssl_error_proceed))
                        }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onRetry) {
                        Text(stringResource(R.string.error_retry))
                    }
                    if (error.isHttpsOnlyFallback) {
                        OutlinedButton(onClick = onContinueHttp) {
                            Text(stringResource(R.string.https_only_continue_http))
                        }
                    } else {
                        FilledTonalButton(onClick = onSearchAddress) {
                            Text(stringResource(R.string.error_search_instead))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddShortcutDialog(
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_add_shortcut)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("名称") }, singleLine = true)
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("网址") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (url.isNotBlank()) onConfirm(title, url) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
