package com.newsreader.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.os.Build
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/**
 * The app ships with minSdk 21, where `ConnectivityManager.getActiveNetwork` does not exist, so a
 * connectivity check written for API 23 turns every scheduled sync into a `NoSuchMethodError` on the
 * oldest supported releases. Robolectric on a Java 21 test JVM cannot boot the API 21 image, so the
 * level is forced through `Build.VERSION.SDK_INT` and the proof is that the API 23 method is never
 * reached.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RssSyncServiceConnectivityTest {

    private val originalSdk = Build.VERSION.SDK_INT

    @Before
    fun rememberSdk() {
        assertTrue("the legacy branch is only meaningful if the running level is not already legacy",
            originalSdk >= 23)
    }

    @After
    fun restoreSdk() {
        setSdk(originalSdk)
    }

    private fun setSdk(level: Int) {
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", level)
    }

    private fun contextWith(manager: ConnectivityManager): Context = mockk {
        every { getSystemService(Context.CONNECTIVITY_SERVICE) } returns manager
    }

    @Suppress("DEPRECATION")
    @Test
    fun api21AnswersFromNetworkInfoAndNeverCallsTheApi23Method() {
        setSdk(21)
        val active = mockk<NetworkInfo> {
            every { isConnected } returns true
            every { isAvailable } returns true
        }
        val wifi = mockk<NetworkInfo> { every { isConnected } returns true }
        val manager = mockk<ConnectivityManager>(relaxed = true) {
            every { activeNetworkInfo } returns active
            every { getNetworkInfo(ConnectivityManager.TYPE_WIFI) } returns wifi
        }
        val context = contextWith(manager)

        assertTrue(RssSyncService.isNetworkAvailable(context))
        assertTrue(RssSyncService.isWifiConnected(context))
        verify(exactly = 0) { manager.activeNetwork }
    }

    @Suppress("DEPRECATION")
    @Test
    fun api21WithoutAConnectionReportsUnavailable() {
        setSdk(21)
        val manager = mockk<ConnectivityManager>(relaxed = true) {
            every { activeNetworkInfo } returns null
            every { getNetworkInfo(ConnectivityManager.TYPE_WIFI) } returns null
        }
        val context = contextWith(manager)

        assertFalse(RssSyncService.isNetworkAvailable(context))
        assertFalse(RssSyncService.isWifiConnected(context))
    }

    @Test
    fun modernLevelsUseNetworkCapabilities() {
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities> {
            every { hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
            every { hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns false
        }
        val manager = mockk<ConnectivityManager> {
            every { activeNetwork } returns network
            every { getNetworkCapabilities(network) } returns capabilities
        }
        val context = contextWith(manager)

        assertTrue(RssSyncService.isNetworkAvailable(context))
        assertFalse(RssSyncService.isWifiConnected(context))
    }

    @Test
    fun modernLevelWithoutAnActiveNetworkReportsUnavailable() {
        val manager = mockk<ConnectivityManager> {
            every { activeNetwork } returns null
        }
        val context = contextWith(manager)

        assertFalse(RssSyncService.isNetworkAvailable(context))
        assertFalse(RssSyncService.isWifiConnected(context))
    }
}
