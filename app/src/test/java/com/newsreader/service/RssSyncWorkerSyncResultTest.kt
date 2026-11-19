package com.newsreader.service

import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.IOException
import java.net.MalformedURLException

/**
 * WorkManager only ever sees a `Result`, so this is where [SyncResult] earns its keep.
 *
 * The branch table itself is asserted through [RssSyncWorker.verdictFor] rather than by steering a
 * device into each connectivity state: Robolectric reports no active network by default, so an earlier
 * version of this class quietly never reached the parser at all and every "failure" assertion was
 * really an assertion about a deferral. Testing the mapping directly keeps the retry-storm guarantee
 * honest, and the worker cases below only exercise paths that need no network decision.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RssSyncWorkerSyncResultTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var defaultPrefs: SharedPreferences

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        defaultPrefs = PreferenceManager.getDefaultSharedPreferences(application)
        defaultPrefs.edit().clear().apply()
        mockkObject(NotificationService)
        every { NotificationService.showSyncNotification(any(), any()) } returns Unit
    }

    @After
    fun releaseMocks() {
        unmockkAll()
        // Hand the next test class a plain parser, never a mocked one.
        RssSyncService.parser = RssParser()
    }

    // --- the verdict table ---------------------------------------------------------------

    @Test
    fun aTransientFailureAsksWorkManagerForARetry() {
        val result = RssSyncWorker.verdictFor(
            SyncResult(
                insertedArticleIds = emptyList(),
                failures = listOf(failure(1L, FeedSyncFailure.Kind.TRANSIENT))
            )
        )
        // retry() carries no Data in WorkManager 2.8.1, which is why the reason has to live on the row.
        assertTrue("expected retry, was $result", result is ListenableWorker.Result.Retry)
    }

    @Test
    fun aHopelessFailureEndsTheWorkAndCarriesTheReason() {
        val result = RssSyncWorker.verdictFor(
            SyncResult(
                insertedArticleIds = listOf(7L),
                failures = listOf(
                    FeedSyncFailure(
                        feedId = 2L,
                        feedName = "Broken",
                        message = "That address is not a valid URL",
                        kind = FeedSyncFailure.Kind.PERMANENT
                    )
                )
            )
        )
        assertTrue("expected failure, was $result", result is ListenableWorker.Result.Failure)
        assertEquals(
            "Broken: That address is not a valid URL",
            (result as ListenableWorker.Result.Failure).outputData.getString(RssSyncWorker.EXTRA_ERROR_MESSAGE)
        )
        assertEquals(1, result.outputData.getInt(RssSyncWorker.EXTRA_ARTICLES_INSERTED, -1))
    }

    @Test
    fun oneRetryableFeedOutranksOneHopelessFeed() {
        val result = RssSyncWorker.verdictFor(
            SyncResult(
                insertedArticleIds = emptyList(),
                failures = listOf(
                    failure(1L, FeedSyncFailure.Kind.PERMANENT),
                    failure(2L, FeedSyncFailure.Kind.TRANSIENT)
                )
            )
        )
        // Reporting failure would discard the retry WorkManager still owes the reachable-again feed.
        assertTrue("expected retry, was $result", result is ListenableWorker.Result.Retry)
    }

    /** The retry-storm guard: a policy deferral must never be mistaken for work that failed. */
    @Test
    fun aPolicyDeferralSucceedsAndRetriesNothing() {
        val result = RssSyncWorker.verdictFor(
            SyncResult(
                insertedArticleIds = emptyList(),
                failures = listOf(failure(1L, FeedSyncFailure.Kind.TRANSIENT)),
                deferredReason = DeferredReason.WIFI_ONLY_RESTRICTED
            )
        )
        assertTrue("a deferral must not look like a failure, was $result", result is ListenableWorker.Result.Success)
        assertEquals(
            DeferredReason.WIFI_ONLY_RESTRICTED.name,
            (result as ListenableWorker.Result.Success).outputData.getString(RssSyncWorker.EXTRA_DEFERRED)
        )
    }

    @Test
    fun aCleanRunReportsHowManyArticlesWereActuallyNew() {
        val result = RssSyncWorker.verdictFor(
            SyncResult(insertedArticleIds = listOf(1L, 2L, 3L), failures = emptyList(), feedsAttempted = 2)
        )
        assertTrue("expected success, was $result", result is ListenableWorker.Result.Success)
        assertEquals(
            3,
            (result as ListenableWorker.Result.Success).outputData.getInt(RssSyncWorker.EXTRA_ARTICLES_INSERTED, -1)
        )
    }

    // --- the trigger stamped on the request -----------------------------------------------

    /**
     * The scheduler has always written `EXTRA_SYNC_TRIGGER` into every request; nothing read it back
     * until now, which made it a payload with no consumer. These cases pin the read side.
     */
    @Test
    fun aRequestWithoutATriggerIsTreatedAsBackgroundWork() {
        assertEquals(SyncTrigger.PERIODIC, RssSyncWorker.triggerOf(workDataOf()))
    }

    @Test
    fun everyShippedTriggerNameIsReadBackAsItself() {
        SyncTrigger.values().forEach { trigger ->
            assertEquals(
                "trigger ${trigger.name} must survive the round trip",
                trigger,
                RssSyncWorker.triggerOf(workDataOf(EXTRA_SYNC_TRIGGER to trigger.name))
            )
        }
    }

    @Test
    fun anUnreadableTriggerFallsBackToBackgroundRatherThanFailing() {
        assertEquals(
            "a corrupt trigger must not stop the run, and must not make it look manual",
            SyncTrigger.PERIODIC,
            RssSyncWorker.triggerOf(workDataOf(EXTRA_SYNC_TRIGGER to "SIDEWAYS"))
        )
    }

    // --- the worker wiring around it ------------------------------------------------------

    @Test
    fun anOfflineBackgroundRunDefersWithoutTouchingAnyFeed() = runBlocking {
        val feed = insertFeed("Offline", "https://offline.example/feed.xml")
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(any(), any()) } throws IOException("must not even be reached")
        RssSyncService.parser = parser

        // Robolectric has no active network, so this is the genuine no-connection branch.
        val result = batchWorker().doWork()

        assertTrue("expected success, was $result", result is ListenableWorker.Result.Success)
        assertEquals(
            DeferredReason.NO_NETWORK.name,
            (result as ListenableWorker.Result.Success).outputData.getString(RssSyncWorker.EXTRA_DEFERRED)
        )
        io.mockk.coVerify(exactly = 0) { parser.parseFeed(any(), any()) }
        val stored = application.repository.getFeedById(feed.id)!!
        assertNull("a skipped run must not be reported as a feed error", stored.lastSyncError)
        assertEquals(0L, stored.lastSyncAttemptTime)
    }

    @Test
    fun aTransientFailureIsWrittenOntoTheFeedItBelongsTo() = runBlocking {
        val feed = insertFeed("Flaky", "https://flaky.example/feed.xml")
        RssSyncService.parser = mockk<RssParser>().also {
            coEvery { it.parseFeed(feed.url, feed.id) } throws IOException("timeout")
        }

        val result = singleFeedWorker(feed.id).doWork()

        assertTrue("expected retry, was $result", result is ListenableWorker.Result.Retry)
        val stored = application.repository.getFeedById(feed.id)!!
        assertEquals("Could not reach the feed", stored.lastSyncError)
        assertTrue("an attempt must be stamped even though it failed", stored.lastSyncAttemptTime > 0L)
        assertEquals("a failed fetch is not an update", 0L, stored.lastUpdateTime)
    }

    @Test
    fun anUnparsableUrlBecomesAFailureCarryingTheReason() = runBlocking {
        // Only legacy rows can contain malformed URLs now; new repository writes reject them.
        val id = application.database.feedDao().insertFeed(Feed(name = "Not a url", url = "not-a-url"))
        val feed = application.repository.getFeedById(id)!!
        RssSyncService.parser = mockk<RssParser>().also {
            coEvery { it.parseFeed(feed.url, feed.id) } throws MalformedURLException("no protocol")
        }

        val result = singleFeedWorker(feed.id).doWork()

        assertTrue("expected failure, was $result", result is ListenableWorker.Result.Failure)
        val failure = result as ListenableWorker.Result.Failure
        // This path already knows exactly which feed it was, so the reason stays bare - the feed name
        // prefix belongs to the batch's userVisibleError, not here.
        assertEquals("That address is not a valid URL", failure.outputData.getString(RssSyncWorker.EXTRA_ERROR_MESSAGE))
        assertEquals(
            "the caller must still be able to trace the failure back to the row it made",
            feed.id,
            failure.outputData.getLong(RssSyncWorker.EXTRA_FEED_ID, -1L)
        )
        assertEquals(
            "That address is not a valid URL",
            application.repository.getFeedById(feed.id)!!.lastSyncError
        )
    }

    @Test
    fun aSuccessfulSingleFeedSyncClearsTheEarlierError() = runBlocking {
        val feed = insertFeed("Healthy", "https://healthy.example/feed.xml")
        application.repository.recordFeedSyncFailure(feed.id, attemptTime = 1_000L, error = "stale problem")
        application.repository.insertArticle(
            Article(feedId = feed.id, title = "Already here", link = "https://a/1", guid = "known")
        )
        RssSyncService.parser = mockk<RssParser>().also { parser ->
            coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
                Feed(name = "Channel", url = feed.url, description = "Desc"),
                listOf(
                    Article(feedId = feed.id, title = "Already here", link = "https://a/1", guid = "known"),
                    Article(feedId = feed.id, title = "Brand new", link = "https://a/2", guid = "fresh")
                )
            )
        }

        val result = singleFeedWorker(feed.id).doWork()

        assertTrue("expected success, was $result", result is ListenableWorker.Result.Success)
        assertEquals(
            "a repaired guid is not a new article",
            1,
            (result as ListenableWorker.Result.Success).outputData.getInt(RssSyncWorker.EXTRA_ARTICLES_INSERTED, -1)
        )
        val stored = application.repository.getFeedById(feed.id)!!
        assertNull("a feed that just worked must not keep advertising an old problem", stored.lastSyncError)
        assertTrue(stored.lastUpdateTime > 0L)
    }

    // --- helpers --------------------------------------------------------------------------

    private fun failure(feedId: Long, kind: FeedSyncFailure.Kind) =
        FeedSyncFailure(feedId, "Feed $feedId", "boom", kind)

    private suspend fun insertFeed(name: String, url: String): Feed {
        val id = application.repository.insertFeed(Feed(name = name, url = url))
        return application.repository.getFeedById(id)!!
    }

    private fun batchWorker(): RssSyncWorker =
        TestListenableWorkerBuilder<RssSyncWorker>(application).build()

    private fun singleFeedWorker(feedId: Long): RssSyncWorker =
        TestListenableWorkerBuilder<RssSyncWorker>(application)
            .setInputData(workDataOf(RssSyncWorker.EXTRA_FEED_ID to feedId))
            .build()
}
