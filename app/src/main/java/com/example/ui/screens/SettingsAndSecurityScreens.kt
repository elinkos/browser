package com.example.ui.screens

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.common.BuiltInSearchEngines
import com.example.common.ExternalAppLaunchMode
import com.example.common.FullscreenOrientation
import com.example.common.GlobalUserAgentMode
import com.example.common.PermissionState
import com.example.common.SearchEngine
import com.example.common.SitePermissionType
import com.example.common.UserScript
import com.example.ui.BrowserViewModel
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.EmptyState
import com.example.ui.components.LabeledCheckbox
import com.example.ui.components.SectionHeader
import com.example.ui.components.SettingsItem
import com.example.ui.components.SettingsSwitchItem
import com.example.ui.components.TextInputDialog
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.ThemeAccent
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit,
    onOpenUserscripts: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onOpenAdBlock: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenPasswordVault: () -> Unit = {},
    onRequestDefaultBrowser: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val translationSettings by viewModel.translationSettings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchEngineDialog by remember { mutableStateOf(false) }
    var showThemeModeDialog by remember { mutableStateOf(false) }
    var showThemeAccentDialog by remember { mutableStateOf(false) }
    var showTranslationDialog by remember { mutableStateOf(false) }
    var showHomepageDialog by remember { mutableStateOf(false) }
    var showUaDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showVaultDialog by remember { mutableStateOf(false) }
    var showIconStyleDialog by remember { mutableStateOf(false) }
    val savedCredentials by viewModel.savedCredentials.collectAsStateWithLifecycle()
    val settingsUi by viewModel.uiState.collectAsStateWithLifecycle()
    val settingsSnackbar = remember { SnackbarHostState() }

    androidx.compose.runtime.LaunchedEffect(settingsUi.statusBannerMessage) {
        val msg = settingsUi.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            settingsSnackbar.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        }.getOrDefault("1.0")
    }

    val isSearching = searchQuery.isNotBlank()
    fun matchesSearch(vararg keywords: String): Boolean {
        if (!isSearching) return true
        val q = searchQuery.trim()
        return keywords.any { it.contains(q, ignoreCase = true) }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        snackbarHost = { SnackbarHost(settingsSnackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索设置项（如：HTTPS、深色、缩放、引擎）") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("settings_search_input")
            )

            if (!isSearching) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(stringResource(R.string.settings_tab_general)) })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text(stringResource(R.string.settings_tab_privacy)) })
                    Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text(stringResource(R.string.settings_tab_about)) })
                }
            }

            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                if (isSearching || selectedTab == 0) {
                    if (!isSearching) SectionHeader("浏览与搜索")
                    if (matchesSearch("搜索引擎", "search", "bing", "google", "baidu")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_search_engine),
                            trailingText = settings.activeSearchEngine.name,
                            leadingIcon = Icons.Default.Search,
                            onClick = { showSearchEngineDialog = true }
                        )
                    }
                    if (matchesSearch("网页翻译", "translation", "translate")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_translation_service),
                            trailingText = translationSettings.activeProvider.name,
                            leadingIcon = Icons.Default.Translate,
                            onClick = { showTranslationDialog = true }
                        )
                    }
                    if (matchesSearch("自定义主页", "homepage")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_custom_homepage),
                            trailingText = settings.customHomepage.ifBlank { "内置主页" },
                            leadingIcon = Icons.Default.Public,
                            onClick = { showHomepageDialog = true }
                        )
                    }
                    if (!isSearching) {
                        SettingsItem(
                            title = "密码箱（内置 + 外部自动填充）",
                            subtitle = if (settings.passwordVaultEnabled) "内置已开启 · 已保存 ${savedCredentials.size} 条" else "管理账号密码或接入 Bitwarden / 系统自动填充",
                            trailingText = "${savedCredentials.size} 条",
                            leadingIcon = Icons.Default.VpnKey,
                            onClick = onOpenPasswordVault
                        )
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && matchesSearch("默认浏览器", "default browser")) {
                        val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
                        val isHeld = rm?.isRoleHeld(RoleManager.ROLE_BROWSER) == true
                        SettingsItem(
                            title = stringResource(R.string.settings_default_browser),
                            trailingText = if (isHeld) "已设为默认" else "去设置",
                            leadingIcon = Icons.Default.Language,
                            onClick = onRequestDefaultBrowser
                        )
                    }

                    if (!isSearching) {
                        HorizontalDivider()
                        SectionHeader("外观与交互")
                    }
                    if (matchesSearch("外观模式", "主题模式", "深色", "浅色", "theme", "dark")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_theme_mode),
                            trailingText = when (settings.themeMode) {
                                ThemeMode.SYSTEM -> "跟随系统"
                                ThemeMode.LIGHT -> "浅色"
                                ThemeMode.DARK -> "深色"
                            },
                            leadingIcon = Icons.Default.Palette,
                            onClick = { showThemeModeDialog = true }
                        )
                    }
                    if (matchesSearch("主题强调色", "强调色", "accent", "颜色")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_theme_accent),
                            trailingText = settings.themeAccent.labelZh,
                            leadingIcon = Icons.Default.Palette,
                            onClick = { showThemeAccentDialog = true },
                            testTag = "settings_theme_accent"
                        )
                    }
                    if (matchesSearch("图标", "icon", "风格", "样式")) {
                        val styleLabel = when (settings.appIconStyle) {
                            "blue" -> "午夜海蓝"
                            "ink" -> "素墨黑白"
                            else -> "极简翡翠"
                        }
                        SettingsItem(
                            title = "应用图标风格",
                            subtitle = "切换后桌面图标会在几秒内刷新",
                            trailingText = styleLabel,
                            leadingIcon = Icons.Default.Palette,
                            onClick = { showIconStyleDialog = true }
                        )
                    }
                    if (matchesSearch("地址栏置底", "底栏", "bottom")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_bottom_address_bar),
                            checked = settings.bottomAddressBar,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(bottomAddressBar = c) } } }
                        )
                    }
                    if (matchesSearch("强制深色网页", "夜间", "dark web")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_force_dark),
                            checked = settings.forceDarkWeb,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(forceDarkWeb = c) } } }
                        )
                    }
                    if (matchesSearch("边缘滑动", "手势", "后退", "前进", "gesture")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_edge_gestures),
                            subtitle = "屏幕左右边缘 20dp 滑动后退/前进",
                            checked = settings.edgeSwipeGestures,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(edgeSwipeGestures = c) } } }
                        )
                    }
                    if (matchesSearch("页面缩放", "字体大小", "zoom")) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text("${stringResource(R.string.settings_page_zoom)}：${settings.pageZoomPercent}%", style = MaterialTheme.typography.bodyLarge)
                            Slider(
                                value = settings.pageZoomPercent.toFloat(),
                                onValueChange = { v ->
                                    val snapped = ((v / 5).toInt() * 5).coerceIn(50, 200)
                                    scope.launch { viewModel.runtime.settingsRepo.update { it.copy(pageZoomPercent = snapped) } }
                                },
                                valueRange = 50f..200f
                            )
                        }
                    }

                    if (!isSearching) {
                        HorizontalDivider()
                        SectionHeader("媒体与高级")
                    }
                    if (matchesSearch("视频自动播放", "autoplay")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_autoplay),
                            checked = settings.autoplayAllowed,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(autoplayAllowed = c) } } }
                        )
                    }
                    if (matchesSearch("全屏视频方向", "横屏", "竖屏", "orientation")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_fullscreen_orientation),
                            trailingText = when (settings.fullscreenOrientation) {
                                FullscreenOrientation.SYSTEM -> "跟随系统"
                                FullscreenOrientation.LANDSCAPE -> "横屏"
                                FullscreenOrientation.PORTRAIT -> "竖屏"
                            },
                            onClick = {
                                val next = FullscreenOrientation.entries[(settings.fullscreenOrientation.ordinal + 1) % FullscreenOrientation.entries.size]
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(fullscreenOrientation = next) } }
                            }
                        )
                    }
                    if (matchesSearch("外部应用", "拉起", "跳转", "app", "intent", "scheme")) {
                        SettingsItem(
                            title = "网页跳转外部应用",
                            subtitle = "点击切换：每次询问 / 始终允许 / 始终拦截",
                            trailingText = settings.externalAppLaunchMode.labelZh,
                            onClick = {
                                val next = ExternalAppLaunchMode.entries[(settings.externalAppLaunchMode.ordinal + 1) % ExternalAppLaunchMode.entries.size]
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(externalAppLaunchMode = next) } }
                            }
                        )
                    }
                    if (matchesSearch("资源嗅探", "媒体嗅探", "视频嗅探", "m3u8", "mp4", "sniffer")) {
                        SettingsSwitchItem(
                            title = "媒体资源嗅探",
                            subtitle = "默认关闭以节省性能；开启后可探测网页中的视频/音频链接",
                            checked = settings.mediaSnifferEnabled,
                            onCheckedChange = { c -> viewModel.setMediaSnifferEnabled(c) }
                        )
                    }
                    if (matchesSearch("书签", "归档", "全文搜索")) {
                        SettingsSwitchItem(
                            title = "添加书签时归档正文",
                            subtitle = "开启后可搜索书签内文，但会增加收藏耗时与本地空间占用",
                            checked = settings.archiveBookmarkBody,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(archiveBookmarkBody = c) } } }
                        )
                    }
                    if (matchesSearch("翻译", "悬浮球", "沉浸式", "translate")) {
                        SettingsSwitchItem(
                            title = "悬浮翻译球",
                            subtitle = "在网页右侧边缘显示可拖动的快捷翻译按钮（点击即译 / 再点恢复）",
                            checked = settings.floatingTranslateBall,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(floatingTranslateBall = c) } } }
                        )
                    }
                    if (matchesSearch("下载", "线程", "并发", "wifi")) {
                        SettingsItem(
                            title = "默认下载线程数",
                            subtitle = "线程越多大文件越快，但过高可能触发服务器限流或耗电增加（点击切换 1/2/4/8）",
                            trailingText = "${settings.downloadThreadCount} 线程",
                            onClick = {
                                val options = listOf(1, 2, 4, 8)
                                val next = options[(options.indexOf(settings.downloadThreadCount) + 1) % options.size]
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(downloadThreadCount = next) } }
                            }
                        )
                        SettingsSwitchItem(
                            title = "仅 Wi-Fi 下载提示",
                            subtitle = "开启后可避免在移动数据下误下大文件耗费流量",
                            checked = settings.downloadWifiOnly,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(downloadWifiOnly = c) } } }
                        )
                    }
                    if (matchesSearch("User-Agent", "UA", "桌面版")) {
                        SettingsItem(
                            title = "全局 User-Agent",
                            trailingText = when (settings.globalUserAgentMode) {
                                GlobalUserAgentMode.DEFAULT -> "默认移动版"
                                GlobalUserAgentMode.DESKTOP -> "桌面版"
                                GlobalUserAgentMode.CUSTOM -> "自定义"
                            },
                            onClick = { showUaDialog = true }
                        )
                    }
                    if (matchesSearch("低内存模式", "性能", "图片", "memory")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_low_memory),
                            subtitle = "限制存活标签为 1 个且默认不加载图片",
                            checked = settings.lowMemoryMode,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(lowMemoryMode = c) } } }
                        )
                    }

                    if (!isSearching) {
                        HorizontalDivider()
                        SectionHeader("扩展与服务")
                    }
                    if (matchesSearch("用户脚本", "userscript", "油猴")) {
                        SettingsItem(title = stringResource(R.string.settings_userscripts), leadingIcon = Icons.Default.Extension, onClick = onOpenUserscripts)
                    }
                    if (matchesSearch("AI 助手", "大模型", "模型", "api")) {
                        SettingsItem(title = stringResource(R.string.settings_ai), leadingIcon = Icons.Default.AutoAwesome, onClick = onOpenAiSettings)
                    }
                    if (matchesSearch("云端与自建同步", "WebDAV", "同步", "sync")) {
                        SettingsItem(title = stringResource(R.string.settings_sync), leadingIcon = Icons.Default.CloudSync, onClick = onOpenSync)
                    }
                }

                if (isSearching || selectedTab == 1) {
                    if (!isSearching) SectionHeader("拦截与安全")
                    if (matchesSearch("广告与内容过滤", "ABP", "广告拦截", "adblock")) {
                        SettingsItem(title = stringResource(R.string.settings_adblock), leadingIcon = Icons.Default.Shield, onClick = onOpenAdBlock)
                    }
                    if (matchesSearch("密码", "保险箱", "保存密码", "自动填充", "bitwarden", "vault")) {
                        SettingsItem(
                            title = "密码箱（内置 + 外部自动填充）",
                            subtitle = if (settings.passwordVaultEnabled) "内置已开启 · 已保存 ${savedCredentials.size} 条" else "点此管理内置密码箱或接入 Bitwarden / 系统自动填充",
                            trailingText = "${savedCredentials.size} 条",
                            leadingIcon = Icons.Default.VpnKey,
                            onClick = onOpenPasswordVault
                        )
                    }
                    if (matchesSearch("站点权限", "相机", "定位", "麦克风", "permission")) {
                        SettingsItem(title = stringResource(R.string.settings_permissions), leadingIcon = Icons.Default.Security, onClick = onOpenPermissions)
                    }
                    if (matchesSearch("仅 HTTPS", "https", "安全连接")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_https_only),
                            subtitle = "自动将 HTTP 请求升级为 HTTPS",
                            checked = settings.httpsOnly,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(httpsOnly = c) } } }
                        )
                    }
                    if (matchesSearch("安全浏览保护", "钓鱼", "恶意", "safe browsing")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_safe_browsing),
                            checked = settings.safeBrowsingEnabled,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(safeBrowsingEnabled = c) } } }
                        )
                    }
                    if (matchesSearch("拦截第三方 Cookie", "cookie")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_block_third_party_cookies),
                            checked = settings.blockThirdPartyCookies,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(blockThirdPartyCookies = c) } } }
                        )
                    }
                    if (matchesSearch("纯净链接分享", "utm", "追踪参数")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_strip_tracking),
                            subtitle = "分享网址时自动移除 utm_*、fbclid 等追踪参数",
                            checked = settings.stripTrackingParamsOnShare,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(stripTrackingParamsOnShare = c) } } }
                        )
                    }
                    if (matchesSearch("关闭无痕时清理 Cookie", "无痕", "incognito")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_clear_cookies_incognito),
                            checked = settings.clearCookiesOnIncognitoExit,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(clearCookiesOnIncognitoExit = c) } } }
                        )
                    }
                    if (matchesSearch("退出时清除缓存", "缓存", "cache")) {
                        SettingsSwitchItem(
                            title = stringResource(R.string.settings_clear_cache_exit),
                            checked = settings.clearCacheOnExit,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.settingsRepo.update { it.copy(clearCacheOnExit = c) } } }
                        )
                    }
                    if (matchesSearch("清除浏览数据", "清理", "历史", "clear")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_clear_data),
                            leadingIcon = Icons.Default.DeleteSweep,
                            onClick = { showClearDataDialog = true }
                        )
                    }
                }

                if (isSearching || selectedTab == 2) {
                    if (!isSearching) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(64.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(stringResource(R.string.brand_mark), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineMedium)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.app_slogan), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text("v$versionName · GPL-3.0-only", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        HorizontalDivider()
                    }
                    if (matchesSearch("官方网站", "csci", "website")) {
                        SettingsItem(
                            title = "官方网站",
                            subtitle = stringResource(R.string.app_website),
                            leadingIcon = Icons.Default.Public,
                            onClick = {
                                viewModel.createNewTab("https://browser.csci.cc")
                                onBack()
                            }
                        )
                    }
                    if (matchesSearch("导出崩溃日志", "崩溃", "crash", "日志")) {
                        SettingsItem(
                            title = stringResource(R.string.settings_export_crash_logs),
                            subtitle = "导出前自动脱敏 URL 参数、Cookie 与凭据",
                            leadingIcon = Icons.Default.BugReport,
                            onClick = {
                                val payload = viewModel.runtime.crashLogManager.buildExportPayload()
                                if (payload.isBlank()) {
                                    viewModel.showBanner("暂无本地崩溃日志")
                                } else {
                                    runCatching {
                                        val safePayload = payload.take(80_000)
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, safePayload)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "导出崩溃日志").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }.onFailure {
                                        viewModel.showBanner("无法唤起分享菜单：${it.message ?: "请重试"}")
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSearchEngineDialog) {
        val engines = BuiltInSearchEngines.all + settings.customSearchEngines
        var showAddEngine by remember { mutableStateOf(false) }
        var engineName by remember { mutableStateOf("") }
        var engineTemplate by remember { mutableStateOf("https://www.example.com/search?q={searchTerms}") }

        AlertDialog(
            onDismissRequest = { showSearchEngineDialog = false },
            title = { Text(stringResource(R.string.settings_search_engine)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    engines.forEach { eng ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(searchEngineId = eng.id) } }
                                showSearchEngineDialog = false
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.searchEngineId == eng.id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(eng.name, modifier = Modifier.weight(1f))
                            if (!eng.builtIn) {
                                IconButton(onClick = {
                                    scope.launch {
                                        viewModel.runtime.settingsRepo.update { cur ->
                                            val remaining = cur.customSearchEngines.filterNot { it.id == eng.id }
                                            val nextId = if (cur.searchEngineId == eng.id) "bing" else cur.searchEngineId
                                            cur.copy(customSearchEngines = remaining, searchEngineId = nextId)
                                        }
                                    }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    if (!showAddEngine) {
                        TextButton(onClick = { showAddEngine = true }) {
                            Text("+ 添加自定义搜索引擎")
                        }
                    } else {
                        OutlinedTextField(
                            value = engineName,
                            onValueChange = { engineName = it },
                            label = { Text("名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = engineTemplate,
                            onValueChange = { engineTemplate = it },
                            label = { Text("搜索模板（含 {searchTerms}）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            val cleanName = engineName.trim()
                            val cleanUrl = engineTemplate.trim()
                            val validScheme = cleanUrl.startsWith("https://", true) || cleanUrl.startsWith("http://", true)
                            if (cleanName.isNotEmpty() && validScheme && cleanUrl.contains("{searchTerms}")) {
                                val newId = "custom_${System.currentTimeMillis()}"
                                scope.launch {
                                    viewModel.runtime.settingsRepo.update { cur ->
                                        cur.copy(
                                            customSearchEngines = cur.customSearchEngines + SearchEngine(
                                                id = newId,
                                                name = cleanName,
                                                searchUrlTemplate = cleanUrl,
                                                builtIn = false
                                            ),
                                            searchEngineId = newId
                                        )
                                    }
                                }
                                showSearchEngineDialog = false
                            } else {
                                viewModel.showBanner("请输入名称与包含 {searchTerms} 的 http(s) 链接")
                            }
                        }) {
                            Text("保存并启用")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSearchEngineDialog = false }) { Text(stringResource(R.string.action_close)) } }
        )
    }

    if (showThemeModeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeModeDialog = false },
            title = { Text(stringResource(R.string.settings_theme_mode)) },
            text = {
                Column {
                    listOf(ThemeMode.SYSTEM to "跟随系统", ThemeMode.LIGHT to "浅色模式", ThemeMode.DARK to "深色模式").forEach { (mode, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(themeMode = mode) } }
                                showThemeModeDialog = false
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.themeMode == mode, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeModeDialog = false }) { Text(stringResource(R.string.action_close)) } }
        )
    }

    if (showThemeAccentDialog) {
        AlertDialog(
            onDismissRequest = { showThemeAccentDialog = false },
            title = { Text(stringResource(R.string.settings_theme_accent)) },
            text = {
                Column {
                    ThemeAccent.entries.forEach { acc ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(themeAccent = acc) } }
                                showThemeAccentDialog = false
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.themeAccent == acc, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(acc.lightPrimary, CircleShape)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(acc.labelZh)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeAccentDialog = false }) { Text(stringResource(R.string.action_close)) } }
        )
    }

    if (showTranslationDialog) {
        var showCustomInput by remember { mutableStateOf(false) }
        var customName by remember { mutableStateOf("") }
        var customPageUrl by remember { mutableStateOf("https://example.com/?to={lang}&u={url}") }
        var customTextUrl by remember { mutableStateOf("https://example.com/?to={lang}&text={text}") }

        AlertDialog(
            onDismissRequest = { showTranslationDialog = false },
            title = { Text(stringResource(R.string.settings_translation_service)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    translationSettings.allProviders.forEach { p ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { viewModel.runtime.translationRepo.selectProvider(p.id) }
                                showTranslationDialog = false
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = translationSettings.selectedProviderId == p.id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(p.name, modifier = Modifier.weight(1f))
                            if (!p.builtIn) {
                                IconButton(onClick = { scope.launch { viewModel.runtime.translationRepo.deleteCustomProvider(p.id) } }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    if (!showCustomInput) {
                        TextButton(onClick = { showCustomInput = true }) {
                            Text("+ 添加自定义 HTTPS 翻译模板")
                        }
                    } else {
                        OutlinedTextField(value = customName, onValueChange = { customName = it }, label = { Text("服务名称") }, singleLine = true)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = customPageUrl, onValueChange = { customPageUrl = it }, label = { Text("整页模板 ({url}, {lang})") }, singleLine = true)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = customTextUrl, onValueChange = { customTextUrl = it }, label = { Text("文本模板 ({text}, {lang})") }, singleLine = true)
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = {
                            scope.launch {
                                val ok = viewModel.runtime.translationRepo.upsertCustomProvider(customName, customPageUrl, customTextUrl)
                                if (ok) showTranslationDialog = false else viewModel.showBanner("模板必须为 https:// 且包含占位符")
                            }
                        }) { Text("保存自定义服务") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTranslationDialog = false }) { Text(stringResource(R.string.action_close)) } }
        )
    }

    if (showHomepageDialog) {
        TextInputDialog(
            title = stringResource(R.string.settings_custom_homepage),
            label = "留空则使用内置思页主页",
            initialValue = settings.customHomepage,
            onConfirm = { url ->
                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(customHomepage = url.trim()) } }
                showHomepageDialog = false
            },
            onDismiss = { showHomepageDialog = false }
        )
    }

    if (showUaDialog) {
        var customUa by remember { mutableStateOf(settings.customUserAgent) }
        AlertDialog(
            onDismissRequest = { showUaDialog = false },
            title = { Text("全局 User-Agent") },
            text = {
                Column {
                    listOf(
                        GlobalUserAgentMode.DEFAULT to "默认移动版",
                        GlobalUserAgentMode.DESKTOP to "桌面版",
                        GlobalUserAgentMode.CUSTOM to "自定义"
                    ).forEach { (mode, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { viewModel.runtime.settingsRepo.update { it.copy(globalUserAgentMode = mode) } }
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.globalUserAgentMode == mode, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                    if (settings.globalUserAgentMode == GlobalUserAgentMode.CUSTOM) {
                        OutlinedTextField(value = customUa, onValueChange = { customUa = it }, label = { Text("User-Agent") })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { viewModel.runtime.settingsRepo.update { it.copy(customUserAgent = customUa.trim()) } }
                    showUaDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            }
        )
    }

    if (showIconStyleDialog) {
        val iconOptions = listOf(
            "jade" to "极简翡翠（经典流光漩涡）",
            "blue" to "午夜海蓝（同款深蓝换色）",
            "ink" to "素墨黑白（同款曜石银换色）"
        )
        AlertDialog(
            onDismissRequest = { showIconStyleDialog = false },
            title = { Text("选择应用图标风格") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    iconOptions.forEach { (id, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        viewModel.runtime.settingsRepo.update { it.copy(appIconStyle = id) }
                                    }
                                    applyLauncherIconStyle(context, id)
                                    showIconStyleDialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = settings.appIconStyle == id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "提示：切换图标时部分手机桌面会短暂闪烁或刷新应用入口。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showIconStyleDialog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (showVaultDialog) {
        var showAddVault by remember { mutableStateOf(false) }
        var newHost by remember { mutableStateOf("") }
        var newUser by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }
        var revealedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

        AlertDialog(
            onDismissRequest = { showVaultDialog = false },
            title = { Text("已保存密码 (${savedCredentials.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showAddVault) {
                        OutlinedTextField(
                            value = newHost,
                            onValueChange = { newHost = it },
                            label = { Text("域名（如 github.com）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newUser,
                            onValueChange = { newUser = it },
                            label = { Text("账号 / 邮箱") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newPass,
                            onValueChange = { newPass = it },
                            label = { Text("密码") },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val h = com.example.common.UrlUtils.extractHost(newHost.trim()).ifBlank { newHost.trim() }
                                if (h.isNotBlank() && newPass.isNotEmpty()) {
                                    scope.launch {
                                        viewModel.runtime.passwordVaultRepo.saveCredential(h, newUser.trim(), newPass)
                                        viewModel.showBanner("已添加 $h 的账号密码")
                                    }
                                    newHost = ""; newUser = ""; newPass = ""; showAddVault = false
                                }
                            }) { Text("保存") }
                            TextButton(onClick = { showAddVault = false }) { Text("取消") }
                        }
                        HorizontalDivider()
                    } else {
                        TextButton(onClick = { showAddVault = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("手动添加账号密码")
                        }
                    }

                    if (savedCredentials.isEmpty()) {
                        Text("暂无保存的账号密码。开启「内置本地密码保险箱」后登录网页即可提示保存，或点击上方手动添加。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                            items(savedCredentials, key = { it.id }) { cred ->
                                val revealed = cred.id in revealedIds
                                val plain = remember(cred.id, cred.encryptedPassword) { cred.decryptedPassword() }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(cred.host, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            text = cred.username.ifBlank { "(无用户名)" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (revealed) {
                                            Text(
                                                text = if (plain.isEmpty()) "⚠ 解密失败（请删除重存）" else plain,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = MonoFontFamily,
                                                color = if (plain.isEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    IconButton(onClick = {
                                        revealedIds = if (revealed) revealedIds - cred.id else revealedIds + cred.id
                                    }) {
                                        Icon(
                                            imageVector = if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (revealed) "隐藏密码" else "显示密码",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    TextButton(onClick = {
                                        if (plain.isEmpty()) {
                                            viewModel.showBanner("该条密码无法解密，请删除后重新保存")
                                        } else {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Password", plain))
                                            viewModel.showBanner("已复制 ${cred.host} 的密码")
                                        }
                                    }) { Text("复制") }
                                    IconButton(onClick = {
                                        scope.launch { viewModel.runtime.passwordVaultRepo.deleteCredential(cred.id) }
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "删除", modifier = Modifier.size(18.dp))
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVaultDialog = false }) { Text(stringResource(R.string.action_close)) }
            },
            dismissButton = if (savedCredentials.isNotEmpty()) {
                {
                    TextButton(onClick = {
                        scope.launch { viewModel.runtime.passwordVaultRepo.clearAll() }
                    }) { Text("清空全部", color = MaterialTheme.colorScheme.error) }
                }
            } else null
        )
    }

    if (showClearDataDialog) {
        var cHist by remember { mutableStateOf(true) }
        var cCache by remember { mutableStateOf(true) }
        var cCookie by remember { mutableStateOf(false) }
        var cPerm by remember { mutableStateOf(false) }
        var cArch by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            title = { Text(stringResource(R.string.settings_clear_data)) },
            text = {
                Column {
                    LabeledCheckbox("浏览历史记录", cHist) { cHist = it }
                    LabeledCheckbox("网页缓存", cCache) { cCache = it }
                    LabeledCheckbox("Cookies 与站点登录状态", cCookie) { cCookie = it }
                    LabeledCheckbox("站点权限决策", cPerm) { cPerm = it }
                    LabeledCheckbox("书签全文归档索引", cArch) { cArch = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearBrowsingData(cHist, cCache, cCookie, cPerm, cArch)
                    showClearDataDialog = false
                }) { Text("立即清理", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showClearDataDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdBlockScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val adSettings by viewModel.adBlockSettings.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showConsentDialog by remember { mutableStateOf(false) }
    var showAddSubDialog by remember { mutableStateOf(false) }
    var customRulesText by remember(adSettings.customRules) { mutableStateOf(adSettings.customRules) }
    var exceptionHostInput by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_adblock)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            val (updated, rules) = viewModel.runtime.adBlockEngine.updateSubscriptions(adSettings, force = true)
                            viewModel.showBanner("已更新 $updated 个订阅源，共编译 $rules 条规则")
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Update rules")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                SettingsSwitchItem(
                    title = "启用网页内容过滤 (ABP)",
                    subtitle = "累计已拦截 ${adSettings.totalBlocked} 次广告与跟踪请求",
                    checked = adSettings.masterEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !adSettings.consentAccepted) {
                            showConsentDialog = true
                        } else {
                            scope.launch { viewModel.runtime.adBlockRepo.update { it.copy(masterEnabled = enable) } }
                        }
                    }
                )
                SettingsSwitchItem(
                    title = "自动检查订阅更新",
                    checked = adSettings.autoUpdateEnabled,
                    onCheckedChange = { c -> scope.launch { viewModel.runtime.adBlockRepo.update { it.copy(autoUpdateEnabled = c) } } }
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("规则订阅源", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { showAddSubDialog = true }) { Text("+ 自定义 HTTPS 订阅") }
                }
            }

            items(adSettings.subscriptions, key = { it.id }) { sub ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sub.name, style = MaterialTheme.typography.bodyLarge)
                        Text("${sub.ruleCount} 条规则 · ${sub.url}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Switch(
                        checked = sub.enabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                val nextSubs = adSettings.subscriptions.map { if (it.id == sub.id) it.copy(enabled = enabled) else it }
                                val updated = adSettings.copy(subscriptions = nextSubs)
                                viewModel.runtime.adBlockRepo.update { updated }
                                if (enabled && adSettings.consentAccepted) {
                                    viewModel.runtime.adBlockEngine.updateSubscriptions(updated, force = false)
                                }
                            }
                        }
                    )
                }
            }

            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text("自定义过滤规则", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = customRulesText,
                        onValueChange = { customRulesText = it },
                        placeholder = { Text("例如：||ads.example.com^\nexample.com##.banner") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = {
                        scope.launch { viewModel.runtime.adBlockRepo.update { it.copy(customRules = customRulesText) } }
                        viewModel.showBanner("自定义规则已保存")
                    }) { Text("应用规则") }

                    Spacer(Modifier.height(14.dp))
                    Text("站点白名单（支持子域）", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                        OutlinedTextField(
                            value = exceptionHostInput,
                            onValueChange = { exceptionHostInput = it },
                            placeholder = { Text("example.com") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = {
                            val h = exceptionHostInput.trim().lowercase()
                            if (h.isNotBlank()) {
                                scope.launch { viewModel.runtime.adBlockRepo.update { it.copy(exceptionHosts = (it.exceptionHosts + h).distinct()) } }
                                exceptionHostInput = ""
                            }
                        }) { Text("添加") }
                    }
                    adSettings.exceptionHosts.forEach { host ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(host, style = MaterialTheme.typography.bodyMedium)
                            IconButton(onClick = {
                                scope.launch { viewModel.runtime.adBlockRepo.update { it.copy(exceptionHosts = it.exceptionHosts - host) } }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConsentDialog) {
        ConfirmDialog(
            title = "启用第三方过滤规则确认",
            message = "开启后将从第三方公开列表下载过滤规则并本地执行请求拦截，部分网页布局可能受到影响。是否继续？",
            onConfirm = {
                scope.launch {
                    viewModel.runtime.adBlockRepo.update { it.copy(masterEnabled = true, consentAccepted = true) }
                }
                showConsentDialog = false
            },
            onDismiss = { showConsentDialog = false }
        )
    }

    if (showAddSubDialog) {
        var subName by remember { mutableStateOf("") }
        var subUrl by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { showAddSubDialog = false },
            title = { Text("添加自定义过滤订阅") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = subName, onValueChange = { subName = it }, label = { Text("名称") }, singleLine = true)
                    OutlinedTextField(value = subUrl, onValueChange = { subUrl = it }, label = { Text("HTTPS 规则地址 (支持 GitHub blob)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val ok = viewModel.runtime.adBlockRepo.addCustomSubscription(subName, subUrl)
                        if (!ok) viewModel.showBanner("仅支持 HTTPS 地址且最多 12 个自定义订阅")
                    }
                    showAddSubDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showAddSubDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserscriptsScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val spacesState by viewModel.spacesState.collectAsStateWithLifecycle()
    val allScripts by viewModel.userscripts.collectAsStateWithLifecycle()
    val spaceScripts = remember(allScripts, spacesState.activeSpaceId) {
        allScripts.filter { it.spaceId == spacesState.activeSpaceId }
    }
    val scope = rememberCoroutineScope()
    var editingScript by remember { mutableStateOf<UserScript?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${stringResource(R.string.menu_userscripts)} · ${spacesState.activeSpace?.name ?: "默认"}") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editingScript = null; showEditor = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add script")
            }
        }
    ) { padding ->
        if (spaceScripts.isEmpty()) {
            EmptyState(Icons.Default.Extension, "当前空间暂无用户脚本", "支持 Chrome 匹配模式与 document-start / document-end 注入", modifier = Modifier.padding(padding))
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(12.dp)) {
                items(spaceScripts, key = { it.id }) { script ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingScript = script; showEditor = true }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(script.name, style = MaterialTheme.typography.titleSmall)
                            Text("${script.matchPattern} · ${script.runAt.name}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = script.enabled,
                            onCheckedChange = { c -> scope.launch { viewModel.runtime.userscriptRepo.toggleScript(script.id, c) } }
                        )
                        IconButton(onClick = { scope.launch { viewModel.runtime.userscriptRepo.deleteScript(script.id) } }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        var name by remember(editingScript) { mutableStateOf(editingScript?.name.orEmpty()) }
        var match by remember(editingScript) { mutableStateOf(editingScript?.matchPattern ?: "*://*/*") }
        var runAt by remember(editingScript) { mutableStateOf(editingScript?.runAt ?: UserScript.RunAt.DOCUMENT_END) }
        var code by remember(editingScript) { mutableStateOf(editingScript?.code ?: "// console.log('CSCI Userscript');") }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (editingScript == null) "新建用户脚本" else "编辑用户脚本") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("脚本名称") }, singleLine = true)
                    OutlinedTextField(value = match, onValueChange = { match = it }, label = { Text("匹配规则 (*://*/*)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = runAt == UserScript.RunAt.DOCUMENT_END, onClick = { runAt = UserScript.RunAt.DOCUMENT_END }, label = { Text("document-end") })
                        FilterChip(selected = runAt == UserScript.RunAt.DOCUMENT_START, onClick = { runAt = UserScript.RunAt.DOCUMENT_START }, label = { Text("document-start") })
                    }
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("JavaScript 代码") },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        minLines = 4,
                        maxLines = 8
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        viewModel.runtime.userscriptRepo.upsertScript(spacesState.activeSpaceId, name, match, runAt, code, editingScript?.id)
                    }
                    showEditor = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showEditor = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PermissionsScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val permissions by viewModel.sitePermissions.collectAsStateWithLifecycle()
    val spacesState by viewModel.spacesState.collectAsStateWithLifecycle()
    val spacePerms = remember(permissions, spacesState.activeSpaceId) {
        permissions.filter { it.spaceId == spacesState.activeSpaceId }
    }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_permissions)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        }
    ) { padding ->
        if (spacePerms.isEmpty()) {
            EmptyState(Icons.Default.Security, "当前空间暂无已记录的站点权限", "网站请求定位、相机、麦克风或通知时可选择记住决策", modifier = Modifier.padding(padding))
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(spacePerms, key = { "${it.spaceId}_${it.host}" }) { entry ->
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(entry.host, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    SitePermissionType.LOCATION to entry.location,
                                    SitePermissionType.CAMERA to entry.camera,
                                    SitePermissionType.MICROPHONE to entry.microphone,
                                    SitePermissionType.NOTIFICATIONS to entry.notifications
                                ).forEach { (type, state) ->
                                    FilterChip(
                                        selected = state == PermissionState.ALLOW,
                                        onClick = {
                                            val next = PermissionState.entries[(state.ordinal + 1) % PermissionState.entries.size]
                                            scope.launch {
                                                viewModel.runtime.siteConfigRepo.setPermission(entry.spaceId, entry.host, type, next)
                                            }
                                        },
                                        label = {
                                            val sText = when (state) {
                                                PermissionState.ASK -> "询问"
                                                PermissionState.ALLOW -> "允许"
                                                PermissionState.DENY -> "拒绝"
                                            }
                                            Text("${type.labelZh}: $sText")
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
private fun applyLauncherIconStyle(context: Context, styleId: String) {
    runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        val mainComp = android.content.ComponentName(pkg, "com.example.MainActivity")
        val blueComp = android.content.ComponentName(pkg, "com.example.IconAliasBlue")
        val inkComp = android.content.ComponentName(pkg, "com.example.IconAliasInk")

        val stateOn = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val stateOff = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val flags = android.content.pm.PackageManager.DONT_KILL_APP

        pm.setComponentEnabledSetting(mainComp, if (styleId == "jade") stateOn else stateOff, flags)
        pm.setComponentEnabledSetting(blueComp, if (styleId == "blue") stateOn else stateOff, flags)
        pm.setComponentEnabledSetting(inkComp, if (styleId == "ink") stateOn else stateOff, flags)
    }
}
