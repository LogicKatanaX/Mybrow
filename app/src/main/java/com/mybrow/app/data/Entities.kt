package com.mybrow.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    MERGING,
    COMPLETED,
    FAILED,
    CANCELED
}

enum class DownloadType {
    DIRECT,
    HLS,
    DASH
}

enum class DownloadCategory {
    VIDEO,
    DOCUMENT,
    ARCHIVE,
    APK,
    IMAGE,
    OTHER;

    companion object {
        fun fromFileNameAndMime(fileName: String, mimeType: String?): DownloadCategory {
            val lowerName = fileName.lowercase()
            val lowerMime = mimeType?.lowercase().orEmpty()
            return when {
                lowerMime.startsWith("video/") ||
                    lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") ||
                    lowerName.endsWith(".webm") || lowerName.endsWith(".mov") ||
                    lowerName.endsWith(".avi") -> VIDEO
                lowerMime.startsWith("image/") ||
                    lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
                    lowerName.endsWith(".png") || lowerName.endsWith(".webp") ||
                    lowerName.endsWith(".gif") -> IMAGE
                lowerName.endsWith(".apk") || lowerMime == "application/vnd.android.package-archive" -> APK
                lowerName.endsWith(".zip") || lowerName.endsWith(".rar") ||
                    lowerName.endsWith(".7z") || lowerName.endsWith(".tar") ||
                    lowerName.endsWith(".gz") -> ARCHIVE
                lowerMime.startsWith("application/pdf") || lowerMime.startsWith("text/") ||
                    lowerName.endsWith(".pdf") || lowerName.endsWith(".doc") ||
                    lowerName.endsWith(".docx") || lowerName.endsWith(".txt") ||
                    lowerName.endsWith(".epub") -> DOCUMENT
                else -> OTHER
            }
        }
    }
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val finalUrl: String = url,
    val fileName: String,
    val mimeType: String = "application/octet-stream",
    val category: DownloadCategory = DownloadCategory.OTHER,
    val type: DownloadType = DownloadType.DIRECT,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val threadCount: Int = 4,
    val supportsRange: Boolean = false,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null,
    val qualityLabel: String? = null,
    val audioUrl: String? = null,
    val tempDir: String,
    val contentUri: String? = null,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "download_chunks",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["downloadId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("downloadId")]
)
data class DownloadChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val downloadId: Long,
    val chunkIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val completed: Boolean = false
)

@Entity(tableName = "site_rules")
data class SiteRuleEntity(
    @PrimaryKey val host: String,
    val adBlockEnabled: Boolean = true,
    val antiAdblockEnabled: Boolean = true,
    val popupGuardEnabled: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "bookmarks", indices = [Index(value = ["url"], unique = true)])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)
