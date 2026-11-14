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

    /**
     * Routine sync metadata refresh. `name` and `displayName` are user-owned and are deliberately
     * absent from the SET list: the channel title inside an RSS document is not the name the user
     * saved, so no sync may overwrite it.
     */
    @Query(
        """
        UPDATE feeds
        SET description = :description,
            lastUpdateTime = :lastUpdateTime
        WHERE id = :feedId
        """
    )
    suspend fun updateSyncMetadata(
        feedId: Long,
        description: String,
        lastUpdateTime: Long
    )
    
    @Delete
    suspend fun deleteFeed(feed: Feed)
    
    @Query("UPDATE feeds SET lastUpdateTime = :time WHERE id = :feedId")
    suspend fun updateLastUpdateTime(feedId: Long, time: Long)
}
