package com.newsreader.data.dao

import androidx.room.*
import com.newsreader.data.model.Article
import com.newsreader.data.model.FeedUnreadCount
import kotlinx.coroutines.flow.Flow

/** Room reports an ignored insert as -1, which is exactly what sync callers read as "not new". */
private const val NOT_NEW = -1L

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

    /**
     * The one query behind the reading surface. Source selection, unread/favorite filtering, the text
     * query and ordering are all composed here, so the list screen never filters a page in memory and
     * every combination observes the same Room tables.
     *
     * [sourceType] is one of the `ArticleQuery.Source` keys; [sourceIds] is only read for `FEEDS` and
     * the ViewModel substitutes a non-existent id for an empty union so the `IN` list is never empty.
     * [sortNewestFirst] is 1/0 because SQLite has no boolean type; the CASE arms make exactly one
     * ordering active and the id tie-breaker keeps equal timestamps deterministic.
     *
     * Search covers the title, the feed-owned body (description/content) and any extracted reader HTML,
     * which is the same text the detail screen renders. Substring matching is intentionally
     * case-insensitive for ASCII and treats SQL wildcard characters as ordinary text.
     */
    @Query("""
        SELECT a.* FROM articles AS a
        LEFT JOIN feeds AS f ON f.id = a.feedId
        LEFT JOIN reader_content AS rc ON rc.articleId = a.id
        WHERE (
            :sourceType = 'ALL'
            OR (:sourceType = 'UNCATEGORIZED' AND f.categoryId IS NULL)
            OR (:sourceType = 'FEED' AND a.feedId = :sourceId)
            OR (:sourceType = 'FEEDS' AND a.feedId IN (:sourceIds))
            OR (:sourceType = 'CATEGORY' AND f.categoryId = :sourceId)
            OR (:sourceType = 'FAVORITE_FEEDS' AND f.isFavorite = 1)
        )
        AND (
            :filterType = 'ALL'
            OR (:filterType = 'UNREAD' AND a.isRead = 0)
            OR (:filterType = 'FAVORITES' AND a.isFavorite = 1)
        )
        AND (
            :search = ''
            OR instr(lower(a.title), lower(:search)) > 0
            OR instr(lower(a.description), lower(:search)) > 0
            OR instr(lower(a.content), lower(:search)) > 0
            OR instr(lower(a.author), lower(:search)) > 0
            OR instr(lower(rc.html), lower(:search)) > 0
        )
        ORDER BY
            CASE WHEN :sortNewestFirst = 1 THEN a.pubDate END DESC,
            CASE WHEN :sortNewestFirst = 1 THEN a.id END DESC,
            CASE WHEN :sortNewestFirst = 0 THEN a.pubDate END ASC,
            CASE WHEN :sortNewestFirst = 0 THEN a.id END ASC
    """)
    fun observeArticles(
        sourceType: String,
        sourceId: Long,
        sourceIds: List<Long>,
        filterType: String,
        search: String,
        sortNewestFirst: Int
    ): Flow<List<Article>>

    /** Unread counts for every feed that has any, used by the navigation drawer badges. */
    @Query("SELECT feedId, COUNT(*) AS unreadCount FROM articles WHERE isRead = 0 GROUP BY feedId")
    fun observeUnreadCountsByFeed(): Flow<List<FeedUnreadCount>>

    @Query("SELECT COUNT(*) FROM articles WHERE isRead = 0")
    fun observeUnreadCount(): Flow<Int>

    @Query("SELECT * FROM articles WHERE id = :id")
    fun observeArticleById(id: Long): Flow<Article?>
    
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
            content = :content, pubDate = :pubDate, author = :author, imageUrl = :imageUrl,
            enclosureUrl = :enclosureUrl, enclosureType = :enclosureType,
            externalUrl = :externalUrl,
            mediaDurationMillis = :mediaDurationMillis
        WHERE guid = :guid AND feedId = :feedId
    """)
    suspend fun updateFetchedMetadata(guid: String, feedId: Long, title: String, link: String,
        description: String, content: String, pubDate: Long, author: String, imageUrl: String,
        enclosureUrl: String, enclosureType: String, externalUrl: String?, mediaDurationMillis: Long)

    /**
     * Atomically stores a freshly fetched article: new guids are inserted, known guids are refetched
     * through the metadata-only update so previously wrong dates or content can be repaired without
     * touching the reading state.
     *
     * Returns the row id when this call genuinely inserted the article (anything greater than zero may
     * be counted as new by the caller) and a non-positive value when the row already existed: either
     * the lookup found it, or a concurrent sync inserted the same guid first and this ignored insert
     * lost that race. A lost race is still "already present", never "nothing to do" - the fetched
     * metadata is repaired either way.
     */
    @Transaction
    suspend fun upsertArticleFromFetch(article: Article): Long {
        val alreadyStored = getArticleByGuid(article.guid, article.feedId) != null
        // Skipping the insert when the row is known keeps the existing id and reading state intact;
        // -1L is the same "already present" answer Room gives for an ignored duplicate.
        val inserted = if (alreadyStored) NOT_NEW else insertIfNew(article)
        if (inserted <= 0L) {
            // Either the guid was already stored, or a concurrent sync inserted it first and the
            // IGNORE above lost the race: in both cases the fetched fields still need repairing.
            updateFetchedMetadata(
                guid = article.guid,
                feedId = article.feedId,
                title = article.title,
                link = article.link,
                description = article.description,
                content = article.content,
                pubDate = article.pubDate,
                author = article.author,
                imageUrl = article.imageUrl,
                enclosureUrl = article.enclosureUrl,
                enclosureType = article.enclosureType,
                externalUrl = article.externalUrl,
                mediaDurationMillis = article.mediaDurationMillis
            )
        }
        return inserted
    }

    @Update
    suspend fun updateArticle(article: Article)
    
    @Delete
    suspend fun deleteArticle(article: Article)
    
    @Query("UPDATE articles SET isRead = :isRead WHERE id = :id")
    suspend fun updateReadStatus(id: Long, isRead: Boolean)

    /** Marks every unread article read; returns how many rows changed for an honest toast. */
    @Query("UPDATE articles SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllRead(): Int

    /** Marks one feed's unread articles read, used by the per-feed drawer action. */
    @Query("UPDATE articles SET isRead = 1 WHERE feedId = :feedId AND isRead = 0")
    suspend fun markFeedRead(feedId: Long): Int
    
    @Query("UPDATE articles SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavoriteStatus(id: Long, isFavorite: Boolean)
    
    @Query("UPDATE articles SET content = :content WHERE id = :id")
    suspend fun updateContent(id: Long, content: String)
    
    // pubDate > 0 excludes the undated sentinel: 0L means "no publication date known", not 1970, so
    // cache cleanup must never treat it as older than the cutoff.
    // keepFavorites carries the "Keep Favorites" setting; a row is only eligible when it is not
    // favorited or the user turned the setting off and asked for a full clear. Room binds Boolean to
    // 1/0, so the guard reads `:keepFavorites = 0`.
    @Query("DELETE FROM articles WHERE isRead = 1 AND (isFavorite = 0 OR :keepFavorites = 0) AND pubDate > 0 AND pubDate < :cutoffTime")
    suspend fun deleteOldReadArticles(cutoffTime: Long, keepFavorites: Boolean)
    
    @Query("SELECT COUNT(*) FROM articles WHERE isRead = 0")
    suspend fun getUnreadCount(): Int
}
