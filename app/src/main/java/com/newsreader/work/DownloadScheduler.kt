package com.newsreader.work

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.newsreader.NewsReaderApplication
import com.newsreader.data.prefs.SettingsRepository

/**
 * The only place that turns an explicit user request into download work.
 *
 * Queuing rows and enqueueing the worker happen together, so a row never exists without a request that
 * will eventually resolve it, and a request never runs with nothing to do. The caller receives the
 * number of newly queued files so the UI can say something truthful instead of always "started".
 */
object DownloadScheduler {

    suspend fun enqueueArticle(context: Context, articleId: Long): Int {
        if (articleId <= 0L) return 0
        val app = context.applicationContext as? NewsReaderApplication ?: return 0
        val article = app.repository.getArticleById(articleId) ?: return 0
        val feed = app.repository.getFeedById(article.feedId)
        val store = app.downloadStore

        val inserted = store.register(article).size
        val requeued = store.requeueFailed(article.id)
        if (inserted == 0 && requeued == 0) return 0

        val wifiOnly = SettingsRepository(context).wifiOnly || feed?.wifiOnly == true
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            DownloadWorker.uniqueName(articleId),
            ExistingWorkPolicy.REPLACE,
            DownloadWorker.request(articleId, wifiOnly)
        )
        return inserted + requeued
    }

    /** Stops pending/running work for one article; stored files are removed by [com.newsreader.data.download.DownloadStore]. */
    fun cancelArticle(context: Context, articleId: Long) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(DownloadWorker.uniqueName(articleId))
    }
}
