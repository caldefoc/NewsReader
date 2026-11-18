package com.newsreader.service

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.preference.PreferenceManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.IOException

/** Import boundaries use real Room transactions, foreign keys, and an enabled notification manager. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class RssSyncServiceImportTest {
    private lateinit var application: Application
    private lateinit var manager: NotificationManager
    private lateinit var database: NewsReaderDatabase
    private lateinit var repository: NewsRepository
    private lateinit var parser: RssParser
    private lateinit var originalParser: RssParser

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(application).edit().clear()
            .putBoolean("notifications_enabled", true)
            .putBoolean("wifi_only", false).apply()
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(manager).setNotificationsEnabled(true)
        NotificationService.createNotificationChannel(application)
        assertTrue(manager.notificationChannels.single().importance > NotificationManager.IMPORTANCE_NONE)
        manager.cancelAll()
        database = Room.inMemoryDatabaseBuilder(application, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
        originalParser = RssSyncService.parser
        parser = mockk()
        RssSyncService.parser = parser
    }

    @After
    fun tearDown() {
        RssSyncService.parser = originalParser
        unmockkAll()
        database.close()
    }

    @Test
    fun syncFeedReturnsPreciselyNewCommittedIdsWithoutPosting() = runBlocking {
        val feed = savedFeed(lastUpdateTime = 123L)
        val known = article(feed.id, "known").copy(isRead = true, isFavorite = true)
        val knownId = repository.insertArticle(known)
        val firstNew = article(feed.id, "new-a")
        val secondNew = article(feed.id, "new-b")
        parsed(feed, listOf(known.copy(title = "Repaired"), firstNew, firstNew, secondNew))

        val outcome = RssSyncService.syncFeed(feed, repository, application)

        val expected = listOf(
            repository.getArticleByGuid("new-a", feed.id)!!.id,
            repository.getArticleByGuid("new-b", feed.id)!!.id
        )
        assertTrue(expected.all { it > 0L })
        assertEquals(expected, (outcome as FeedSyncOutcome.Synced).insertedArticleIds)
        assertEquals(3, repository.getArticlesByFeed(feed.id).first().size)
        assertEquals(known.copy(id = knownId, title = "Repaired"), repository.getArticleById(knownId))
        assertEquals("the primitive must never publish notifications", 0, shadowOf(manager).size())
    }

    @Test
    fun manualSyncAllFeedsImportsNewRowsWithoutPosting() = runBlocking {
        // Already imported: silence must be due to MANUAL, not first-import suppression.
        val feed = savedFeed(lastUpdateTime = 123L)
        parsed(feed, listOf(article(feed.id, "manual")))

        val result = RssSyncService.syncAllFeeds(onlineContext(), repository, SyncTrigger.MANUAL)

        assertSuccessfulBatch(result, SyncTrigger.MANUAL, feed, "manual")
        assertEquals("a manual refresh is silent", 0, shadowOf(manager).size())
    }

    @Test
    fun firstPeriodicImportReturnsInsertedIdsWithoutPosting() = runBlocking {
        val feed = savedFeed()
        parsed(feed, listOf(article(feed.id, "initial")))

        val result = RssSyncService.syncAllFeeds(onlineContext(), repository, SyncTrigger.PERIODIC)

        assertSuccessfulBatch(result, SyncTrigger.PERIODIC, feed, "initial")
        assertTrue(repository.getFeedById(feed.id)!!.lastUpdateTime > 0L)
        assertEquals("initial backlog is not new background content", 0, shadowOf(manager).size())
    }

    @Test
    fun failedParseAndNullDocumentDoNotConsumeTheSilentFirstImport() = runBlocking {
        val feed = savedFeed()
        val context = onlineContext()
        coEvery { parser.parseFeed(feed.url, feed.id) } throws IOException("offline")
        val ioFailure = RssSyncService.syncAllFeeds(context, repository, SyncTrigger.PERIODIC)
        val afterIo = repository.getFeedById(feed.id)!!
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(null, emptyList())
        val nullFailure = RssSyncService.syncAllFeeds(context, repository, SyncTrigger.PERIODIC)
        val afterNull = repository.getFeedById(feed.id)!!
        val rowsAfterFailures = repository.getArticlesByFeed(feed.id).first()
        val notificationsAfterFailures = shadowOf(manager).size()
        parsed(feed, listOf(article(feed.id, "first-valid")))

        val recovered = RssSyncService.syncAllFeeds(context, repository, SyncTrigger.PERIODIC)

        assertEquals(listOf(feed.id), ioFailure.transientFailures.map { it.feedId })
        assertEquals(listOf(feed.id), nullFailure.permanentFailures.map { it.feedId })
        assertTrue(ioFailure.insertedArticleIds.isEmpty())
        assertTrue(nullFailure.insertedArticleIds.isEmpty())
        assertTrue(rowsAfterFailures.isEmpty())
        assertEquals(0, notificationsAfterFailures)
        assertTrue(afterIo.lastSyncAttemptTime > 0L)
        assertNotNull(afterIo.lastSyncError)
        assertTrue(afterNull.lastSyncAttemptTime > 0L)
        assertNotNull(afterNull.lastSyncError)
        assertSuccessfulBatch(recovered, SyncTrigger.PERIODIC, feed, "first-valid")
        val saved = repository.getFeedById(feed.id)!!
        assertTrue(saved.lastUpdateTime > 0L)
        assertNull(saved.lastSyncError)
        // Assert both checkpoints even though the later successful import has already run.
        assertEquals("failed attempts must not establish a successful-import baseline", listOf(0L, 0L),
            listOf(afterIo.lastUpdateTime, afterNull.lastUpdateTime))
        assertEquals("the first valid import after failures is still silent", 0, shadowOf(manager).size())
    }

    @Test
    fun invalidSecondArticleRollsBackFirstInsertAndAllSuccessMetadata() = runBlocking {
        val feed = savedFeed(lastUpdateTime = 123L)
        parsed(feed, listOf(article(feed.id, "valid-first"), article(Long.MAX_VALUE, "invalid-second")))

        val outcome = RssSyncService.syncFeed(feed, repository, application)

        assertTrue("a foreign-key violation must fail the import", outcome is FeedSyncOutcome.Failed)
        // Comparing both snapshots exposes leaked rows AND cleared errors/advanced timestamps.
        assertEquals(
            Pair(feed, emptyList<Article>()),
            Pair(repository.getFeedById(feed.id), repository.getAllArticles().first())
        )
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun invalidSecondArticleRollsBackEarlierRepairAndAllSuccessMetadata() = runBlocking {
        val feed = savedFeed(lastUpdateTime = 123L)
        val original = article(feed.id, "known").copy(isRead = true, isFavorite = true)
        val id = repository.insertArticle(original)
        parsed(feed, listOf(original.copy(title = "Should roll back"), article(Long.MAX_VALUE, "invalid-second")))

        val outcome = RssSyncService.syncFeed(feed, repository, application)

        assertTrue(outcome is FeedSyncOutcome.Failed)
        assertEquals(
            Pair(feed, listOf(original.copy(id = id))),
            Pair(repository.getFeedById(feed.id), repository.getAllArticles().first())
        )
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun successMetadataWriteFailureLeavesNoArticlesOrMetadataChanges() = runBlocking {
        val feed = savedFeed(lastUpdateTime = 123L)
        parsed(feed, listOf(article(feed.id, "must-not-commit")))
        // Real SQLite failure, not a repository mock: stays valid if metadata moves after upserts.
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER reject_sync_success AFTER UPDATE OF lastUpdateTime ON feeds
            WHEN NEW.id = ${feed.id}
            BEGIN
                SELECT RAISE(ABORT, 'injected success metadata failure');
            END
            """.trimIndent()
        )

        val outcome = RssSyncService.syncFeed(feed, repository, application)

        assertTrue(outcome is FeedSyncOutcome.Failed)
        assertEquals(
            Pair(feed, emptyList<Article>()),
            Pair(repository.getFeedById(feed.id), repository.getAllArticles().first())
        )
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun validEmptyFeedEstablishesSuccessfulImportTimestamp() = runBlocking {
        val feed = savedFeed()
        parsed(feed, emptyList())

        val outcome = RssSyncService.syncFeed(feed, repository, application)

        assertEquals(emptyList<Long>(), (outcome as FeedSyncOutcome.Synced).insertedArticleIds)
        val saved = repository.getFeedById(feed.id)!!
        assertTrue("an empty but valid document is a successful import", saved.lastUpdateTime > 0L)
        assertEquals(saved.lastUpdateTime, saved.lastSyncAttemptTime)
        assertEquals("Fetched description", saved.description)
        assertNull(saved.lastSyncError)
        assertTrue(repository.getAllArticles().first().isEmpty())
        assertEquals(0, shadowOf(manager).size())
    }

    private suspend fun savedFeed(lastUpdateTime: Long = 0L): Feed {
        val feed = Feed(
            name = "Saved name",
            url = "https://example.com/feed.xml",
            description = "Saved description",
            lastUpdateTime = lastUpdateTime,
            lastSyncAttemptTime = 456L,
            lastSyncError = "Previous failure"
        )
        return feed.copy(id = repository.insertFeed(feed))
    }

    private fun article(feedId: Long, guid: String) = Article(
        feedId = feedId, title = guid, link = "https://example.com/$guid", guid = guid
    )

    private fun parsed(feed: Feed, articles: List<Article>) {
        coEvery { parser.parseFeed(feed.url, feed.id) } returns Pair(
            feed.copy(name = "Fetched name", description = "Fetched description"), articles
        )
    }

    private suspend fun assertSuccessfulBatch(result: SyncResult, trigger: SyncTrigger, feed: Feed, guid: String) {
        assertEquals(trigger, result.trigger)
        assertEquals(1, result.feedsAttempted)
        assertTrue(result.failures.isEmpty())
        val insertedId = repository.getArticleByGuid(guid, feed.id)!!.id
        assertTrue(insertedId > 0L)
        assertEquals(listOf(insertedId), result.insertedArticleIds)
    }

    private fun onlineContext(): Context {
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
        every { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns true
        val connectivity = mockk<ConnectivityManager>()
        every { connectivity.activeNetwork } returns network
        every { connectivity.getNetworkCapabilities(network) } returns capabilities
        return object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any =
                if (name == Context.CONNECTIVITY_SERVICE) connectivity else super.getSystemService(name)
        }
    }
}
