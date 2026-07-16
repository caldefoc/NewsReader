package com.newsreader.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.newsreader.NewsReaderApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RssSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        return@withContext try {
            val app = applicationContext as NewsReaderApplication
            RssSyncService.syncAllFeeds(applicationContext, app.repository)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
