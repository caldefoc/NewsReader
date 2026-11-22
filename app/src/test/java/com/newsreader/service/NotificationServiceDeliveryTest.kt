package com.newsreader.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.ui.ArticleDetailActivity
import com.newsreader.ui.MainActivity
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [33])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class NotificationServiceDeliveryTest {
    private lateinit var app: NewsReaderApplication
    private lateinit var manager: NotificationManager
    private lateinit var parser: RssParser
    private lateinit var originalParser: RssParser
    private lateinit var database: com.newsreader.data.database.NewsReaderDatabase
    private var originalRepository: Any? = null
    private val repositoryField = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate").apply { isAccessible = true }
    private val fixtures = mutableMapOf<Long, List<Article>>()

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        database = androidx.room.Room.inMemoryDatabaseBuilder(app, com.newsreader.data.database.NewsReaderDatabase::class.java)
            .allowMainThreadQueries().build()
        originalRepository = repositoryField.get(app)
        repositoryField.set(app, lazyOf(com.newsreader.data.repository.NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)))
        mockkStatic(androidx.work.WorkManager::class)
        every { androidx.work.WorkManager.getInstance(any()) } returns mockk(relaxed = true)
        mockkConstructor(com.newsreader.work.SyncScheduler::class)
        every { anyConstructed<com.newsreader.work.SyncScheduler>().rearmScheduled() } just Runs
        PreferenceManager.getDefaultSharedPreferences(app).edit().clear()
            .putBoolean("notifications_enabled", true).putBoolean("wifi_only", false).apply()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(true)
        NotificationService.createNotificationChannel(app)
        manager.cancelAll()
        originalParser = RssSyncService.parser
        parser = mockk()
        RssSyncService.parser = parser
        coEvery { parser.parseFeed(any(), any()) } coAnswers {
            val feed = app.repository.getFeedById(secondArg())!!
            feed to fixtures.getValue(feed.id)
        }
    }

    @After fun tearDown() {
        unmockkAll()
        RssSyncService.parser = originalParser
        repositoryField.set(app, originalRepository)
        database.close()
    }

    @Test fun everyTriggerHonorsInitialImportAndOnlyBackgroundPosts() = runBlocking {
        val feed = feed("Original", displayName = "My source")
        add(feed, "initial")
        deliver(sync(SyncTrigger.PERIODIC))
        assertEquals(0, shadowOf(manager).size())
        for (trigger in SyncTrigger.values()) {
            add(feed, trigger.name)
            val result = sync(trigger)
            assertEquals(1, result.insertedArticleIds.size)
            deliver(result)
            val expected = if (trigger == SyncTrigger.MANUAL || trigger == SyncTrigger.FEED_ADDED) 0 else 1
            assertEquals(trigger.name, expected, shadowOf(manager).size())
            if (expected == 1) {
                val notification = shadowOf(manager).allNotifications.single()
                assertInbox(notification, listOf("My source: 1"), 1)
                val target = shadowOf(notification.contentIntent).savedIntent
                assertEquals(ArticleDetailActivity::class.java.name, target.component!!.className)
                assertEquals(result.insertedArticleIds.single(), target.getLongExtra("article_id", -1))
            }
            manager.cancelAll()
            deliver(sync(trigger))
            assertEquals("repeat $trigger", 0, shadowOf(manager).size())
        }
    }

    @Test fun mixedBatchAggregatesEstablishedFeedsAndExcludesInitialAndFailedFeeds() = runBlocking {
        val alpha = feed("Alpha", 1, "Short Alpha")
        val beta = feed("Beta", 1)
        val initial = feed("Initial")
        val failed = feed("Failed", 1)
        add(alpha, "a", "b")
        add(beta, "c")
        add(initial, "old")
        coEvery { parser.parseFeed(failed.url, failed.id) } throws IOException("timeout")
        val result = sync(SyncTrigger.PERIODIC)
        assertEquals(4, result.insertedArticleIds.size)
        assertEquals(listOf(failed.id), result.failures.map { it.feedId })
        deliver(result)
        assertEquals(1, shadowOf(manager).size())
        val notification = shadowOf(manager).allNotifications.single()
        assertInbox(notification, listOf("Short Alpha: 2", "Beta: 1"), 3)
        val target = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, target.component!!.className)
        assertArrayEquals(longArrayOf(alpha.id, beta.id), target.getLongArrayExtra("notification_feed_ids"))
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            target.flags and (Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    @Test fun oldPendingIntentsKeepTheirTargetsAndSequenceIsPersistedIncludingWrap() = runBlocking {
        val alpha = feed("Alpha", 1)
        val beta = feed("Beta", 1)
        val prefs = app.getSharedPreferences("sync_notifications", Context.MODE_PRIVATE)
        prefs.edit().putInt("sequence", 70).commit()
        add(alpha, "first", "second")
        deliver(sync(SyncTrigger.PERIODIC))
        val first = manager.activeNotifications.single()
        val old = first.notification.contentIntent
        assertEquals(71, first.id)
        assertEquals(first.id, shadowOf(old).requestCode)
        assertTrue(shadowOf(old).flags and PendingIntent.FLAG_IMMUTABLE != 0)
        add(beta, "third", "fourth")
        deliver(sync(SyncTrigger.PERIODIC))
        val second = manager.activeNotifications.single { it.id != first.id }
        assertEquals(72, second.id)
        assertNotEquals(old, second.notification.contentIntent)
        old.send()
        assertArrayEquals(longArrayOf(alpha.id), shadowOf(app).nextStartedActivity.getLongArrayExtra("notification_feed_ids"))
        prefs.edit().putInt("sequence", Int.MAX_VALUE).commit()
        add(beta, "wrap")
        deliver(sync(SyncTrigger.PERIODIC))
        val wrapped = manager.activeNotifications.single { it.id == 1 }
        assertEquals(1, prefs.getInt("sequence", 0))
        assertNotEquals(shadowOf(old).savedIntent.data, shadowOf(wrapped.notification.contentIntent).savedIntent.data)
        val oldDetail = wrapped.notification.contentIntent
        val oldArticle = shadowOf(oldDetail).savedIntent.getLongExtra("article_id", -1)
        prefs.edit().putInt("sequence", Int.MAX_VALUE).commit()
        add(alpha, "wrap-again")
        deliver(sync(SyncTrigger.PERIODIC))
        val newerDetail = manager.activeNotifications.single { it.id == 1 }.notification.contentIntent
        assertNotEquals(oldDetail, newerDetail)
        oldDetail.send()
        assertEquals(oldArticle, shadowOf(app).nextStartedActivity.getLongExtra("article_id", -1))
    }

    @Test fun singleWorkerPropagatesEveryTriggerAndCountsInitialRows() = runBlocking {
        for (trigger in SyncTrigger.values()) {
            val feed = feed(trigger.name)
            add(feed, "initial")
            val first = worker(trigger, feed.id).doWork() as ListenableWorker.Result.Success
            assertEquals(1, first.outputData.getInt(RssSyncWorker.EXTRA_ARTICLES_INSERTED, -1))
            assertEquals(0, shadowOf(manager).size())
            add(feed, "new")
            val next = worker(trigger, feed.id).doWork() as ListenableWorker.Result.Success
            assertEquals(1, next.outputData.getInt(RssSyncWorker.EXTRA_ARTICLES_INSERTED, -1))
            assertEquals(trigger.name, if (trigger == SyncTrigger.MANUAL || trigger == SyncTrigger.FEED_ADDED) 0 else 1,
                shadowOf(manager).size())
            manager.cancelAll()
        }
    }

    @Test fun batchWorkerPostsOnceAndRetryOnlyAnnouncesRecoveredNewRows() = runBlocking {
        val healthy = feed("Healthy", 1)
        val failed = feed("Recovered", 1)
        val initial = feed("Initial")
        add(healthy, "a", "b")
        add(initial, "backlog")
        add(failed, "recovered")
        coEvery { parser.parseFeed(failed.url, failed.id) } throws IOException("timeout")
        mockkObject(RssSyncService)
        coEvery { RssSyncService.syncAllFeeds(app, app.repository, any()) } coAnswers {
            RssSyncService.syncAllFeeds(onlineContext(), app.repository, thirdArg())
        }
        assertTrue(worker(SyncTrigger.PERIODIC).doWork() is ListenableWorker.Result.Retry)
        assertEquals(1, shadowOf(manager).size())
        assertInbox(shadowOf(manager).allNotifications.single(), listOf("Healthy: 2"), 2)
        manager.cancelAll()
        coEvery { parser.parseFeed(failed.url, failed.id) } returns (failed to fixtures.getValue(failed.id))
        assertTrue(worker(SyncTrigger.PERIODIC).doWork() is ListenableWorker.Result.Success)
        assertEquals(1, shadowOf(manager).size())
        assertInbox(shadowOf(manager).allNotifications.single(), listOf("Recovered: 1"), 1)
        manager.cancelAll()
        assertTrue(worker(SyncTrigger.PERIODIC).doWork() is ListenableWorker.Result.Success)
        assertEquals(0, shadowOf(manager).size())
    }

    @Test fun staleFeedArgumentUsesPersistedImportBaselineAndName() = runBlocking {
        val stale = feed("Original")
        RssSyncService.syncFeed(stale, app.repository, app)
        val saved = app.repository.getFeedById(stale.id)!!
        app.repository.updateFeed(saved.copy(displayName = "Renamed"))
        add(stale, "new")
        val outcome = RssSyncService.syncFeed(stale, app.repository, app) as FeedSyncOutcome.Synced
        assertEquals("Renamed", outcome.displayName)
        assertFalse(outcome.isInitialImport)
    }

    @Test fun permissionRevocationAtNotifyDoesNotEscapeAfterImportCommits() = runBlocking {
        val feed = feed("Race", 1)
        add(feed, "new")
        val result = sync(SyncTrigger.PERIODIC)
        val platform = spyk(manager)
        every { platform.notify(any<Int>(), any<Notification>()) } throws SecurityException("revoked")
        val context = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any =
                if (name == Context.NOTIFICATION_SERVICE) platform else super.getSystemService(name)
        }
        NotificationService.showSyncNotification(context, result)
        verify(exactly = 1) { platform.notify(any<Int>(), any<Notification>()) }
        assertNotNull(app.repository.getArticleById(result.insertedArticleIds.single()))
        assertTrue(app.repository.getFeedById(feed.id)!!.lastUpdateTime > 1L)
    }

    @Test fun invalidAndDuplicateIdsCannotCreateMisleadingTotalsOrDestinations() {
        deliver(SyncResult(syncedFeeds = listOf(
            FeedSyncOutcome.Synced(listOf(0, -1), 1, "Empty", false),
            FeedSyncOutcome.Synced(listOf(99), -1, "Invalid feed", false),
            FeedSyncOutcome.Synced(listOf(1, 1, 2), 7, "Alpha", false),
            FeedSyncOutcome.Synced(listOf(2, 3), 7, "Alpha", false),
            FeedSyncOutcome.Synced(listOf(4), 8, "Initial", true)
        )))
        val notification = shadowOf(manager).allNotifications.single()
        assertInbox(notification, listOf("Alpha: 3"), 3)
        assertArrayEquals(longArrayOf(7), shadowOf(notification.contentIntent).savedIntent.getLongArrayExtra("notification_feed_ids"))
    }

    private fun deliver(result: SyncResult) {
        NotificationService.showSyncNotification(app, result)
    }

    private suspend fun sync(trigger: SyncTrigger) = RssSyncService.syncAllFeeds(onlineContext(), app.repository, trigger)

    private suspend fun feed(name: String, lastUpdate: Long = 0, displayName: String = ""): Feed {
        val feed = Feed(name = name, displayName = displayName, url = "https://example.com/$name", lastUpdateTime = lastUpdate)
        return feed.copy(id = app.repository.insertFeed(feed)).also { fixtures[it.id] = emptyList() }
    }

    private fun add(feed: Feed, vararg names: String) {
        fixtures[feed.id] = fixtures.getValue(feed.id) + names.map {
            Article(feedId = feed.id, title = it, guid = it, link = "${feed.url}/$it")
        }
    }

    private fun worker(trigger: SyncTrigger, feedId: Long? = null): RssSyncWorker {
        val data = androidx.work.Data.Builder().putString(EXTRA_SYNC_TRIGGER, trigger.name)
        if (feedId != null) data.putLong(RssSyncWorker.EXTRA_FEED_ID, feedId)
        return TestListenableWorkerBuilder<RssSyncWorker>(app).setInputData(data.build()).build()
    }

    private fun assertInbox(notification: Notification, lines: List<String>, total: Int) {
        assertEquals("android.app.Notification\$InboxStyle", notification.extras.getString(Notification.EXTRA_TEMPLATE))
        assertEquals(lines.toSet(), notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }.toSet())
        assertEquals(
            app.resources.getQuantityString(
                com.newsreader.R.plurals.notification_new_articles,
                total,
                total
            ),
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        )
    }

    private fun onlineContext(): Context {
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
        every { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns true
        val connectivity = mockk<ConnectivityManager>()
        every { connectivity.activeNetwork } returns network
        every { connectivity.getNetworkCapabilities(network) } returns capabilities
        return object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any =
                if (name == Context.CONNECTIVITY_SERVICE) connectivity else super.getSystemService(name)
        }
    }
}
