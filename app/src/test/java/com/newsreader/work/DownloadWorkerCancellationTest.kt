package com.newsreader.work

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.download.DownloadAdmission
import com.newsreader.data.download.DownloadStore
import com.newsreader.data.model.Article
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.DownloadKind
import com.newsreader.data.remote.FeedUrlPolicy
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [33])
class DownloadWorkerCancellationTest {
    private lateinit var app: NewsReaderApplication
    private lateinit var store: DownloadStore
    private lateinit var server: MockWebServer
    private var originalRepository: Any? = null
    private var originalStore: Any? = null
    private val repositoryField = NewsReaderApplication::class.java
        .getDeclaredField("repository\$delegate").apply { isAccessible = true }
    private val storeField = NewsReaderApplication::class.java
        .getDeclaredField("downloadStore\$delegate").apply { isAccessible = true }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        originalRepository = repositoryField.get(app)
        originalStore = storeField.get(app)
        server = MockWebServer()
        server.start()
        val repository = mockk<NewsRepository>()
        store = mockk(relaxed = true)
        coEvery { repository.getArticleById(1L) } returns Article(
            id = 1L,
            feedId = 2L,
            title = "Article",
            link = "https://example.com/article"
        )
        coEvery { repository.getFeedById(2L) } returns null
        val item = DownloadItem(
            id = 10L,
            articleId = 1L,
            url = server.url("/image.png").toString(),
            kind = DownloadKind.IMAGE
        )
        coEvery { store.reclaimInterrupted(1L) } returns 0
        coEvery { store.nextPending(1L) } returns item
        coEvery { store.admit(item) } returns DownloadAdmission.Granted(item, 100_000L)
        every { store.fileFor(item) } returns File(app.cacheDir, "cancel-target.png")
        every { store.scratchFileFor(item) } returns File(app.cacheDir, "cancel-scratch.png")
        repositoryField.set(app, lazyOf(repository))
        storeField.set(app, lazyOf(store))
        mockkObject(DownloadNetworkPolicy)
        every { DownloadNetworkPolicy.evaluate(any(), any()) } returns DownloadNetworkPolicy.Decision.ALLOWED
        mockkObject(FeedUrlPolicy)
        every { FeedUrlPolicy.checkFetchAllowed(any(), false) } returns Unit
    }

    @After
    fun tearDown() {
        repositoryField.set(app, originalRepository)
        storeField.set(app, originalStore)
        unmockkAll()
        server.shutdown()
    }

    @Test
    fun stoppingWorkerCancelsStreamingWithoutRecordingALateOutcome() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "image/png")
                .setBody("x".repeat(16 * 1024))
                .throttleBody(1024, 1, TimeUnit.SECONDS)
        )
        val worker = TestListenableWorkerBuilder<DownloadWorker>(app)
            .setInputData(workDataOf(DownloadWorker.EXTRA_ARTICLE_ID to 1L))
            .build()

        val future = worker.startWork()
        assertNotNull("The request must reach streaming before cancellation", server.takeRequest(5, TimeUnit.SECONDS))
        worker.stop()

        assertThrows(CancellationException::class.java) { future.get(5, TimeUnit.SECONDS) }
        coVerify(exactly = 0) { store.complete(any(), any(), any()) }
        coVerify(exactly = 0) { store.fail(any(), any()) }
        coVerify(exactly = 0) { store.retryLater(any(), any()) }
    }
}
