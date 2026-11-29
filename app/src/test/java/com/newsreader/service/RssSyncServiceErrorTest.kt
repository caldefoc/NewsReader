package com.newsreader.service

import android.content.Context
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.MalformedURLException

class RssSyncServiceErrorTest {

    private val feed = Feed(id = 1L, name = "Feed", url = "https://example.com/feed.xml")

    @Test
    fun syncFeedClassifiesTransientIoInsteadOfThrowingIt() {
        val parser = mockk<RssParser>().also { p ->
            coEvery { p.parseFeed(feed.url, feed.id) } throws IOException("timeout")
        }
        val repository = mockk<NewsRepository>(relaxed = true)

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        // The exception channel is gone by design. Throwing was how the batch lost every feed behind the
        // failed one, and it told the worker only "something io-ish happened", never whether a retry
        // could plausibly help.
        val failure = outcome as FeedSyncOutcome.Failed
        assertEquals(FeedSyncFailure.Kind.TRANSIENT, failure.failure.kind)
        assertEquals("Could not reach the feed", failure.failure.message)
    }

    @Test
    fun typedTransportFailuresPreserveRetryClassificationAndSafeMessage() {
        val errors = com.newsreader.data.remote.FeedFetchException.Reason.values().filter {
            it != com.newsreader.data.remote.FeedFetchException.Reason.HTTP_STATUS
        }.map { com.newsreader.data.remote.FeedFetchException(it) } +
            listOf(404, 429, 503).map { com.newsreader.data.remote.FeedFetchException(
                com.newsreader.data.remote.FeedFetchException.Reason.HTTP_STATUS, it) }
        errors.forEach { error ->
            val parser = mockk<RssParser>().also { p -> coEvery { p.parseFeed(feed.url, feed.id) } throws error }
            val outcome = withParser(parser) {
                runBlocking { RssSyncService.syncFeed(feed, mockk(relaxed = true), mockk<Context>()) }
            } as FeedSyncOutcome.Failed
            assertEquals(if (error.retryable) FeedSyncFailure.Kind.TRANSIENT else FeedSyncFailure.Kind.PERMANENT, outcome.failure.kind)
            assertEquals(error.message, outcome.failure.message)
        }
    }

    @Test
    fun arbitraryExceptionMessagesNeverReachDisplayedErrors() {
        listOf(IOException("https://user:secret@example.com/?token=secret"),
            IllegalStateException("https://example.com/?token=secret")).forEach { error ->
            val parser = mockk<RssParser>().also { p -> coEvery { p.parseFeed(feed.url, feed.id) } throws error }
            val outcome = withParser(parser) {
                runBlocking { RssSyncService.syncFeed(feed, mockk(relaxed = true), mockk<Context>()) }
            } as FeedSyncOutcome.Failed
            org.junit.Assert.assertFalse(outcome.failure.message.contains("secret"))
        }
    }

    @Test
    fun syncFeedClassifiesAnUnparsableUrlAsPermanent() {
        val parser = mockk<RssParser>().also { p ->
            coEvery { p.parseFeed(feed.url, feed.id) } throws MalformedURLException("not a url")
        }
        val repository = mockk<NewsRepository>(relaxed = true)

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        // MalformedURLException is an IOException, so ordering this case ahead of the io catch is the
        // only thing that stops a hopeless URL from consuming the whole exponential backoff schedule.
        assertEquals(
            FeedSyncFailure.Kind.PERMANENT,
            (outcome as FeedSyncOutcome.Failed).failure.kind
        )
    }

    @Test
    fun syncFeedRethrowsCancellation() {
        val parser = mockk<RssParser>().also { p ->
            coEvery { p.parseFeed(feed.url, feed.id) } throws CancellationException("cancelled")
        }

        // Cancellation is the one case that must stay an exception: classifying it as a feed failure
        // would let WorkManager retry a job the system deliberately stopped.
        assertThrows(CancellationException::class.java) {
            withParser(parser) {
                runBlocking { RssSyncService.syncFeed(feed, mockk(), mockk<Context>()) }
            }
        }
    }

    @Test
    fun syncFailuresUseReadableFeedDisplayNames() {
        val unreadableParser = mockk<RssParser>().also {
            coEvery { it.parseFeed(feed.url, feed.id) } returns Pair(null, emptyList())
        }
        val unreadable = feed.copy(name = "BBC%20News")
        val unreadableOutcome = withParser(unreadableParser) {
            runBlocking { RssSyncService.syncFeed(unreadable, mockk(relaxed = true), mockk<Context>()) }
        } as FeedSyncOutcome.Failed
        assertEquals("BBC News", unreadableOutcome.failure.feedName)

        val offlineParser = mockk<RssParser>().also {
            coEvery { it.parseFeed(feed.url, feed.id) } throws IOException("offline")
        }
        val customName = feed.copy(name = "BBC%20News", displayName = "My News")
        val offlineOutcome = withParser(offlineParser) {
            runBlocking { RssSyncService.syncFeed(customName, mockk(relaxed = true), mockk<Context>()) }
        } as FeedSyncOutcome.Failed
        assertEquals("My News", offlineOutcome.failure.feedName)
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
}
