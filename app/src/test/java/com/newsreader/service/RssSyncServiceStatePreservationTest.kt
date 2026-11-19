package com.newsreader.service

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.model.Article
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * JVM orchestration regression for routine sync: [RssSyncService.syncFeed] is the only place that
 * decides how a fetched article reaches the database, so it has to route every article through the
 * state-preserving upsert and refresh feed metadata without ever naming the feed.
 *
 * Notifications use a real, enabled Android boundary so silence cannot pass because permission was
 * denied or a mocked Context threw inside the service's catch-all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class RssSyncServiceStatePreservationTest {

    private val feed = Feed(id = 1L, name = "Saved name", url = "https://example.com/feed.xml")
    private lateinit var application: Application
    private lateinit var manager: NotificationManager

    @Before
    fun enableNotifications() {
        application = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(application).edit()
            .putBoolean("notifications_enabled", true).apply()
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(manager).setNotificationsEnabled(true)
        NotificationService.createNotificationChannel(application)
        assertTrue(manager.notificationChannels.single().importance > NotificationManager.IMPORTANCE_NONE)
        manager.cancelAll()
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
        coEvery { repository.withTransaction<Any?>(any()) } coAnswers {
            firstArg<suspend () -> Any?>().invoke()
        }
        coEvery { repository.getFeedById(feed.id) } returns feed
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
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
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
    fun syncFeedReturnsOnlyNewIdsWithoutPostingANotification() {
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

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        assertEquals(listOf(7L), (outcome as FeedSyncOutcome.Synced).insertedArticleIds)
        assertEquals("syncFeed is an import primitive, not a notification publisher", 0, shadowOf(manager).size())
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
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        coVerify(exactly = 2) { repository.upsertArticleFromFetch(any()) }
        assertEquals(0, shadowOf(manager).size())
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
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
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
    fun syncFeedDoesNotAdvanceSuccessfulTimestampWhenTheChannelCouldNotBeParsed() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(null, emptyList())
        val repository = stubbedRepository()

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        assertEquals(FeedSyncFailure.Kind.PERMANENT, (outcome as FeedSyncOutcome.Failed).failure.kind)
        coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
        coVerify(exactly = 0) { repository.updateFeedLastUpdate(any(), any()) }
    }

    @Test
    fun syncFeedReportsTransientIoFromTheParser() {
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } throws IOException("timeout")
        val repository = stubbedRepository()

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        // Reported rather than thrown: the batch behind this feed still has to run, and the caller needs
        // the TRANSIENT marker to decide retry, which an exception type could not express.
        val failure = (outcome as FeedSyncOutcome.Failed).failure
        assertEquals(FeedSyncFailure.Kind.TRANSIENT, failure.kind)
        assertEquals(feed.id, failure.feedId)
        assertEquals("Could not reach the feed", failure.message)
    }

    @Test
    fun syncFeedReportsNewArticleRowIdsRatherThanACount() {
        val articles = listOf(
            Article(feedId = 1L, title = "New", link = "https://example.com/n", guid = "g-new"),
            // Neither negative nor zero upsert markers may appear as inserted ids.
            Article(feedId = 1L, title = "Known", link = "https://example.com/k", guid = "g-known"),
            Article(feedId = 1L, title = "Zero", link = "https://example.com/z", guid = "g-zero")
        )
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            Feed(name = "Channel", url = feed.url, description = "Desc"),
            articles
        )
        val repository = stubbedRepository(41L, -1L, 0L)

        val outcome = withParser(parser) {
            runBlocking { RssSyncService.syncFeed(feed, repository, application) }
        }

        assertEquals(listOf(41L), (outcome as FeedSyncOutcome.Synced).insertedArticleIds)
    }
}
