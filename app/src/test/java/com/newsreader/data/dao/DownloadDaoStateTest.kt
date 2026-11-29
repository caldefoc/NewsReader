package com.newsreader.data.dao

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.DownloadKind
import com.newsreader.data.model.DownloadStatus
import com.newsreader.data.model.Feed
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadDaoStateTest {
    private lateinit var database: NewsReaderDatabase
    private lateinit var dao: DownloadDao
    private var itemId = 0L

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            NewsReaderDatabase::class.java
        ).allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        dao = database.downloadDao()
        val feedId = database.feedDao().insertFeed(Feed(name = "Feed", url = "https://example.com/feed"))
        val articleId = database.articleDao().insertArticle(
            Article(feedId = feedId, title = "Article", link = "https://example.com/article")
        )
        itemId = dao.insert(
            DownloadItem(articleId = articleId, url = "https://example.com/image.png", kind = DownloadKind.IMAGE)
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun lateFailureAndRetryCannotOverwriteCompletedDownload() = runBlocking {
        assertEquals(1, dao.markDownloading(itemId, 1L))
        assertEquals(1, dao.markComplete(itemId, "/downloads/image.png", 100L, 2L))

        assertEquals("A late failure must not replace COMPLETE", 0, dao.markFailed(itemId, "late", 3L))
        assertEquals("A late retry must not replace COMPLETE", 0, dao.markRetry(itemId, "late", 4L))

        val stored = dao.getAll().single()
        assertEquals(DownloadStatus.COMPLETE, stored.status)
        assertEquals("/downloads/image.png", stored.localPath)
        assertEquals(100L, stored.bytes)
        assertEquals(null, stored.error)
    }

    @Test
    fun retryTransitionOnlyAppliesToTheActiveDownload() = runBlocking {
        assertEquals("A pending row has no active writer", 0, dao.markRetry(itemId, "late", 1L))
        assertEquals(1, dao.markDownloading(itemId, 2L))
        assertEquals(1, dao.markRetry(itemId, "retry", 3L))
        assertEquals("The next worker owns this pending row now", 0, dao.markFailed(itemId, "late", 4L))

        val stored = dao.getAll().single()
        assertEquals(DownloadStatus.PENDING, stored.status)
        assertEquals("retry", stored.error)
    }
}
