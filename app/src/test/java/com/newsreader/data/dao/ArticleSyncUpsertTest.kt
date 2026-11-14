package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import kotlinx.coroutines.flow.first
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
        guid = "dup-guid"
    )

    @Test
    fun syncUpsertOfKnownGuidKeepsOneRowAndPreservesUserOwnedState() = runBlocking {
        val feedId = insertTestFeed()
        val storedId = storeOwnedArticle(feedId)

        articleDao.upsertArticleFromFetch(fetchedArticle(feedId))

        val rows = articleDao.getAllArticles().first()
        assertEquals(1, rows.size)
        val row = rows.single()
        // The primary key and both user-owned flags survive the sync unchanged.
        assertEquals(storedId, row.id)
        assertTrue("routine sync must not clear isRead", row.isRead)
        assertTrue("routine sync must not clear isFavorite", row.isFavorite)
    }

    @Test
    fun syncUpsertOfKnownGuidRefreshesEveryFetchedMetadataField() = runBlocking {
        val feedId = insertTestFeed()
        storeOwnedArticle(feedId)

        articleDao.upsertArticleFromFetch(fetchedArticle(feedId))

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
            imageUrl = "https://example.com/patched.png"
        )

        val row = articleDao.getArticleByGuid("dup-guid", feedId)!!
        assertEquals("Patched title", row.title)
        assertEquals(4000L, row.pubDate)
        // isFavorite stayed true and isRead stayed false: the query cannot reach either column.
        assertTrue(row.isFavorite)
        assertFalse(row.isRead)
    }
}
