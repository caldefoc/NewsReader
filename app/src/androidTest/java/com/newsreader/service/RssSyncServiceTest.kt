package com.newsreader.service

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.*
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RssSyncServiceTest {

    @MockK
    private lateinit var context: Context

    @MockK
    private lateinit var repository: NewsRepository

    @MockK
    private lateinit var sharedPreferences: SharedPreferences

    @MockK
    private lateinit var connectivityManager: ConnectivityManager

    @MockK
    private lateinit var network: Network

    @MockK
    private lateinit var networkCapabilities: NetworkCapabilities

    @Before
    fun setup() {
        MockKAnnotations.init(this)
        coEvery { repository.withTransaction<Any?>(any()) } coAnswers {
            firstArg<suspend () -> Any?>().invoke()
        }

        // Default: network is available
        every { context.getSystemService(Context.CONNECTIVITY_SERVICE) } returns connectivityManager
        every { connectivityManager.activeNetwork } returns network
        every { connectivityManager.getNetworkCapabilities(network) } returns networkCapabilities
        every { networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
        every { networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns true

        // Default: wifi_only is false. Sync reads it through the typed repository, which opens the
        // default preference file rather than the retired "settings" file.
        every { context.packageName } returns "com.newsreader"
        every { context.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns sharedPreferences
        every { sharedPreferences.getBoolean("wifi_only", false) } returns false
        // Default: notifications are off, so NotificationService.showNotification returns at its very
        // first check. Without this stub the unstubbed preference call throws inside syncFeed, the
        // catch-all swallows it and the run aborts before completing on a device.
        every { sharedPreferences.getBoolean("notifications_enabled", true) } returns false
    }

    private fun setupNoNetwork() {
        every { networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns false
    }

    private fun setupWifiOnly() {
        every { sharedPreferences.getBoolean("wifi_only", false) } returns true
        every { networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns false
    }

    private fun installMockParser(mockParser: RssParser): Any? {
        val parserField = RssSyncService::class.java.getDeclaredField("parser")
        parserField.isAccessible = true
        val originalParser = parserField.get(RssSyncService)
        parserField.set(RssSyncService, mockParser)
        return originalParser
    }

    private fun restoreParser(originalParser: Any?) {
        val parserField = RssSyncService::class.java.getDeclaredField("parser")
        parserField.isAccessible = true
        parserField.set(RssSyncService, originalParser)
    }

    // --- Happy path ---

    @Test
    fun syncAllFeedsSyncsAllFeeds() = runBlocking {
        val feeds = listOf(
            Feed(id = 1, name = "F1", url = "http://f1.com"),
            Feed(id = 2, name = "F2", url = "http://f2.com")
        )
        coEvery { repository.getAllFeedsSync() } returns feeds
        feeds.forEach { feed -> coEvery { repository.getFeedById(feed.id) } returns feed }
        coEvery { repository.upsertArticleFromFetch(any()) } returns 1L
        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs

        val mockParser = mockk<RssParser>()
        coEvery { mockParser.parseFeed(any(), any()) } returns Pair(
            Feed(name = "Parsed", url = "http://parsed.com"),
            listOf(Article(feedId = 1, title = "A", link = "", guid = "g1"))
        )

        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncAllFeeds(context, repository)
            // One metadata write path per feed; the separate last-update call is folded into it.
            coVerify(exactly = 2) { repository.updateFeedSyncMetadata(any(), any(), any()) }
            coVerify(exactly = 0) { repository.updateFeedLastUpdate(any(), any()) }
        } finally {
            restoreParser(original)
        }
    }

    @Test
    fun syncFeedInsertsNewArticles() = runBlocking {
        val feed = Feed(id = 1, name = "TestFeed", url = "http://test.com")
        coEvery { repository.getFeedById(feed.id) } returns feed

        val mockParser = mockk<RssParser>()
        coEvery { mockParser.parseFeed("http://test.com", 1L) } returns Pair(
            Feed(name = "TestFeed", url = "http://test.com"),
            listOf(Article(feedId = 1, title = "New Article", link = "http://test.com/1", guid = "new-guid"))
        )

        coEvery { repository.upsertArticleFromFetch(any()) } returns 1L
        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs

        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncFeed(feed, repository, context)
            coVerify(exactly = 1) {
                repository.upsertArticleFromFetch(match { it.guid == "new-guid" })
            }
        } finally {
            restoreParser(original)
        }
    }

    @Test
    fun syncFeedRefetchesExistingArticlesThroughTheStatePreservingUpsert() = runBlocking {
        val feed = Feed(id = 1, name = "TestFeed", url = "http://test.com")
        coEvery { repository.getFeedById(feed.id) } returns feed
        val existingArticle = Article(id = 10, feedId = 1, title = "Existing", link = "", guid = "existing-guid")

        val mockParser = mockk<RssParser>()
        coEvery { mockParser.parseFeed("http://test.com", 1L) } returns Pair(
            Feed(name = "TestFeed", url = "http://test.com"),
            listOf(existingArticle)
        )

        coEvery { repository.upsertArticleFromFetch(any()) } returns -1L
        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs

        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncFeed(feed, repository, context)
            // A known guid is refreshed through the upsert, never re-inserted with REPLACE.
            coVerify(exactly = 1) {
                repository.upsertArticleFromFetch(match { it.guid == "existing-guid" })
            }
            coVerify(exactly = 0) { repository.insertArticle(any()) }
            coVerify(exactly = 0) { repository.insertArticles(any()) }
        } finally {
            restoreParser(original)
        }
    }

    // --- Edge cases ---

    @Test
    fun syncAllFeedsReturnsEarlyWhenNoNetwork() = runBlocking {
        setupNoNetwork()

        RssSyncService.syncAllFeeds(context, repository)

        coVerify(exactly = 0) { repository.getAllFeedsSync() }
    }

    @Test
    fun syncAllFeedsReturnsEarlyWhenWifiOnlyAndNotOnWifi() = runBlocking {
        setupWifiOnly()
        coEvery { repository.getAllFeedsSync() } returns listOf(Feed(id = 1, name = "F", url = "http://f.com"))

        RssSyncService.syncAllFeeds(context, repository)

        coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
    }

    @Test
    fun syncAllFeedsSkipsWifiOnlyFeedWhenNotOnWifi() = runBlocking {
        val feed = Feed(id = 1, name = "WifiFeed", url = "http://wifi.com", wifiOnly = true)
        every { networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns false
        coEvery { repository.getAllFeedsSync() } returns listOf(feed)
        val mockParser = mockk<RssParser>()
        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncAllFeeds(context, repository)

            coVerify(exactly = 0) { mockParser.parseFeed(any(), any()) }
            coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
        } finally {
            restoreParser(original)
        }
    }

    @Test
    // The runBlocking body would otherwise infer a non-Unit return type from syncFeed's last
    // expression, and JUnit refuses to run a class containing a non-void @Test method at all.
    fun syncFeedHandlesParserException(): Unit = runBlocking {
        val feed = Feed(id = 1, name = "Fail", url = "http://fail.com")

        val mockParser = mockk<RssParser>()
        coEvery { mockParser.parseFeed(any(), any()) } throws RuntimeException("Network error")

        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncFeed(feed, repository, context)
        } finally {
            restoreParser(original)
        }
    }

    @Test
    fun syncFeedHandlesNullParsedFeed() = runBlocking {
        val feed = Feed(id = 1, name = "Empty", url = "http://empty.com")

        val mockParser = mockk<RssParser>()
        coEvery { mockParser.parseFeed(any(), any()) } returns Pair(null, emptyList())

        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncFeed(feed, repository, context)

            coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
            coVerify(exactly = 0) { repository.updateFeedLastUpdate(any(), any()) }
        } finally {
            restoreParser(original)
        }
    }

    @Test
    fun syncAllFeedsWithEmptyFeedList() = runBlocking {
        coEvery { repository.getAllFeedsSync() } returns emptyList()

        RssSyncService.syncAllFeeds(context, repository)

        coVerify(exactly = 0) { repository.updateFeedSyncMetadata(any(), any(), any()) }
    }

    @Test
    fun syncFeedUpdatesFeedMetadataWithoutTouchingTheFeedName() = runBlocking {
        val feed = Feed(id = 1, name = "Old Name", url = "http://test.com")
        coEvery { repository.getFeedById(feed.id) } returns feed

        val mockParser = mockk<RssParser>()
        coEvery { mockParser.parseFeed(any(), any()) } returns Pair(
            Feed(name = "New Name", url = "http://test.com", description = "Updated"),
            emptyList()
        )

        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs

        val original = installMockParser(mockParser)
        try {
            RssSyncService.syncFeed(feed, repository, context)

            // The channel title is not part of the contract any more: only description and the
            // sync timestamp are refreshed, and the row is never rewritten wholesale.
            coVerify(exactly = 1) {
                repository.updateFeedSyncMetadata(
                    feedId = 1L,
                    description = "Updated",
                    lastUpdateTime = any()
                )
            }
            coVerify(exactly = 0) { repository.updateFeed(any()) }
            coVerify(exactly = 0) { repository.updateFeedLastUpdate(any(), any()) }
        } finally {
            restoreParser(original)
        }
    }
}
