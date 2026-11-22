package com.newsreader.service

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Stage 7.2 orchestration: the service seeds the request with the stored validators, treats a `304`
 * as a body-less success that touches ONLY the validator columns, and never rewrites validators when
 * a fetch fails (so the last good state survives a persistent outage).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class RssSyncServiceValidatorsTest {

    private val feed = Feed(
        id = 1L,
        name = "Saved name",
        url = "https://example.com/feed.xml",
        etag = "\"old\"",
        lastModified = "Wed, 21 Oct 2015 07:28:00 GMT"
    )

    private lateinit var application: Application

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun withParser(parser: RssParser, block: () -> FeedSyncOutcome): FeedSyncOutcome {
        val original = RssSyncService.parser
        RssSyncService.parser = parser
        try {
            return block()
        } finally {
            RssSyncService.parser = original
        }
    }

    private fun repository(): NewsRepository {
        val repository = mockk<NewsRepository>()
        coEvery { repository.withTransaction<Any?>(any()) } coAnswers {
            firstArg<suspend () -> Any?>().invoke()
        }
        coEvery { repository.getFeedById(feed.id) } returns feed
        coEvery { repository.upsertArticleFromFetch(any()) } returns 1L
        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs
        coEvery { repository.updateFeedValidators(any(), any(), any()) } just Runs
        return repository
    }

    @Test
    fun notModifiedUpdatesOnlyValidatorsAndIngestsNothing() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(null, emptyList())
        parser.lastFetch = FetchMetadata(etag = "\"rotated\"", lastModified = null, notModified = true)
        val repository = repository()

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        assertTrue(outcome is FeedSyncOutcome.Synced)
        assertEquals(emptyList<Long>(), (outcome as FeedSyncOutcome.Synced).insertedArticleIds)
        coVerify(exactly = 1) { repository.updateFeedValidators(feed.id, "\"rotated\"", null) }
        coVerify(exactly = 0) { repository.upsertArticleFromFetch(any()) }
        coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
    }

    @Test
    fun storedValidatorsAreOfferedToTheParserBeforeFetching() {
        val parser = mockk<RssParser>()
        var seen: FetchValidators? = null
        coEvery { parser.parseFeed(feed.url, feed.id) } coAnswers {
            seen = parser.currentValidators
            Pair(Feed(name = "Channel title", url = feed.url, description = "Desc"), emptyList())
        }
        val repository = repository()

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        assertEquals(FetchValidators("\"old\"", "Wed, 21 Oct 2015 07:28:00 GMT"), seen)
    }

    @Test
    fun fullResponseStoresTheValidatorsItObserved() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel title", url = feed.url, description = "Desc"),
            emptyList()
        )
        parser.lastFetch = FetchMetadata(
            etag = "\"new\"",
            lastModified = "Thu, 22 Oct 2015 07:28:00 GMT",
            notModified = false
        )
        val repository = repository()

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        coVerify(exactly = 1) {
            repository.updateFeedValidators(feed.id, "\"new\"", "Thu, 22 Oct 2015 07:28:00 GMT")
        }
        coVerify(exactly = 1) { repository.updateFeedSyncMetadata(feed.id, any(), any()) }
    }

    @Test
    fun failureLeavesTheStoredValidatorsUntouched() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } throws IOException("offline")
        val repository = repository()

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        assertTrue(outcome is FeedSyncOutcome.Failed)
        coVerify(exactly = 0) { repository.updateFeedValidators(any(), any(), any()) }
        coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
    }
}
