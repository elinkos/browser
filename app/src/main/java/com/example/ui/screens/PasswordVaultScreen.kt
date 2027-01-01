package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.common.UrlUtils
import com.example.ui.BrowserViewModel
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.EmptyState
import com.example.ui.components.SectionHeader
import com.example.ui.components.SettingsSwitchItem
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordVaultScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val credentials by viewModel.savedCredentials.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val activeUrl = ui.activeTab?.takeIf { !it.isHome }?.url.orEmpty()
    val activeHost = remember(activeUrl) { UrlUtils.extractHost(activeUrl) }

    var searchQuery by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var revealedPasswords by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    val hasExternalAutofill = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val afm = context.getSystemService(AutofillManager::class.java)
                afm != null && afm.hasEnabledAutofillServices()
            }.getOrDefault(false)
        } else false
    }

    LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val filtered = remember(credentials, searchQuery, activeHost) {
        val list = if (searchQuery.isBlank()) credentials
        else credentials.filter {
            it.host.contains(searchQuery, true) || it.username.contains(searchQuery, true)
        }
        if (activeHost.isNotBlank()) {
            list.sortedByDescending { cred ->
                val ch = cred.host.lowercase().removePrefix("www.")
                val ah = activeHost.lowercase().removePrefix("www.")
                ch == ah || ah.endsWith(".$ch") || ch.endsWith(".$ah")
            }
        } else list
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("密码箱") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    if (credentials.isNotEmpty()) {
                        TextButton(onClick = { showClearConfirm = true }) {
                            Text("清空", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "添加账号密码")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(bottom = 88.dp)
        ) {
            item {
                SectionHeader("外部密码管理器（系统自动填充）")
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "系统 Autofill 服务",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = when {
                                        Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "当前系统版本低于 Android 8.0，不支持系统自动填充"
                                        hasExternalAutofill -> "已检测到系统自动填充服务已启用（如 Bitwarden / Google / 1Password）"
                                        else -> "当前未启用系统自动填充服务，点击下方前往系统设置选择"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            OutlinedButton(
                                onClick = {
                                    val opened = runCatching {
                                        val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                        true
                                    }.getOrDefault(false)
                                    if (!opened) {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }.onFailure {
                                            viewModel.showBanner("请前往手机「系统设置 → 自动填充服务」选择密码管理器")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("前往系统自动填充设置")
                            }
                        }
                        Text(
                            text = "提示：部分定制系统自带保险箱（如华为）对侧载应用存在包名白名单限制；如需全平台通用，推荐使用下面的「内置本地密码箱」或 Bitwarden。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                SectionHeader("内置本地密码箱（Keystore 加密）")
                SettingsSwitchItem(
                    title = "启用内置自动保存与提示填入",
                    subtitle = "默认开启；登录网页自动询问保存/更新，聚焦账号或密码框自动弹出选择填入（无痕模式不启用）",
                    checked = settings.passwordVaultEnabled,
                    onCheckedChange = { c -> viewModel.setPasswordVaultEnabled(c) },
                    leadingIcon = Icons.Default.VpnKey
                )
                if (settings.passwordNeverSaveHosts.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "已设为「不再提示保存」的网站：",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        settings.passwordNeverSaveHosts.sorted().forEach { mutedHost ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = mutedHost,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    TextButton(onClick = { viewModel.removeNeverSavePasswordHost(mutedHost) }) {
                                        Text("恢复提示", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索域名或账号...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Default.VpnKey,
                        if (credentials.isEmpty()) "暂未保存任何账号密码" else "未找到匹配的账号",
                        subtitle = "点击右下角「+」手动添加，或开启上方开关在登录网页时自动保存"
                    )
                }
            } else {
                items(filtered, key = { it.id }) { cred ->
                    val revealedPlain = revealedPasswords[cred.id]
                    val revealed = revealedPlain != null
                    val matchesCurrentSite = activeHost.isNotBlank() && run {
                        val ch = cred.host.lowercase().removePrefix("www.")
                        val ah = activeHost.lowercase().removePrefix("www.")
                        ch == ah || ah.endsWith(".$ch") || ch.endsWith(".$ah")
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (matchesCurrentSite) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(cred.host, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (matchesCurrentSite) {
                                            Text("当前站点", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(
                                        text = cred.username.ifBlank { "(未填用户名)" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (revealed) {
                                        Text(
                                            text = if (revealedPlain.isNullOrEmpty()) "⚠ 解密失败（请删除重存）" else revealedPlain,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = MonoFontFamily,
                                            color = if (revealedPlain.isNullOrEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (activeHost.isNotBlank()) {
                                    Button(
                                        onClick = {
                                            if (viewModel.applyCredentialDirectly(cred)) {
                                                onBack()
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text("填入", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = {
                                    revealedPasswords = if (revealed) {
                                        revealedPasswords - cred.id
                                    } else {
                                        // Decrypt lazily only when explicitly requested!
                                        revealedPasswords + (cred.id to cred.decryptedPassword())
                                    }
                                }) {
                                    Icon(
                                        imageVector = if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (revealed) "隐藏" else "查看")
                                }
                                if (cred.username.isNotBlank()) {
                                    TextButton(onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Username", cred.username))
                                        viewModel.showBanner("已复制账号")
                                    }) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("账号")
                                    }
                                }
                                TextButton(onClick = {
                                    val plain = revealedPlain ?: cred.decryptedPassword()
                                    if (plain.isEmpty()) {
                                        viewModel.showBanner("该条密码无法解密，请删除后重新保存")
                                    } else {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val clip = ClipData.newPlainText("Password", plain)
                                        // Mask password in Android 13+ system clipboard preview overlay!
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            clip.description.extras = android.os.PersistableBundle().apply {
                                                putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                                            }
                                        }
                                        cm?.setPrimaryClip(clip)
                                        viewModel.showBanner("已安全复制密码")
                                    }
                                }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("密码")
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = {
                                    revealedPasswords = revealedPasswords - cred.id
                                    scope.launch { viewModel.runtime.passwordVaultRepo.deleteCredential(cred.id) }
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var newHost by remember { mutableStateOf(activeHost) }
        var newUser by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("添加账号密码") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newHost,
                        onValueChange = { newHost = it },
                        label = { Text("网站域名（如 github.com）") },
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
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val h = UrlUtils.extractHost(newHost.trim()).ifBlank { newHost.trim() }
                    if (h.isNotBlank() && newPass.isNotEmpty()) {
                        scope.launch {
                            viewModel.runtime.passwordVaultRepo.saveCredential(h, newUser.trim(), newPass)
                            viewModel.showBanner("已保存 $h 的账号密码")
                        }
                        showAddDialog = false
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("取消") }
            }
        )
    }

    if (showClearConfirm) {
        ConfirmDialog(
            title = "清空密码箱",
            message = "确定删除本地密码箱中保存的全部 ${credentials.size} 条账号密码吗？此操作无法撤销。",
            isDestructive = true,
            onConfirm = {
                scope.launch { viewModel.runtime.passwordVaultRepo.clearAll() }
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false }
        )
    }
}
