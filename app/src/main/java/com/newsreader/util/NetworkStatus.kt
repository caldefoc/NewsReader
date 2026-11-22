package com.newsreader.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

/**
 * One answer to "is the device online right now", used by the UI to decide whether an image may be
 * requested at all and whether to show the offline label.
 *
 * It deliberately answers only connectivity, not the user's Wi-Fi-only policy: policy is about spending
 * data, while this is about whether a network exists. A metered connection is still online.
 */
object NetworkStatus {

    fun isOnline(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        // activeNetwork/getNetworkCapabilities are API 23+; minSdk is 21.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val info = manager.activeNetworkInfo ?: return false
            @Suppress("DEPRECATION")
            return info.isConnected
        }
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
