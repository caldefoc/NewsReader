package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Feed
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The two new feed columns only earn their place if they answer two *different* questions, so that
 * separation is what is asserted here rather than merely that the columns can be written. If a failure
 * were allowed to move `lastUpdateTime`, a feed that has been broken for a week would present itself as
 * freshly updated — which is the exact lie the plan's "distinguish saved from fetched successfully"
 * bullet exists to stop.
 */
@RunWith(RobolectricTestRunner::class)
class FeedSyncStatusTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var feedDao: FeedDao

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        feedDao = database.feedDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun aSavedFeedHasNoSyncHistoryYet() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Saved", url = "https://example.com/a.xml"))

        val saved = feedDao.getFeedById(id)!!
        assertEquals("a feed that has never been fetched must not claim an attempt", 0L, saved.lastSyncAttemptTime)
        assertNull(saved.lastSyncError)
        assertEquals(0L, saved.lastUpdateTime)
    }

    @Test
    fun aSuccessfulSyncStampsTheAttemptAndClearsAnyEarlierError() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Recovering", url = "https://example.com/b.xml"))
        feedDao.recordSyncFailure(id, attemptTime = 4_000L, error = "Server said 500")

        feedDao.updateSyncMetadata(id, "Fresh description", lastUpdateTime = 9_000L)

        val recovered = feedDao.getFeedById(id)!!
        assertNull("a feed that just worked must not keep advertising an old problem", recovered.lastSyncError)
        assertEquals(9_000L, recovered.lastUpdateTime)
        assertEquals("the attempt is the update on a success", 9_000L, recovered.lastSyncAttemptTime)
        assertEquals("Fresh description", recovered.description)
    }

    @Test
    fun recordingAFailureLeavesTheLastSuccessfulUpdateAlone() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Failing", url = "https://example.com/c.xml"))
        feedDao.updateSyncMetadata(id, "Good description", lastUpdateTime = 5_000L)

        feedDao.recordSyncFailure(id, attemptTime = 8_000L, error = "That address is not a valid URL")

        val failing = feedDao.getFeedById(id)!!
        assertEquals("failure must not rewrite when the feed last worked", 5_000L, failing.lastUpdateTime)
        assertEquals(8_000L, failing.lastSyncAttemptTime)
        assertEquals("That address is not a valid URL", failing.lastSyncError)
        assertEquals("Good description", failing.description)
    }

    @Test
    fun aRespondingServerWithNoReadableChannelIsStillAFailure() = runBlocking {
        val id = feedDao.insertFeed(Feed(name = "Html page", url = "https://example.com/d.xml"))

        // The service bumps lastUpdateTime here because the server did answer, then records why nothing
        // arrived. Both writes must survive each other, in that order.
        feedDao.updateLastUpdateTime(id, 6_000L)
        feedDao.recordSyncFailure(id, attemptTime = 6_000L, error = "No readable feed document at this address")

        val row = feedDao.getFeedById(id)!!
        assertEquals(6_000L, row.lastUpdateTime)
        assertEquals("No readable feed document at this address", row.lastSyncError)
    }

    @Test
    fun recordingAFailureForAnUnknownFeedIsHarmless() = runBlocking {
        feedDao.recordSyncFailure(9_999L, attemptTime = 1_000L, error = "Gone")

        assertEquals(0, feedDao.getAllFeedsSync().size)
    }
}
