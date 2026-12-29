package com.example.ui.shell

import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.common.AiSkill
import com.example.common.SiteSettings
import com.example.core.reader.ReaderTheme
import com.example.core.web.JsDialogRequest
import com.example.ui.AiSheetState
import com.example.ui.LongPressTarget
import com.example.ui.PendingDownloadRequest
import com.example.ui.PendingWebPermission
import com.example.ui.ReaderUiState
import com.example.ui.SniffedMediaItem
import com.example.ui.components.LabeledCheckbox
import com.example.ui.components.SettingsSwitchItem
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch

data class MenuTileItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val highlighted: Boolean = false,
    val badge: String? = null,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
    isHome: Boolean,
    desktopMode: Boolean,
    forceLandscape: Boolean = false,
    translationActive: Boolean = false,
    mediaSnifferEnabled: Boolean = false,
    sniffedMediaCount: Int = 0,
    hasVideo: Boolean,
    videoSpeed: Float,
    isBookmarked: Boolean,
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onNewIncognito: () -> Unit,
    onBookmarks: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onReadingList: () -> Unit,
    onSpaces: () -> Unit,
    onAdBlock: () -> Unit,
    onUserscripts: () -> Unit,
    onAiChat: () -> Unit,
    onReaderMode: () -> Unit,
    onFindInPage: () -> Unit,
    onTranslate: () -> Unit,
    onToggleDesktop: () -> Unit,
    onToggleLandscape: () -> Unit = {},
    onOpenMediaSniffer: () -> Unit = {},
    onScanQr: () -> Unit = {},
    onPasswordVault: () -> Unit = {},
    onSaveOffline: () -> Unit,
    onSaveReadingList: () -> Unit,
    onScreenshot: () -> Unit,
    onViewSource: () -> Unit,
    onPinShortcut: () -> Unit,
    onShare: () -> Unit,
    onVideoSpeed: () -> Unit,
    onSiteSettings: () -> Unit,
    onSettings: () -> Unit
) {
    val tiles = buildList {
        add(MenuTileItem("new_tab", stringResource(R.string.menu_new_tab), Icons.Default.Add) { onDismiss(); onNewTab() })
        add(MenuTileItem("incognito", stringResource(R.string.menu_new_incognito), Icons.Default.VisibilityOff) { onDismiss(); onNewIncognito() })
        add(MenuTileItem("bookmarks", stringResource(R.string.menu_bookmarks), Icons.Default.Bookmark) { onDismiss(); onBookmarks() })
        add(MenuTileItem("history", stringResource(R.string.menu_history), Icons.Default.History) { onDismiss(); onHistory() })
        add(MenuTileItem("downloads", stringResource(R.string.menu_downloads), Icons.Default.Download) { onDismiss(); onDownloads() })
        add(MenuTileItem("reading", stringResource(R.string.menu_reading_list), Icons.AutoMirrored.Filled.MenuBook) { onDismiss(); onReadingList() })
        add(MenuTileItem("spaces", stringResource(R.string.menu_spaces), Icons.Default.Layers) { onDismiss(); onSpaces() })
        add(MenuTileItem("adblock", stringResource(R.string.menu_adblock), Icons.Default.Shield) { onDismiss(); onAdBlock() })
        add(MenuTileItem("scripts", stringResource(R.string.menu_userscripts), Icons.Default.Extension) { onDismiss(); onUserscripts() })
        add(MenuTileItem("ai", stringResource(R.string.menu_ai_assistant), Icons.Default.AutoAwesome) { onDismiss(); onAiChat() })
        add(MenuTileItem("vault", "密码箱", Icons.Default.VpnKey) { onDismiss(); onPasswordVault() })
        add(MenuTileItem("scan", "扫一扫", Icons.Default.QrCodeScanner) { onDismiss(); onScanQr() })
        if (!isHome) {
            add(MenuTileItem("reader", stringResource(R.string.menu_reader_mode), Icons.AutoMirrored.Filled.MenuBook) { onDismiss(); onReaderMode() })
            add(MenuTileItem("find", stringResource(R.string.menu_find_in_page), Icons.Default.FindInPage) { onDismiss(); onFindInPage() })
            add(
                MenuTileItem(
                    id = "translate",
                    label = if (translationActive) "关闭翻译" else stringResource(R.string.menu_translate_page),
                    icon = Icons.Default.Translate,
                    highlighted = translationActive
                ) { onDismiss(); onTranslate() }
            )
            add(MenuTileItem("desktop", stringResource(R.string.menu_desktop_mode), Icons.Default.DesktopWindows, highlighted = desktopMode) { onDismiss(); onToggleDesktop() })
            add(MenuTileItem("landscape", if (forceLandscape) "退出横屏" else "全屏横屏", Icons.Default.ScreenRotation, highlighted = forceLandscape) { onDismiss(); onToggleLandscape() })
            add(
                MenuTileItem(
                    id = "sniffer",
                    label = "资源嗅探",
                    icon = Icons.Default.Radar,
                    highlighted = mediaSnifferEnabled,
                    badge = if (!mediaSnifferEnabled) "关" else if (sniffedMediaCount > 0) "$sniffedMediaCount" else "开"
                ) { onDismiss(); onOpenMediaSniffer() }
            )
            add(MenuTileItem("read_later", stringResource(R.string.menu_save_reading_list), if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder) { onDismiss(); onSaveReadingList() })
            add(MenuTileItem("offline", stringResource(R.string.menu_save_offline), Icons.Default.SaveAlt) { onDismiss(); onSaveOffline() })
            add(MenuTileItem("shot", stringResource(R.string.menu_screenshot), Icons.Default.PhotoCamera) { onDismiss(); onScreenshot() })
            add(MenuTileItem("source", stringResource(R.string.menu_view_source), Icons.Default.Code) { onDismiss(); onViewSource() })
            add(MenuTileItem("pin", stringResource(R.string.menu_pin_shortcut), Icons.Default.AddToHomeScreen) { onDismiss(); onPinShortcut() })
            add(MenuTileItem("share", stringResource(R.string.menu_share), Icons.Default.Share) { onDismiss(); onShare() })
            add(MenuTileItem("site", stringResource(R.string.menu_site_settings), Icons.Default.Tune) { onDismiss(); onSiteSettings() })
            if (hasVideo) {
                add(MenuTileItem("speed", stringResource(R.string.menu_video_speed), Icons.Default.Speed, badge = if (videoSpeed != 1.0f) "${videoSpeed}x" else null) { onDismiss(); onVideoSpeed() })
            }
        }
        add(MenuTileItem("settings", stringResource(R.string.menu_settings), Icons.Default.Settings) { onDismiss(); onSettings() })
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            tiles.chunked(4).forEach { rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowTiles.forEach { tile ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (tile.highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = if (tile.highlighted) null else BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(onClick = tile.onClick)
                                .testTag("menu_tile_${tile.id}")
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (tile.highlighted) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "已选中",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(5.dp)
                                            .size(12.dp)
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp, horizontal = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = tile.icon,
                                        contentDescription = tile.label,
                                        tint = if (tile.highlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = tile.badge?.let { "${tile.label}($it)" } ?: tile.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (tile.highlighted) FontWeight.Bold else FontWeight.Normal,
                                        color = if (tile.highlighted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                    repeat(4 - rowTiles.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderModeOverlay(
    state: ReaderUiState,
    onClose: () -> Unit,
    onCycleTheme: () -> Unit,
    onDecreaseFont: () -> Unit,
    onIncreaseFont: () -> Unit,
    onToggleTts: () -> Unit,
    onSharePlainText: (String) -> Unit = {}
) {
    val bgColor: Color
    val fgColor: Color
    when (state.theme) {
        ReaderTheme.PAPER -> {
            bgColor = Color(0xFFFAFAFA)
            fgColor = Color(0xFF1A1B20)
        }
        ReaderTheme.SEPIA -> {
            bgColor = Color(0xFFF4ECD8)
            fgColor = Color(0xFF3E3022)
        }
        ReaderTheme.NIGHT -> {
            bgColor = Color(0xFF121318)
            fgColor = Color(0xFFDDE1E8)
        }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showTocSheet by remember { mutableStateOf(false) }

    val headings = remember(state.article) {
        state.article?.paragraphs.orEmpty().mapIndexedNotNull { idx, para ->
            if (para.startsWith("## ")) idx to para.removePrefix("## ") else null
        }
    }

    Surface(
        color = bgColor,
        contentColor = fgColor,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("reader_close")) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close), tint = fgColor)
                }
                Text(
                    text = state.theme.labelZh,
                    style = MaterialTheme.typography.labelLarge,
                    color = fgColor,
                    modifier = Modifier.weight(1f)
                )
                if (headings.isNotEmpty()) {
                    IconButton(onClick = { showTocSheet = true }, modifier = Modifier.testTag("reader_toc")) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "文章目录", tint = fgColor)
                    }
                }
                if (state.article != null && state.article.paragraphs.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val cleanText = buildString {
                                appendLine(state.article.title)
                                appendLine()
                                state.article.paragraphs.forEach { p ->
                                    appendLine(p.removePrefix("## ").removePrefix("> "))
                                    appendLine()
                                }
                            }.trim()
                            onSharePlainText(cleanText)
                        },
                        modifier = Modifier.testTag("reader_share_text")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "分享纯文本", tint = fgColor)
                    }
                }
                IconButton(onClick = onToggleTts, modifier = Modifier.testTag("reader_tts")) {
                    Icon(
                        imageVector = if (state.isSpeaking) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = "TTS",
                        tint = fgColor
                    )
                }
                IconButton(onClick = onDecreaseFont) {
                    Text("A−", fontWeight = FontWeight.Bold, color = fgColor)
                }
                IconButton(onClick = onIncreaseFont) {
                    Text("A+", fontWeight = FontWeight.Bold, color = fgColor)
                }
                IconButton(onClick = onCycleTheme, modifier = Modifier.testTag("reader_theme")) {
                    Icon(Icons.Default.Palette, contentDescription = "Theme", tint = fgColor)
                }
            }
            HorizontalDivider(color = fgColor.copy(alpha = 0.12f))
            if (state.loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val article = state.article
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "header") {
                        Text(
                            text = article?.title.orEmpty().ifBlank { "未能提取正文" },
                            fontSize = (state.fontSizeSp + 6).sp,
                            lineHeight = (state.fontSizeSp + 12).sp,
                            fontWeight = FontWeight.Bold,
                            color = fgColor
                        )
                        if (!article?.byline.isNullOrBlank() || !article?.siteName.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = listOfNotNull(article?.siteName?.ifBlank { null }, article?.byline?.ifBlank { null }).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = fgColor.copy(alpha = 0.65f)
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                    }
                    itemsIndexed(article?.paragraphs.orEmpty()) { _, para ->
                        val isHeading = para.startsWith("## ")
                        val isQuote = para.startsWith("> ")
                        Text(
                            text = para.removePrefix("## ").removePrefix("> "),
                            fontSize = if (isHeading) (state.fontSizeSp + 2).sp else state.fontSizeSp.sp,
                            lineHeight = (state.fontSizeSp * 1.65f).sp,
                            fontWeight = if (isHeading) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isQuote) fgColor.copy(alpha = 0.8f) else fgColor,
                            modifier = Modifier.padding(bottom = 14.dp)
                        )
                    }
                }
            }
        }
    }

    if (showTocSheet) {
        ModalBottomSheet(onDismissRequest = { showTocSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = "文章目录 (${headings.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
                HorizontalDivider()
                LazyColumn(modifier = Modifier.fillMaxWidth().height(300.dp)) {
                    items(headings) { (paraIndex, headingText) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showTocSheet = false
                                    scope.launch {
                                        val maxIdx = state.article?.paragraphs?.size ?: 0
                                        listState.animateScrollToItem((paraIndex + 1).coerceIn(0, maxIdx))
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = headingText,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiAssistantSheet(
    state: AiSheetState,
    skills: List<AiSkill>,
    onDismiss: () -> Unit,
    onSwitchTab: (Boolean) -> Unit,
    onSendMessage: (String) -> Unit,
    onStopStreaming: () -> Unit,
    onRunSkill: (AiSkill) -> Unit
) {
    var input by remember { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(520.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            TabRow(selectedTabIndex = if (state.isSpeedReadTab) 1 else 0) {
                Tab(selected = !state.isSpeedReadTab, onClick = { onSwitchTab(false) }, text = { Text("AI 对话") })
                Tab(selected = state.isSpeedReadTab, onClick = { onSwitchTab(true) }, text = { Text("网页速读") })
            }
            Spacer(Modifier.height(10.dp))

            if (!state.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            if (state.isSpeedReadTab) {
                if (state.speedReadLoading) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    val sr = state.speedRead
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text("核心摘要", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(sr?.summary.orEmpty().ifBlank { "点击下方重新提取或切换到对话提问。" }, style = MaterialTheme.typography.bodyMedium)
                        if (!sr?.keyPoints.isNullOrEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text("关键要点", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(6.dp))
                            sr?.keyPoints.orEmpty().forEach { pt ->
                                Text("• $pt", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
                            }
                        }
                        if (!sr?.followUps.isNullOrEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text("建议追问", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                sr?.followUps.orEmpty().forEach { q ->
                                    AssistChip(onClick = { onSwitchTab(false); onSendMessage(q) }, label = { Text(q) })
                                }
                            }
                        }
                    }
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    skills.take(4).forEach { skill ->
                        AssistChip(
                            onClick = { onRunSkill(skill) },
                            label = { Text(skill.name, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.messages) { msg ->
                        val isUser = msg.role == "user"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(0.88f)
                            ) {
                                Text(
                                    text = msg.content.ifBlank { "..." },
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text("基于当前网页提问...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (state.isStreaming) {
                        IconButton(onClick = onStopStreaming) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop")
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (input.isNotBlank()) {
                                    val q = input
                                    input = ""
                                    onSendMessage(q)
                                }
                            },
                            modifier = Modifier.testTag("ai_send_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PageSourceDialog(sourceText: String, onCopy: (String) -> Unit, onDismiss: () -> Unit) {
    val lines = remember(sourceText) {
        sourceText.split('\n').take(2500)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("网页源码 (${sourceText.length} 字符)") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
            ) {
                itemsIndexed(lines) { idx, line ->
                    Text(
                        text = "${idx + 1}  ${line.take(300)}",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                        maxLines = 4
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCopy(sourceText) }) {
                Text(stringResource(R.string.action_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun JsAlertDialog(request: JsDialogRequest, onDismiss: () -> Unit) {
    var promptText by remember(request) {
        mutableStateOf((request as? JsDialogRequest.Prompt)?.defaultValue.orEmpty())
    }
    AlertDialog(
        onDismissRequest = {
            when (request) {
                is JsDialogRequest.Alert -> request.result.confirm()
                is JsDialogRequest.Confirm -> request.result.cancel()
                is JsDialogRequest.Prompt -> request.result.cancel()
            }
            onDismiss()
        },
        title = { Text("网页提示") },
        text = {
            Column {
                Text(request.message)
                if (request is JsDialogRequest.Prompt) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (request) {
                    is JsDialogRequest.Alert -> request.result.confirm()
                    is JsDialogRequest.Confirm -> request.result.confirm()
                    is JsDialogRequest.Prompt -> request.result.confirm(promptText)
                }
                onDismiss()
            }) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = if (request !is JsDialogRequest.Alert) {
            {
                TextButton(onClick = {
                    when (request) {
                        is JsDialogRequest.Confirm -> request.result.cancel()
                        is JsDialogRequest.Prompt -> request.result.cancel()
                        else -> {}
                    }
                    onDismiss()
                }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        } else null
    )
}

@Composable
fun WebPermissionDialog(
    pending: PendingWebPermission,
    onDecision: (allow: Boolean, remember: Boolean) -> Unit
) {
    var rememberChoice by remember(pending) { mutableStateOf(true) }
    val labels = pending.types.joinToString("、") { it.labelZh }
    AlertDialog(
        onDismissRequest = { onDecision(false, false) },
        title = { Text("站点权限请求") },
        text = {
            Column {
                Text("${pending.host} 请求使用：$labels")
                Spacer(Modifier.height(8.dp))
                LabeledCheckbox(
                    label = "记住对此站点的选择",
                    checked = rememberChoice,
                    onCheckedChange = { rememberChoice = it }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onDecision(true, rememberChoice) }) {
                Text("允许")
            }
        },
        dismissButton = {
            TextButton(onClick = { onDecision(false, rememberChoice) }) {
                Text("拒绝")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LongPressMenuSheet(
    target: LongPressTarget,
    onDismiss: () -> Unit,
    onOpenNewTab: (String) -> Unit,
    onOpenIncognito: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onDownload: (String) -> Unit,
    onShareImage: (String) -> Unit = {}
) {
    val isImage = target.type == WebView.HitTestResult.IMAGE_TYPE || target.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = target.extra,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider()
            ListActionRow("在新标签页打开", Icons.Default.Add) { onDismiss(); onOpenNewTab(target.extra) }
            ListActionRow("在无痕标签页打开", Icons.Default.VisibilityOff) { onDismiss(); onOpenIncognito(target.extra) }
            ListActionRow("复制链接地址", Icons.Default.ContentCopy) { onDismiss(); onCopyUrl(target.extra) }
            if (isImage) {
                ListActionRow("分享图片链接", Icons.Default.Share) { onDismiss(); onShareImage(target.extra) }
            }
            ListActionRow(if (isImage) "保存图片" else "下载链接", Icons.Default.Download) { onDismiss(); onDownload(target.extra) }
        }
    }
}

@Composable
private fun ListActionRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteSettingsSheet(
    host: String,
    siteSettings: SiteSettings,
    globalBlock3p: Boolean,
    globalAutoplay: Boolean,
    onUpdate: ((SiteSettings) -> SiteSettings) -> Unit,
    onReset: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
    onOpenPasswordVault: () -> Unit = {},
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                text = "站点设置 · $host",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            SettingsSwitchItem(
                title = "桌面网站模式",
                checked = siteSettings.desktopMode,
                onCheckedChange = { checked -> onUpdate { it.copy(desktopMode = checked) } }
            )
            SettingsSwitchItem(
                title = "允许 JavaScript",
                checked = siteSettings.javascriptEnabled,
                onCheckedChange = { checked -> onUpdate { it.copy(javascriptEnabled = checked) } }
            )
            TextButton(
                onClick = { onDismiss(); onOpenDiagnostics() },
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Text("页面诊断 / 查看控制台报错")
            }
            TextButton(
                onClick = { onDismiss(); onOpenPasswordVault() },
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("打开密码箱 / 填入账号密码")
            }
            SettingsSwitchItem(
                title = "加载图片",
                checked = siteSettings.loadsImages,
                onCheckedChange = { checked -> onUpdate { it.copy(loadsImages = checked) } }
            )
            SettingsSwitchItem(
                title = "允许自动播放",
                checked = siteSettings.autoplayOverride ?: globalAutoplay,
                onCheckedChange = { checked -> onUpdate { it.copy(autoplayOverride = checked) } }
            )
            SettingsSwitchItem(
                title = "拦截第三方 Cookie",
                checked = siteSettings.blockThirdPartyCookiesOverride ?: globalBlock3p,
                onCheckedChange = { checked -> onUpdate { it.copy(blockThirdPartyCookiesOverride = checked) } }
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { onReset(); onDismiss() }) {
                    Text("重置此站点")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoSpeedSheet(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
            Text("视频倍速调节", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                speeds.forEach { spd ->
                    FilterChip(
                        selected = currentSpeed == spd,
                        onClick = { onSelectSpeed(spd); onDismiss() },
                        label = { Text("${spd}x") }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiteSecuritySheet(
    url: String,
    host: String,
    blockedCount: Int,
    siteSettings: SiteSettings,
    globalBlock3p: Boolean,
    onUpdate: ((SiteSettings) -> SiteSettings) -> Unit,
    onReset: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit = {},
    onOpenPasswordVault: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val isHttps = url.startsWith("https://", ignoreCase = true)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isHttps) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isHttps) Icons.Default.Lock else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (isHttps) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = host.ifBlank { url },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isHttps) "HTTPS 加密连接已验证" else "明文 HTTP 连接（未加密）",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isHttps) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            }

            if (blockedCount > 0) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("本页已拦截 $blockedCount 个跟踪或广告请求", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SettingsSwitchItem(
                title = "桌面网站模式",
                checked = siteSettings.desktopMode,
                onCheckedChange = { checked -> onUpdate { it.copy(desktopMode = checked) } }
            )
            SettingsSwitchItem(
                title = "允许 JavaScript",
                checked = siteSettings.javascriptEnabled,
                onCheckedChange = { checked -> onUpdate { it.copy(javascriptEnabled = checked) } }
            )
            TextButton(
                onClick = { onDismiss(); onOpenDiagnostics() },
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Text("页面诊断 / 查看控制台报错")
            }
            TextButton(
                onClick = { onDismiss(); onOpenPasswordVault() },
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("打开密码箱 / 填入账号密码")
            }
            SettingsSwitchItem(
                title = "加载网页图片",
                checked = siteSettings.loadsImages,
                onCheckedChange = { checked -> onUpdate { it.copy(loadsImages = checked) } }
            )
            SettingsSwitchItem(
                title = "拦截第三方 Cookie",
                checked = siteSettings.blockThirdPartyCookiesOverride ?: globalBlock3p,
                onCheckedChange = { checked -> onUpdate { it.copy(blockThirdPartyCookiesOverride = checked) } }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { onReset(); onDismiss() }) {
                    Text("重置此站点")
                }
                TextButton(onClick = { onDismiss(); onOpenFullSettings() }) {
                    Text("更多站点设置")
                }
            }
        }
    }
}

@Composable
fun DownloadConfirmDialog(
    pending: PendingDownloadRequest,
    onCopyUrl: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var fileName by remember(pending.url) { mutableStateOf(pending.suggestedFileName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认下载文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("保存文件名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("download_filename_input")
                )
                if (pending.mimeType.isNotBlank()) {
                    Text(
                        text = "类型：${pending.mimeType}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = pending.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(fileName) },
                modifier = Modifier.testTag("download_confirm_button")
            ) {
                Text("开始下载")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onCopyUrl(pending.url) }) {
                    Text("复制链接")
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSnifferSheet(
    enabled: Boolean,
    items: List<SniffedMediaItem>,
    onToggleEnabled: (Boolean) -> Unit,
    onRescan: () -> Unit,
    onClear: () -> Unit,
    onOpen: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDownload: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("媒体资源嗅探 (${items.size})", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (enabled) {
                        TextButton(onClick = onRescan) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("扫描")
                        }
                    }
                    if (items.isNotEmpty()) {
                        TextButton(onClick = onClear) { Text("清空") }
                    }
                }
            }
            SettingsSwitchItem(
                title = "启用资源嗅探",
                subtitle = "开启后会检测网页中的音视频链接；关闭可节省电量与性能。",
                checked = enabled,
                onCheckedChange = onToggleEnabled
            )
            HorizontalDivider()
            if (!enabled) {
                Text(
                    text = "当前已关闭。开启后刷新页面或点击「扫描」即可探测 mp4 / m3u8 / mp3 等媒体资源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            } else if (items.isEmpty()) {
                Text(
                    text = "暂未嗅探到媒体资源。播放视频或刷新页面后会自动捕获。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                ) {
                    val uniqueItems = items.distinctBy { it.url }
                    items(uniqueItems, key = { it.url }) { media ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        text = "${media.kind.labelZh} · ${media.ext.uppercase()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = media.url,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onDismiss(); onOpen(media.url) }) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("打开")
                                }
                                TextButton(onClick = { onCopy(media.url) }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("复制")
                                }
                                TextButton(onClick = { onDismiss(); onDownload(media.url) }) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("下载")
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}
