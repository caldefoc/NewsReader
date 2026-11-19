package com.newsreader.service

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RssSyncWorkerTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var parser: RssParser

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        // The service holds one long-lived parser instance, so the stub has to be attached to that very
        // object. Injecting it is what keeps this class independent of which other test class happened
        // to load RssSyncService first in this JVM; constructor mocking silently stopped applying once
        // another class had touched the singleton, and the parse stubs below never fired.
        parser = mockk()
        RssSyncService.parser = parser
    }

    @After
    fun tearDown() {
        unmockkAll()
        RssSyncService.parser = RssParser()
    }

    @Test
    fun transientIoRetriesWithoutDuplicatingInsertedFeed() = runBlocking {
        coEvery { parser.parseFeed(any(), any()) } throws IOException("offline")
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
        coEvery { parser.parseFeed(any(), any()) } returns Pair(null, emptyList())
        val request = RssSyncWorker.createAddFeedRequest(
            Feed(name = "Saved before fetch", url = "https://example.com/invalid.xml")
        )

        val result = worker(request.workSpec.input, request.id.toString()).doWork()

        assertTrue(result is ListenableWorker.Result.Failure)
        val savedFeed = application.repository.getFeedByAddRequestId(request.id.toString())!!
        assertEquals(savedFeed.id, result.outputData.getLong(RssSyncWorker.EXTRA_FEED_ID, -1L))
    }

    @Test
    fun editsMadeWhileParsingIsBlockedSurviveSyncCompletion() = runBlocking {
        val parsingStarted = CompletableDeferred<Unit>()
        val finishParsing = CompletableDeferred<Unit>()
        coEvery { parser.parseFeed(any(), any()) } coAnswers {
            parsingStarted.complete(Unit)
            finishParsing.await()
            Pair(
                Feed(
                    name = "Fetched name",
                    url = "https://example.com/original.xml",
                    description = "Fetched description"
                ),
                emptyList()
            )
        }
        val request = RssSyncWorker.createAddFeedRequest(
            Feed(name = "Original name", url = "https://example.com/original.xml")
        )

        val result = async(Dispatchers.IO) {
            worker(request.workSpec.input, request.id.toString()).doWork()
        }
        parsingStarted.await()
        val inserted = application.repository.getFeedByAddRequestId(request.id.toString())!!
        val categoryId = application.repository.insertCategory(Category(name = "Edited category"))
        val edited = inserted.copy(
            name = "User-edited name",
            displayName = "User-edited display name",
            url = "https://example.com/edited.xml",
            categoryId = categoryId,
            isFavorite = true,
            retrieveFullText = true,
            downloadAllPictures = true,
            wifiOnly = true
        )
        application.repository.updateFeed(edited)
        finishParsing.complete(Unit)

        assertTrue(result.await() is ListenableWorker.Result.Success)
        val saved = application.repository.getFeedById(inserted.id)!!
        assertEquals(edited.name, saved.name)
        assertEquals(edited.displayName, saved.displayName)
        assertEquals(edited.url, saved.url)
        assertEquals(edited.categoryId, saved.categoryId)
        assertEquals(edited.isFavorite, saved.isFavorite)
        assertEquals(edited.retrieveFullText, saved.retrieveFullText)
        assertEquals(edited.downloadAllPictures, saved.downloadAllPictures)
        assertEquals(edited.wifiOnly, saved.wifiOnly)
        assertEquals("Fetched description", saved.description)
        assertTrue(saved.lastUpdateTime > 0L)
    }

    @Test
    @Config(sdk = [33])
    fun feedAddedSyncRepairsReadingStateWithoutPostingNotifications() = runBlocking {
        PreferenceManager.getDefaultSharedPreferences(application).edit()
            .putBoolean("notifications_enabled", true).apply()
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(manager).setNotificationsEnabled(true)
        NotificationService.createNotificationChannel(application)
        assertTrue(manager.notificationChannels.single().importance > NotificationManager.IMPORTANCE_NONE)
        manager.cancelAll()

        val feedId = application.repository.insertFeed(
            Feed(name = "Worker feed", url = "https://example.com/worker.xml")
        )
        // The user already owns this row: read, favorited, stored under a real id, with stale metadata.
        val storedId = application.repository.insertArticle(
            Article(
                feedId = feedId,
                title = "Stale title",
                link = "https://example.com/stale",
                description = "Stale description",
                content = "Stale content",
                guid = "worker-guid",
                isRead = true,
                isFavorite = true
            )
        )
        coEvery { parser.parseFeed(any(), any()) } returns Pair(
            Feed(
                name = "Fetched name",
                url = "https://example.com/worker.xml",
                description = "Fetched description"
            ),
            listOf(
                // The same guid, now with corrected metadata, plus one genuinely new article.
                Article(
                    feedId = feedId,
                    title = "Fresh title",
                    link = "https://example.com/fresh",
                    description = "Fresh description",
                    content = "Fresh content",
                    pubDate = 7000L,
                    guid = "worker-guid"
                ),
                Article(
                    feedId = feedId,
                    title = "Brand new",
                    link = "https://example.com/new",
                    guid = "brand-new-guid"
                )
            )
        )
        val result = worker(
            workDataOf(
                RssSyncWorker.EXTRA_FEED_ID to feedId,
                EXTRA_SYNC_TRIGGER to SyncTrigger.FEED_ADDED.name
            ),
            java.util.UUID.randomUUID().toString()
        ).doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(feedId, result.outputData.getLong(RssSyncWorker.EXTRA_FEED_ID, -1L))
        assertEquals(1, result.outputData.getInt(RssSyncWorker.EXTRA_ARTICLES_INSERTED, -1))
        val rows = application.repository.getArticlesByFeed(feedId).first()
        assertEquals("a known guid must be repaired in place, never duplicated", 2, rows.size)
        val repaired = application.repository.getArticleByGuid("worker-guid", feedId)!!
        assertEquals(storedId, repaired.id)
        assertTrue("the add-feed path must not reset isRead", repaired.isRead)
        assertTrue("the add-feed path must not reset isFavorite", repaired.isFavorite)
        assertEquals("Fresh title", repaired.title)
        assertEquals(7000L, repaired.pubDate)
        assertEquals("FEED_ADDED must stay silent even when it inserts a new article", 0, shadowOf(manager).size())
    }

    @Test
    fun everyAddActionGetsUniqueRequestEvenForDuplicateUrl() = runBlocking {
        val feed = Feed(name = "Duplicate URL", url = "https://example.com/duplicate-request.xml")

        val first = RssSyncWorker.createAddFeedRequest(feed)
        val second = RssSyncWorker.createAddFeedRequest(feed)

        assertNotEquals(first.id, second.id)
        assertNotEquals(
            first.workSpec.input.getString(RssSyncWorker.EXTRA_OPERATION_ID),
            second.workSpec.input.getString(RssSyncWorker.EXTRA_OPERATION_ID)
        )
        coEvery { parser.parseFeed(any(), any()) } returns Pair(feed, emptyList())
        assertTrue(worker(first.workSpec.input, first.id.toString()).doWork() is ListenableWorker.Result.Success)
        val saved = application.repository.getFeedByAddRequestId(first.id.toString())!!
        val snapshot = application.repository.getAllFeedsSync()
        val articleId = application.repository.insertArticle(Article(feedId = saved.id, title = "Keep", link = "", isRead = true, isFavorite = true))
        val secondResult = worker(second.workSpec.input, second.id.toString()).doWork()
        assertTrue(secondResult is ListenableWorker.Result.Failure)
        assertEquals("A feed with this URL already exists", secondResult.outputData.getString(RssSyncWorker.EXTRA_ERROR_MESSAGE))
        assertEquals(-1L, secondResult.outputData.getLong(RssSyncWorker.EXTRA_FEED_ID, -1L))
        assertEquals(snapshot, application.repository.getAllFeedsSync())
        assertTrue(application.repository.getArticleById(articleId)!!.isRead)
        assertTrue(application.repository.getArticleById(articleId)!!.isFavorite)
        io.mockk.coVerify(exactly = 1) { parser.parseFeed(any(), any()) }
    }

    private fun worker(inputData: androidx.work.Data, operationId: String): RssSyncWorker =
        TestListenableWorkerBuilder<RssSyncWorker>(application)
            .setInputData(inputData)
            .setId(java.util.UUID.fromString(operationId))
            .build()
}
