package com.newsreader.service

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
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
 * A single unreachable feed used to abort the loop and rethrow straight away, so every feed listed
 * after it was skipped for that pass. The rethrow also escaped into MainActivity's unguarded
 * `lifecycleScope.launch`, which took the process down. The batch stays intact and the network failure
 * is reported inside the result, which is what RssSyncWorker now turns into `Result.retry()`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class RssSyncServiceBatchTest {

    private lateinit var application: NewsReaderApplication

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
    }

    @After
    fun releaseMocks() {
        unmockkAll()
    }

    @Test
    fun unreachableFeedDoesNotSkipLaterFeedsButStillReportsTheError() {
        val broken = Feed(id = 1L, name = "Broken", url = "https://broken.example/feed.xml")
        val healthy = Feed(id = 2L, name = "Healthy", url = "https://healthy.example/feed.xml")

        val repository = mockk<NewsRepository>()
        coEvery { repository.getAllFeedsSync() } returns listOf(broken, healthy)
        coEvery { repository.getFeedById(healthy.id) } returns healthy
        coEvery { repository.withTransaction<Any?>(any()) } coAnswers { firstArg<suspend () -> Any?>().invoke() }
        coEvery { repository.updateFeedLastUpdate(any(), any()) } just Runs
        coEvery { repository.updateFeedSyncMetadata(any(), any(), any()) } just Runs
        coEvery { repository.recordFeedSyncFailure(any(), any(), any()) } just Runs

        val syncedUrls = mutableListOf<String>()
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(broken.url, broken.id) } throws IOException("404 Not Found")
        coEvery { parser.parseFeed(healthy.url, healthy.id) } coAnswers {
            syncedUrls.add(firstArg<String>())
            Pair(
                Feed(name = "Healthy channel", url = healthy.url, description = "Fetched"),
                emptyList()
            )
        }

        val result = withParser(parser) {
            runBlocking { RssSyncService.syncAllFeeds(onlineContext(), repository) }
        }

        assertEquals(
            "the feed behind the unreachable one must still be synced",
            listOf(healthy.url),
            syncedUrls
        )
        assertEquals(
            "a network failure must still be reported as retryable, was: ${result.failures}",
            listOf(broken.id),
            result.transientFailures.map { it.feedId }
        )
        assertTrue(result.hasTransientFailures)
        assertEquals(
            "the feed that did answer must not be reported as broken as well",
            emptyList<Long>(),
            result.permanentFailures.map { it.feedId }
        )
        assertEquals(2, result.feedsAttempted)
        // Recording is the batch's job, not the primitive's, so exactly the one failed feed is stamped.
        coVerify(exactly = 1) { repository.recordFeedSyncFailure(broken.id, any(), "Could not reach the feed") }
        coVerify(exactly = 0) { repository.recordFeedSyncFailure(healthy.id, any(), any()) }
    }

    @Test
    fun anUnusableDocumentIsReportedAsPermanentAndNotRetryable() {
        val broken = Feed(id = 3L, name = "Html page", url = "https://example.com/not-a-feed")
        val repository = mockk<NewsRepository>()
        coEvery { repository.getAllFeedsSync() } returns listOf(broken)
        coEvery { repository.updateFeedLastUpdate(any(), any()) } just Runs
        coEvery { repository.recordFeedSyncFailure(any(), any(), any()) } just Runs
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(broken.url, broken.id) } returns Pair(null, emptyList())

        val result = withParser(parser) {
            runBlocking { RssSyncService.syncAllFeeds(onlineContext(), repository) }
        }

        assertEquals(emptyList<Long>(), result.transientFailures.map { it.feedId })
        assertEquals(listOf(broken.id), result.permanentFailures.map { it.feedId })
        assertEquals("Html page: No readable feed document at this address", result.userVisibleError)
    }

    private fun withParser(parser: RssParser, block: () -> SyncResult): SyncResult {
        val original = RssSyncService.parser
        RssSyncService.parser = parser
        try {
            return block()
        } finally {
            RssSyncService.parser = original
        }
    }

    private fun onlineContext(): Context {
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
        val connectivityManager = mockk<ConnectivityManager>()
        every { connectivityManager.activeNetwork } returns network
        every { connectivityManager.getNetworkCapabilities(network) } returns capabilities

        return object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any =
                if (name == Context.CONNECTIVITY_SERVICE) connectivityManager else super.getSystemService(name)
        }
    }
}
