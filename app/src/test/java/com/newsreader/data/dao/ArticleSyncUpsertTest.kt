package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.model.FeedUnreadCount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * JVM regression for routine sync: a re-fetched article must be repaired field by field through a
 * metadata-only update, never through a REPLACE that wipes the reading state the user owns.
 */
@RunWith(RobolectricTestRunner::class)
class ArticleSyncUpsertTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var articleDao: ArticleDao
    private lateinit var feedDao: FeedDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        articleDao = database.articleDao()
        feedDao = database.feedDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    private suspend fun insertTestFeed(): Long =
        feedDao.insertFeed(Feed(name = "Test Feed", url = "https://example.com/rss"))

    /** The row the user already owns: read, favorited, and stored under an auto-generated id. */
    private suspend fun storeOwnedArticle(feedId: Long): Long = articleDao.insertArticle(
        Article(
            feedId = feedId,
            title = "Stale title",
            link = "https://example.com/stale",
            description = "Stale description",
            content = "Stale content",
            pubDate = 0L, // previously mis-parsed as "undated"; sync must be able to repair it
            author = "Stale author",
            imageUrl = "https://example.com/stale.png",
            isRead = true,
            isFavorite = true,
            guid = "dup-guid"
        )
    )

    private fun fetchedArticle(feedId: Long) = Article(
        // A fetcher never knows the local id, and the values it reports are the newest ones.
        id = 0L,
        feedId = feedId,
        title = "Fresh title",
        link = "https://example.com/fresh",
        description = "Fresh description",
        content = "Fresh content",
        pubDate = 5000L,
        author = "Fresh author",
        imageUrl = "https://example.com/fresh.png",
        isRead = false,
        isFavorite = false,
        guid = "dup-guid",
        // Stage 7.1 widened the fetch-owned field set; a re-sync has to repair these too.
        enclosureUrl = "https://example.com/fresh.mp3",
        enclosureType = "audio/mpeg",
        externalUrl = "https://example.com/fresh-external",
        mediaDurationMillis = 90_000L
    )

    @Test
    fun syncUpsertOfKnownGuidKeepsOneRowAndPreservesUserOwnedState() = runBlocking {
        val feedId = insertTestFeed()
        val storedId = storeOwnedArticle(feedId)

        val result = articleDao.upsertArticleFromFetch(fetchedArticle(feedId))

        val rows = articleDao.getAllArticles().first()
        assertEquals(1, rows.size)
        val row = rows.single()
        // The primary key and both user-owned flags survive the sync unchanged.
        assertEquals(storedId, row.id)
        assertTrue("routine sync must not clear isRead", row.isRead)
        assertTrue("routine sync must not clear isFavorite", row.isFavorite)
        // An already present row is reported as not new, whatever the caller does with the count.
        assertTrue("an existing guid must never be reported as a new row id", result <= 0L)
    }

    /**
     * The race the upsert has to survive: the read phase saw no row, so the insert went ahead, and the
     * unique index rejected it because a concurrent sync stored the same guid first. The fetched
     * metadata still has to be repaired, and the loser still has to report "not new".
     */
    @Test
    fun syncUpsertRepairsMetadataWhenAConcurrentInsertWinsTheRace() = runBlocking {
        val feedId = insertTestFeed()
        val storedId = storeOwnedArticle(feedId)
        val dao = ConcurrentInsertWinnerDao(articleDao)

        val result = dao.upsertArticleFromFetch(fetchedArticle(feedId))

        assertTrue("a lost insert must not be counted as a new article", result <= 0L)
        assertEquals(
            listOf("dup-guid", feedId, "Fresh title", "https://example.com/fresh", "Fresh description",
                "Fresh content", 5000L, "Fresh author", "https://example.com/fresh.png",
                "https://example.com/fresh.mp3", "audio/mpeg", "https://example.com/fresh-external",
                90_000L),
            dao.repairedMetadata
        )
        val row = articleDao.getArticleByGuid("dup-guid", feedId)!!
        assertEquals(1, articleDao.getAllArticles().first().size)
        assertEquals(storedId, row.id)
        assertEquals("Fresh title", row.title)
        assertEquals("Fresh content", row.content)
        assertEquals(5000L, row.pubDate)
        assertTrue("losing the insert race must not reset isRead", row.isRead)
        assertTrue("losing the insert race must not reset isFavorite", row.isFavorite)
    }

    /**
     * Stands in for the second syncer in the race: the row exists in the database, but this reader does
     * not see it, so `insertIfNew` hits the unique index and is ignored exactly like a losing IGNORE.
     */
    private class ConcurrentInsertWinnerDao(private val delegate: ArticleDao) : ArticleDao {
        var repairedMetadata: List<Any?>? = null

        override suspend fun getArticleByGuid(guid: String, feedId: Long): Article? = null

        override suspend fun insertIfNew(article: Article): Long = delegate.insertIfNew(article)

        override suspend fun updateFetchedMetadata(
            guid: String, feedId: Long, title: String, link: String, description: String,
            content: String, pubDate: Long, author: String, imageUrl: String,
            enclosureUrl: String, enclosureType: String, externalUrl: String?,
            mediaDurationMillis: Long
        ) {
            repairedMetadata = listOf(
                guid, feedId, title, link, description, content, pubDate, author, imageUrl,
                enclosureUrl, enclosureType, externalUrl, mediaDurationMillis
            )
            delegate.updateFetchedMetadata(
                guid, feedId, title, link, description, content, pubDate, author, imageUrl,
                enclosureUrl, enclosureType, externalUrl, mediaDurationMillis
            )
        }

        override fun observeArticles(
            sourceType: String, sourceId: Long, sourceIds: List<Long>, filterType: String,
            search: String, sortNewestFirst: Int
        ): Flow<List<Article>> = unsupported()

        override fun observeUnreadCountsByFeed(): Flow<List<FeedUnreadCount>> = unsupported()
        override fun observeUnreadCount(): Flow<Int> = unsupported()
        override fun observeArticleById(id: Long): Flow<Article?> = unsupported()
        override suspend fun markAllRead(): Int = unsupported()
        override suspend fun markFeedRead(feedId: Long): Int = unsupported()

        override fun getAllArticles(): Flow<List<Article>> = unsupported()
        override fun getArticlesByFeed(feedId: Long): Flow<List<Article>> = unsupported()
        override fun getArticlesByCategory(categoryId: Long): Flow<List<Article>> = unsupported()
        override fun getArticlesWithoutCategory(): Flow<List<Article>> = unsupported()
        override fun getFavoriteArticles(): Flow<List<Article>> = unsupported()
        override fun getUnreadArticles(): Flow<List<Article>> = unsupported()
        override suspend fun getArticleById(id: Long): Article? = unsupported()
        override fun getAllArticlesOldestFirst(): Flow<List<Article>> = unsupported()
        override suspend fun insertArticle(article: Article): Long = unsupported()
        override suspend fun insertArticles(articles: List<Article>) = unsupported()
        override suspend fun updateArticle(article: Article) = unsupported()
        override suspend fun deleteArticle(article: Article) = unsupported()
        override suspend fun updateReadStatus(id: Long, isRead: Boolean) = unsupported()
        override suspend fun updateFavoriteStatus(id: Long, isFavorite: Boolean) = unsupported()
        override suspend fun updateContent(id: Long, content: String) = unsupported()
        override suspend fun deleteOldReadArticles(cutoffTime: Long, keepFavorites: Boolean) = unsupported()
        override suspend fun getUnreadCount(): Int = unsupported()

        private fun unsupported(): Nothing =
            throw UnsupportedOperationException("only the fetch upsert path is under test")
    }

    @Test
    fun syncUpsertOfKnownGuidRefreshesEveryFetchedMetadataField() = runBlocking {
        val feedId = insertTestFeed()
        storeOwnedArticle(feedId)

        val result = articleDao.upsertArticleFromFetch(fetchedArticle(feedId))

        assertTrue("a repaired row is not a new article", result <= 0L)
        val row = articleDao.getArticleByGuid("dup-guid", feedId)!!
        assertEquals("Fresh title", row.title)
        assertEquals("https://example.com/fresh", row.link)
        assertEquals("Fresh description", row.description)
        assertEquals("Fresh content", row.content)
        assertEquals(5000L, row.pubDate)
        assertEquals("Fresh author", row.author)
        assertEquals("https://example.com/fresh.png", row.imageUrl)
        assertEquals("dup-guid", row.guid)
        assertEquals(feedId, row.feedId)
        assertEquals("https://example.com/fresh.mp3", row.enclosureUrl)
        assertEquals("audio/mpeg", row.enclosureType)
        assertEquals("https://example.com/fresh-external", row.externalUrl)
        assertEquals(90_000L, row.mediaDurationMillis)
    }

    @Test
    fun syncUpsertOfUnknownGuidInsertsTheFetchedArticle() = runBlocking {
        val feedId = insertTestFeed()

        val result = articleDao.upsertArticleFromFetch(fetchedArticle(feedId))

        val row = articleDao.getArticleByGuid("dup-guid", feedId)!!
        assertTrue("a brand new article must get a real row id", result > 0L)
        assertEquals(result, row.id)
        assertEquals("Fresh title", row.title)
        // Nothing owned by the user existed yet, so the fetched flags are stored as-is.
        assertFalse(row.isRead)
        assertFalse(row.isFavorite)
    }

    @Test
    fun syncUpsertScopesTheRefreshToOneFeedSoOtherFeedsKeepTheirOwnCopies() = runBlocking {
        val firstFeedId = insertTestFeed()
        val secondFeedId = insertTestFeed()
        val firstStoredId = storeOwnedArticle(firstFeedId)
        val secondStoredId = articleDao.insertArticle(
            fetchedArticle(secondFeedId).copy(title = "Other feed copy", isRead = false)
        )

        articleDao.upsertArticleFromFetch(fetchedArticle(firstFeedId))

        assertEquals(2, articleDao.getAllArticles().first().size)
        val refreshed = articleDao.getArticleByGuid("dup-guid", firstFeedId)!!
        assertEquals(firstStoredId, refreshed.id)
        assertTrue(refreshed.isRead)
        assertTrue(refreshed.isFavorite)
        assertEquals("Fresh title", refreshed.title)

        val untouched = articleDao.getArticleByGuid("dup-guid", secondFeedId)!!
        assertEquals(secondStoredId, untouched.id)
        assertEquals("Other feed copy", untouched.title)
        assertFalse(untouched.isRead)
    }

    @Test
    fun metadataUpdateAloneNeverWritesReadOrFavoriteColumns() = runBlocking {
        val feedId = insertTestFeed()
        storeOwnedArticle(feedId)
        articleDao.updateReadStatus(articleDao.getArticleByGuid("dup-guid", feedId)!!.id, false)

        articleDao.updateFetchedMetadata(
            guid = "dup-guid",
            feedId = feedId,
            title = "Patched title",
            link = "https://example.com/patched",
            description = "Patched description",
            content = "Patched content",
            pubDate = 4000L,
            author = "Patched author",
            imageUrl = "https://example.com/patched.png",
            enclosureUrl = "https://example.com/patched.mp3",
            enclosureType = "audio/mpeg",
            externalUrl = null,
            mediaDurationMillis = 30_000L
        )

        val row = articleDao.getArticleByGuid("dup-guid", feedId)!!
        assertEquals("Patched title", row.title)
        assertEquals(4000L, row.pubDate)
        assertEquals("https://example.com/patched.mp3", row.enclosureUrl)
        assertEquals(30_000L, row.mediaDurationMillis)
        // isFavorite stayed true and isRead stayed false: the query cannot reach either column.
        assertTrue(row.isFavorite)
        assertFalse(row.isRead)
    }
}
