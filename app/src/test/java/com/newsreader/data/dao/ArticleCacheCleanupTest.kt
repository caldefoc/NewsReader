package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * JVM regression for the "clear cache" query, which is the only place the undated sentinel meets a
 * cutoff comparison. `pubDate == 0L` means "no publication date known"; it is not a 1970 timestamp,
 * so a positive cutoff must never match it.
 */
@RunWith(RobolectricTestRunner::class)
class ArticleCacheCleanupTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var articleDao: ArticleDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        articleDao = database.articleDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun cacheCleanupKeepsUndatedReadArticlesAndStillDropsExpiredDatedOnes() = runBlocking {
        val feedId = database.feedDao().insertFeed(Feed(name = "Feed", url = "https://example.com/rss"))
        articleDao.insertArticles(
            listOf(
                Article(
                    feedId = feedId, title = "Undated read", link = "",
                    isRead = true, pubDate = 0L, guid = "undated-read"
                ),
                Article(
                    feedId = feedId, title = "Undated unread", link = "",
                    isRead = false, pubDate = 0L, guid = "undated-unread"
                ),
                Article(
                    feedId = feedId, title = "Expired read", link = "",
                    isRead = true, pubDate = 100L, guid = "expired-read"
                ),
                Article(
                    feedId = feedId, title = "Recent read", link = "",
                    isRead = true, pubDate = 5000L, guid = "recent-read"
                )
            )
        )

        articleDao.deleteOldReadArticles(1000L, keepFavorites = true)

        assertEquals(
            listOf("Recent read", "Undated read", "Undated unread"),
            articleDao.getAllArticles().first().map { it.title }.sorted()
        )
    }

    /**
     * The "Keep Favorites" switch has to change the query. Before it was wired the setting was stored
     * and never read, so clearing the cache could never remove a favorited read article.
     */
    @Test
    fun keepFavoritesOffLetsCacheCleanupRemoveExpiredFavoritedReadArticles() = runBlocking {
        val feedId = database.feedDao().insertFeed(Feed(name = "Feed", url = "https://example.com/rss"))
        articleDao.insertArticles(
            listOf(
                Article(
                    feedId = feedId, title = "Expired favorited read", link = "",
                    isRead = true, isFavorite = true, pubDate = 100L, guid = "fav-expired"
                ),
                Article(
                    feedId = feedId, title = "Expired plain read", link = "",
                    isRead = true, isFavorite = false, pubDate = 100L, guid = "plain-expired"
                )
            )
        )

        articleDao.deleteOldReadArticles(1000L, keepFavorites = true)
        assertEquals(
            listOf("Expired favorited read"),
            articleDao.getAllArticles().first().map { it.title }
        )

        articleDao.deleteOldReadArticles(1000L, keepFavorites = false)
        assertTrue(articleDao.getAllArticles().first().isEmpty())
    }

    @Test
    fun keepFavoritesOffStillProtectsUnreadAndUndatedFavorites() = runBlocking {
        val feedId = database.feedDao().insertFeed(Feed(name = "Feed", url = "https://example.com/rss"))
        articleDao.insertArticles(
            listOf(
                Article(
                    feedId = feedId, title = "Unread favorite", link = "",
                    isRead = false, isFavorite = true, pubDate = 100L, guid = "fav-unread"
                ),
                Article(
                    feedId = feedId, title = "Undated favorite", link = "",
                    isRead = true, isFavorite = true, pubDate = 0L, guid = "fav-undated"
                )
            )
        )

        articleDao.deleteOldReadArticles(1000L, keepFavorites = false)

        assertEquals(
            listOf("Undated favorite", "Unread favorite"),
            articleDao.getAllArticles().first().map { it.title }.sorted()
        )
    }
}
