package com.newsreader

import android.app.Application
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.NotificationService
import com.newsreader.service.RssSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

class NewsReaderApplication : Application() {
    val database by lazy { NewsReaderDatabase.getDatabase(this) }
    val repository by lazy {
        NewsRepository(
            database.categoryDao(),
            database.feedDao(),
            database.articleDao()
        )
    }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        // Set default preference values only if not already set
        androidx.preference.PreferenceManager.setDefaultValues(this, R.xml.preferences, false)

        // Apply dark mode setting from preferences
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val darkMode = prefs.getBoolean("dark_mode", false)

        android.util.Log.d("NewsReaderApplication", "Dark mode preference: $darkMode")

        if (darkMode) {
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
            )
        } else {
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
                androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
            )
        }

        NotificationService.createNotificationChannel(this)
    }

    fun saveFeedAndScheduleSync(feed: Feed): Deferred<Long> = applicationScope.async {
        val feedId = repository.insertFeed(feed)
        RssSyncWorker.enqueueNewFeedSync(this@NewsReaderApplication, feedId)
        feedId
    }
}
