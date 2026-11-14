package com.newsreader.service

import android.content.Context
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

/**
 * JVM orchestration regression for routine sync: [RssSyncService.syncFeed] is the only place that
 * decides how a fetched article reaches the database, so it has to route every article through the
 * state-preserving upsert and refresh feed metadata without ever naming the feed.
 */
class RssSyncServiceStatePreservationTest {

    private val feed = Feed(id = 1L, name = "Saved name", url = "https://example.com/feed.xml")

    private fun withParser(parser: RssParser, block: () -> Unit) {
        val original = RssSyncService.parser
        RssSyncService.parser = parser
        try {
            block()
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
    fun syncFeedPropagatesTransientIoFromTheParser() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } throws IOException("timeout")
        val repository = stubbedRepository()

        withParser(parser) {
            assertThrows(IOException::class.java) {
                runBlocking { RssSyncService.syncFeed(feed, repository, mockk<Context>()) }
            }
        }
    }
}
