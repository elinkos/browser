package com.example.data.repository

import android.content.Context
import com.example.common.UrlUtils
import com.example.data.room.BookmarkArchiveDao
import com.example.data.room.BookmarkArchiveEntity
import com.example.data.room.BookmarkDao
import com.example.data.room.BookmarkEntity
import com.example.data.room.DownloadDao
import com.example.data.room.DownloadRecordEntity
import com.example.data.room.HistoryDao
import com.example.data.room.HistoryVisitEntity
import com.example.data.room.ReadingListDao
import com.example.data.room.ReadingListEntity
import com.example.data.room.RecentlyClosedDao
import com.example.data.room.RecentlyClosedTabEntity
import com.example.data.room.SearchHistoryDao
import com.example.data.room.SearchQueryHistoryEntity
import com.example.data.room.ShortcutDao
import com.example.data.room.ShortcutEntity
import com.example.data.room.TabSessionDao
import com.example.data.room.TabSessionEntity
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID

class BookmarkRepository(
    private val bookmarkDao: BookmarkDao,
    private val archiveDao: BookmarkArchiveDao,
) {
    val activeBookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeActiveBookmarks()

    suspend fun getAllActive(): List<BookmarkEntity> = bookmarkDao.getAllActive()
    suspend fun getAllIncludingTombstones(): List<BookmarkEntity> = bookmarkDao.getAllIncludingTombstones()
    suspend fun isBookmarked(url: String): Boolean = bookmarkDao.findByUrl(url) != null

    suspend fun toggleBookmark(title: String, url: String, scope: String = BookmarkEntity.SCOPE_NORMAL, extractedText: String = ""): Boolean {
        val existing = bookmarkDao.findByUrl(url)
        return if (existing != null) {
            bookmarkDao.softDelete(existing.id)
            archiveDao.deleteForBookmark(existing.id)
            false
        } else {
            val id = UUID.randomUUID().toString()
            val cleanTitle = title.ifBlank { UrlUtils.extractHost(url).ifBlank { url } }
            bookmarkDao.upsert(
                BookmarkEntity(
                    id = id,
                    parentId = BookmarkEntity.ROOT_ID,
                    isFolder = false,
                    title = cleanTitle,
                    url = url,
                    scope = scope
                )
            )
            if (extractedText.isNotBlank()) {
                archiveBookmarkContent(id, url, cleanTitle, extractedText)
            }
            true
        }
    }

    suspend fun createFolder(title: String, parentId: String = BookmarkEntity.ROOT_ID): BookmarkEntity {
        val entity = BookmarkEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            isFolder = true,
            title = title.trim()
        )
        bookmarkDao.upsert(entity)
        return entity
    }

    suspend fun moveBookmark(id: String, newParentId: String) {
        val current = bookmarkDao.getAllActive().find { it.id == id } ?: return
        bookmarkDao.upsert(current.copy(parentId = newParentId, updatedAt = System.currentTimeMillis()))
    }

    suspend fun updateBookmark(id: String, newTitle: String, newUrl: String) {
        val current = bookmarkDao.getAllActive().find { it.id == id } ?: return
        val cleanTitle = newTitle.trim().ifBlank { current.title }
        val cleanUrl = if (current.isFolder) "" else newUrl.trim().ifBlank { current.url }
        bookmarkDao.upsert(
            current.copy(
                title = cleanTitle,
                url = cleanUrl,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateFolderTitle(id: String, newTitle: String) {
        val current = bookmarkDao.getAllActive().find { it.id == id } ?: return
        val cleanTitle = newTitle.trim().ifBlank { current.title }
        bookmarkDao.upsert(current.copy(title = cleanTitle, updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteBookmark(id: String) {
        bookmarkDao.softDelete(id)
        archiveDao.deleteForBookmark(id)
    }

    suspend fun importBookmarks(items: List<BookmarkEntity>) {
        if (items.isEmpty()) return
        val hasImportedFolder = bookmarkDao.getAllActive().any { it.id == BookmarkEntity.IMPORTED_FOLDER_ID }
        if (!hasImportedFolder) {
            bookmarkDao.upsert(
                BookmarkEntity(
                    id = BookmarkEntity.IMPORTED_FOLDER_ID,
                    parentId = BookmarkEntity.ROOT_ID,
                    isFolder = true,
                    title = "导入的书签"
                )
            )
        }
        bookmarkDao.upsertAll(items)
    }

    suspend fun replaceAllFromSync(items: List<BookmarkEntity>) {
        bookmarkDao.upsertAll(items)
    }

    suspend fun archiveBookmarkContent(bookmarkId: String, url: String, title: String, rawText: String) {
        val clipped = rawText.trim().take(40_000)
        if (clipped.isBlank()) return
        archiveDao.upsertArchive(
            BookmarkArchiveEntity(
                bookmarkId = bookmarkId,
                url = url,
                title = title,
                content = clipped
            )
        )
    }

    suspend fun searchBookmarks(query: String): List<BookmarkEntity> = bookmarkDao.searchBookmarks(query)

    suspend fun searchArchiveFts(rawQuery: String): List<BookmarkArchiveEntity> {
        val tokens = rawQuery.trim()
            .split(Regex("\\s+"))
            .map { it.replace(Regex("[\"'*():]"), "").trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val ftsQuery = tokens.joinToString(" AND ") { "$it*" }
        return runCatching { archiveDao.searchFts(ftsQuery) }.getOrDefault(emptyList())
    }

    suspend fun clearArchives() = archiveDao.clearAll()
}

class HistoryRepository(
    private val historyDao: HistoryDao,
    private val searchHistoryDao: SearchHistoryDao
) {
    fun observeHistory(spaceId: String): Flow<List<HistoryVisitEntity>> = historyDao.observeHistory(spaceId)

    suspend fun recordVisit(spaceId: String, url: String, title: String) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("csci")) return
        historyDao.insertVisit(
            HistoryVisitEntity(
                id = UUID.randomUUID().toString(),
                spaceId = spaceId,
                url = url,
                title = title.ifBlank { UrlUtils.extractHost(url).ifBlank { url } },
                host = UrlUtils.extractHost(url),
                syncMutationId = "h1m_${UUID.randomUUID().toString().take(12)}"
            )
        )
    }

    suspend fun recordSearchQuery(spaceId: String, query: String) {
        val clean = query.trim()
        if (clean.isBlank()) return
        searchHistoryDao.upsert(SearchQueryHistoryEntity(query = clean, spaceId = spaceId))
    }

    suspend fun searchHistory(spaceId: String, query: String): List<HistoryVisitEntity> =
        historyDao.searchUniqueHistory(spaceId, query, limit = 10)

    suspend fun getRecentUniqueVisits(spaceId: String, limit: Int = 10): List<HistoryVisitEntity> =
        historyDao.getRecentUniqueVisits(spaceId, limit)

    suspend fun suggestSearchQueries(spaceId: String, prefix: String): List<SearchQueryHistoryEntity> =
        if (prefix.isBlank()) searchHistoryDao.getRecentQueries(spaceId, limit = 6)
        else searchHistoryDao.suggestQueries(spaceId, prefix)

    suspend fun getUnsyncedVisits(limit: Int = 200): List<HistoryVisitEntity> =
        historyDao.getUnsyncedVisits(limit)

    suspend fun markSynced(ids: List<String>) = historyDao.markSynced(ids)

    suspend fun insertFromSync(visits: List<HistoryVisitEntity>) = historyDao.insertAll(visits)

    suspend fun deleteVisit(id: String) = historyDao.deleteVisit(id)

    suspend fun clearSpaceHistory(spaceId: String) {
        historyDao.clearSpaceHistory(spaceId)
        searchHistoryDao.clearSpace(spaceId)
    }

    suspend fun clearAllHistory() = historyDao.clearAllHistory()
}

class ReadingListRepository(
    private val context: Context,
    private val readingListDao: ReadingListDao
) {
    val items: Flow<List<ReadingListEntity>> = readingListDao.observeAll()

    val snapshotsDir: File
        get() = File(context.filesDir, "reading_list").apply { mkdirs() }

    suspend fun saveItem(url: String, title: String, excerpt: String, snapshotPath: String) {
        readingListDao.upsert(
            ReadingListEntity(
                id = UUID.randomUUID().toString(),
                url = url,
                title = title.ifBlank { url },
                excerpt = excerpt.take(240),
                snapshotPath = snapshotPath
            )
        )
    }

    suspend fun deleteItem(item: ReadingListEntity) {
        if (item.snapshotPath.isNotBlank()) {
            runCatching { File(item.snapshotPath).delete() }
        }
        readingListDao.deleteById(item.id)
    }

    suspend fun markRead(id: String, isRead: Boolean) = readingListDao.markRead(id, isRead)
}

class ShortcutRepository(private val shortcutDao: ShortcutDao) {
    val shortcuts: Flow<List<ShortcutEntity>> = shortcutDao.observeShortcuts()

    suspend fun seedDefaultsIfEmpty() {
        if (shortcutDao.count() > 0) return
        val defaults = listOf(
            ShortcutEntity("sc_bing", "Bing", "https://www.bing.com", 0),
            ShortcutEntity("sc_wiki", "Wikipedia", "https://www.wikipedia.org", 1),
            ShortcutEntity("sc_github", "GitHub", "https://github.com", 2),
            ShortcutEntity("sc_mdn", "MDN Docs", "https://developer.mozilla.org", 3),
        )
        shortcutDao.upsertAll(defaults)
    }

    suspend fun addShortcut(title: String, url: String) {
        val cleanUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        shortcutDao.upsert(
            ShortcutEntity(
                id = UUID.randomUUID().toString(),
                title = title.trim().ifEmpty { UrlUtils.extractHost(cleanUrl) },
                url = cleanUrl,
                position = shortcutDao.count()
            )
        )
    }

    suspend fun deleteShortcut(id: String) = shortcutDao.deleteById(id)
}

class TabSessionRepository(
    private val tabSessionDao: TabSessionDao,
    private val recentlyClosedDao: RecentlyClosedDao
) {
    suspend fun getTabsForSpace(spaceId: String): List<TabSessionEntity> = tabSessionDao.getTabsForSpace(spaceId)

    suspend fun saveTabsForSpace(spaceId: String, tabs: List<TabSessionEntity>) {
        tabSessionDao.clearSpaceTabs(spaceId)
        if (tabs.isNotEmpty()) tabSessionDao.upsertTabs(tabs)
    }

    fun observeRecentlyClosed(spaceId: String): Flow<List<RecentlyClosedTabEntity>> =
        recentlyClosedDao.observeRecent(spaceId)

    suspend fun pushRecentlyClosed(spaceId: String, url: String, title: String) {
        if (url.isBlank() || url.startsWith("about:")) return
        recentlyClosedDao.insert(
            RecentlyClosedTabEntity(
                id = UUID.randomUUID().toString(),
                spaceId = spaceId,
                url = url,
                title = title.ifBlank { url }
            )
        )
        recentlyClosedDao.trimToTen(spaceId)
    }

    suspend fun consumeRecentlyClosed(id: String) = recentlyClosedDao.deleteById(id)
    suspend fun clearSpaceRecentlyClosed(spaceId: String) = recentlyClosedDao.clearSpace(spaceId)
    suspend fun clearSpaceTabs(spaceId: String) = tabSessionDao.clearSpaceTabs(spaceId)
}

class DownloadRepository(private val downloadDao: DownloadDao) {
    val records: Flow<List<DownloadRecordEntity>> = downloadDao.observeDownloads()

    suspend fun addRecord(systemDownloadId: Long, url: String, fileName: String, mimeType: String) {
        downloadDao.insert(
            DownloadRecordEntity(
                systemDownloadId = systemDownloadId,
                url = url,
                fileName = fileName,
                mimeType = mimeType
            )
        )
    }

    suspend fun deleteRecord(systemDownloadId: Long) = downloadDao.deleteById(systemDownloadId)
}
