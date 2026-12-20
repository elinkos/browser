package com.example.data.room

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TabSessionEntity::class,
        RecentlyClosedTabEntity::class,
        BookmarkEntity::class,
        BookmarkArchiveEntity::class,
        BookmarkArchiveFtsEntity::class,
        HistoryVisitEntity::class,
        SearchQueryHistoryEntity::class,
        ShortcutEntity::class,
        ReadingListEntity::class,
        DownloadRecordEntity::class,
    ],
    version = 1,
    exportSchema = false
)
abstract class CsciDatabase : RoomDatabase() {
    abstract fun tabSessionDao(): TabSessionDao
    abstract fun recentlyClosedDao(): RecentlyClosedDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun bookmarkArchiveDao(): BookmarkArchiveDao
    abstract fun historyDao(): HistoryDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun shortcutDao(): ShortcutDao
    abstract fun readingListDao(): ReadingListDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun build(context: Context): CsciDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                CsciDatabase::class.java,
                "csci_browser.db"
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
