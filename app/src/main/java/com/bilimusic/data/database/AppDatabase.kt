package com.bilimusic.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.bilimusic.data.model.*

@Database(
    entities = [
        Music::class,
        Playlist::class,
        PlaylistSong::class,
        SearchHistory::class,
        DownloadTask::class,
        RecentPlay::class,
        DownloadedSong::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun musicDao(): MusicDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        // v5 -> v6：新增 downloaded_song 表（已下载标记，独立于下载记录）
        private val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `downloaded_song` (`songId` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `coverUrl` TEXT, `url` TEXT, `bvid` TEXT, `neteaseId` INTEGER NOT NULL, `source` TEXT NOT NULL, `duration` INTEGER NOT NULL, `downloadedAt` INTEGER NOT NULL, PRIMARY KEY(`songId`))")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "bilimusic.db"
                )
                    .addMigrations(MIGRATION_5_6)
                    // 兜底：v1~v4 的旧库没有可用迁移路径时，直接重建（避免升级崩溃）。
                    // 仅影响极老版本升级，且比闪退可恢复；现代版本均走 MIGRATION_5_6。
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
