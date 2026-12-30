package com.example.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TabSessionDao {
    @Query("SELECT * FROM tab_sessions WHERE spaceId = :spaceId ORDER BY isPinned DESC, position ASC")
    suspend fun getTabsForSpace(spaceId: String): List<TabSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTabs(tabs: List<TabSessionEntity>)

    @Query("DELETE FROM tab_sessions WHERE spaceId = :spaceId")
    suspend fun clearSpaceTabs(spaceId: String)

    @Query("DELETE FROM tab_sessions WHERE id = :id")
    suspend fun deleteTab(id: String)

    @Transaction
    suspend fun replaceSpaceTabs(spaceId: String, tabs: List<TabSessionEntity>) {
        clearSpaceTabs(spaceId)
        if (tabs.isNotEmpty()) upsertTabs(tabs)
    }
}

@Dao
interface RecentlyClosedDao {
    @Query("SELECT * FROM recently_closed_tabs WHERE spaceId = :spaceId ORDER BY closedAt DESC LIMIT 10")
    fun observeRecent(spaceId: String): Flow<List<RecentlyClosedTabEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(tab: RecentlyClosedTabEntity)

    @Query("DELETE FROM recently_closed_tabs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM recently_closed_tabs WHERE spaceId = :spaceId AND id NOT IN (SELECT id FROM recently_closed_tabs WHERE spaceId = :spaceId ORDER BY closedAt DESC LIMIT 10)")
    suspend fun trimToTen(spaceId: String)

    @Query("DELETE FROM recently_closed_tabs WHERE spaceId = :spaceId")
    suspend fun clearSpace(spaceId: String)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE deletedAt IS NULL ORDER BY isFolder DESC, position ASC, createdAt DESC")
    fun observeActiveBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE deletedAt IS NULL")
    suspend fun getAllActive(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllIncludingTombstones(): List<BookmarkEntity>

    @Query("SELECT * FROM bookmarks WHERE url = :url AND deletedAt IS NULL AND isFolder = 0 LIMIT 1")
    suspend fun findByUrl(url: String): BookmarkEntity?

    @Query("SELECT * FROM bookmarks WHERE deletedAt IS NULL AND isFolder = 0 AND (title LIKE '%' || :query || '%' OR url LIKE '%' || :query || '%') LIMIT 12")
    suspend fun searchBookmarks(query: String): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<BookmarkEntity>)

    @Query("UPDATE bookmarks SET deletedAt = :deletedAt, updatedAt = :deletedAt WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM bookmarks WHERE deletedAt IS NOT NULL AND deletedAt < :beforeMs")
    suspend fun purgeTombstonesOlderThan(beforeMs: Long)
}

@Dao
interface BookmarkArchiveDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArchive(archive: BookmarkArchiveEntity)

    @Query("DELETE FROM bookmark_archives WHERE bookmarkId = :bookmarkId")
    suspend fun deleteForBookmark(bookmarkId: String)

    @Query("DELETE FROM bookmark_archives")
    suspend fun clearAll()

    @Query(
        """
        SELECT ba.* FROM bookmark_archives ba
        JOIN bookmark_archive_fts fts ON ba.rowid = fts.rowid
        WHERE bookmark_archive_fts MATCH :ftsQuery
        LIMIT 20
        """
    )
    suspend fun searchFts(ftsQuery: String): List<BookmarkArchiveEntity>
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history_visits WHERE spaceId = :spaceId ORDER BY visitedAt DESC LIMIT 500")
    fun observeHistory(spaceId: String): Flow<List<HistoryVisitEntity>>

    @Query("SELECT * FROM history_visits WHERE spaceId = :spaceId AND (title LIKE '%' || :query || '%' OR url LIKE '%' || :query || '%') ORDER BY visitedAt DESC LIMIT 12")
    suspend fun searchHistory(spaceId: String, query: String): List<HistoryVisitEntity>

    @Query(
        """
        SELECT * FROM history_visits
        WHERE spaceId = :spaceId AND (title LIKE '%' || :query || '%' OR url LIKE '%' || :query || '%')
        GROUP BY url
        ORDER BY MAX(visitedAt) DESC
        LIMIT :limit
        """
    )
    suspend fun searchUniqueHistory(spaceId: String, query: String, limit: Int = 10): List<HistoryVisitEntity>

    @Query(
        """
        SELECT * FROM history_visits
        WHERE spaceId = :spaceId
        GROUP BY url
        ORDER BY MAX(visitedAt) DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentUniqueVisits(spaceId: String, limit: Int = 10): List<HistoryVisitEntity>

    @Query("SELECT * FROM history_visits WHERE synced = 0 ORDER BY visitedAt ASC LIMIT :limit")
    suspend fun getUnsyncedVisits(limit: Int): List<HistoryVisitEntity>

    @Query("UPDATE history_visits SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVisit(visit: HistoryVisitEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(visits: List<HistoryVisitEntity>)

    @Query("DELETE FROM history_visits WHERE id = :id")
    suspend fun deleteVisit(id: String)

    @Query("DELETE FROM history_visits WHERE spaceId = :spaceId")
    suspend fun clearSpaceHistory(spaceId: String)

    @Query("DELETE FROM history_visits")
    suspend fun clearAllHistory()
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_query_history WHERE spaceId = :spaceId AND `query` LIKE '%' || :prefix || '%' ORDER BY lastUsedAt DESC LIMIT 8")
    suspend fun suggestQueries(spaceId: String, prefix: String): List<SearchQueryHistoryEntity>

    @Query("SELECT * FROM search_query_history WHERE spaceId = :spaceId ORDER BY lastUsedAt DESC LIMIT :limit")
    suspend fun getRecentQueries(spaceId: String, limit: Int = 6): List<SearchQueryHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SearchQueryHistoryEntity)

    @Query("DELETE FROM search_query_history WHERE spaceId = :spaceId")
    suspend fun clearSpace(spaceId: String)
}

@Dao
interface ShortcutDao {
    @Query("SELECT * FROM shortcuts ORDER BY position ASC, createdAt ASC")
    fun observeShortcuts(): Flow<List<ShortcutEntity>>

    @Query("SELECT COUNT(*) FROM shortcuts")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shortcut: ShortcutEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(shortcuts: List<ShortcutEntity>)

    @Query("DELETE FROM shortcuts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ReadingListDao {
    @Query("SELECT * FROM reading_list ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<ReadingListEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ReadingListEntity)

    @Query("DELETE FROM reading_list WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE reading_list SET isRead = :isRead WHERE id = :id")
    suspend fun markRead(id: String, isRead: Boolean)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_records ORDER BY createdAt DESC")
    fun observeDownloads(): Flow<List<DownloadRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: DownloadRecordEntity)

    @Query("DELETE FROM download_records WHERE systemDownloadId = :id")
    suspend fun deleteById(id: Long)
}
