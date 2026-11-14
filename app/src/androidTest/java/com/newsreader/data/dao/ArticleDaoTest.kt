package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ArticleDaoTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var articleDao: ArticleDao
    private lateinit var feedDao: FeedDao
    private lateinit var categoryDao: CategoryDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        articleDao = database.articleDao()
        feedDao = database.feedDao()
        categoryDao = database.categoryDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    private suspend fun insertTestFeed(): Long {
        return feedDao.insertFeed(Feed(name = "Test Feed", url = "http://test.com/rss"))
    }

    // --- Happy path ---

    @Test
    fun insertAndRetrieveArticle() = runBlocking {
        val feedId = insertTestFeed()
        val article = Article(
            feedId = feedId,
            title = "Test Article",
            link = "http://test.com/article1",
            description = "A test article",
            content = "Full content",
            pubDate = 1000L,
            guid = "guid1"
        )
        val id = articleDao.insertArticle(article)
        assertTrue(id > 0)

        val retrieved = articleDao.getArticleById(id)
        assertNotNull(retrieved)
        assertEquals("Test Article", retrieved!!.title)
        assertEquals("http://test.com/article1", retrieved.link)
    }

    @Test
    fun getAllArticlesSortedByDateDesc() = runBlocking {
        val feedId = insertTestFeed()
        val articles = listOf(
            Article(feedId = feedId, title = "Old", link = "", pubDate = 100L, guid = "g1"),
            Article(feedId = feedId, title = "New", link = "", pubDate = 200L, guid = "g2"),
            Article(feedId = feedId, title = "Newest", link = "", pubDate = 300L, guid = "g3")
        )
        articleDao.insertArticles(articles)

        val result = articleDao.getAllArticles().first()
        assertEquals(3, result.size)
        assertEquals("Newest", result[0].title)
        assertEquals("New", result[1].title)
        assertEquals("Old", result[2].title)
    }

    @Test
    fun getAllArticlesOldestFirst() = runBlocking {
        val feedId = insertTestFeed()
        articleDao.insertArticles(listOf(
            Article(feedId = feedId, title = "New", link = "", pubDate = 200L, guid = "g1"),
            Article(feedId = feedId, title = "Old", link = "", pubDate = 100L, guid = "g2")
        ))

        val result = articleDao.getAllArticlesOldestFirst().first()
        assertEquals("Old", result[0].title)
        assertEquals("New", result[1].title)
    }

    @Test
    fun articleOrderingUsesIdTieBreakerAndStableUndatedPlacement() = runBlocking {
        val feedId = insertTestFeed()
        articleDao.insertArticles(listOf(
            Article(id = 5, feedId = feedId, title = "Tied second", link = "", pubDate = 200L, guid = "g5"),
            Article(id = 2, feedId = feedId, title = "Undated second", link = "", pubDate = 0L, guid = "g2"),
            Article(id = 3, feedId = feedId, title = "Oldest dated", link = "", pubDate = 100L, guid = "g3"),
            Article(id = 4, feedId = feedId, title = "Tied first", link = "", pubDate = 200L, guid = "g4"),
            Article(id = 1, feedId = feedId, title = "Undated first", link = "", pubDate = 0L, guid = "g1")
        ))

        assertEquals(
            listOf(5L, 4L, 3L, 2L, 1L),
            articleDao.getAllArticles().first().map { it.id }
        )
        assertEquals(
            listOf(1L, 2L, 3L, 4L, 5L),
            articleDao.getAllArticlesOldestFirst().first().map { it.id }
        )
    }

    @Test
    fun getArticlesByFeed() = runBlocking {
        val feedId1 = feedDao.insertFeed(Feed(name = "Feed1", url = "http://f1.com"))
        val feedId2 = feedDao.insertFeed(Feed(name = "Feed2", url = "http://f2.com"))
        articleDao.insertArticle(Article(feedId = feedId1, title = "A1", link = "", guid = "g1"))
        articleDao.insertArticle(Article(feedId = feedId2, title = "A2", link = "", guid = "g2"))

        val result = articleDao.getArticlesByFeed(feedId1).first()
        assertEquals(1, result.size)
        assertEquals("A1", result[0].title)
    }

    @Test
    fun getArticlesByCategory() = runBlocking {
        val catId = categoryDao.insertCategory(Category(name = "Tech"))
        val feedId = feedDao.insertFeed(Feed(name = "TechFeed", url = "http://tech.com", categoryId = catId))
        val otherFeedId = feedDao.insertFeed(Feed(name = "OtherFeed", url = "http://other.com"))
        articleDao.insertArticle(Article(feedId = feedId, title = "Tech Article", link = "", guid = "g1"))
        articleDao.insertArticle(Article(feedId = otherFeedId, title = "Other Article", link = "", guid = "g2"))

        val result = articleDao.getArticlesByCategory(catId).first()
        assertEquals(1, result.size)
        assertEquals("Tech Article", result[0].title)
    }

    @Test
    fun getFavoriteArticles() = runBlocking {
        val feedId = insertTestFeed()
        articleDao.insertArticle(Article(feedId = feedId, title = "Fav", link = "", isFavorite = true, guid = "g1"))
        articleDao.insertArticle(Article(feedId = feedId, title = "NotFav", link = "", isFavorite = false, guid = "g2"))

        val result = articleDao.getFavoriteArticles().first()
        assertEquals(1, result.size)
        assertEquals("Fav", result[0].title)
    }

    @Test
    fun getUnreadArticles() = runBlocking {
        val feedId = insertTestFeed()
        articleDao.insertArticle(Article(feedId = feedId, title = "Unread", link = "", isRead = false, guid = "g1"))
        articleDao.insertArticle(Article(feedId = feedId, title = "Read", link = "", isRead = true, guid = "g2"))

        val result = articleDao.getUnreadArticles().first()
        assertEquals(1, result.size)
        assertEquals("Unread", result[0].title)
    }

    @Test
    fun updateReadStatus() = runBlocking {
        val feedId = insertTestFeed()
        val id = articleDao.insertArticle(Article(feedId = feedId, title = "T", link = "", guid = "g1"))

        articleDao.updateReadStatus(id, true)
        val article = articleDao.getArticleById(id)
        assertTrue(article!!.isRead)

        articleDao.updateReadStatus(id, false)
        val updated = articleDao.getArticleById(id)
        assertFalse(updated!!.isRead)
    }

    @Test
    fun updateFavoriteStatus() = runBlocking {
        val feedId = insertTestFeed()
        val id = articleDao.insertArticle(Article(feedId = feedId, title = "T", link = "", guid = "g1"))

        articleDao.updateFavoriteStatus(id, true)
        assertTrue(articleDao.getArticleById(id)!!.isFavorite)
    }

    @Test
    fun updateContent() = runBlocking {
        val feedId = insertTestFeed()
        val id = articleDao.insertArticle(Article(feedId = feedId, title = "T", link = "", content = "old", guid = "g1"))

        articleDao.updateContent(id, "new full content")
        assertEquals("new full content", articleDao.getArticleById(id)!!.content)
    }

    @Test
    fun deleteOldReadArticles() = runBlocking {
        val feedId = insertTestFeed()
        // Read article older than cutoff
        articleDao.insertArticle(Article(feedId = feedId, title = "Old Read", link = "", isRead = true, pubDate = 100L, guid = "g1"))
        // Unread article older than cutoff (should NOT be deleted)
        articleDao.insertArticle(Article(feedId = feedId, title = "Old Unread", link = "", isRead = false, pubDate = 100L, guid = "g2"))
        // Read article newer than cutoff
        articleDao.insertArticle(Article(feedId = feedId, title = "New Read", link = "", isRead = true, pubDate = 5000L, guid = "g3"))

        articleDao.deleteOldReadArticles(1000L, keepFavorites = true)

        val remaining = articleDao.getAllArticles().first()
        assertEquals(2, remaining.size)
        assertTrue(remaining.any { it.title == "Old Unread" })
        assertTrue(remaining.any { it.title == "New Read" })
    }

    @Test
    fun getUnreadCount() = runBlocking {
        val feedId = insertTestFeed()
        articleDao.insertArticle(Article(feedId = feedId, title = "A", link = "", isRead = false, guid = "g1"))
        articleDao.insertArticle(Article(feedId = feedId, title = "B", link = "", isRead = true, guid = "g2"))
        articleDao.insertArticle(Article(feedId = feedId, title = "C", link = "", isRead = false, guid = "g3"))

        assertEquals(2, articleDao.getUnreadCount())
    }

    // --- Edge cases ---

    @Test
    fun getArticleByGuidWithFeedId() = runBlocking {
        val feedId = insertTestFeed()
        articleDao.insertArticle(Article(feedId = feedId, title = "T", link = "", guid = "unique-guid"))

        val found = articleDao.getArticleByGuid("unique-guid", feedId)
        assertNotNull(found)

        val notFound = articleDao.getArticleByGuid("unique-guid", 999L)
        assertNull(notFound)
    }

    @Test
    fun getArticlesWithoutCategory() = runBlocking {
        val catId = categoryDao.insertCategory(Category(name = "Cat"))
        val feedWithCat = feedDao.insertFeed(Feed(name = "FC", url = "http://fc.com", categoryId = catId))
        val feedNoCat = feedDao.insertFeed(Feed(name = "FNC", url = "http://fnc.com"))
        articleDao.insertArticle(Article(feedId = feedWithCat, title = "CatArt", link = "", guid = "g1"))
        articleDao.insertArticle(Article(feedId = feedNoCat, title = "NoCatArt", link = "", guid = "g2"))

        val result = articleDao.getArticlesWithoutCategory().first()
        assertEquals(1, result.size)
        assertEquals("NoCatArt", result[0].title)
    }

    @Test
    fun syncUpsertOfDuplicateGuidPreservesStateAndRefreshesMetadata() = runBlocking {
        val feedId = insertTestFeed()
        val storedId = articleDao.insertArticle(
            Article(
                feedId = feedId, title = "V1", link = "http://test.com/1", description = "old",
                content = "old", pubDate = 100L, author = "Old", imageUrl = "old.png",
                isRead = true, isFavorite = true, guid = "dup"
            )
        )

        // Routine sync re-fetches the same guid with different content and default flags.
        articleDao.upsertArticleFromFetch(
            Article(
                feedId = feedId, title = "V2", link = "http://test.com/2", description = "new",
                content = "new", pubDate = 200L, author = "New", imageUrl = "new.png",
                isRead = false, isFavorite = false, guid = "dup"
            )
        )

        val all = articleDao.getAllArticles().first()
        assertEquals(1, all.size)
        val row = all[0]
        assertEquals(storedId, row.id)
        assertEquals("V2", row.title)
        assertEquals("http://test.com/2", row.link)
        assertEquals("new", row.description)
        assertEquals("new", row.content)
        assertEquals(200L, row.pubDate)
        assertEquals("New", row.author)
        assertEquals("new.png", row.imageUrl)
        // Reading state is owned by the user, so a sync must never reset it.
        assertTrue(row.isRead)
        assertTrue(row.isFavorite)
    }

    @Test
    fun deleteArticle() = runBlocking {
        val feedId = insertTestFeed()
        val article = Article(feedId = feedId, title = "Del", link = "", guid = "g1")
        val id = articleDao.insertArticle(article)
        val toDelete = articleDao.getArticleById(id)!!

        articleDao.deleteArticle(toDelete)
        assertNull(articleDao.getArticleById(id))
    }

    @Test
    fun deleteOldReadArticlesKeepsFavorited() = runBlocking {
        val feedId = insertTestFeed()
        // Read + favorited article older than cutoff: kept while the "Keep Favorites" setting is on.
        articleDao.insertArticle(Article(
            feedId = feedId, title = "FavRead", link = "",
            isRead = true, isFavorite = true, pubDate = 100L, guid = "g1"
        ))

        articleDao.deleteOldReadArticles(1000L, keepFavorites = true)

        val remaining = articleDao.getAllArticles().first()
        assertEquals(1, remaining.size)
    }

    @Test
    fun deleteOldReadArticlesWithoutKeepFavoritesAlsoDeletesFavorited() = runBlocking {
        val feedId = insertTestFeed()
        // With "Keep Favorites" off the user has asked for a full clear, so a favorited read article
        // past the cutoff must go. Undated and unread rows are still protected.
        articleDao.insertArticle(Article(
            feedId = feedId, title = "FavRead", link = "",
            isRead = true, isFavorite = true, pubDate = 100L, guid = "g1"
        ))
        articleDao.insertArticle(Article(
            feedId = feedId, title = "FavUnread", link = "",
            isRead = false, isFavorite = true, pubDate = 100L, guid = "g2"
        ))
        articleDao.insertArticle(Article(
            feedId = feedId, title = "FavUndated", link = "",
            isRead = true, isFavorite = true, pubDate = 0L, guid = "g3"
        ))

        articleDao.deleteOldReadArticles(1000L, keepFavorites = false)

        val remaining = articleDao.getAllArticles().first()
        assertEquals(2, remaining.size)
        assertTrue(remaining.any { it.title == "FavUnread" })
        assertTrue(remaining.any { it.title == "FavUndated" })
    }

    @Test
    fun deleteOldReadArticlesKeepsUndated() = runBlocking {
        val feedId = insertTestFeed()
        // pubDate == 0L is the "undated" sentinel, not a 1970 timestamp, so a positive cutoff
        // must never delete it even when it is read and not favorited.
        articleDao.insertArticle(Article(
            feedId = feedId, title = "Undated Read", link = "",
            isRead = true, isFavorite = false, pubDate = 0L, guid = "g1"
        ))
        articleDao.insertArticle(Article(
            feedId = feedId, title = "Expired Read", link = "",
            isRead = true, isFavorite = false, pubDate = 100L, guid = "g2"
        ))

        articleDao.deleteOldReadArticles(1000L, keepFavorites = true)

        val remaining = articleDao.getAllArticles().first()
        assertEquals(1, remaining.size)
        assertEquals("Undated Read", remaining[0].title)
    }

    @Test
    fun emptyDatabaseReturnsEmptyList() = runBlocking {
        val result = articleDao.getAllArticles().first()
        assertTrue(result.isEmpty())
        assertEquals(0, articleDao.getUnreadCount())
    }
}
