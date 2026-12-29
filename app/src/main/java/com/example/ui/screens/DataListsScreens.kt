package com.example.ui.screens

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.room.BookmarkArchiveEntity
import com.example.data.room.BookmarkEntity
import com.example.services.capture.PageCaptureService
import com.example.ui.BrowserViewModel
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.EmptyState
import com.example.ui.components.TextInputDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BookmarksScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val tagsMap by viewModel.bookmarkTags.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    var currentFolderId by remember { mutableStateOf(BookmarkEntity.ROOT_ID) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var ftsResults by remember { mutableStateOf<List<BookmarkArchiveEntity>>(emptyList()) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<BookmarkEntity?>(null) }
    var moveTarget by remember { mutableStateOf<BookmarkEntity?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBookmarksFromUri(uri)
    }
    val exportHtmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) viewModel.exportBookmarksToUri(uri)
    }
    val exportXbelLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/xml")) { uri ->
        if (uri != null) viewModel.exportBookmarksXbelToUri(uri)
    }

    val allTags = remember(tagsMap) {
        tagsMap.values.flatten().distinct().sorted()
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            ftsResults = emptyList()
        } else {
            ftsResults = viewModel.runtime.bookmarkRepo.searchArchiveFts(searchQuery)
        }
    }

    val visibleItems = remember(bookmarks, currentFolderId, searchQuery, selectedTag, tagsMap) {
        when {
            !selectedTag.isNullOrBlank() -> bookmarks.filter {
                !it.isFolder && selectedTag in tagsMap[it.id].orEmpty() &&
                    (searchQuery.isBlank() || it.title.contains(searchQuery, true) || it.url.contains(searchQuery, true))
            }
            searchQuery.isBlank() -> bookmarks.filter { it.parentId == currentFolderId }
            else -> bookmarks.filter {
                !it.isFolder && (it.title.contains(searchQuery, true) || it.url.contains(searchQuery, true))
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bookmarks_title)) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (currentFolderId != BookmarkEntity.ROOT_ID && searchQuery.isBlank()) {
                            val parent = bookmarks.find { it.id == currentFolderId }?.parentId ?: BookmarkEntity.ROOT_ID
                            currentFolderId = parent
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = { showNewFolderDialog = true }) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder")
                    }
                    IconButton(onClick = { viewModel.aiOrganizeBookmarks() }, modifier = Modifier.testTag("bookmarks_ai_organize")) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = stringResource(R.string.bookmarks_ai_organize))
                    }
                    IconButton(onClick = { importLauncher.launch(arrayOf("text/html", "application/xml", "text/xml", "*/*")) }) {
                        Icon(Icons.Default.FileUpload, contentDescription = stringResource(R.string.bookmarks_import))
                    }
                    IconButton(onClick = { showExportDialog = true }) {
                        Icon(Icons.Default.FileDownload, contentDescription = stringResource(R.string.bookmarks_export))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.bookmarks_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )

            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
            ) {
                FilterChip(
                    selected = selectedTag == null,
                    onClick = { selectedTag = null },
                    label = { Text("全部") }
                )
                allTags.take(12).forEach { tag ->
                    FilterChip(
                        selected = selectedTag == tag,
                        onClick = { selectedTag = if (selectedTag == tag) null else tag },
                        label = { Text("#$tag") }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { viewModel.aiTagUntaggedBookmarks() },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    label = { Text("AI 打标") }
                )
            }

            if (visibleItems.isEmpty() && ftsResults.isEmpty()) {
                EmptyState(Icons.Default.Bookmark, stringResource(R.string.bookmarks_empty))
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(visibleItems, key = { it.id }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (bm.isFolder) currentFolderId = bm.id
                                        else {
                                            onOpenUrl(bm.url)
                                            onBack()
                                        }
                                    },
                                    onLongClick = {
                                        if (!bm.isFolder) {
                                            PageCaptureService.pinShortcutToHomeScreen(context, bm.url, bm.title, null)
                                            viewModel.showBanner("已添加到桌面快捷方式")
                                        }
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (bm.isFolder) Icons.Default.Folder else Icons.Default.Bookmark,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bm.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!bm.isFolder) {
                                    Text(bm.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val bmTags = tagsMap[bm.id].orEmpty()
                                    if (bmTags.isNotEmpty()) {
                                        Text(
                                            text = bmTags.joinToString("  ") { "#$it" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { editTarget = bm }) {
                                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit), modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    viewModel.runtime.bookmarkRepo.deleteBookmark(bm.id)
                                    viewModel.runtime.bookmarkTagsRepo.removeTagsFor(bm.id)
                                    viewModel.markSyncPendingIfEnabled()
                                }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    if (ftsResults.isNotEmpty()) {
                        item {
                            Text(
                                text = "全文归档命中 (${ftsResults.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                            )
                        }
                        items(ftsResults, key = { it.bookmarkId }) { arch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onOpenUrl(arch.url)
                                        onBack()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(arch.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(arch.content.take(80), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = "新建书签文件夹",
            label = "文件夹名称",
            onConfirm = { name ->
                if (name.isNotBlank()) {
                    scope.launch {
                        viewModel.runtime.bookmarkRepo.createFolder(name, currentFolderId)
                        viewModel.markSyncPendingIfEnabled()
                    }
                }
                showNewFolderDialog = false
            },
            onDismiss = { showNewFolderDialog = false }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("选择导出格式") },
            text = { Text("XBEL 为 Floccus 开源标准格式（保留文件夹与标签），HTML 为通用浏览器书签格式。") },
            confirmButton = {
                TextButton(onClick = {
                    showExportDialog = false
                    exportXbelLauncher.launch("bookmarks.xbel")
                }) { Text("导出 XBEL (Floccus)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExportDialog = false
                    exportHtmlLauncher.launch("csci_bookmarks.html")
                }) { Text("导出 HTML") }
            }
        )
    }

    editTarget?.let { target ->
        var titleInput by remember(target.id) { mutableStateOf(target.title) }
        var urlInput by remember(target.id) { mutableStateOf(target.url) }
        var tagsInput by remember(target.id) { mutableStateOf(tagsMap[target.id].orEmpty().joinToString(", ")) }
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text(if (target.isFolder) "编辑文件夹" else "编辑书签") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!target.isFolder) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            label = { Text("网址") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tagsInput,
                            onValueChange = { tagsInput = it },
                            label = { Text("标签（逗号分隔，如：开发, 工具）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    TextButton(
                        onClick = {
                            editTarget = null
                            moveTarget = target
                        }
                    ) {
                        Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("移动到其他文件夹...")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        if (target.isFolder) {
                            viewModel.runtime.bookmarkRepo.updateFolderTitle(target.id, titleInput)
                        } else {
                            viewModel.runtime.bookmarkRepo.updateBookmark(target.id, titleInput, urlInput)
                            val parsedTags = tagsInput.split(",", "，", "、", ";")
                                .map { it.trim().removePrefix("#") }
                                .filter { it.isNotEmpty() }
                            viewModel.runtime.bookmarkTagsRepo.setTags(target.id, parsedTags)
                        }
                        viewModel.markSyncPendingIfEnabled()
                    }
                    editTarget = null
                }) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    moveTarget?.let { target ->
        val candidateFolders = remember(bookmarks, target.id) {
            bookmarks.filter { it.isFolder && it.id != target.id }
        }
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("移动到文件夹") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().height(260.dp)) {
                    item(key = BookmarkEntity.ROOT_ID) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        viewModel.runtime.bookmarkRepo.moveBookmark(target.id, BookmarkEntity.ROOT_ID)
                                        viewModel.markSyncPendingIfEnabled()
                                    }
                                    moveTarget = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = target.parentId == BookmarkEntity.ROOT_ID, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text("根目录")
                        }
                    }
                    items(candidateFolders, key = { it.id }) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        viewModel.runtime.bookmarkRepo.moveBookmark(target.id, folder.id)
                                        viewModel.markSyncPendingIfEnabled()
                                    }
                                    moveTarget = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = target.parentId == folder.id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(folder.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTarget = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val spacesState by viewModel.spacesState.collectAsStateWithLifecycle()
    val history by viewModel.runtime.historyRepo
        .observeHistory(spacesState.activeSpaceId)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }

    val filtered = remember(history, query) {
        if (query.isBlank()) history
        else history.filter { it.title.contains(query, true) || it.url.contains(query, true) }
    }
    val formatter = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = stringResource(R.string.history_clear))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索历史记录") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            if (filtered.isEmpty()) {
                EmptyState(Icons.Default.History, stringResource(R.string.history_empty))
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filtered, key = { it.id }) { visit ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOpenUrl(visit.url)
                                    onBack()
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = visit.host.take(1).uppercase().ifBlank { "W" },
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(visit.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${formatter.format(Date(visit.visitedAt))} · ${visit.url}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { scope.launch { viewModel.runtime.historyRepo.deleteVisit(visit.id) } }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.history_clear),
            message = "确定清空当前浏览空间的所有历史记录吗？",
            isDestructive = true,
            onConfirm = {
                scope.launch { viewModel.runtime.historyRepo.clearSpaceHistory(spacesState.activeSpaceId) }
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val records by viewModel.downloads.collectAsStateWithLifecycle()
    val mtTasks by viewModel.multiThreadDownloads.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var statusMap by remember { mutableStateOf<Map<Long, Pair<String, Int>>>(emptyMap()) }
    var localFiles by remember { mutableStateOf<List<com.example.services.capture.LocalDownloadFile>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("all") } // all, active, done, apk, local
    var showNewDownloadDialog by remember { mutableStateOf(false) }
    var deleteTaskTarget by remember { mutableStateOf<com.example.services.capture.MultiThreadDownloadTask?>(null) }
    var deleteLocalTarget by remember { mutableStateOf<com.example.services.capture.LocalDownloadFile?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    val formatter = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        return when {
            bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024f * 1024f * 1024f))
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
            bytes >= 1024L -> String.format(Locale.US, "%d KB", bytes / 1024L)
            else -> "$bytes B"
        }
    }

    fun resolveViewUri(uriString: String): android.net.Uri {
        return if (uriString.startsWith("content://")) {
            android.net.Uri.parse(uriString)
        } else {
            androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                java.io.File(uriString)
            )
        }
    }

    fun openDownloadUri(uriString: String, fileName: String, mimeType: String) {
        val isApk = fileName.endsWith(".apk", true)
        runCatching {
            val uri = resolveViewUri(uriString)
            val mime = if (isApk) "application/vnd.android.package-archive" else mimeType.ifBlank { "*/*" }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            viewModel.showBanner("无法直接打开文件：${it.message ?: "请检查权限或文件是否存在"}")
        }
    }

    fun shareDownloadUri(uriString: String, fileName: String, mimeType: String) {
        runCatching {
            val uri = resolveViewUri(uriString)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "分享 $fileName").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            viewModel.showBanner("无法分享此文件：${it.message ?: "文件可能已被移动"}")
        }
    }

    LaunchedEffect(ui.statusBannerMessage) {
        val msg = ui.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(mtTasks.size, refreshTick) {
        localFiles = viewModel.runtime.multiThreadDownloader.scanLocalDownloadedFiles()
    }

    LaunchedEffect(records) {
        if (records.isEmpty()) return@LaunchedEffect
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return@LaunchedEffect
        while (true) {
            val next = HashMap<Long, Pair<String, Int>>()
            var hasActive = false
            records.forEach { rec ->
                runCatching {
                    val cursor = dm.query(DownloadManager.Query().setFilterById(rec.systemDownloadId))
                    cursor?.use { c ->
                        if (c.moveToFirst()) {
                            val stIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                            val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                            val doneIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                            val st = if (stIdx >= 0) c.getInt(stIdx) else -1
                            val total = if (totalIdx >= 0) c.getLong(totalIdx) else -1L
                            val done = if (doneIdx >= 0) c.getLong(doneIdx) else 0L
                            val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
                            if (st != DownloadManager.STATUS_SUCCESSFUL && st != DownloadManager.STATUS_FAILED) {
                                hasActive = true
                            }
                            val label = when (st) {
                                DownloadManager.STATUS_SUCCESSFUL -> "已完成"
                                DownloadManager.STATUS_FAILED -> "失败"
                                DownloadManager.STATUS_PAUSED -> "已暂停"
                                else -> "下载中 $pct%"
                            }
                            next[rec.systemDownloadId] = label to pct
                        }
                    }
                }
            }
            statusMap = next
            if (!hasActive) break
            delay(1200)
        }
    }

    val knownUris = remember(mtTasks) { mtTasks.mapNotNull { it.savedUri.takeIf { u -> u.isNotBlank() } }.toSet() }
    val knownFileNames = remember(mtTasks, records) {
        (mtTasks.filter { it.status == com.example.services.capture.DownloadTaskStatus.COMPLETED }.map { it.fileName } +
            records.map { it.fileName }).toSet()
    }
    val extraLocalFiles = remember(localFiles, knownUris, knownFileNames, activeFilter, searchQuery) {
        val base = if (activeFilter == "local") localFiles
        else localFiles.filter { it.uriString !in knownUris && it.name !in knownFileNames }
        base.filter { f ->
            val matchQ = searchQuery.isBlank() || f.name.contains(searchQuery, true)
            val matchF = when (activeFilter) {
                "all", "done", "local" -> true
                "apk" -> f.name.endsWith(".apk", true)
                else -> false
            }
            matchQ && matchF
        }
    }
    val filteredMtTasks = remember(mtTasks, activeFilter, searchQuery) {
        if (activeFilter == "local") emptyList()
        else mtTasks.filter { t ->
            val matchQ = searchQuery.isBlank() || t.fileName.contains(searchQuery, true) || t.url.contains(searchQuery, true)
            val matchF = when (activeFilter) {
                "all" -> true
                "active" -> t.status != com.example.services.capture.DownloadTaskStatus.COMPLETED
                "done" -> t.status == com.example.services.capture.DownloadTaskStatus.COMPLETED
                "apk" -> t.fileName.endsWith(".apk", true)
                else -> true
            }
            matchQ && matchF
        }
    }
    val filteredRecords = remember(records, statusMap, activeFilter, searchQuery) {
        if (activeFilter == "local") emptyList()
        else records.filter { r ->
            val st = statusMap[r.systemDownloadId]?.first ?: ""
            val matchQ = searchQuery.isBlank() || r.fileName.contains(searchQuery, true) || r.url.contains(searchQuery, true)
            val matchF = when (activeFilter) {
                "all" -> true
                "active" -> st != "已完成"
                "done" -> st == "已完成"
                "apk" -> r.fileName.endsWith(".apk", true)
                else -> true
            }
            matchQ && matchF
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.downloads_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                },
                actions = {
                    IconButton(onClick = { refreshTick++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = "扫描本地下载目录")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showNewDownloadDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "新建下载")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索文件或下载链接...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            ) {
                listOf(
                    "all" to "全部",
                    "active" to "下载中",
                    "done" to "已完成",
                    "apk" to "安装包",
                    "local" to "本地目录 (${localFiles.size})"
                ).forEach { (id, label) ->
                    FilterChip(
                        selected = activeFilter == id,
                        onClick = { activeFilter = id },
                        label = { Text(label) }
                    )
                }
            }

            if (filteredMtTasks.isEmpty() && filteredRecords.isEmpty() && extraLocalFiles.isEmpty()) {
                EmptyState(
                    Icons.Default.Download,
                    if (searchQuery.isBlank() && activeFilter == "all") stringResource(R.string.downloads_empty) else "当前分类下暂无文件",
                    subtitle = "所有文件保存在 Downloads/CSCI 目录，重启应用不会丢失",
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredMtTasks, key = { "mt_${it.id}" }) { task ->
                        val isRunning = task.status == com.example.services.capture.DownloadTaskStatus.RUNNING
                        val isCompleted = task.status == com.example.services.capture.DownloadTaskStatus.COMPLETED
                        val isPaused = task.status == com.example.services.capture.DownloadTaskStatus.PAUSED ||
                            task.status == com.example.services.capture.DownloadTaskStatus.FAILED
                        val fileExists = remember(task.id, task.savedUri, isCompleted, refreshTick) {
                            !isCompleted || task.savedUri.isBlank() || viewModel.runtime.multiThreadDownloader.checkFileExists(task.savedUri)
                        }
                        val speedText = when {
                            !isRunning || task.speedBytesPerSec <= 0L -> ""
                            task.speedBytesPerSec >= 1024L * 1024L -> String.format(Locale.US, " · %.2f MB/s", task.speedBytesPerSec / (1024f * 1024f))
                            else -> String.format(Locale.US, " · %d KB/s", task.speedBytesPerSec / 1024L)
                        }
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (isCompleted) Icons.Default.InsertDriveFile else Icons.Default.Download,
                                        contentDescription = null,
                                        tint = if (fileExists) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(task.fileName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val sizeLabel = if (task.totalBytes > 0) {
                                            if (isCompleted) formatSize(task.totalBytes)
                                            else "${formatSize(task.downloadedBytes)} / ${formatSize(task.totalBytes)}"
                                        } else formatSize(task.downloadedBytes)
                                        val statusLabel = if (isCompleted && !fileExists) "文件已移除" else "${task.status.labelZh}${if (!isCompleted) " (${task.threadCount}线程)" else ""}"
                                        Text(
                                            text = "$statusLabel · $sizeLabel · ${formatter.format(Date(task.createdAt))}$speedText",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isCompleted && !fileExists) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isRunning) {
                                        IconButton(onClick = { viewModel.runtime.multiThreadDownloader.pauseTask(task.id) }) {
                                            Icon(Icons.Default.Pause, contentDescription = "暂停")
                                        }
                                    } else if (isPaused) {
                                        IconButton(onClick = { viewModel.runtime.multiThreadDownloader.startTask(task.id) }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = "继续")
                                        }
                                    }
                                    IconButton(onClick = {
                                        if (isCompleted && fileExists && task.savedUri.isNotBlank()) {
                                            deleteTaskTarget = task
                                        } else {
                                            viewModel.runtime.multiThreadDownloader.removeTask(task.id)
                                        }
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (task.totalBytes > 0 && !isCompleted) {
                                    LinearProgressIndicator(
                                        progress = { task.progressPercent / 100f },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                task.errorMessage?.let { err ->
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                if (task.savedLocation.isNotBlank() && isCompleted && fileExists) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = task.savedLocation,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (task.savedUri.isNotBlank()) {
                                            val isApk = task.fileName.endsWith(".apk", true)
                                            IconButton(onClick = { shareDownloadUri(task.savedUri, task.fileName, task.mimeType) }, modifier = Modifier.size(34.dp)) {
                                                Icon(Icons.Default.Share, contentDescription = "分享", modifier = Modifier.size(16.dp))
                                            }
                                            TextButton(onClick = { openDownloadUri(task.savedUri, task.fileName, task.mimeType) }) {
                                                Text(if (isApk) "安装" else "打开")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(extraLocalFiles, key = { "local_${it.uriString}" }) { file ->
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().clickable { openDownloadUri(file.uriString, file.name, file.mimeType) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${formatSize(file.sizeBytes)} · ${formatter.format(Date(file.modifiedAtMs))} · 本地文件",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val isApk = file.name.endsWith(".apk", true)
                                IconButton(onClick = { shareDownloadUri(file.uriString, file.name, file.mimeType) }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.Share, contentDescription = "分享", modifier = Modifier.size(16.dp))
                                }
                                TextButton(onClick = { openDownloadUri(file.uriString, file.name, file.mimeType) }) {
                                    Text(if (isApk) "安装" else "打开")
                                }
                                IconButton(onClick = { deleteLocalTarget = file }) {
                                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    items(filteredRecords, key = { it.systemDownloadId }) { item ->
                        val statusText = statusMap[item.systemDownloadId]?.first ?: "已入队"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                                    val uri = dm?.getUriForDownloadedFile(item.systemDownloadId)
                                    if (uri != null) {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.fileName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$statusText · ${item.url}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (statusText == "失败") {
                                TextButton(onClick = { viewModel.retryDownload(item) }) {
                                    Text("重试")
                                }
                            }
                            IconButton(onClick = { scope.launch { viewModel.runtime.downloadRepo.deleteRecord(item.systemDownloadId) } }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    deleteTaskTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTaskTarget = null },
            title = { Text("删除下载任务") },
            text = { Text("是否同时从手机存储删除「${target.fileName}」？") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.runtime.multiThreadDownloader.removeTask(target.id, deleteLocalFile = true)
                    refreshTick++
                    deleteTaskTarget = null
                    viewModel.showBanner("已删除记录与本地文件")
                }) { Text("同时删除文件", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        viewModel.runtime.multiThreadDownloader.removeTask(target.id, deleteLocalFile = false)
                        deleteTaskTarget = null
                    }) { Text("仅删记录") }
                    TextButton(onClick = { deleteTaskTarget = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            }
        )
    }

    deleteLocalTarget?.let { file ->
        ConfirmDialog(
            title = "删除本地文件",
            message = "确定删除「${file.name}」吗？此操作无法撤销。",
            isDestructive = true,
            onConfirm = {
                val ok = viewModel.runtime.multiThreadDownloader.deleteFileByUri(file.uriString)
                refreshTick++
                deleteLocalTarget = null
                viewModel.showBanner(if (ok) "已删除文件" else "删除失败（可能无权限或文件不存在）")
            },
            onDismiss = { deleteLocalTarget = null }
        )
    }

    if (showNewDownloadDialog) {
        var urlInput by remember { mutableStateOf("") }
        var nameInput by remember { mutableStateOf("") }
        var threads by remember { mutableStateOf(viewModel.settings.value.downloadThreadCount) }
        AlertDialog(
            onDismissRequest = { showNewDownloadDialog = false },
            title = { Text("新建多线程下载") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("下载链接 (支持 http / https / thunder://)") },
                        placeholder = { Text("粘贴直链或迅雷链接") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("文件名（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("线程：", style = MaterialTheme.typography.labelMedium)
                        listOf(1, 2, 4, 8).forEach { t ->
                            FilterChip(
                                selected = threads == t,
                                onClick = { threads = t },
                                label = { Text("${t}x") }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val created = viewModel.runtime.multiThreadDownloader.enqueue(
                        rawUrl = urlInput,
                        overrideFileName = nameInput,
                        threads = threads
                    )
                    if (created == null) {
                        viewModel.showBanner("暂不支持直接解析此链接，仅支持 http / https / thunder://")
                    }
                    showNewDownloadDialog = false
                }) { Text("开始下载") }
            },
            dismissButton = {
                TextButton(onClick = { showNewDownloadDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingListScreen(
    viewModel: BrowserViewModel,
    onBack: () -> Unit
) {
    val items by viewModel.readingList.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.reading_list_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        }
    ) { padding ->
        if (items.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.reading_list_empty), modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { viewModel.runtime.readingListRepo.markRead(item.id, true) }
                                viewModel.openReadingListItem(item.snapshotPath, item.url)
                                onBack()
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (item.isRead) FontWeight.Normal else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (item.snapshotPath.isNotBlank()) "已离线缓存 · ${item.url}" else item.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { scope.launch { viewModel.runtime.readingListRepo.deleteItem(item) } }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
