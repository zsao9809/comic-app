package com.baimiao.reader.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        LibraryEntity::class,
        HistoryEntity::class,
        ChapterProgressEntity::class,
        DownloadEntity::class,
        SearchHistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class BaimiaoDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun historyDao(): HistoryDao
    abstract fun chapterProgressDao(): ChapterProgressDao
    abstract fun downloadDao(): DownloadDao
    abstract fun searchHistoryDao(): SearchHistoryDao

    companion object {
        const val NAME = "baimiao.db"

        fun build(context: Context): BaimiaoDatabase = Room.databaseBuilder(
            context.applicationContext,
            BaimiaoDatabase::class.java,
            NAME,
        ).fallbackToDestructiveMigrationOnDowngrade().build()
    }
}
