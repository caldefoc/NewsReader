package com.newsreader.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

/** The two things Stage 8 downloads on request: an image or a playable media file. */
enum class DownloadKind { IMAGE, MEDIA }

/**
 * Lifecycle of one stored file. Persisted by name, so the SQL strings in [com.newsreader.data.dao.DownloadDao]
 * and the converter below have to stay in sync.
 */
enum class DownloadStatus { PENDING, DOWNLOADING, COMPLETE, FAILED }

/** Room stores these two enums as their names; TEXT keeps the hand-written migration readable. */
class DownloadConverters {
    @TypeConverter
    fun kindToString(value: DownloadKind): String = value.name

    @TypeConverter
    fun stringToKind(value: String): DownloadKind =
        runCatching { DownloadKind.valueOf(value) }.getOrDefault(DownloadKind.MEDIA)

    @TypeConverter
    fun statusToString(value: DownloadStatus): String = value.name

    @TypeConverter
    fun stringToStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.FAILED)
}

/**
 * One explicitly requested offline file. Rows are created only by [com.newsreader.data.download.DownloadScheduler]
 * when the user asks to keep an article; background feed sync never touches this table.
 *
 * `bytes` counts only a completed file, which is what makes `SUM(bytes)` an honest "space used" figure:
 * an in-flight or failed request must not be reported as storage the user has to manage.
 */
@Entity(
    tableName = "downloads",
    foreignKeys = [
        ForeignKey(
            entity = Article::class,
            parentColumns = ["id"],
            childColumns = ["articleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["articleId", "url"], unique = true),
        Index(value = ["articleId"]),
        Index(value = ["status"])
    ]
)
data class DownloadItem(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val articleId: Long,
    val url: String,
    val kind: DownloadKind,
    val mimeType: String = "",
    /** Absolute path of the completed file inside the app's private storage; null until complete. */
    val localPath: String? = null,
    val status: DownloadStatus = DownloadStatus.PENDING,
    /** Completed size in bytes; 0 while pending, downloading or failed. */
    val bytes: Long = 0,
    /** Human-readable reason for the most recent failure, null when there is none. */
    val error: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0
)
