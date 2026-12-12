package com.mybrow.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class MybrowConverters {
    @TypeConverter
    fun fromStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus = DownloadStatus.valueOf(value)

    @TypeConverter
    fun fromType(value: DownloadType): String = value.name

    @TypeConverter
    fun toType(value: String): DownloadType = DownloadType.valueOf(value)

    @TypeConverter
    fun fromCategory(value: DownloadCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): DownloadCategory = DownloadCategory.valueOf(value)
}

@Database(
    entities = [
        DownloadEntity::class,
        DownloadChunkEntity::class,
        SiteRuleEntity::class,
        BookmarkEntity::class,
        HistoryEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(MybrowConverters::class)
abstract class MybrowDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun siteRuleDao(): SiteRuleDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao

    companion object {
        @Volatile
        private var INSTANCE: MybrowDatabase? = null

        fun getInstance(context: Context): MybrowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MybrowDatabase::class.java,
                    "mybrow.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
