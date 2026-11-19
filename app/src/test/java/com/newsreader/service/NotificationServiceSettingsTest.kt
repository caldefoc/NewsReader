package com.newsreader.service

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [32, 33, 34])
class NotificationServiceSettingsTest {
    private lateinit var application: Application
    private lateinit var prefs: SharedPreferences
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        prefs = PreferenceManager.getDefaultSharedPreferences(application)
        prefs.edit().clear().apply()
        manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        manager.cancelAll()
    }

    @Test
    fun disabledNotificationsPostNothing() {
        prefs.edit().putBoolean("notifications_enabled", false).apply()
        post()
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun enabledNotificationsStillPost() {
        prefs.edit().putBoolean("notifications_enabled", true).apply()
        post()
        assertEquals(1, shadowOf(manager).size())
    }

    @Test
    fun systemDisabledNotificationsPostNothing() {
        shadowOf(manager).setNotificationsEnabled(false)
        post()
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    @Config(sdk = [33, 34])
    fun missingPermissionPostsNothingEvenWhenManagerReportsEnabled() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        post()
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    @Config(sdk = [32])
    fun below33DoesNotRequirePostNotificationsPermission() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        post()
        assertEquals(1, shadowOf(manager).size())
    }

    @Test
    fun blockedChannelPostsNothing() {
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "News Reader", NotificationManager.IMPORTANCE_NONE))
        post()
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun usesOneStableVersionedChannel() {
        repeat(3) { NotificationService.createNotificationChannel(application) }
        assertEquals(listOf(CHANNEL_ID), manager.notificationChannels.map { it.id })
        post()
        assertEquals(CHANNEL_ID, shadowOf(manager).allNotifications.single().channelId)
    }

    @Test
    @Config(application = Application::class)
    fun repeatedCreationPreservesExistingChannelBehaviorAndLegacyChannel() {
        val sound = Uri.parse("content://test/user-selected-sound")
        val configured = NotificationChannel(CHANNEL_ID, "News Reader", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(sound, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(10, 20)
        }
        manager.createNotificationChannel(configured)
        assertEquals(sound, manager.getNotificationChannel(CHANNEL_ID).sound)
        manager.createNotificationChannel(NotificationChannel("newsreader_channel", "Legacy", NotificationManager.IMPORTANCE_NONE))
        prefs.edit().putBoolean("notification_sound", false).putBoolean("notification_vibrate", false).apply()
        repeat(3) { NotificationService.createNotificationChannel(application) }
        val actual = manager.getNotificationChannel(CHANNEL_ID)
        assertEquals(NotificationManager.IMPORTANCE_LOW, actual.importance)
        assertEquals(sound, actual.sound)
        assertTrue(actual.shouldVibrate())
        assertArrayEquals(longArrayOf(10, 20), actual.vibrationPattern)
        assertEquals(NotificationManager.IMPORTANCE_NONE, manager.getNotificationChannel("newsreader_channel").importance)
        assertFalse(prefs.getBoolean("notification_sound", true))
        assertFalse(prefs.getBoolean("notification_vibrate", true))
    }

    @Test
    fun builderLeavesSoundAndVibrationToTheChannel() {
        post()
        val notification = shadowOf(manager).allNotifications.single()
        assertNull(notification.sound)
        assertNull(notification.vibrate)
        assertEquals(0, notification.defaults)
    }

    @Test
    @Config(sdk = [25])
    fun pre26UsesSystemDefaultsRatherThanLegacySwitches() {
        prefs.edit().putBoolean("notification_sound", false).putBoolean("notification_vibrate", false).apply()
        post()
        assertEquals(Notification.DEFAULT_ALL, shadowOf(manager).allNotifications.single().defaults)
    }

    private fun post() = NotificationService.showSyncNotification(application, SyncResult(
        insertedArticleIds = listOf(1L, 2L, 3L),
        syncedFeeds = listOf(FeedSyncOutcome.Synced(listOf(1L, 2L, 3L), 1L, "Feed", false))
    ))

    private companion object {
        const val CHANNEL_ID = "newsreader_articles_v1"
    }
}
