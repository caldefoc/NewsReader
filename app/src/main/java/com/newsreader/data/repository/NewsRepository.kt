package com.newsreader.data.repository

import androidx.room.RoomDatabase
import androidx.room.withTransaction
import com.newsreader.data.dao.ArticleDao
import com.newsreader.data.dao.CategoryDao
import com.newsreader.data.dao.FeedDao
import com.newsreader.data.dao.ReaderContentDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.model.FeedUnreadCount
import com.newsreader.data.model.ReaderContent
import com.newsreader.data.remote.FeedFetchException
import com.newsreader.data.remote.FeedUrlPolicy
import kotlinx.coroutines.flow.Flow

class NewsRepository(
    private val categoryDao: CategoryDao,
    private val feedDao: FeedDao,
    private val articleDao: ArticleDao,
    private val database: RoomDatabase? = null,
    /**
     * Reader-only storage. Optional so the many DAO-focused tests that build a repository over mocked
     * DAOs keep compiling; the application always supplies it. When absent the reader helpers are
     * inert rather than failing, which keeps every non-reader code path unchanged.
     */
    private val readerContentDao: ReaderContentDao? = null
) {
    /**
     * Runs [block] as ONE database transaction when this repository was built with its database, so a
     * grouped write such as an OPML import either fully applies or leaves the tables untouched. Without
     * a database handle (unit tests over mocked DAOs) the block simply runs as-is.
     */
    suspend fun <T> withTransaction(block: suspend () -> T): T =
        if (database != null) database.withTransaction(block) else block()

    // Categories
    fun getAllCategories(): Flow<List<Category>> = categoryDao.getAllCategories()
    suspend fun getAllCategoriesSync(): List<Category> = categoryDao.getAllCategoriesSync()
    suspend fun getCategoryById(id: Long): Category? = categoryDao.getCategoryById(id)
    suspend fun insertCategory(category: Category): Long = categoryDao.insertCategory(category)
    suspend fun insertCategoryForAddRequest(category: Category): Long =
        categoryDao.insertCategoryForAddRequest(category)
    suspend fun updateCategory(category: Category) = categoryDao.updateCategory(category)
    suspend fun deleteCategory(category: Category) = categoryDao.deleteCategory(category)
    suspend fun getCategoryCount(): Int = categoryDao.getCategoryCount()
    
    // Feeds
    fun getAllFeeds(): Flow<List<Feed>> = feedDao.getAllFeeds()
    suspend fun getAllFeedsSync(): List<Feed> = feedDao.getAllFeedsSync()
    fun getFeedsByCategory(categoryId: Long): Flow<List<Feed>> = feedDao.getFeedsByCategory(categoryId)
    fun getFeedsWithoutCategory(): Flow<List<Feed>> = feedDao.getFeedsWithoutCategory()
    suspend fun getFeedById(id: Long): Feed? = feedDao.getFeedById(id)
    suspend fun getFeedByUrl(url: String): Feed? = feedDao.getFeedByUrl(url)
    suspend fun getFeedByAddRequestId(addRequestId: String): Feed? =
        feedDao.getFeedByAddRequestId(addRequestId)
    suspend fun insertFeed(feed: Feed): Long = withTransaction {
        feedDao.insertFeed(feed.copy(url = validateFeedUrl(feed.url)))
    }

    suspend fun insertFeedForAddRequest(feed: Feed): Long = withTransaction {
        // Request identity precedes URL validation: a retry must find its original row even after
        // the user edits that row's URL and another feed takes over the old address.
        val requestId = requireNotNull(feed.addRequestId)
        feedDao.getFeedByAddRequestId(requestId)?.let { return@withTransaction it.id }
        feedDao.insertFeedForAddRequest(feed.copy(url = validateFeedUrl(feed.url)))
    }

    suspend fun updateFeed(feed: Feed) = withTransaction {
        feedDao.updateFeed(feed.copy(url = validateFeedUrl(feed.url, excludingFeedId = feed.id)))
    }

    /** Local-only feed favorite used by the drawer; never travels in OPML. */
    suspend fun setFeedFavorite(feedId: Long, isFavorite: Boolean) =
        feedDao.updateFeedFavorite(feedId, isFavorite)

    /** Early dialog feedback; writes repeat this check inside the same Room transaction as the write. */
    suspend fun validateFeedUrl(url: String, excludingFeedId: Long? = null): String {
        val normalized = FeedUrlPolicy.normalize(url)
        val key = FeedUrlPolicy.deduplicationKey(normalized)
        val duplicate = feedDao.getAllFeedsSync().any { stored ->
            stored.id != excludingFeedId && try {
                FeedUrlPolicy.deduplicationKey(stored.url) == key
            } catch (_: FeedFetchException) {
                // Malformed legacy rows must neither block unrelated saves nor prevent their repair.
                false
            }
        }
        if (duplicate) throw DuplicateFeedUrlException()
        return normalized
    }

    suspend fun updateFeedSyncMetadata(
        feedId: Long,
        description: String,
        lastUpdateTime: Long
    ) = feedDao.updateSyncMetadata(feedId, description, lastUpdateTime)
    suspend fun recordFeedSyncFailure(feedId: Long, attemptTime: Long, error: String) =
        feedDao.recordSyncFailure(feedId, attemptTime, error)
    suspend fun updateFeedValidators(feedId: Long, etag: String?, lastModified: String?) =
        feedDao.updateFeedValidators(feedId, etag, lastModified)
    suspend fun deleteFeed(feed: Feed) = feedDao.deleteFeed(feed)
    suspend fun updateFeedLastUpdate(feedId: Long, time: Long) = feedDao.updateLastUpdateTime(feedId, time)
    
    // Articles
    fun getAllArticles(): Flow<List<Article>> = articleDao.getAllArticles()
    fun getAllArticlesOldestFirst(): Flow<List<Article>> = articleDao.getAllArticlesOldestFirst()
    fun getArticlesByFeed(feedId: Long): Flow<List<Article>> = articleDao.getArticlesByFeed(feedId)
    fun getArticlesByCategory(categoryId: Long): Flow<List<Article>> = articleDao.getArticlesByCategory(categoryId)
    fun getArticlesWithoutCategory(): Flow<List<Article>> = articleDao.getArticlesWithoutCategory()
    fun getFavoriteArticles(): Flow<List<Article>> = articleDao.getFavoriteArticles()
    fun getUnreadArticles(): Flow<List<Article>> = articleDao.getUnreadArticles()
    suspend fun getArticleById(id: Long): Article? = articleDao.getArticleById(id)
    fun observeArticleById(id: Long): Flow<Article?> = articleDao.observeArticleById(id)

    /**
     * The single reading-surface stream. Every combination of source, filter, text query and order is
     * evaluated by Room, so callers do not filter or sort an already-loaded page in memory.
     */
    fun observeArticles(
        sourceType: String,
        sourceId: Long,
        sourceIds: List<Long>,
        filterType: String,
        search: String,
        newestFirst: Boolean
    ): Flow<List<Article>> = articleDao.observeArticles(
        sourceType = sourceType,
        sourceId = sourceId,
        sourceIds = sourceIds,
        filterType = filterType,
        search = search,
        sortNewestFirst = if (newestFirst) 1 else 0
    )

    fun observeUnreadCountsByFeed(): Flow<List<FeedUnreadCount>> =
        articleDao.observeUnreadCountsByFeed()

    fun observeUnreadCount(): Flow<Int> = articleDao.observeUnreadCount()
    suspend fun markAllRead(): Int = articleDao.markAllRead()
    suspend fun markFeedRead(feedId: Long): Int = articleDao.markFeedRead(feedId)
    suspend fun getArticleByGuid(guid: String, feedId: Long): Article? = articleDao.getArticleByGuid(guid, feedId)
    suspend fun insertArticle(article: Article): Long = articleDao.insertArticle(article)
    suspend fun insertArticles(articles: List<Article>) = articleDao.insertArticles(articles)
    suspend fun upsertArticleFromFetch(article: Article): Long =
        articleDao.upsertArticleFromFetch(article)
    suspend fun updateArticle(article: Article) = articleDao.updateArticle(article)
    suspend fun updateReadStatus(id: Long, isRead: Boolean) = articleDao.updateReadStatus(id, isRead)
    suspend fun updateFavoriteStatus(id: Long, isFavorite: Boolean) = articleDao.updateFavoriteStatus(id, isFavorite)
    suspend fun updateContent(id: Long, content: String) = articleDao.updateContent(id, content)
    suspend fun deleteOldReadArticles(cutoffTime: Long, keepFavorites: Boolean) =
        articleDao.deleteOldReadArticles(cutoffTime, keepFavorites)
    suspend fun getUnreadCount(): Int = articleDao.getUnreadCount()

    // Reader-only content, kept apart from the feed-owned article body
    suspend fun getReaderContent(articleId: Long): ReaderContent? =
        readerContentDao?.getByArticleId(articleId)

    suspend fun saveReaderContent(content: ReaderContent) {
        readerContentDao?.upsert(content)
    }

    suspend fun deleteReaderContent(articleId: Long) {
        readerContentDao?.deleteByArticleId(articleId)
    }
}

/** Safe across worker output and retained dialog mutations; never includes the credentialed URL. */
class DuplicateFeedUrlException : IllegalArgumentException(MESSAGE) {
    companion object {
        const val MESSAGE = "A feed with this URL already exists"
    }
}
