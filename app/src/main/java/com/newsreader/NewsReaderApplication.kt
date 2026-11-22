package com.newsreader

import android.app.Application
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.download.DownloadStore
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.NotificationService
import java.io.File

class NewsReaderApplication : Application() {
    val database by lazy { NewsReaderDatabase.getDatabase(this) }
    val repository by lazy {
        NewsRepository(
            database.categoryDao(),
            database.feedDao(),
            database.articleDao(),
            database,
            database.readerContentDao()
        )
    }

    /**
     * Files the user explicitly asked to keep. They live under `filesDir/downloads`, which the
     * include-only backup rules deliberately omit, and the FileProvider declared in the manifest exposes
     * exactly that directory so a downloaded episode can be handed to a media player.
     */
    val downloadStore by lazy {
        DownloadStore(
            dao = database.downloadDao(),
            storageDir = File(filesDir, "downloads")
        )
    }

    override fun onCreate() {
        super.onCreate()

        // Older builds wrote switches into a "settings" file that nothing reads any more: copy what is
        // still there before the defaults below are stamped, so a default never masks a user's value.
        SettingsRepository.migrateLegacy(this)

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

        // The sync schedule is deliberately not reconciled here. Touching WorkManager during
        // Application.onCreate drags its Room database into every Robolectric test, which shares a
        // classloader across tests and then fails with "Illegal connection pointer" long after the
        // scheduling code itself stopped being the suspect. The launcher reconciles on first launch
        // instead; see SyncScheduler.reconcileOnLaunch.
    }
}
