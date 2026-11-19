package com.newsreader.data.repository

import com.newsreader.data.dao.ArticleDao
import com.newsreader.data.dao.CategoryDao
import com.newsreader.data.dao.FeedDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import io.mockk.*
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class NewsRepositoryTest {

    @MockK
    private lateinit var categoryDao: CategoryDao

    @MockK
    private lateinit var feedDao: FeedDao

    @MockK
    private lateinit var articleDao: ArticleDao

    private lateinit var repository: NewsRepository

    @Before
    fun setup() {
        MockKAnnotations.init(this)
        repository = NewsRepository(categoryDao, feedDao, articleDao)
    }

    // --- Categories ---

    @Test
    fun getAllCategoriesDelegatesToDao() = runBlocking {
        val categories = listOf(Category(id = 1, name = "Tech"), Category(id = 2, name = "Music"))
        every { categoryDao.getAllCategories() } returns flowOf(categories)

        val result = repository.getAllCategories().first()
        assertEquals(2, result.size)
        assertEquals("Tech", result[0].name)
        verify { categoryDao.getAllCategories() }
    }

    @Test
    fun getAllCategoriesSyncDelegatesToDao() = runBlocking {
        val categories = listOf(Category(id = 1, name = "A"))
        coEvery { categoryDao.getAllCategoriesSync() } returns categories

        val result = repository.getAllCategoriesSync()
        assertEquals(1, result.size)
        coVerify { categoryDao.getAllCategoriesSync() }
    }

    @Test
    fun getCategoryByIdDelegatesToDao() = runBlocking {
        val category = Category(id = 1, name = "Tech")
        coEvery { categoryDao.getCategoryById(1L) } returns category
        coEvery { categoryDao.getCategoryById(999L) } returns null

        assertNotNull(repository.getCategoryById(1L))
        assertNull(repository.getCategoryById(999L))
    }

    @Test
    fun insertCategoryDelegatesToDao() = runBlocking {
        val category = Category(name = "New")
        coEvery { categoryDao.insertCategory(category) } returns 5L

        val id = repository.insertCategory(category)
        assertEquals(5L, id)
        coVerify { categoryDao.insertCategory(category) }
    }

    @Test
    fun updateCategoryDelegatesToDao() = runBlocking {
        val category = Category(id = 1, name = "Updated")
        coEvery { categoryDao.updateCategory(category) } just Runs

        repository.updateCategory(category)
        coVerify { categoryDao.updateCategory(category) }
    }

    @Test
    fun deleteCategoryDelegatesToDao() = runBlocking {
        val category = Category(id = 1, name = "Del")
        coEvery { categoryDao.deleteCategory(category) } just Runs

        repository.deleteCategory(category)
        coVerify { categoryDao.deleteCategory(category) }
    }

    @Test
    fun getCategoryCountDelegatesToDao() = runBlocking {
        coEvery { categoryDao.getCategoryCount() } returns 3

        assertEquals(3, repository.getCategoryCount())
    }

    // --- Feeds ---

    @Test
    fun getAllFeedsDelegatesToDao() = runBlocking {
        val feeds = listOf(Feed(id = 1, name = "F1", url = "http://f1.com"))
        every { feedDao.getAllFeeds() } returns flowOf(feeds)

        val result = repository.getAllFeeds().first()
        assertEquals(1, result.size)
    }

    @Test
    fun getAllFeedsSyncDelegatesToDao() = runBlocking {
        val feeds = listOf(Feed(id = 1, name = "F1", url = "http://f1.com"))
        coEvery { feedDao.getAllFeedsSync() } returns feeds

        assertEquals(1, repository.getAllFeedsSync().size)
    }

    @Test
    fun getFeedsByCategoryDelegatesToDao() = runBlocking {
        val feeds = listOf(Feed(id = 1, name = "F1", url = "http://f1.com", categoryId = 1L))
        every { feedDao.getFeedsByCategory(1L) } returns flowOf(feeds)

        val result = repository.getFeedsByCategory(1L).first()
        assertEquals(1, result.size)
    }

    @Test
    fun getFeedsWithoutCategoryDelegatesToDao() = runBlocking {
        every { feedDao.getFeedsWithoutCategory() } returns flowOf(emptyList())

        assertTrue(repository.getFeedsWithoutCategory().first().isEmpty())
    }

    @Test
    fun getFeedByIdDelegatesToDao() = runBlocking {
        val feed = Feed(id = 1, name = "F", url = "http://f.com")
        coEvery { feedDao.getFeedById(1L) } returns feed
        coEvery { feedDao.getFeedById(999L) } returns null

        assertNotNull(repository.getFeedById(1L))
        assertNull(repository.getFeedById(999L))
    }

    @Test
    fun getFeedByUrlDelegatesToDao() = runBlocking {
        val feed = Feed(id = 1, name = "F", url = "http://f.com")
        coEvery { feedDao.getFeedByUrl("http://f.com") } returns feed
        coEvery { feedDao.getFeedByUrl("http://none.com") } returns null

        assertNotNull(repository.getFeedByUrl("http://f.com"))
        assertNull(repository.getFeedByUrl("http://none.com"))
    }

    @Test
    fun insertFeedDelegatesToDao() = runBlocking {
        val feed = Feed(name = "New", url = "http://new.com")
        coEvery { feedDao.getAllFeedsSync() } returns emptyList()
        coEvery { feedDao.insertFeed(feed.copy(url = "http://new.com/")) } returns 10L

        assertEquals(10L, repository.insertFeed(feed))
    }

    @Test
    fun updateFeedDelegatesToDao() = runBlocking {
        val feed = Feed(id = 1, name = "Upd", url = "http://upd.com")
        val normalized = feed.copy(url = "http://upd.com/")
        coEvery { feedDao.getAllFeedsSync() } returns listOf(feed)
        coEvery { feedDao.updateFeed(normalized) } just Runs

        repository.updateFeed(feed)
        coVerify { feedDao.updateFeed(normalized) }
    }

    @Test
    fun deleteFeedDelegatesToDao() = runBlocking {
        val feed = Feed(id = 1, name = "Del", url = "http://del.com")
        coEvery { feedDao.deleteFeed(feed) } just Runs

        repository.deleteFeed(feed)
        coVerify { feedDao.deleteFeed(feed) }
    }

    @Test
    fun updateFeedLastUpdateDelegatesToDao() = runBlocking {
        coEvery { feedDao.updateLastUpdateTime(1L, 5000L) } just Runs

        repository.updateFeedLastUpdate(1L, 5000L)
        coVerify { feedDao.updateLastUpdateTime(1L, 5000L) }
    }

    // --- Articles ---

    @Test
    fun getAllArticlesDelegatesToDao() = runBlocking {
        val articles = listOf(Article(id = 1, feedId = 1, title = "A", link = ""))
        every { articleDao.getAllArticles() } returns flowOf(articles)

        assertEquals(1, repository.getAllArticles().first().size)
    }

    @Test
    fun getAllArticlesOldestFirstDelegatesToDao() = runBlocking {
        every { articleDao.getAllArticlesOldestFirst() } returns flowOf(emptyList())

        assertTrue(repository.getAllArticlesOldestFirst().first().isEmpty())
    }

    @Test
    fun getArticlesByFeedDelegatesToDao() = runBlocking {
        every { articleDao.getArticlesByFeed(1L) } returns flowOf(emptyList())

        assertTrue(repository.getArticlesByFeed(1L).first().isEmpty())
    }

    @Test
    fun getArticlesByCategoryDelegatesToDao() = runBlocking {
        every { articleDao.getArticlesByCategory(1L) } returns flowOf(emptyList())

        assertTrue(repository.getArticlesByCategory(1L).first().isEmpty())
    }

    @Test
    fun getFavoriteArticlesDelegatesToDao() = runBlocking {
        every { articleDao.getFavoriteArticles() } returns flowOf(emptyList())

        assertTrue(repository.getFavoriteArticles().first().isEmpty())
    }

    @Test
    fun getUnreadArticlesDelegatesToDao() = runBlocking {
        every { articleDao.getUnreadArticles() } returns flowOf(emptyList())

        assertTrue(repository.getUnreadArticles().first().isEmpty())
    }

    @Test
    fun getArticleByIdDelegatesToDao() = runBlocking {
        coEvery { articleDao.getArticleById(1L) } returns null

        assertNull(repository.getArticleById(1L))
    }

    @Test
    fun getArticleByGuidDelegatesToDao() = runBlocking {
        coEvery { articleDao.getArticleByGuid("g1", 1L) } returns null

        assertNull(repository.getArticleByGuid("g1", 1L))
    }

    @Test
    fun insertArticleDelegatesToDao() = runBlocking {
        val article = Article(feedId = 1, title = "T", link = "")
        coEvery { articleDao.insertArticle(article) } returns 1L

        assertEquals(1L, repository.insertArticle(article))
    }

    @Test
    fun insertArticlesDelegatesToDao() = runBlocking {
        val articles = listOf(Article(feedId = 1, title = "T", link = ""))
        coEvery { articleDao.insertArticles(articles) } just Runs

        repository.insertArticles(articles)
        coVerify { articleDao.insertArticles(articles) }
    }

    @Test
    fun upsertArticleFromFetchDelegatesToDao() = runBlocking {
        val article = Article(feedId = 1, title = "T", link = "", guid = "g1")
        coEvery { articleDao.upsertArticleFromFetch(article) } returns -1L

        assertEquals(-1L, repository.upsertArticleFromFetch(article))
    }

    @Test
    fun updateReadStatusDelegatesToDao() = runBlocking {
        coEvery { articleDao.updateReadStatus(1L, true) } just Runs

        repository.updateReadStatus(1L, true)
        coVerify { articleDao.updateReadStatus(1L, true) }
    }

    @Test
    fun updateFavoriteStatusDelegatesToDao() = runBlocking {
        coEvery { articleDao.updateFavoriteStatus(1L, true) } just Runs

        repository.updateFavoriteStatus(1L, true)
        coVerify { articleDao.updateFavoriteStatus(1L, true) }
    }

    @Test
    fun updateContentDelegatesToDao() = runBlocking {
        coEvery { articleDao.updateContent(1L, "content") } just Runs

        repository.updateContent(1L, "content")
        coVerify { articleDao.updateContent(1L, "content") }
    }

    @Test
    fun deleteOldReadArticlesDelegatesToDao() = runBlocking {
        coEvery { articleDao.deleteOldReadArticles(5000L, keepFavorites = true) } just Runs

        repository.deleteOldReadArticles(5000L, keepFavorites = true)
        coVerify { articleDao.deleteOldReadArticles(5000L, true) }
    }

    @Test
    fun getUnreadCountDelegatesToDao() = runBlocking {
        coEvery { articleDao.getUnreadCount() } returns 5

        assertEquals(5, repository.getUnreadCount())
    }
}
