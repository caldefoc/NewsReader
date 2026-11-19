package com.newsreader.work

import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.TimeUnit

/**
 * `CleanupWorker` is the only thing that ever deletes a user's articles, and before this class it had
 * no test at all: the retention rule was exercised at the DAO, but nothing proved the worker fed it the
 * right cutoff, honoured the two switches, or stayed inert when the feature is off.
 *
 * The last case is the one the plan actually asks for — "verify manual and automatic cleanup produce
 * the same retained IDs". Both paths call `CleanupWorker.cleanupNow`, so they cannot diverge today;
 * the test exists to keep that true if someone later recomputes a cutoff in the Settings button.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CleanupWorkerTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        prefs = PreferenceManager.getDefaultSharedPreferences(application)
        prefs.edit().clear()
            .putString("auto_cleanup_days", "7")
            .putString("cache_keep_days", "7")
            .putBoolean("keep_favorites", true)
            .apply()
        // The database is an Application-scoped singleton, so rows from an earlier case in this class
        // are still there. Each case seeds its own fixture from an empty table.
        runBlocking {
            application.repository.getAllFeedsSync().forEach { application.repository.deleteFeed(it) }
        }
    }

    @Test
    fun workerRemovesExpiredReadArticlesAndKeepsEverythingElse() = runBlocking {
        seed()

        val result = worker().doWork()

        assertTrue("expected success, was $result", result is ListenableWorker.Result.Success)
        assertEquals(
            "only the expired, read, non-favorited article may go",
            setOf("recent-read", "undated-read", "favorite-expired", "unread-expired"),
            survivingGuids()
        )
    }

    @Test
    fun turningKeepFavoritesOffLetsTheWorkerDeleteFavoritedReadArticles() = runBlocking {
        prefs.edit().putBoolean("keep_favorites", false).apply()
        seed()

        worker().doWork()

        assertEquals(
            "with the switch off, a favorited read article is eligible too",
            setOf("recent-read", "undated-read", "unread-expired"),
            survivingGuids()
        )
    }

    @Test
    fun workerDoesNothingWhenAutoCleanupIsNever() = runBlocking {
        prefs.edit().putString("auto_cleanup_days", "never").apply()
        seed()

        val result = worker().doWork()

        assertTrue("expected success, was $result", result is ListenableWorker.Result.Success)
        assertEquals(
            "an unset schedule must keep every row, including expired ones",
            setOf("expired-read", "recent-read", "undated-read", "favorite-expired", "unread-expired"),
            survivingGuids()
        )
    }

    @Test
    fun manualAndAutomaticCleanupRetainTheSameArticles() = runBlocking {
        seed()
        worker().doWork()
        val afterAutomatic = survivingGuids()

        clearArticles()
        seed()
        // Exactly what SettingsFragment.cleanCache() runs, from exactly the same settings object.
        val settings = com.newsreader.data.prefs.SettingsRepository(prefs)
        CleanupWorker.cleanupNow(
            application.repository,
            settings.cacheKeepDays!!,
            settings.keepFavorites
        )
        val afterManual = survivingGuids()

        assertEquals(
            "the button and the daily worker must not keep different rows",
            afterAutomatic,
            afterManual
        )
    }

    // --- helpers -------------------------------------------------------------------------

    private fun worker(): CleanupWorker =
        TestListenableWorkerBuilder<CleanupWorker>(application).build()

    private suspend fun survivingGuids(): Set<String> =
        application.repository.getAllArticles().first().map { it.guid }.toSet()

    private suspend fun clearArticles() {
        val dao = application.database.articleDao()
        dao.getAllArticles().first().forEach { dao.deleteArticle(it) }
    }

    /**
     * One fixture covering every branch of the retention rule: expired vs recent, read vs unread,
     * favorited vs not, and the undated sentinel that `0L` must never make look ancient.
     */
    private suspend fun seed() {
        val repository = application.repository
        // The comparison re-seeds articles, not a second subscription to the same URL.
        val feedId = repository.getFeedByUrl("https://example.com/rss")?.id
            ?: repository.insertFeed(Feed(name = "Cleanup feed", url = "https://example.com/rss"))
        val now = System.currentTimeMillis()
        val expired = now - 10 * DAY_MILLIS
        repository.insertArticles(
            listOf(
                article(feedId, "expired-read", expired, isRead = true, isFavorite = false),
                article(feedId, "recent-read", now - HOUR_MILLIS, isRead = true, isFavorite = false),
                article(feedId, "undated-read", 0L, isRead = true, isFavorite = false),
                article(feedId, "favorite-expired", expired, isRead = true, isFavorite = true),
                article(feedId, "unread-expired", expired, isRead = false, isFavorite = false)
            )
        )
    }

    private fun article(
        feedId: Long,
        guid: String,
        pubDate: Long,
        isRead: Boolean,
        isFavorite: Boolean
    ) = Article(
        feedId = feedId,
        title = guid,
        link = "https://example.com/$guid",
        guid = guid,
        pubDate = pubDate,
        isRead = isRead,
        isFavorite = isFavorite
    )

    private companion object {
        val DAY_MILLIS = TimeUnit.DAYS.toMillis(1)
        val HOUR_MILLIS = TimeUnit.HOURS.toMillis(1)
    }
}
