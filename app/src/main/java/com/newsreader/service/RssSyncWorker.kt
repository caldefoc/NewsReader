package com.newsreader.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.newsreader.NewsReaderApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RssSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        return@withContext try {
            val app = applicationContext as NewsReaderApplication
            val feedId = inputData.getLong(EXTRA_FEED_ID, NO_FEED_ID)
            if (feedId == NO_FEED_ID) {
                RssSyncService.syncAllFeeds(applicationContext, app.repository)
                Result.success()
            } else {
                syncNewFeed(app, feedId)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.retry()
        }
    }

    private suspend fun syncNewFeed(app: NewsReaderApplication, feedId: Long): Result {
        val repository = app.repository
        val feed = repository.getFeedById(feedId) ?: return Result.failure()
        val (parsedFeed, articles) = RssParser().parseFeed(feed.url, feed.id)
        if (parsedFeed == null) return Result.failure()

        repository.updateFeed(
            feed.copy(
                name = parsedFeed.name,
                description = parsedFeed.description,
                lastUpdateTime = System.currentTimeMillis()
            )
        )
        var newArticleCount = 0
        articles.forEach { article ->
            if (repository.getArticleByGuid(article.guid, feed.id) == null) {
                repository.insertArticle(article)
                newArticleCount++
            }
        }
        repository.updateFeedLastUpdate(feed.id, System.currentTimeMillis())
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
        private const val EXTRA_FEED_ID = "feed_id"
        private const val NO_FEED_ID = -1L

        fun workNameForFeed(feedId: Long) = "add_feed_sync_$feedId"

        fun enqueueNewFeedSync(context: Context, feedId: Long) {
            val request = OneTimeWorkRequestBuilder<RssSyncWorker>()
                .setInputData(workDataOf(EXTRA_FEED_ID to feedId))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                workNameForFeed(feedId),
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
