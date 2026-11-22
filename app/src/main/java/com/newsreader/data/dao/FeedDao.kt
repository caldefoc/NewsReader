package com.newsreader.data.dao

import androidx.room.*
import com.newsreader.data.model.Feed
import kotlinx.coroutines.flow.Flow

@Dao
interface FeedDao {
    @Query("SELECT * FROM feeds ORDER BY name ASC")
    fun getAllFeeds(): Flow<List<Feed>>
    
    @Query("SELECT * FROM feeds ORDER BY name ASC")
    suspend fun getAllFeedsSync(): List<Feed>
    
    @Query("SELECT * FROM feeds WHERE categoryId = :categoryId ORDER BY name ASC")
    fun getFeedsByCategory(categoryId: Long): Flow<List<Feed>>
    
    @Query("SELECT * FROM feeds WHERE categoryId IS NULL ORDER BY name ASC")
    fun getFeedsWithoutCategory(): Flow<List<Feed>>
    
    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun getFeedById(id: Long): Feed?
    
    @Query("SELECT * FROM feeds WHERE url = :url")
    suspend fun getFeedByUrl(url: String): Feed?

    @Query("SELECT * FROM feeds WHERE addRequestId = :addRequestId LIMIT 1")
    suspend fun getFeedByAddRequestId(addRequestId: String): Feed?
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeed(feed: Feed): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNewFeed(feed: Feed): Long

    @Transaction
    suspend fun insertFeedForAddRequest(feed: Feed): Long {
        val requestId = requireNotNull(feed.addRequestId)
        getFeedByAddRequestId(requestId)?.let { return it.id }
        return insertNewFeed(feed)
    }
    
    @Update
    suspend fun updateFeed(feed: Feed)

    /** Narrow favorite toggle for the drawer: it cannot disturb the validated feed URL or any sync field. */
    @Query("UPDATE feeds SET isFavorite = :isFavorite WHERE id = :feedId")
    suspend fun updateFeedFavorite(feedId: Long, isFavorite: Boolean)

    /**
     * Routine sync metadata refresh. `name` and `displayName` are user-owned and are deliberately
     * absent from the SET list: the channel title inside an RSS document is not the name the user
     * saved, so no sync may overwrite it.
     *
     * Reaching this statement is itself proof the feed fetched, so it also stamps the attempt time and
     * clears any earlier error. A feed that recovered yesterday but fails today must show today's
     * failure, not the stale one.
     */
    @Query(
        """
        UPDATE feeds
        SET description = :description,
            lastUpdateTime = :lastUpdateTime,
            lastSyncAttemptTime = :lastUpdateTime,
            lastSyncError = NULL
        WHERE id = :feedId
        """
    )
    suspend fun updateSyncMetadata(
        feedId: Long,
        description: String,
        lastUpdateTime: Long
    )

    /**
     * Records why an attempt failed without touching `lastUpdateTime`. The two columns answer
     * different questions — "when did this feed last give me articles" and "what went wrong last
     * time" — and overwriting the first with the second would make a broken feed look freshly updated.
     */
    @Query(
        """
        UPDATE feeds
        SET lastSyncAttemptTime = :attemptTime,
            lastSyncError = :error
        WHERE id = :feedId
        """
    )
    suspend fun recordSyncFailure(feedId: Long, attemptTime: Long, error: String)
    
    /**
     * Persists the HTTP cache validators observed by the last fetch. Deliberately narrow: a `304`
     * changes no user-visible field, and a feed edit (`Feed.copy`) already carries these values
     * forward untouched. Null clears a validator the server no longer sends.
     */
    @Query("UPDATE feeds SET etag = :etag, lastModified = :lastModified WHERE id = :feedId")
    suspend fun updateFeedValidators(feedId: Long, etag: String?, lastModified: String?)

    @Delete
    suspend fun deleteFeed(feed: Feed)
    
    /**
     * The server answered but the document had no readable channel. `lastUpdateTime` still moves,
     * because the feed did respond; the reason no articles arrived is carried separately by
     * [recordSyncFailure], which is why this statement must not clear it.
     */
    @Query("UPDATE feeds SET lastUpdateTime = :time WHERE id = :feedId")
    suspend fun updateLastUpdateTime(feedId: Long, time: Long)
}
