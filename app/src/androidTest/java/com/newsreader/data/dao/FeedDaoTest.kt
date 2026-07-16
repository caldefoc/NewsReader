package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.newsreader.data.database.NewsReaderDatabase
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
class FeedDaoTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var feedDao: FeedDao
    private lateinit var categoryDao: CategoryDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        feedDao = database.feedDao()
        categoryDao = database.categoryDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    // --- Happy path ---

    @Test
    fun insertAndRetrieveFeed() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "RSS Feed", url = "http://rss.com"))
        assertTrue(id > 0)

        val feed = feedDao.getFeedById(id)
        assertNotNull(feed)
        assertEquals("RSS Feed", feed!!.name)
        assertEquals("http://rss.com", feed.url)
    }

    @Test
    fun getAllFeedsOrderedByName() = runBlocking {
        feedDao.insertFeed(Feed(name = "Zebra", url = "http://z.com"))
        feedDao.insertFeed(Feed(name = "Alpha", url = "http://a.com"))
        feedDao.insertFeed(Feed(name = "Middle", url = "http://m.com"))

        val result = feedDao.getAllFeeds().first()
        assertEquals(3, result.size)
        assertEquals("Alpha", result[0].name)
        assertEquals("Middle", result[1].name)
        assertEquals("Zebra", result[2].name)
    }

    @Test
    fun getAllFeedsSync() = runBlocking {
        feedDao.insertFeed(Feed(name = "A", url = "http://a.com"))
        feedDao.insertFeed(Feed(name = "B", url = "http://b.com"))

        val result = feedDao.getAllFeedsSync()
        assertEquals(2, result.size)
    }

    @Test
    fun getFeedsByCategory() = runBlocking {
        val catId = categoryDao.insertCategory(Category(name = "Tech"))
        feedDao.insertFeed(Feed(name = "In Cat", url = "http://in.com", categoryId = catId))
        feedDao.insertFeed(Feed(name = "No Cat", url = "http://no.com"))

        val result = feedDao.getFeedsByCategory(catId).first()
        assertEquals(1, result.size)
        assertEquals("In Cat", result[0].name)
    }

    @Test
    fun getFeedsWithoutCategory() = runBlocking {
        val catId = categoryDao.insertCategory(Category(name = "Cat"))
        feedDao.insertFeed(Feed(name = "In Cat", url = "http://in.com", categoryId = catId))
        feedDao.insertFeed(Feed(name = "No Cat", url = "http://no.com"))

        val result = feedDao.getFeedsWithoutCategory().first()
        assertEquals(1, result.size)
        assertEquals("No Cat", result[0].name)
    }

    @Test
    fun getFeedByUrl() = runBlocking {
        feedDao.insertFeed(Feed(name = "Unique", url = "http://unique.com/rss"))

        val feed = feedDao.getFeedByUrl("http://unique.com/rss")
        assertNotNull(feed)
        assertEquals("Unique", feed!!.name)
    }

    @Test
    fun updateFeed() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Old", url = "http://old.com"))
        val feed = feedDao.getFeedById(id)!!

        feedDao.updateFeed(feed.copy(name = "New", displayName = "Short"))
        val updated = feedDao.getFeedById(id)
        assertEquals("New", updated!!.name)
        assertEquals("Short", updated.displayName)
    }

    @Test
    fun deleteFeed() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Del", url = "http://del.com"))
        val feed = feedDao.getFeedById(id)!!

        feedDao.deleteFeed(feed)
        assertNull(feedDao.getFeedById(id))
    }

    @Test
    fun updateLastUpdateTime() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "T", url = "http://t.com"))
        assertEquals(0L, feedDao.getFeedById(id)!!.lastUpdateTime)

        feedDao.updateLastUpdateTime(id, 12345L)
        assertEquals(12345L, feedDao.getFeedById(id)!!.lastUpdateTime)
    }

    // --- Edge cases ---

    @Test
    fun getFeedByIdNotFound() = runBlocking {
        assertNull(feedDao.getFeedById(999L))
    }

    @Test
    fun getFeedByUrlNotFound() = runBlocking {
        assertNull(feedDao.getFeedByUrl("http://nonexistent.com"))
    }

    @Test
    fun emptyDatabaseReturnsEmptyList() = runBlocking {
        assertTrue(feedDao.getAllFeeds().first().isEmpty())
    }

    @Test
    fun feedDefaultsValues() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Defaults", url = "http://d.com"))
        val feed = feedDao.getFeedById(id)!!

        assertEquals("", feed.displayName)
        assertNull(feed.categoryId)
        assertFalse(feed.isFavorite)
        assertFalse(feed.retrieveFullText)
        assertFalse(feed.downloadAllPictures)
        assertFalse(feed.wifiOnly)
        assertEquals(0L, feed.lastUpdateTime)
        assertEquals("", feed.description)
    }

    @Test
    fun feedWithAllOptionsSet() = runBlocking {
        val catId = categoryDao.insertCategory(Category(name = "Cat"))
        val id = feedDao.insertFeed(Feed(
            name = "Full",
            url = "http://full.com",
            displayName = "Short Name",
            categoryId = catId,
            isFavorite = true,
            retrieveFullText = true,
            downloadAllPictures = true,
            wifiOnly = true,
            description = "A full feed"
        ))

        val feed = feedDao.getFeedById(id)!!
        assertEquals("Short Name", feed.displayName)
        assertEquals(catId, feed.categoryId)
        assertTrue(feed.retrieveFullText)
        assertTrue(feed.downloadAllPictures)
        assertTrue(feed.wifiOnly)
    }

    @Test
    fun feedEffectiveDisplayName() = runBlocking {
        val id1 = feedDao.insertFeed(Feed(name = "Long Name", url = "http://a.com", displayName = "Short"))
        val id2 = feedDao.insertFeed(Feed(name = "Only Name", url = "http://b.com"))

        assertEquals("Short", feedDao.getFeedById(id1)!!.getEffectiveDisplayName())
        assertEquals("Only Name", feedDao.getFeedById(id2)!!.getEffectiveDisplayName())
    }

    @Test
    fun deleteFeedCascadesCategorySetNull() = runBlocking {
        val catId = categoryDao.insertCategory(Category(name = "Cat"))
        val feedId = feedDao.insertFeed(Feed(name = "F", url = "http://f.com", categoryId = catId))

        // Delete category -> feed's categoryId should become null (SET_NULL)
        val category = categoryDao.getCategoryById(catId)!!
        categoryDao.deleteCategory(category)

        val feed = feedDao.getFeedById(feedId)
        assertNotNull(feed)
        assertNull(feed!!.categoryId)
    }
}
