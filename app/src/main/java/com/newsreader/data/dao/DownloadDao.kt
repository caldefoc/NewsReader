package com.newsreader.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

/**
 * Storage for user-requested offline files.
 *
 * Status literals are written as SQL strings on purpose: the entity's converter persists the enum name,
 * and spelling the names here keeps each transition an atomic single statement. The status guards
 * (`AND status = 'PENDING'`, `AND status = 'DOWNLOADING'`) are what stop a late worker callback from
 * overwriting a newer decision, such as a user removal followed by a fresh request.
 */
@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads WHERE articleId = :articleId ORDER BY id")
    suspend fun getByArticle(articleId: Long): List<DownloadItem>

    @Query("SELECT * FROM downloads WHERE articleId = :articleId ORDER BY id")
    fun observeByArticle(articleId: Long): Flow<List<DownloadItem>>

    @Query("SELECT * FROM downloads WHERE articleId = :articleId AND url = :url LIMIT 1")
    suspend fun getByUrl(articleId: Long, url: String): DownloadItem?

    @Query("SELECT * FROM downloads WHERE articleId = :articleId AND status = 'PENDING' ORDER BY id LIMIT 1")
    suspend fun nextPending(articleId: Long): DownloadItem?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: DownloadItem): Long

    @Query(
        "UPDATE downloads SET status = 'DOWNLOADING', error = NULL, updatedAt = :now " +
            "WHERE id = :id AND status = 'PENDING'"
    )
    suspend fun markDownloading(id: Long, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'COMPLETE', localPath = :localPath, bytes = :bytes, " +
            "error = NULL, updatedAt = :now WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun markComplete(id: Long, localPath: String, bytes: Long, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'FAILED', error = :error, updatedAt = :now " +
            "WHERE id = :id AND status = 'PENDING'"
    )
    suspend fun markAdmissionFailed(id: Long, error: String, now: Long): Int

    @Query(
        "UPDATE downloads SET status = 'FAILED', error = :error, updatedAt = :now " +
            "WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun markFailed(id: Long, error: String, now: Long): Int

    /** Transient failures go back to PENDING so a WorkManager retry finds them again. */
    @Query(
        "UPDATE downloads SET status = 'PENDING', error = :error, updatedAt = :now " +
            "WHERE id = :id AND status = 'DOWNLOADING'"
    )
    suspend fun markRetry(id: Long, error: String, now: Long): Int

    /** Re-opens permanent failures when the user explicitly asks again. */
    @Query(
        "UPDATE downloads SET status = 'PENDING', error = NULL, updatedAt = :now " +
            "WHERE articleId = :articleId AND status = 'FAILED'"
    )
    suspend fun requeueFailed(articleId: Long, now: Long): Int

    /**
     * Re-opens rows whose fetch was cut short by process death.
     *
     * Only a row left in DOWNLOADING can be found this way: [nextPending] skips it, so a worker that
     * restarts after a kill would finish with nothing to do and the file would stay unobtainable.
     */
    @Query(
        "UPDATE downloads SET status = 'PENDING', error = NULL, updatedAt = :now " +
            "WHERE articleId = :articleId AND status = 'DOWNLOADING'"
    )
    suspend fun requeueDownloading(articleId: Long, now: Long): Int

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM downloads WHERE status = 'COMPLETE'")
    suspend fun completedBytes(): Long

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM downloads WHERE status = 'COMPLETE'")
    fun observeCompletedBytes(): Flow<Long>

    @Query("SELECT * FROM downloads ORDER BY id")
    suspend fun getAll(): List<DownloadItem>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = :status")
    suspend fun countWithStatus(status: DownloadStatus): Int

    @Query("DELETE FROM downloads WHERE articleId = :articleId")
    suspend fun deleteByArticle(articleId: Long)

    @Query("DELETE FROM downloads")
    suspend fun deleteAll()

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)
}
