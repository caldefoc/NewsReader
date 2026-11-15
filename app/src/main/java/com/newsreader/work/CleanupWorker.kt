package com.newsreader.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.newsreader.NewsReaderApplication
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.repository.NewsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Ages out read articles on the schedule the "Auto Cleanup" preference asks for.
 *
 * The retention rule itself lives in [cleanupNow] rather than inline here or in the settings screen,
 * because the daily job and the manual "Clean now" button have to keep *exactly* the same rows. If each
 * computed its own cutoff, pressing the button could produce a different result from what the setting
 * promises, and the two paths could drift apart silently.
 *
 * The delete already refuses to touch undated articles (`pubDate > 0`) and honours the "Keep Favorites"
 * switch through [NewsRepository.deleteOldReadArticles]; nothing here re-implements either guarantee.
 */
class CleanupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val app = applicationContext as NewsReaderApplication
            val settings = SettingsRepository(applicationContext)
            // Re-read at run time: the preference may have been switched off after this request was
            // enqueued, and deleting articles the user has since chosen to keep is not recoverable.
            val keepDays = settings.autoCleanupDays ?: return@withContext Result.success()
            cleanupNow(app.repository, keepDays, settings.keepFavorites)
            Result.success()
        } catch (cancelled: CancellationException) {
            // A cancelled run is not a failed one; reporting it as one would burn the backoff.
            throw cancelled
        } catch (error: Exception) {
            // Cleanup only ever touches the local database, so a failure here means the file was locked
            // or unavailable rather than hopeless. Retrying costs no connectivity and no data.
            Log.e(TAG, "Cleanup failed", error)
            Result.retry()
        }
    }

    companion object {
        const val CLEANUP_WORK_TAG = "feed-cleanup"
        const val DAILY_WORK_NAME = "feed-cleanup-daily"

        private const val TAG = "CleanupWorker"
        private val MILLIS_PER_DAY = TimeUnit.DAYS.toMillis(1)

        /**
         * Applies the retention rule for one run: read articles published more than [keepDays] days ago
         * are removed, except favorites while [keepFavorites] is on.
         *
         * [nowMillis] is a parameter so the cutoff arithmetic can be pinned to a fixed moment instead of
         * depending on the wall clock; the day boundary is where an off-by-one would silently keep or
         * delete the wrong rows.
         */
        suspend fun cleanupNow(
            repository: NewsRepository,
            keepDays: Int,
            keepFavorites: Boolean,
            nowMillis: Long = System.currentTimeMillis()
        ) {
            val cutoffTime = nowMillis - keepDays.toLong() * MILLIS_PER_DAY
            repository.deleteOldReadArticles(cutoffTime, keepFavorites)
        }
    }
}
