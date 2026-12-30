package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.common.BuiltInSearchEngines
import com.example.common.SpaceData
import com.example.core.web.SpaceFingerprint
import com.example.ui.BrowserTab
import com.example.ui.BrowserViewModel
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.SectionHeader
import com.example.ui.components.SettingsSwitchItem
import com.example.ui.components.TextInputDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabsScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit,
    onOpenSpaces: () -> Unit
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val spacesState by viewModel.spacesState.collectAsStateWithLifecycle()
    val recentlyClosed by viewModel.runtime.tabSessionRepo
        .observeRecentlyClosed(spacesState.activeSpaceId)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showCloseAllConfirm by remember { mutableStateOf(false) }
    var groupTargetTab by remember { mutableStateOf<BrowserTab?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val filteredTabs = remember(ui.tabs, searchQuery) {
        if (searchQuery.isBlank()) ui.tabs
        else ui.tabs.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.url.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tabs_title, ui.tabs.size)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.aiGroupCurrentTabs() }, modifier = Modifier.testTag("tabs_ai_group")) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = stringResource(R.string.tabs_ai_group))
                    }
                    IconButton(onClick = { showCloseAllConfirm = true }, modifier = Modifier.testTag("tabs_close_all")) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = stringResource(R.string.tabs_close_all))
                    }
                }
            )
        },
        floatingActionButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FloatingActionButton(
                    onClick = {
                        viewModel.createNewTab(incognito = true)
                        onBack()
                    },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.testTag("fab_new_incognito")
                ) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = stringResource(R.string.tabs_new_incognito))
                }
                FloatingActionButton(
                    onClick = {
                        viewModel.createNewTab()
                        onBack()
                    },
                    modifier = Modifier.testTag("fab_new_tab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.tabs_new_tab))
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = onOpenSpaces,
                    leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(spacesState.activeSpace?.name ?: stringResource(R.string.spaces_default_name)) }
                )
                if (ui.tabs.any { !it.groupName.isNullOrBlank() }) {
                    TextButton(onClick = { viewModel.ungroupAllTabs() }) {
                        Text(stringResource(R.string.tabs_ungroup))
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.tabs_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(bottom = 84.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredTabs, key = { it.id }) { tab ->
                    val thumb by produceState<android.graphics.Bitmap?>(initialValue = null, tab.id, tab.isIncognito, tab.isHome) {
                        if (!tab.isIncognito && !tab.isHome) {
                            // Small debounce avoids decoding JPEGs for cards flung rapidly past the viewport!
                            kotlinx.coroutines.delay(60)
                            value = viewModel.loadTabThumbnail(tab.id)
                        } else {
                            value = null
                        }
                    }
                    TabGridCard(
                        tab = tab,
                        thumbnail = thumb,
                        isActive = tab.id == ui.activeTabId,
                        onSelect = {
                            viewModel.selectTab(tab.id)
                            onBack()
                        },
                        onTogglePin = { viewModel.togglePinTab(tab.id) },
                        onEditGroup = { groupTargetTab = tab },
                        onClose = { viewModel.closeTab(tab.id) }
                    )
                }
            }

            if (recentlyClosed.isNotEmpty()) {
                SectionHeader(stringResource(R.string.tabs_recently_closed))
                recentlyClosed.take(3).forEach { closed ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    viewModel.runtime.tabSessionRepo.consumeRecentlyClosed(closed.id)
                                    viewModel.createNewTab(closed.url, select = true)
                                    onBack()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(closed.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.tabs_restore), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }

    if (showCloseAllConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.tabs_close_all),
            message = "确定关闭当前空间的所有标签页吗？",
            isDestructive = true,
            onConfirm = {
                viewModel.closeAllTabs()
                showCloseAllConfirm = false
            },
            onDismiss = { showCloseAllConfirm = false }
        )
    }

    groupTargetTab?.let { target ->
        TextInputDialog(
            title = "设置标签分组",
            label = "分组名称（留空则移除分组）",
            initialValue = target.groupName.orEmpty(),
            onConfirm = { name ->
                viewModel.setTabGroup(target.id, name)
                groupTargetTab = null
            },
            onDismiss = { groupTargetTab = null }
        )
    }
}

@Composable
private fun TabGridCard(
    tab: BrowserTab,
    thumbnail: android.graphics.Bitmap? = null,
    isActive: Boolean,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
    onEditGroup: () -> Unit,
    onClose: () -> Unit
) {
    var swipeOffsetX by remember(tab.id) { mutableFloatStateOf(0f) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (tab.isIncognito) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = if (isActive) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = swipeOffsetX
                alpha = (1f - kotlin.math.abs(swipeOffsetX) / 360f).coerceIn(0.35f, 1f)
            }
            .pointerInput(tab.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (kotlin.math.abs(swipeOffsetX) > 130f) {
                            onClose()
                        } else {
                            swipeOffsetX = 0f
                        }
                    },
                    onDragCancel = { swipeOffsetX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        swipeOffsetX += dragAmount
                    }
                )
            }
            .clickable(onClick = onSelect)
            .testTag("tab_card_${tab.id}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tab.isIncognito) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = when {
                        tab.isHome -> stringResource(R.string.nav_home)
                        tab.isIncognito -> "无痕标签页"
                        tab.title.isNotBlank() -> tab.title
                        else -> tab.url
                    },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = if (tab.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = stringResource(R.string.tabs_pinned),
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close), modifier = Modifier.size(16.dp))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!tab.groupName.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.clickable(onClick = onEditGroup)
                    ) {
                        Text(
                            text = tab.groupName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    IconButton(onClick = onEditGroup, modifier = Modifier.testTag("tab_group_btn_${tab.id}")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Label,
                            contentDescription = "分组",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Text(
                text = when {
                    tab.isHome -> stringResource(R.string.app_slogan)
                    tab.isIncognito -> "已开启屏幕防泄漏保护"
                    else -> tab.url
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                if (thumbnail != null && !thumbnail.isRecycled && !tab.isIncognito) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (tab.isIncognito) Icons.Default.VisibilityOff else Icons.Default.Layers,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpacesScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val spacesState by viewModel.spacesState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val multiProfileOk = viewModel.runtime.webRegistry.isMultiProfileSupported

    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SpaceData?>(null) }
    var configTarget by remember { mutableStateOf<SpaceData?>(null) }
    var unlockTarget by remember { mutableStateOf<SpaceData?>(null) }

    LaunchedEffect(ui.statusBannerMessage) {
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
                title = { Text(stringResource(R.string.spaces_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        },
        floatingActionButton = {
            if (spacesState.spaces.size < SpaceData.MAX_SPACES) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("fab_create_space")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.spaces_create))
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (multiProfileOk) {
                            "提示：每个空间拥有独立 WebView Profile（Cookie 与登录隔离）、设备指纹、历史、脚本与专属搜索引擎。"
                        } else {
                            "当前系统 WebView 不支持 Multi-Profile，但你仍可创建多个空间来隔离标签页、历史记录、搜索引擎、脚本与设备指纹（Cookie 与登录态会共享）。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            // Default Space
            item {
                val isDefaultActive = spacesState.activeSpaceId == SpaceData.DEFAULT_SPACE_ID
                SpaceCard(
                    name = stringResource(R.string.spaces_default_name),
                    subtitle = "系统默认浏览环境 · 不可删除",
                    isActive = isDefaultActive,
                    editable = false,
                    onClick = {
                        viewModel.switchSpace(SpaceData.DEFAULT_SPACE_ID)
                        onBack()
                    },
                    onConfig = {},
                    onRename = {},
                    onDelete = {}
                )
            }

            items(spacesState.spaces, key = { it.id }) { space ->
                val profile = SpaceFingerprint.profileForSeed(space.seedHex)
                val extras = buildList {
                    if (!space.searchEngineIdOverride.isNullOrBlank()) {
                        add("搜索：${BuiltInSearchEngines.findById(space.searchEngineIdOverride, settings.customSearchEngines).name}")
                    }
                    if (space.blockWebRtc) add("已防 WebRTC 泄漏")
                }.joinToString(" · ")
                val subtitle = buildString {
                    append("模拟身份：${profile.label} (${profile.language})")
                    if (extras.isNotBlank()) append("\n$extras")
                }
                SpaceCard(
                    name = space.name,
                    subtitle = subtitle,
                    isActive = spacesState.activeSpaceId == space.id,
                    isLocked = space.hasLock,
                    editable = true,
                    onClick = {
                        if (space.hasLock && spacesState.activeSpaceId != space.id) {
                            unlockTarget = space
                        } else {
                            viewModel.switchSpace(space.id)
                            onBack()
                        }
                    },
                    onConfig = { configTarget = space },
                    onRename = { renameTarget = space },
                    onDelete = { viewModel.deleteSpace(space) }
                )
            }
        }
    }

    if (showCreateDialog) {
        var spaceName by remember { mutableStateOf("") }
        var spacePin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(stringResource(R.string.spaces_create)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = spaceName,
                        onValueChange = { spaceName = it },
                        label = { Text("空间名称（留空则随机生成）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = spacePin,
                        onValueChange = { spacePin = it },
                        label = { Text("访问密码（可选，留空不设密码）") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val created = viewModel.runtime.spaceRepo.createSpace(spaceName, spacePin)
                        if (created != null) {
                            viewModel.switchSpace(created.id)
                        }
                    }
                    showCreateDialog = false
                }) { Text(stringResource(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    unlockTarget?.let { target ->
        var pinInput by remember(target.id) { mutableStateOf("") }
        var pinError by remember(target.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { unlockTarget = null },
            title = { Text("解锁空间 · ${target.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it; pinError = null },
                        label = { Text("请输入空间密码") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    pinError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (viewModel.runtime.spaceRepo.verifyPin(target, pinInput)) {
                        unlockTarget = null
                        viewModel.switchSpace(target.id)
                        onBack()
                    } else {
                        pinError = "密码不正确"
                    }
                }) { Text("解锁进入") }
            },
            dismissButton = {
                TextButton(onClick = { unlockTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "重命名空间",
            label = "新名称",
            initialValue = target.name,
            onConfirm = { newName ->
                scope.launch { viewModel.runtime.spaceRepo.renameSpace(target.id, newName) }
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    configTarget?.let { target ->
        var engineOverride by remember(target.id) { mutableStateOf(target.searchEngineIdOverride.orEmpty()) }
        var blockWebRtc by remember(target.id) { mutableStateOf(target.blockWebRtc) }
        var newPin by remember(target.id) { mutableStateOf("") }
        var clearPin by remember(target.id) { mutableStateOf(false) }
        val engines = BuiltInSearchEngines.all + settings.customSearchEngines

        AlertDialog(
            onDismissRequest = { configTarget = null },
            title = { Text("空间隔离配置 · ${target.name}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SettingsSwitchItem(
                        title = "屏蔽 WebRTC 内网 IP 泄漏",
                        subtitle = "禁用 RTCPeerConnection 与媒体设备枚举",
                        checked = blockWebRtc,
                        onCheckedChange = { blockWebRtc = it }
                    )
                    Text("空间访问密码", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it; if (it.isNotBlank()) clearPin = false },
                        label = { Text(if (target.hasLock) "输入新密码（留空保持不变）" else "设置访问密码（可选）") },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (target.hasLock) {
                        SettingsSwitchItem(
                            title = "移除当前密码",
                            checked = clearPin,
                            onCheckedChange = { clearPin = it; if (it) newPin = "" }
                        )
                    }
                    Text("专属搜索引擎", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { engineOverride = "" }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = engineOverride.isBlank(), onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text("跟随全局设置")
                    }
                    engines.forEach { eng ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { engineOverride = eng.id }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = engineOverride == eng.id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(eng.name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        viewModel.runtime.spaceRepo.updateSpaceConfig(
                            spaceId = target.id,
                            proxyUrl = "",
                            searchEngineIdOverride = engineOverride.ifBlank { null },
                            blockWebRtc = blockWebRtc,
                            newPin = newPin.ifBlank { null },
                            clearPin = clearPin
                        )
                    }
                    configTarget = null
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { configTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun SpaceCard(
    name: String,
    subtitle: String,
    isActive: Boolean,
    isLocked: Boolean = false,
    editable: Boolean,
    onClick: () -> Unit,
    onConfig: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        border = if (isActive) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (isLocked) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.Lock, contentDescription = "已设密码", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                    }
                    if (isActive) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (editable) {
                IconButton(onClick = onConfig) { Icon(Icons.Default.Tune, contentDescription = "空间设置", modifier = Modifier.size(18.dp)) }
                IconButton(onClick = onRename) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit), modifier = Modifier.size(18.dp)) }
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp)) }
            }
        }
    }
}
