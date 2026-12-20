package com.example.data.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tab_sessions")
data class TabSessionEntity(
    @PrimaryKey val id: String,
    val spaceId: String,
    val url: String,
    val title: String,
    val isHome: Boolean = false,
    val isPinned: Boolean = false,
    val groupName: String? = null,
    val desktopMode: Boolean = false,
    val position: Int = 0,
    val lastActiveAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "recently_closed_tabs")
data class RecentlyClosedTabEntity(
    @PrimaryKey val id: String,
    val spaceId: String,
    val url: String,
    val title: String,
    val closedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "bookmarks",
    indices = [
        Index(value = ["parentId"]),
        Index(value = ["url"]),
        Index(value = ["deletedAt"])
    ]
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val parentId: String = ROOT_ID,
    val isFolder: Boolean = false,
    val title: String,
    val url: String = "",
    val scope: String = SCOPE_NORMAL, // "normal" or "private"
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
    val syncId: String = id
) {
    companion object {
        const val ROOT_ID = "root"
        const val IMPORTED_FOLDER_ID = "imported_bookmarks"
        const val SCOPE_NORMAL = "normal"
        const val SCOPE_PRIVATE = "private"
    }
}

@Entity(
    tableName = "bookmark_archives",
    indices = [Index(value = ["bookmarkId"], unique = true)]
)
data class BookmarkArchiveEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Int = 0,
    val bookmarkId: String,
    val url: String,
    val title: String,
    val content: String,
    val archivedAt: Long = System.currentTimeMillis()
)

@Fts4(contentEntity = BookmarkArchiveEntity::class)
@Entity(tableName = "bookmark_archive_fts")
data class BookmarkArchiveFtsEntity(
    val title: String,
    val url: String,
    val content: String
)

@Entity(
    tableName = "history_visits",
    indices = [
        Index(value = ["spaceId", "visitedAt"]),
        Index(value = ["url"])
    ]
)
data class HistoryVisitEntity(
    @PrimaryKey val id: String,
    val spaceId: String,
    val url: String,
    val title: String,
    val host: String,
    val visitedAt: Long = System.currentTimeMillis(),
    val syncMutationId: String? = null,
    val synced: Boolean = false
)

@Entity(tableName = "search_query_history")
data class SearchQueryHistoryEntity(
    @PrimaryKey val query: String,
    val spaceId: String,
    val lastUsedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "shortcuts")
data class ShortcutEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reading_list")
data class ReadingListEntity(
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val excerpt: String = "",
    val snapshotPath: String = "",
    val savedAt: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
)

@Entity(tableName = "download_records")
data class DownloadRecordEntity(
    @PrimaryKey val systemDownloadId: Long,
    val url: String,
    val fileName: String,
    val mimeType: String,
    val localUri: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
