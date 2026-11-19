package com.newsreader.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Looper
import android.provider.Settings
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.service.NotificationService
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [32, 33, 34])
class SettingsNotificationTest {
    private lateinit var application: NewsReaderApplication
    private lateinit var prefs: SharedPreferences
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        prefs = PreferenceManager.getDefaultSharedPreferences(application)
        prefs.edit().clear().putBoolean("notifications_enabled", false).apply()
        manager = application.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        shadowOf(manager).setNotificationsEnabled(true)
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun startupResumeAndBackgroundPostingNeverRequestPermission() {
        prefs.edit().putBoolean("notifications_enabled", true).apply()
        withSettings { activity, _ ->
            NotificationService.showSyncNotification(application, com.newsreader.service.SyncResult(
                insertedArticleIds = listOf(1L),
                syncedFeeds = listOf(com.newsreader.service.FeedSyncOutcome.Synced(listOf(1L), 1L, "Feed", false))
            ))
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    @Test
    @Config(sdk = [33, 34])
    fun enablingRequestsOnlyPostNotificationsAndGrantEnablesTheSwitch() {
        withSettings { activity, fragment ->
            val toggle = toggle(fragment)
            toggle.performClick()
            val request = shadowOf(activity).lastRequestedPermission
            assertNotNull("Only a user enabling notifications should request permission", request)
            assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions)
            assertFalse(toggle.isChecked)
            assertFalse(prefs.getBoolean("notifications_enabled", true))
            shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(toggle.isChecked)
            assertTrue(prefs.getBoolean("notifications_enabled", false))
            assertEquals("Show notifications for new articles", toggle.summary.toString())
        }
    }

    @Test
    @Config(sdk = [33, 34])
    fun pendingPermissionGrantSurvivesActivityRecreation() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            controller.pause().resume()
            val originalActivity = controller.get()
            val originalFragment = originalActivity.supportFragmentManager
                .findFragmentById(R.id.settingsContainer) as SettingsFragment
            assertFalse(prefs.getBoolean("notifications_enabled", true))
            assertFalse(toggle(originalFragment).isChecked)

            toggle(originalFragment).performClick()
            val request = shadowOf(originalActivity).lastRequestedPermission
            assertNotNull("Enabling must request permission before recreation", request)
            assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions)
            assertFalse(prefs.getBoolean("notifications_enabled", true))
            assertFalse(toggle(originalFragment).isChecked)

            controller.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            val recreatedActivity = controller.get()
            assertNotSame(originalActivity, recreatedActivity)
            val fragments = recreatedActivity.supportFragmentManager.fragments.filterIsInstance<SettingsFragment>()
            assertEquals("Recreation must leave exactly one SettingsFragment", 1, fragments.size)
            val restoredFragment = fragments.single()
            assertSame(restoredFragment, recreatedActivity.supportFragmentManager.findFragmentById(R.id.settingsContainer))
            assertNotSame(originalFragment, restoredFragment)
            assertTrue(restoredFragment.isVisible)
            assertFalse(toggle(restoredFragment).isChecked)
            assertFalse(prefs.getBoolean("notifications_enabled", true))
            assertNull("Restoration must not launch another permission request", shadowOf(recreatedActivity).lastRequestedPermission)

            shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
            // Deliver to the original request code, not a newly registered launcher/key.
            recreatedActivity.onRequestPermissionsResult(
                request.requestCode,
                request.requestedPermissions,
                intArrayOf(PackageManager.PERMISSION_GRANTED)
            )
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue("The original pending grant must persist the enabled choice", prefs.getBoolean("notifications_enabled", false))
            assertTrue("The visible restored switch must be checked", toggle(restoredFragment).isChecked)
            assertEquals("Show notifications for new articles", toggle(restoredFragment).summary.toString())
            restoredFragment.scrollToPreference("notifications_enabled")
            shadowOf(Looper.getMainLooper()).idle()
            val adapter = restoredFragment.listView.adapter as androidx.preference.PreferenceGroupAdapter
            val position = adapter.getPreferenceAdapterPosition("notifications_enabled")
            val holder = restoredFragment.listView.findViewHolderForAdapterPosition(position)
            assertNotNull("The notification preference must be rendered", holder)
            val switch = holder!!.itemView.findViewById<androidx.appcompat.widget.SwitchCompat>(androidx.preference.R.id.switchWidget)
            assertTrue("The rendered notification switch must be visible", switch.isShown)
            assertTrue("The rendered notification switch must be checked", switch.isChecked)
            assertEquals(listOf(restoredFragment), recreatedActivity.supportFragmentManager.fragments.filterIsInstance<SettingsFragment>())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    @Config(sdk = [33, 34])
    fun denialLeavesAnExplanatoryUncheckedStateAcrossResume() {
        withSettings { activity, fragment ->
            toggle(fragment).performClick()
            val request = shadowOf(activity).lastRequestedPermission
            assertNotNull("Enabling must request permission", request)
            activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(toggle(fragment).isChecked)
            assertFalse(prefs.getBoolean("notifications_enabled", true))
            assertTrue(toggle(fragment).summary.toString().contains("permission", ignoreCase = true))
        }
        withSettings { _, fragment ->
            assertFalse(toggle(fragment).isChecked)
            assertTrue(toggle(fragment).summary.toString().contains("permission", ignoreCase = true))
        }
    }

    @Test
    @Config(sdk = [33, 34])
    fun missingPermissionOverridesStoredEnabledWithoutRequestingOnOpen() {
        prefs.edit().putBoolean("notifications_enabled", true).apply()
        withSettings { activity, fragment ->
            assertFalse(toggle(fragment).isChecked)
            assertTrue(toggle(fragment).summary.toString().contains("permission", ignoreCase = true))
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    @Test
    @Config(sdk = [32])
    fun below33EnablesWithoutRequestingPermission() {
        withSettings { activity, fragment ->
            toggle(fragment).performClick()
            assertTrue(toggle(fragment).isChecked)
            assertTrue(prefs.getBoolean("notifications_enabled", false))
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    @Test
    fun grantedPermissionAndDisablingNeverRequestPermission() {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        withSettings { activity, fragment ->
            toggle(fragment).performClick()
            assertTrue(toggle(fragment).isChecked)
            toggle(fragment).performClick()
            assertFalse(toggle(fragment).isChecked)
            assertFalse(prefs.getBoolean("notifications_enabled", true))
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    @Test
    fun systemDisabledStateIsClearAndRefreshesOnResumeWithoutOverwritingAppChoice() {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        prefs.edit().putBoolean("notifications_enabled", true).apply()
        withSettings { activity, fragment ->
            shadowOf(manager).setNotificationsEnabled(false)
            fragment.onPause()
            fragment.onResume()
            assertFalse(toggle(fragment).isChecked)
            assertTrue(toggle(fragment).summary.toString().contains("Android notification settings"))
            assertTrue(prefs.getBoolean("notifications_enabled", false))
            shadowOf(manager).setNotificationsEnabled(true)
            fragment.onPause()
            fragment.onResume()
            assertTrue(toggle(fragment).isChecked)
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    @Test
    fun blockedChannelIsExplainedWithoutRequestingPermission() {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        prefs.edit().putBoolean("notifications_enabled", true).apply()
        manager.createNotificationChannel(NotificationChannel("newsreader_articles_v1", "Articles", NotificationManager.IMPORTANCE_NONE))
        withSettings { activity, fragment ->
            assertFalse(toggle(fragment).isChecked)
            assertTrue(toggle(fragment).summary.toString().contains("channel", ignoreCase = true))
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    @Test
    fun androidSettingsActionReplacesLegacySwitchesAndWorksWhenAppToggleIsOff() {
        prefs.edit().putBoolean("notification_sound", false).putBoolean("notification_vibrate", false).apply()
        withSettings { activity, fragment ->
            assertNull(fragment.findPreference<Preference>("notification_sound"))
            assertNull(fragment.findPreference<Preference>("notification_vibrate"))
            val action = fragment.findPreference<Preference>("notification_settings")
            assertNotNull(action)
            assertTrue(action!!.isEnabled)
            action.performClick()
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
            assertEquals(application.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertFalse(prefs.getBoolean("notification_sound", true))
            assertFalse(prefs.getBoolean("notification_vibrate", true))
        }
    }

    @Test
    @Config(sdk = [25])
    fun pre26SettingsActionOpensAppDetails() {
        withSettings { activity, fragment ->
            val action = fragment.findPreference<Preference>("notification_settings")
            assertNotNull(action)
            action!!.performClick()
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
            assertEquals("package:${application.packageName}", intent.data.toString())
            assertNull(shadowOf(activity).lastRequestedPermission)
        }
    }

    private fun toggle(fragment: SettingsFragment) = fragment.findPreference<SwitchPreferenceCompat>("notifications_enabled")!!

    private fun withSettings(block: (SettingsActivity, SettingsFragment) -> Unit) {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            controller.pause().resume()
            val activity = controller.get()
            val fragment = activity.supportFragmentManager.findFragmentById(R.id.settingsContainer) as SettingsFragment
            block(activity, fragment)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
