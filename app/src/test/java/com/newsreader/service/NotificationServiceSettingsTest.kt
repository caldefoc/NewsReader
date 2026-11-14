package com.newsreader.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Enable Notifications" is written to the default preference file, so silencing the app has to be
 * decided from there. The legacy `settings` file is served as an empty file, exactly like a real
 * install where it no longer has any writer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class NotificationServiceSettingsTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var defaultPrefs: SharedPreferences
    private lateinit var legacyPrefs: SharedPreferences
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        defaultPrefs = PreferenceManager.getDefaultSharedPreferences(application)
        defaultPrefs.edit().clear().apply()
        legacyPrefs = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
        legacyPrefs.edit().clear().apply()
        notificationManager = mockk(relaxed = true)
    }

    @After
    fun releaseMocks() {
        unmockkAll()
    }

    @Test
    fun disabledNotificationsPostNothing() {
        defaultPrefs.edit().putBoolean("notifications_enabled", false).apply()

        NotificationService.showNotification(context(), "New Articles", "3 new article(s)", 3)

        verify(exactly = 0) { notificationManager.notify(any<Int>(), any<Notification>()) }
    }

    @Test
    fun enabledNotificationsStillPost() {
        defaultPrefs.edit().putBoolean("notifications_enabled", true).apply()

        NotificationService.showNotification(context(), "New Articles", "3 new article(s)", 3)

        verify(exactly = 1) { notificationManager.notify(any<Int>(), any<Notification>()) }
    }

    private fun context(): Context = object : ContextWrapper(application) {
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            if (name == "settings") legacyPrefs else defaultPrefs

        override fun getSystemService(name: String): Any =
            if (name == Context.NOTIFICATION_SERVICE) notificationManager else super.getSystemService(name)
    }
}
