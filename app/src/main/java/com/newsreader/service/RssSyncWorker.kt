package com.newsreader.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Feed
// The worker drives the scheduler's re-arm, so this edge points service -> work. It is the mirror of
// work -> service at SyncScheduler, kept because the alternative — a listener registered at app start —
// needs a process-wide coroutine scope, which is exactly what Application.onCreate cannot safely own.
import com.newsreader.work.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Turns one sync run into a WorkManager verdict.
 *
 * The mapping is the entire reason [SyncResult] exists: a transient failure has to reach
 * `Result.retry()` or the feed is simply lost until the next interval, while a permanent one must reach
 * `Result.failure()` with the reason attached, because retrying a saved URL that cannot be parsed
 * forever is worse than telling the user once.
 */
class RssSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val trigger = triggerOf(inputData)
        val result = try {
            val app = applicationContext as NewsReaderApplication
            val operationId = inputData.getString(EXTRA_OPERATION_ID)
            val feedId = if (operationId != null) {
                val feed = addedFeed(inputData, operationId)
                app.repository.insertFeedForAddRequest(feed).also {
                    setProgress(workDataOf(EXTRA_FEED_ID to it))
                }
            } else {
                inputData.getLong(EXTRA_FEED_ID, NO_FEED_ID)
            }

            if (feedId != NO_FEED_ID) syncOneFeed(app, feedId, trigger) else syncEveryFeed(app, trigger)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Anything still unclassified is a bug, not a feed problem. It is reported as permanent so
            // that WorkManager stops rather than retrying something it will never fix.
            Result.failure(errorOutput(savedFeedId(), error.message ?: "Unexpected sync failure"))
        }

        // The scheduled run is a one-time request, so it has to arm its own successor or the user's
        // chosen time fires exactly once in the app's lifetime. This runs after the fetch has finished,
        // and cannot cancel itself: the successor is enqueued under an occurrence-specific name.
        if (trigger == SyncTrigger.SCHEDULED) {
            SyncScheduler(applicationContext).rearmScheduled()
        }
        result
    }

    private suspend fun syncOneFeed(app: NewsReaderApplication, feedId: Long, trigger: SyncTrigger): Result {
        val repository = app.repository
        val feed = repository.getFeedById(feedId)
            ?: return Result.failure(workDataOf(EXTRA_FEED_ID to feedId))

        return when (val outcome = RssSyncService.syncFeed(feed, repository, applicationContext)) {
            is FeedSyncOutcome.Synced -> {
                NotificationService.showSyncNotification(applicationContext, SyncResult(
                    insertedArticleIds = outcome.insertedArticleIds,
                    feedsAttempted = 1,
                    trigger = trigger,
                    syncedFeeds = listOf(outcome)
                ))
                Result.success(workDataOf(
                    EXTRA_FEED_ID to feedId,
                    EXTRA_ARTICLES_INSERTED to outcome.insertedArticleIds.size
                ))
            }
            is FeedSyncOutcome.Failed -> reportFailure(feedId, outcome.failure)
        }
    }

    private suspend fun syncEveryFeed(app: NewsReaderApplication, trigger: SyncTrigger): Result {
        val result = RssSyncService.syncAllFeeds(applicationContext, app.repository, trigger)
        NotificationService.showSyncNotification(applicationContext, result)
        return verdictFor(result)
    }

    private suspend fun reportFailure(feedId: Long, failure: FeedSyncFailure): Result {
        RssSyncService.recordSyncFailure(
            (applicationContext as NewsReaderApplication).repository,
            failure
        )
        return when (failure.kind) {
            FeedSyncFailure.Kind.TRANSIENT -> Result.retry()
            FeedSyncFailure.Kind.PERMANENT -> Result.failure(errorOutput(feedId, failure.message))
        }
    }

    /** The feed the user is waiting on, kept so a failure can still be traced back to the row it made. */
    private fun savedFeedId(): Long = inputData.getLong(EXTRA_FEED_ID, NO_FEED_ID)

    private fun errorOutput(feedId: Long, message: String): Data =
        if (feedId == NO_FEED_ID) {
            workDataOf(EXTRA_ERROR_MESSAGE to message)
        } else {
            workDataOf(EXTRA_FEED_ID to feedId, EXTRA_ERROR_MESSAGE to message)
        }

    companion object {
        /**
         * Reads the trigger the scheduler stamped on the request.
         *
         * A missing or unrecognised value falls back to [SyncTrigger.PERIODIC] rather than throwing: the
         * work still needs to run, and of the two possible misreadings "this was a background run" is
         * the safer one — it is the case that keeps quiet, whereas calling it manual would suppress the
         * background notification once Stage 4 depends on this.
         */
        internal fun triggerOf(data: Data): SyncTrigger {
            val name = data.getString(EXTRA_SYNC_TRIGGER) ?: return SyncTrigger.PERIODIC
            return runCatching { SyncTrigger.valueOf(name) }.getOrDefault(SyncTrigger.PERIODIC)
        }

        /**
         * The verdict table for a whole-app sync, kept free of worker state so every branch can be
         * asserted directly instead of by engineering a device into the right connectivity.
         */
        internal fun verdictFor(result: SyncResult): ListenableWorker.Result = when {
            // A policy deferral is not a failure: retrying cannot change which network the user is on,
            // and on Wi-Fi-only settings this would loop until the schedule expired.
            result.wasDeferred -> Result.success(
                workDataOf(EXTRA_DEFERRED to result.deferredReason!!.name)
            )
            // A retryable feed outranks a hopeless one, because returning failure here would discard the
            // retry WorkManager still owes the feed that might come back.
            result.hasTransientFailures -> Result.retry()
            result.permanentFailures.isNotEmpty() -> Result.failure(
                workDataOf(
                    EXTRA_ARTICLES_INSERTED to result.insertedArticleIds.size,
                    EXTRA_ERROR_MESSAGE to result.userVisibleError.orEmpty()
                )
            )
            else -> Result.success(
                workDataOf(EXTRA_ARTICLES_INSERTED to result.insertedArticleIds.size)
            )
        }

        internal const val EXTRA_FEED_ID = "feed_id"
        internal const val EXTRA_OPERATION_ID = "add_operation_id"
        const val EXTRA_ARTICLES_INSERTED = "articles_inserted"
        const val EXTRA_ERROR_MESSAGE = "sync_error_message"
        const val EXTRA_DEFERRED = "sync_deferred_reason"
        const val ADD_FEED_WORK_TAG = "add_feed"
        private const val EXTRA_NAME = "feed_name"
        private const val EXTRA_DISPLAY_NAME = "feed_display_name"
        private const val EXTRA_URL = "feed_url"
        private const val EXTRA_CATEGORY_ID = "feed_category_id"
        private const val EXTRA_RETRIEVE_FULL_TEXT = "retrieve_full_text"
        private const val EXTRA_DOWNLOAD_ALL_PICTURES = "download_all_pictures"
        private const val EXTRA_WIFI_ONLY = "wifi_only"
        private const val NO_FEED_ID = -1L
        private const val NO_CATEGORY_ID = -1L

        fun createAddFeedRequest(
            feed: Feed,
            requestId: UUID = UUID.randomUUID()
        ): OneTimeWorkRequest {
            val categoryId = feed.categoryId ?: NO_CATEGORY_ID
            return OneTimeWorkRequestBuilder<RssSyncWorker>()
                .setId(requestId)
                .setInputData(
                    workDataOf(
                        EXTRA_OPERATION_ID to requestId.toString(),
                        EXTRA_SYNC_TRIGGER to SyncTrigger.FEED_ADDED.name,
                        EXTRA_NAME to feed.name,
                        EXTRA_DISPLAY_NAME to feed.displayName,
                        EXTRA_URL to feed.url,
                        EXTRA_CATEGORY_ID to categoryId,
                        EXTRA_RETRIEVE_FULL_TEXT to feed.retrieveFullText,
                        EXTRA_DOWNLOAD_ALL_PICTURES to feed.downloadAllPictures,
                        EXTRA_WIFI_ONLY to feed.wifiOnly
                    )
                )
                .addTag(ADD_FEED_WORK_TAG)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
        }

        fun enqueueNewFeed(context: Context, feed: Feed, requestId: UUID): Operation {
            val request = createAddFeedRequest(feed, requestId)
            return WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                "add_feed_$requestId",
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        private fun addedFeed(inputData: Data, operationId: String): Feed {
            val name = inputData.getString(EXTRA_NAME).orEmpty()
            val url = inputData.getString(EXTRA_URL).orEmpty()
            require(name.isNotBlank() && url.isNotBlank()) { "Feed name and URL are required" }
            val categoryId = inputData.getLong(EXTRA_CATEGORY_ID, NO_CATEGORY_ID)
                .takeIf { it != NO_CATEGORY_ID }
            return Feed(
                name = name,
                displayName = inputData.getString(EXTRA_DISPLAY_NAME).orEmpty(),
                url = url,
                categoryId = categoryId,
                retrieveFullText = inputData.getBoolean(EXTRA_RETRIEVE_FULL_TEXT, false),
                downloadAllPictures = inputData.getBoolean(EXTRA_DOWNLOAD_ALL_PICTURES, false),
                wifiOnly = inputData.getBoolean(EXTRA_WIFI_ONLY, false),
                addRequestId = operationId
            )
        }
    }
}
