package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.common.AiProviderConfig
import com.example.common.LocalSecretCipher
import com.example.common.SyncProviderType
import com.example.data.repository.isKeyOptional
import com.example.ui.BrowserViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.SettingsSwitchItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val aiState by viewModel.aiSettings.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var editingProvider by remember { mutableStateOf<AiProviderConfig?>(null) }
    var showAddSkillDialog by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }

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
                title = { Text(stringResource(R.string.settings_ai)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) {
                    Text(
                        text = "AI 请求直连您配置的服务商接口；API Key 使用 Android Keystore 加密后仅保存在本机。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                SettingsSwitchItem(
                    title = "启用 AI 助手",
                    checked = aiState.enabled,
                    onCheckedChange = { c -> scope.launch { viewModel.runtime.aiSettingsRepo.setEnabled(c) } },
                    testTag = "ai_master_switch"
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "选择服务商 (OpenAI 兼容)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(
                        onClick = {
                            editingProvider = AiProviderConfig(
                                id = "",
                                name = "",
                                baseUrl = "https://",
                                model = "",
                                encryptedApiKey = "",
                                builtInPreset = false
                            )
                        },
                        modifier = Modifier.testTag("ai_add_provider_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加自定义渠道")
                    }
                }
            }

            items(aiState.providers, key = { it.id }) { p ->
                val isSelected = p.id == aiState.activeProviderId
                val hasKey = p.isKeyOptional() || LocalSecretCipher.decrypt(p.encryptedApiKey).isNotBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { scope.launch { viewModel.runtime.aiSettingsRepo.selectProvider(p.id) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = isSelected, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (p.builtInPreset) p.name else "${p.name}（自定义）",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "${p.model.ifBlank { "未填模型" }} · ${if (hasKey) "已配置" else "未填 Key"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { editingProvider = p }) { Text("配置") }
                    if (!p.builtInPreset) {
                        IconButton(onClick = {
                            scope.launch { viewModel.runtime.aiSettingsRepo.deleteCustomProvider(p.id) }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            testStatus = "测试中..."
                            scope.launch {
                                val res = viewModel.runtime.aiClient.testConnection(aiState.activeProvider)
                                testStatus = res.fold(
                                    onSuccess = { "连通性正常：$it" },
                                    onFailure = { "连接失败：${it.message}" }
                                )
                            }
                        },
                        modifier = Modifier.testTag("ai_test_button")
                    ) { Text("测试连通性") }

                    testStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自定义技能 (Prompt 模板)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { showAddSkillDialog = true }) { Text("+ 新增技能") }
                }
            }

            items(aiState.skills, key = { it.id }) { skill ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(skill.name, style = MaterialTheme.typography.bodyLarge)
                        Text(skill.promptTemplate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    if (!skill.builtIn) {
                        IconButton(onClick = { scope.launch { viewModel.runtime.aiSettingsRepo.deleteCustomSkill(skill.id) } }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    editingProvider?.let { p ->
        val isNew = p.id.isBlank()
        var name by remember(p) { mutableStateOf(p.name) }
        var baseUrl by remember(p) { mutableStateOf(p.baseUrl) }
        var model by remember(p) { mutableStateOf(p.model) }
        var apiKey by remember(p) { mutableStateOf(LocalSecretCipher.decrypt(p.encryptedApiKey)) }
        var formError by remember(p) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { editingProvider = null },
            title = { Text(if (isNew) "添加自定义 AI 渠道" else "配置 ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("渠道名称") },
                        placeholder = { Text("如：OneAPI / 中转站 / LM Studio") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it; formError = null },
                        label = { Text("Base URL (OpenAI 兼容)") },
                        placeholder = { Text("https://api.example.com/v1") },
                        supportingText = { Text("自动补全 /chat/completions") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it; formError = null },
                        label = { Text("模型名称 (Model)") },
                        placeholder = { Text("如：gpt-4o-mini / deepseek-chat") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Key (本地服务可留空)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    formError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cleanUrl = baseUrl.trim()
                    if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
                        formError = "Base URL 需以 http:// 或 https:// 开头"
                        return@TextButton
                    }
                    if (model.isBlank()) {
                        formError = "请填写模型名称"
                        return@TextButton
                    }
                    scope.launch {
                        val savedId = viewModel.runtime.aiSettingsRepo.updateProvider(p.id, name, cleanUrl, model, apiKey)
                        if (isNew) {
                            viewModel.runtime.aiSettingsRepo.selectProvider(savedId)
                        }
                    }
                    editingProvider = null
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { editingProvider = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    if (showAddSkillDialog) {
        var sName by remember { mutableStateOf("") }
        var sPrompt by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddSkillDialog = false },
            title = { Text("新增 AI 技能") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sName, onValueChange = { sName = it }, label = { Text("技能名称") }, singleLine = true)
                    OutlinedTextField(value = sPrompt, onValueChange = { sPrompt = it }, label = { Text("Prompt 模板 ({{content}} 代表上下文)") }, minLines = 3)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { viewModel.runtime.aiSettingsRepo.addCustomSkill(sName, sPrompt) }
                    showAddSkillDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { showAddSkillDialog = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val config by viewModel.syncConfig.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    androidx.compose.runtime.LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    var webdavUrl by remember(config.webdavUrl) { mutableStateOf(config.webdavUrl) }
    var webdavUser by remember(config.webdavUsername) { mutableStateOf(config.webdavUsername) }
    var webdavPass by remember { mutableStateOf("") }
    var serverUrl by remember(config.personalServerUrl) { mutableStateOf(config.personalServerUrl) }
    var pairingCode by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }

    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_sync)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader("同步服务模式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    SyncProviderType.NONE to "关闭",
                    SyncProviderType.WEBDAV to "WebDAV",
                    SyncProviderType.PERSONAL_SERVER to "Personal Server"
                ).forEach { (type, label) ->
                    FilterChip(
                        selected = config.providerType == type,
                        onClick = { scope.launch { viewModel.runtime.syncConfigRepo.update { it.copy(providerType = type) } } },
                        label = { Text(label) }
                    )
                }
            }

            SettingsSwitchItem(
                title = "书签同步",
                subtitle = if (config.hasPendingChanges) "有待同步更改" else null,
                checked = config.bookmarkSyncEnabled,
                onCheckedChange = { c -> scope.launch { viewModel.runtime.syncConfigRepo.update { it.copy(bookmarkSyncEnabled = c) } } }
            )

            if (config.providerType == SyncProviderType.PERSONAL_SERVER) {
                SettingsSwitchItem(
                    title = "历史记录同步",
                    subtitle = "仅 Personal Server 支持",
                    checked = config.historySyncEnabled,
                    onCheckedChange = { c -> scope.launch { viewModel.runtime.syncConfigRepo.update { it.copy(historySyncEnabled = c) } } }
                )
            }

            if (config.providerType == SyncProviderType.WEBDAV) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.webdavFormat != "xbel",
                        onClick = { scope.launch { viewModel.runtime.syncConfigRepo.update { it.copy(webdavFormat = "json") } } },
                        label = { Text("思页原生 JSON") }
                    )
                    FilterChip(
                        selected = config.webdavFormat == "xbel",
                        onClick = { scope.launch { viewModel.runtime.syncConfigRepo.update { it.copy(webdavFormat = "xbel") } } },
                        label = { Text("XBEL (Floccus 互通)") }
                    )
                }
                Text(
                    text = if (config.webdavFormat == "xbel") {
                        "将在 WebDAV 根目录读写 bookmarks.xbel，可直接与 Chrome / Edge / Firefox 的 Floccus 扩展双向同步。"
                    } else {
                        "使用思页浏览器原生快照格式（支持软删除墓碑合并）。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(value = webdavUrl, onValueChange = { webdavUrl = it }, label = { Text("WebDAV 服务器地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = webdavUser, onValueChange = { webdavUser = it }, label = { Text("用户名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = webdavPass, onValueChange = { webdavPass = it }, label = { Text("密码（留空保持原密码）") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            val pass = webdavPass.ifBlank { LocalSecretCipher.decrypt(config.encryptedWebdavPassword) }
                            val res = viewModel.runtime.syncCoordinator.testWebDav(webdavUrl, webdavUser, pass)
                            statusText = res.fold({ it }, { "连接失败：${it.message}" })
                        }
                    }) { Text("测试连接") }
                    Button(onClick = {
                        scope.launch {
                            viewModel.runtime.syncConfigRepo.saveWebDavCredentials(webdavUrl, webdavUser, webdavPass)
                            statusText = "WebDAV 凭据已加密保存"
                        }
                    }) { Text("保存配置") }
                }
            }

            if (config.providerType == SyncProviderType.PERSONAL_SERVER) {
                OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it }, label = { Text("Personal Server 地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pairingCode, onValueChange = { pairingCode = it }, label = { Text("配对码") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    scope.launch {
                        val devId = settings.deviceId.ifBlank { viewModel.runtime.settingsRepo.ensureDeviceId() }
                        val res = viewModel.runtime.syncCoordinator.pairPersonalServer(serverUrl, pairingCode, devId)
                        statusText = res.fold({ it }, { "配对失败：${it.message}" })
                    }
                }) { Text("发起设备配对") }
            }

            if (config.providerType != SyncProviderType.NONE) {
                Button(
                    onClick = {
                        statusText = "正在同步..."
                        scope.launch {
                            val devId = settings.deviceId.ifBlank { viewModel.runtime.settingsRepo.ensureDeviceId() }
                            val res = viewModel.runtime.syncCoordinator.syncNow(config, devId)
                            statusText = res.fold({ it }, { "同步失败：${it.message}" })
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("sync_now_button")
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("立即同步")
                }
            }

            if (config.lastSyncTimeMs > 0L) {
                Text(
                    text = "上次同步：${formatter.format(Date(config.lastSyncTimeMs))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            statusText?.let {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "微软 OneDrive 提示：直接调用 OneDrive 官方 API 需在 Azure 注册个人应用 Client ID；如需立即使用，可通过 Alist / rclone 将 OneDrive 挂载为 WebDAV 地址后在此同步。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}
