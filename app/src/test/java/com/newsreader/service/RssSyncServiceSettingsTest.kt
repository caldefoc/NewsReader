package com.newsreader.service

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The WiFi-only switch is stored by the Settings screen in the default preference file, so the sync
 * path has to read it from there. These two tests pin the switch to the behaviour: the legacy
 * `settings` file is served as the empty file a real install has, so a consumer still reading from it
 * sees `false` and syncs over cellular.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
class RssSyncServiceSettingsTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var defaultPrefs: SharedPreferences
    private lateinit var legacyPrefs: SharedPreferences

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        defaultPrefs = PreferenceManager.getDefaultSharedPreferences(application)
        defaultPrefs.edit().clear().apply()
        legacyPrefs = application.getSharedPreferences("settings", Context.MODE_PRIVATE)
        legacyPrefs.edit().clear().apply()
    }

    @After
    fun releaseMocks() {
        unmockkAll()
    }

    @Test
    fun wifiOnlySwitchStopsSyncWhenTheDeviceIsOnCellular() {
        defaultPrefs.edit().putBoolean("wifi_only", true).apply()
        val synced = runSyncOnCellular()

        assertFalse("wifi_only is stored in the default file, so cellular sync must be skipped", synced)
    }

    @Test
    fun cellularSyncStillRunsWhileWifiOnlyIsOff() {
        defaultPrefs.edit().putBoolean("wifi_only", false).apply()
        val synced = runSyncOnCellular()

        assertTrue("wifi_only off must keep the normal cellular sync", synced)
    }

    private fun runSyncOnCellular(): Boolean {
        val feed = Feed(id = 1L, name = "Cellular feed", url = "https://example.com/feed.xml")
        val repository = mockk<NewsRepository>()
        coEvery { repository.getAllFeedsSync() } returns listOf(feed)
        var parsed = false
        val parser = mockk<RssParser>()
        coEvery { parser.parseFeed(any(), any()) } coAnswers {
            parsed = true
            Pair(null, emptyList())
        }
        val original = RssSyncService.parser
        RssSyncService.parser = parser
        try {
            runBlocking { RssSyncService.syncAllFeeds(settingsContext(), repository) }
        } finally {
            RssSyncService.parser = original
        }
        return parsed
    }

    private fun settingsContext(): Context {
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        every { capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
        every { capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns false
        val connectivityManager = mockk<ConnectivityManager>()
        every { connectivityManager.activeNetwork } returns network
        every { connectivityManager.getNetworkCapabilities(network) } returns capabilities

        return object : ContextWrapper(application) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "settings") legacyPrefs else defaultPrefs

            override fun getSystemService(name: String): Any =
                if (name == Context.CONNECTIVITY_SERVICE) connectivityManager else super.getSystemService(name)
        }
    }
}
