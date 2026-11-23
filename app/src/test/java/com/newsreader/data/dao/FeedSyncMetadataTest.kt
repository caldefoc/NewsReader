package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Feed
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * JVM regression for the feed half of routine sync: the channel title in an RSS document is not the
 * user's chosen feed name, so the sync metadata update must be physically incapable of writing it.
 */
@RunWith(RobolectricTestRunner::class)
class FeedSyncMetadataTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var feedDao: FeedDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        feedDao = database.feedDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun syncMetadataRefreshKeepsTheUserFeedNameAndUpdatesDescriptionAndTime() = runBlocking {
        val feedId = feedDao.insertFeed(
            Feed(
                name = "我的科技订阅",
                url = "https://example.com/rss",
                displayName = "科技",
                description = "Old description",
                lastUpdateTime = 1L
            )
        )

        // The new signature carries no name at all: the channel title cannot reach the write.
        feedDao.updateSyncMetadata(
            feedId = feedId,
            description = "Fetched channel description",
            lastUpdateTime = 9000L
        )

        val saved = feedDao.getFeedById(feedId)!!
        assertEquals("我的科技订阅", saved.name)
        assertEquals("科技", saved.displayName)
        assertEquals("Fetched channel description", saved.description)
        assertEquals(9000L, saved.lastUpdateTime)
        assertEquals("https://example.com/rss", saved.url)
    }

    @Test
    fun syncMetadataRefreshDoesNotDisturbOtherFeedRowColumns() = runBlocking {
        val categoryId = database.categoryDao().insertCategory(
            com.newsreader.data.model.Category(name = "Tech")
        )
        val feedId = feedDao.insertFeed(
            Feed(
                name = "Saved name",
                url = "https://example.com/other.rss",
                categoryId = categoryId,
                isFavorite = true,
                retrieveFullText = true,
                downloadAllPictures = true,
                wifiOnly = true
            )
        )

        feedDao.updateSyncMetadata(feedId, "Fresh description", 2000L)

        val saved = feedDao.getFeedById(feedId)!!
        assertEquals("Saved name", saved.name)
        assertEquals("", saved.displayName)
        assertEquals(categoryId, saved.categoryId)
        assertEquals(true, saved.isFavorite)
        assertEquals(true, saved.retrieveFullText)
        assertEquals(true, saved.downloadAllPictures)
        assertEquals(true, saved.wifiOnly)
        assertEquals("Fresh description", saved.description)
        assertEquals(2000L, saved.lastUpdateTime)
    }

    @Test
    fun syncMetadataRefreshOnUnknownFeedIsANoOp() = runBlocking {
        feedDao.insertFeed(Feed(name = "Other feed", url = "https://example.com/other"))

        feedDao.updateSyncMetadata(9999L, "Fresh description", 2000L)

        val remaining = feedDao.getAllFeedsSync().single()
        assertEquals("Other feed", remaining.name)
        assertEquals("", remaining.description)
        assertEquals(0L, remaining.lastUpdateTime)
    }

    @Test
    fun editingAFeedKeepsTheValidatorsSoTheNextRefreshStillRevalidates() = runBlocking {
        val feedId = feedDao.insertFeed(Feed(name = "Original name", url = "https://example.com/rss"))
        feedDao.updateFeedValidators(feedId, etag = "\"v7\"", lastModified = "Wed, 21 Oct 2015 07:28:00 GMT")

        // The edit dialog rebuilds the entity from a copy of the stored row; if the rename ever writes
        // a fresh Feed instead, the revalidation headers silently disappear and every refresh pays for a
        // full document again.
        val stored = feedDao.getFeedById(feedId)!!
        feedDao.updateFeed(stored.copy(name = "Renamed feed", displayName = "Renamed"))

        val edited = feedDao.getFeedById(feedId)!!
        assertEquals("Renamed feed", edited.name)
        assertEquals("\"v7\"", edited.etag)
        assertEquals("Wed, 21 Oct 2015 07:28:00 GMT", edited.lastModified)
    }
}
