package com.newsreader.service

import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Feed
import io.mockk.coEvery
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RssSyncWorkerTest {

    private lateinit var application: NewsReaderApplication

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        mockkConstructor(RssParser::class)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun transientIoRetriesWithoutDuplicatingInsertedFeed() = runBlocking {
        coEvery { anyConstructed<RssParser>().parseFeed(any(), any()) } throws IOException("offline")
        val feed = Feed(name = "Saved once", url = "https://example.com/shared.xml")
        val request = RssSyncWorker.createAddFeedRequest(feed)

        val firstResult = worker(request.workSpec.input, request.id.toString()).doWork()
        val secondResult = worker(request.workSpec.input, request.id.toString()).doWork()

        assertTrue(firstResult is ListenableWorker.Result.Retry)
        assertTrue(secondResult is ListenableWorker.Result.Retry)
        val savedFeeds = application.repository.getAllFeedsSync()
            .filter { it.addRequestId == request.id.toString() }
        assertEquals(1, savedFeeds.size)
        assertEquals(feed.name, savedFeeds.single().name)
    }

    @Test
    fun permanentParseFailureStillReturnsInsertedFeedId() = runBlocking {
        coEvery { anyConstructed<RssParser>().parseFeed(any(), any()) } returns Pair(null, emptyList())
        val request = RssSyncWorker.createAddFeedRequest(
            Feed(name = "Saved before fetch", url = "https://example.com/invalid.xml")
        )

        val result = worker(request.workSpec.input, request.id.toString()).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        val savedFeed = application.repository.getFeedByAddRequestId(request.id.toString())!!
        assertEquals(savedFeed.id, result.outputData.getLong(RssSyncWorker.EXTRA_FEED_ID, -1L))
    }

    @Test
    fun everyAddActionGetsUniqueRequestEvenForDuplicateUrl() {
        val feed = Feed(name = "Duplicate URL", url = "https://example.com/shared.xml")

        val first = RssSyncWorker.createAddFeedRequest(feed)
        val second = RssSyncWorker.createAddFeedRequest(feed)

        assertNotEquals(first.id, second.id)
        assertNotEquals(
            first.workSpec.input.getString(RssSyncWorker.EXTRA_OPERATION_ID),
            second.workSpec.input.getString(RssSyncWorker.EXTRA_OPERATION_ID)
        )
    }

    private fun worker(inputData: androidx.work.Data, operationId: String): RssSyncWorker =
        TestListenableWorkerBuilder<RssSyncWorker>(application)
            .setInputData(inputData)
            .setId(java.util.UUID.fromString(operationId))
            .build()
}
