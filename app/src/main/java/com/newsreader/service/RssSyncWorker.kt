package com.newsreader.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Feed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.MalformedURLException
import java.util.UUID

class RssSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        var savedFeedId = NO_FEED_ID
        return@withContext try {
            val app = applicationContext as NewsReaderApplication
            val operationId = inputData.getString(EXTRA_OPERATION_ID)
            if (operationId != null) {
                val feed = addedFeed(inputData, operationId)
                savedFeedId = app.repository.insertFeedForAddRequest(feed)
                setProgress(workDataOf(EXTRA_FEED_ID to savedFeedId))
            } else {
                savedFeedId = inputData.getLong(EXTRA_FEED_ID, NO_FEED_ID)
            }

            if (savedFeedId != NO_FEED_ID) {
                when (syncNewFeed(app, savedFeedId)) {
                    is Result.Success -> Result.success(outputData(savedFeedId))
                    else -> Result.failure(outputData(savedFeedId))
                }
            } else {
                RssSyncService.syncAllFeeds(applicationContext, app.repository)
                Result.success()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: MalformedURLException) {
            Result.failure(outputData(savedFeedId))
        } catch (error: IOException) {
            Result.retry()
        } catch (error: Exception) {
            Result.failure(outputData(savedFeedId))
        }
    }

    private suspend fun syncNewFeed(app: NewsReaderApplication, feedId: Long): Result {
        val repository = app.repository
        val feed = repository.getFeedById(feedId) ?: return Result.failure()
        val (parsedFeed, articles) = RssParser().parseFeed(feed.url, feed.id)
        if (parsedFeed == null) return Result.failure()

        repository.updateFeedSyncMetadata(
            feedId = feed.id,
            description = parsedFeed.description,
            lastUpdateTime = System.currentTimeMillis()
        )
        var newArticleCount = 0
        articles.forEach { article ->
            // The same state-preserving path the routine sync uses. A plain lookup + insert here would
            // REPLACE a row that a concurrent refresh of this feed just wrote, resetting the id and
            // the reading state the user owns.
            if (repository.upsertArticleFromFetch(article) > 0L) {
                newArticleCount++
            }
        }
        // updateFeedSyncMetadata above already stamped lastUpdateTime, so no second write is needed.
        if (newArticleCount > 0) {
            NotificationService.showNotification(
                applicationContext,
                "New Articles",
                "$newArticleCount new article(s) from ${feed.name}",
                newArticleCount
            )
        }
        return Result.success()
    }

    companion object {
        internal const val EXTRA_FEED_ID = "feed_id"
        internal const val EXTRA_OPERATION_ID = "add_operation_id"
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

        private fun outputData(feedId: Long): Data =
            if (feedId == NO_FEED_ID) Data.EMPTY else workDataOf(EXTRA_FEED_ID to feedId)
    }
}
