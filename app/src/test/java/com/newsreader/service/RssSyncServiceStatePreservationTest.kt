package com.newsreader.service

import android.content.Context
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * JVM orchestration regression for routine sync: [RssSyncService.syncFeed] is the only place that
 * decides how a fetched article reaches the database, so it has to route every article through the
 * state-preserving upsert and refresh feed metadata without ever naming the feed.
 *
 * The notification boundary is stubbed because it is real code that touches [Context]: left unmocked
 * it throws inside `syncFeed`, the service catch-all swallows the failure and the run never reaches
 * completion, which silently hides the "only new articles are counted" contract.
 */
class RssSyncServiceStatePreservationTest {

    private val feed = Feed(id = 1L, name = "Saved name", url = "https://example.com/feed.xml")

    @Before
    fun stubNotificationBoundary() {
        mockkObject(NotificationService)
        every { NotificationService.showNotification(any(), any(), any(), any()) } just Runs
    }

    @After
    fun releaseMocks() {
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

    private fun stubbedRepository(vararg upsertResults: Long): NewsRepository {
        val repository = mockk<NewsRepository>()
        val answers = upsertResults.toMutableList()
        coEvery { repository.upsertArticleFromFetch(any()) } coAnswers {
            if (answers.isNotEmpty()) answers.removeAt(0) else -1L
        }
        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs
        coEvery { repository.updateFeedLastUpdate(any(), any()) } just Runs
        return repository
    }

    @Test
    fun syncFeedRoutesEveryFetchedArticleThroughTheStatePreservingUpsert() {
        val articles = listOf(
            Article(feedId = 1L, title = "A", link = "https://example.com/a", guid = "g-a"),
            Article(feedId = 1L, title = "B", link = "https://example.com/b", guid = "g-b")
        )
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel title", url = feed.url, description = "Channel description"),
            articles
        )
        val repository = stubbedRepository(-1L, 7L)

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        coVerify(exactly = 1) {
            repository.upsertArticleFromFetch(match { it.guid == "g-a" })
        }
        coVerify(exactly = 1) {
            repository.upsertArticleFromFetch(match { it.guid == "g-b" })
        }
        // The raw REPLACE insert would wipe isRead/isFavorite, so sync must not reach for it.
        coVerify(exactly = 0) { repository.insertArticle(any()) }
        coVerify(exactly = 0) { repository.insertArticles(any()) }
        coVerify(exactly = 0) { repository.getArticleByGuid(any(), any()) }
    }

    @Test
    fun syncFeedCountsOnlyGenuinelyNewArticlesForTheNotification() {
        val articles = listOf(
            Article(feedId = 1L, title = "A", link = "https://example.com/a", guid = "g-a"),
            Article(feedId = 1L, title = "B", link = "https://example.com/b", guid = "g-b")
        )
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel title", url = feed.url, description = "Channel description"),
            articles
        )
        // One row already existed (-1L) and only the second insert produced a new id (7L).
        val repository = stubbedRepository(-1L, 7L)

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        // The badge count is the number of genuinely new articles, not the number of fetched ones.
        verify(exactly = 1) {
            NotificationService.showNotification(any(), any(), any(), 1)
        }
        verify(exactly = 0) {
            NotificationService.showNotification(any(), any(), any(), 2)
        }
    }

    @Test
    fun syncFeedStaysSilentWhenEveryFetchedArticleAlreadyExisted() {
        val articles = listOf(
            Article(feedId = 1L, title = "A", link = "https://example.com/a", guid = "g-a"),
            Article(feedId = 1L, title = "B", link = "https://example.com/b", guid = "g-b")
        )
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel title", url = feed.url, description = "Channel description"),
            articles
        )
        val repository = stubbedRepository(-1L, -1L)

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        coVerify(exactly = 2) { repository.upsertArticleFromFetch(any()) }
        verify(exactly = 0) {
            NotificationService.showNotification(any(), any(), any(), any())
        }
    }

    @Test
    fun syncFeedRefreshesFeedMetadataWithoutPassingAnyName() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel title", url = feed.url, description = "Channel description"),
            emptyList()
        )
        val repository = stubbedRepository()

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        coVerify(exactly = 1) {
            repository.updateFeedSyncMetadata(
                feedId = 1L,
                description = "Channel description",
                lastUpdateTime = any()
            )
        }
        // One write path only: the separate last-update call is now redundant.
        coVerify(exactly = 0) { repository.updateFeedLastUpdate(any(), any()) }
    }

    @Test
    fun syncFeedStillBumpsLastUpdateWhenTheChannelCouldNotBeParsed() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(null, emptyList())
        val repository = stubbedRepository()

        withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
        coVerify(exactly = 1) { repository.updateFeedLastUpdate(1L, any()) }
    }

    @Test
    fun syncFeedReportsTransientIoFromTheParser() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } throws IOException("timeout")
        val repository = stubbedRepository()

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        // Reported rather than thrown: the batch behind this feed still has to run, and the caller needs
        // the TRANSIENT marker to decide retry, which an exception type could not express.
        val failure = (outcome as FeedSyncOutcome.Failed).failure
        assertEquals(FeedSyncFailure.Kind.TRANSIENT, failure.kind)
        assertEquals(feed.id, failure.feedId)
        assertEquals("timeout", failure.message)
    }

    @Test
    fun syncFeedReportsNewArticleRowIdsRatherThanACount() {
        val articles = listOf(
            Article(feedId = 1L, title = "New", link = "https://example.com/n", guid = "g-new"),
            // A repaired guid returns a non-positive marker, so it must not appear as inserted.
            Article(feedId = 1L, title = "Known", link = "https://example.com/k", guid = "g-known")
        )
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel", url = feed.url, description = "Desc"),
            articles
        )
        val repository = stubbedRepository(41L, -1L)

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
        }

        assertEquals(listOf(41L), (outcome as FeedSyncOutcome.Synced).insertedArticleIds)
    }
}
