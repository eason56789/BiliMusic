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
        DownloadedSong::class,
        LyricOffset::class
    ],
    version = 8,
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

        // v6 -> v7：对齐桌面端数据模型
        //  · music 增加多音源字段（album/vipOnly/keepMeta/qq/kugou/qishui 标识/favCount/lyricChecked）
        //  · playlist 增加多平台远端歌单 id、增量同步快照 syncedIds、来源标记、隐藏标记
        //  · 新增 lyric_offset 表（每首歌独立歌词偏移，桌面 lyricOffsets）
        private val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `music` ADD COLUMN `album` TEXT")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `vipOnly` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `keepMeta` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `qqMid` TEXT")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `qqId` INTEGER")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `kugouHash` TEXT")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `kugouMixId` TEXT")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `kugouAlbumId` TEXT")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `qishuiId` TEXT")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `favCount` INTEGER")
                db.execSQL("ALTER TABLE `music` ADD COLUMN `lyricChecked` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `qqPlaylistId` TEXT")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `kugouPlaylistId` TEXT")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `qishuiPlaylistId` TEXT")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `syncedIds` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `sourcePlatform` TEXT")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `sourceId` TEXT")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `hidden` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `playlist` ADD COLUMN `biliHistory` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("CREATE TABLE IF NOT EXISTS `lyric_offset` (`songId` TEXT NOT NULL, `offsetMs` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`songId`))")
            }
        }

        // v7 -> v8：独立收藏标记（此前「我的收藏」直接复用本地曲库，取消收藏会误删曲目）
        //  · music 增加 favorite 列，收藏只是标记，不再等价于「在库里」
        private val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `music` ADD COLUMN `favorite` INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "bilimusic.db"
                )
                    .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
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
