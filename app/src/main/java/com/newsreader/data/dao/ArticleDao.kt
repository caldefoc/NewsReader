package com.newsreader.data.dao

import androidx.room.*
import com.newsreader.data.model.Article
import kotlinx.coroutines.flow.Flow

@Dao
interface ArticleDao {
    @Query("SELECT * FROM articles ORDER BY pubDate DESC, id DESC")
    fun getAllArticles(): Flow<List<Article>>
    
    @Query("SELECT * FROM articles WHERE feedId = :feedId ORDER BY pubDate DESC, id DESC")
    fun getArticlesByFeed(feedId: Long): Flow<List<Article>>
    
    @Query("SELECT * FROM articles WHERE feedId IN (SELECT id FROM feeds WHERE categoryId = :categoryId) ORDER BY pubDate DESC, id DESC")
    fun getArticlesByCategory(categoryId: Long): Flow<List<Article>>
    
    @Query("SELECT * FROM articles WHERE feedId IN (SELECT id FROM feeds WHERE categoryId IS NULL) ORDER BY pubDate DESC, id DESC")
    fun getArticlesWithoutCategory(): Flow<List<Article>>
    
    @Query("SELECT * FROM articles WHERE isFavorite = 1 ORDER BY pubDate DESC, id DESC")
    fun getFavoriteArticles(): Flow<List<Article>>
    
    @Query("SELECT * FROM articles WHERE isRead = 0 ORDER BY pubDate DESC, id DESC")
    fun getUnreadArticles(): Flow<List<Article>>
    
    @Query("SELECT * FROM articles WHERE id = :id")
    suspend fun getArticleById(id: Long): Article?
    
    @Query("SELECT * FROM articles WHERE guid = :guid AND feedId = :feedId")
    suspend fun getArticleByGuid(guid: String, feedId: Long): Article?
    
    @Query("SELECT * FROM articles ORDER BY pubDate ASC, id ASC")
    fun getAllArticlesOldestFirst(): Flow<List<Article>>
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArticle(article: Article): Long
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArticles(articles: List<Article>)

    // Sync-owned write. IGNORE instead of REPLACE so a duplicate that slips in concurrently cannot
    // reset the reading state of the row that won the race.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNew(article: Article): Long

    /**
     * Refreshes only the fields that come from the feed document. `id`, `isRead` and `isFavorite`
     * are deliberately absent: they belong to the user, so a routine sync must never reset them.
     */
    @Query("""
        UPDATE articles SET title = :title, link = :link, description = :description,
            content = :content, pubDate = :pubDate, author = :author, imageUrl = :imageUrl
        WHERE guid = :guid AND feedId = :feedId
    """)
    suspend fun updateFetchedMetadata(guid: String, feedId: Long, title: String, link: String,
        description: String, content: String, pubDate: Long, author: String, imageUrl: String)

    /**
     * Atomically stores a freshly fetched article: new guids are inserted, known guids are refetched
     * through the metadata-only update so previously wrong dates or content can be repaired without
     * touching the reading state. Returns the new row id, or -1 when the article already existed.
     */
    @Transaction
    suspend fun upsertArticleFromFetch(article: Article): Long {
        if (getArticleByGuid(article.guid, article.feedId) != null) {
            updateFetchedMetadata(
                guid = article.guid,
                feedId = article.feedId,
                title = article.title,
                link = article.link,
                description = article.description,
                content = article.content,
                pubDate = article.pubDate,
                author = article.author,
                imageUrl = article.imageUrl
            )
            return -1L
        }
        return insertIfNew(article)
    }

    @Update
    suspend fun updateArticle(article: Article)
    
    @Delete
    suspend fun deleteArticle(article: Article)
    
    @Query("UPDATE articles SET isRead = :isRead WHERE id = :id")
    suspend fun updateReadStatus(id: Long, isRead: Boolean)
    
    @Query("UPDATE articles SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavoriteStatus(id: Long, isFavorite: Boolean)
    
    @Query("UPDATE articles SET content = :content WHERE id = :id")
    suspend fun updateContent(id: Long, content: String)
    
    // pubDate > 0 excludes the undated sentinel: 0L means "no publication date known", not 1970, so
    // cache cleanup must never treat it as older than the cutoff.
    @Query("DELETE FROM articles WHERE isRead = 1 AND isFavorite = 0 AND pubDate > 0 AND pubDate < :cutoffTime")
    suspend fun deleteOldReadArticles(cutoffTime: Long)
    
    @Query("SELECT COUNT(*) FROM articles WHERE isRead = 0")
    suspend fun getUnreadCount(): Int
}
