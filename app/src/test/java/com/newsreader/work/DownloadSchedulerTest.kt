package com.newsreader.work

import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import com.newsreader.NewsReaderApplication
import com.newsreader.data.download.DownloadStore
import com.newsreader.data.model.Article
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [33])
class DownloadSchedulerTest {
    private lateinit var app: NewsReaderApplication
    private lateinit var workManager: WorkManager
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
        val repository = mockk<NewsRepository>()
        val store = mockk<DownloadStore>()
        coEvery { repository.getArticleById(1L) } returns Article(
            id = 1L,
            feedId = 2L,
            title = "Article",
            link = "https://example.com/article"
        )
        coEvery { repository.getFeedById(2L) } returns null
        coEvery { store.register(any()) } returns listOf(10L)
        coEvery { store.requeueFailed(1L) } returns 0
        repositoryField.set(app, lazyOf(repository))
        storeField.set(app, lazyOf(store))
        workManager = mockk(relaxed = true)
        mockkStatic(WorkManager::class)
        every { WorkManager.getInstance(any()) } returns workManager
    }

    @After
    fun tearDown() {
        repositoryField.set(app, originalRepository)
        storeField.set(app, originalStore)
        unmockkAll()
    }

    @Test
    fun repeatRequestAppendsInsteadOfReplacingAnActiveWriter() = runBlocking {
        DownloadScheduler.enqueueArticle(app, 1L)

        verify(exactly = 1) {
            workManager.enqueueUniqueWork(
                DownloadWorker.uniqueName(1L),
                ExistingWorkPolicy.APPEND,
                any<OneTimeWorkRequest>()
            )
        }
    }
}
