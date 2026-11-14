package com.newsreader.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.repository.NewsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

object RssSyncService {
    internal var parser = RssParser()
    
    suspend fun syncAllFeeds(context: Context, repository: NewsRepository) = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable(context)) {
            Log.d("RssSyncService", "No network available")
            return@withContext
        }
        
        val feeds = repository.getAllFeedsSync()
        val wifiOnly = SettingsRepository(context).wifiOnly
        
        if (wifiOnly && !isWifiConnected(context)) {
            Log.d("RssSyncService", "WiFi only mode and not on WiFi")
            return@withContext
        }
        
        // One unreachable feed must not strand the feeds queued behind it, but the network failure
        // still has to leave this function: RssSyncWorker maps IOException onto Result.retry(). So the
        // first IOException is parked and rethrown once every feed has had its turn.
        var pendingNetworkError: IOException? = null
        feeds.forEach { feed ->
            if (feed.wifiOnly && !isWifiConnected(context)) {
                return@forEach
            }
            
            try {
                syncFeed(feed, repository, context)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                Log.e("RssSyncService", "Network error syncing feed: ${feed.name}", error)
                pendingNetworkError = pendingNetworkError ?: error
            } catch (error: Exception) {
                Log.e("RssSyncService", "Error syncing feed: ${feed.name}", error)
            }
        }
        pendingNetworkError?.let { throw it }
    }
    
    suspend fun syncFeed(feed: Feed, repository: NewsRepository, context: Context) = withContext(Dispatchers.IO) {
        try {
            val (parsedFeed, articles) = parser.parseFeed(feed.url, feed.id)
            val syncedAt = System.currentTimeMillis()

            if (parsedFeed != null) {
                // Updates description and lastUpdateTime only: the feed name the user saved is never
                // replaced by the channel title found in the document.
                repository.updateFeedSyncMetadata(
                    feedId = feed.id,
                    description = parsedFeed.description,
                    lastUpdateTime = syncedAt
                )
            } else {
                repository.updateFeedLastUpdate(feed.id, syncedAt)
            }

            var newArticleCount = 0
            articles.forEach { article ->
                // Upsert instead of insert-only: a known guid is refetched field by field so stale
                // content or a previously wrong date is repaired, while id/isRead/isFavorite stay
                // owned by the user.
                if (repository.upsertArticleFromFetch(article) > 0L) {
                    newArticleCount++
                }
            }
            
            // Show notification if new articles
            if (newArticleCount > 0) {
                NotificationService.showNotification(
                    context,
                    "New Articles",
                    "$newArticleCount new article(s) from ${feed.name}",
                    newArticleCount
                )
            } else {
                // No new articles
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            Log.e("RssSyncService", "Network error syncing feed: ${feed.url}", error)
            throw error
        } catch (error: Exception) {
            Log.e("RssSyncService", "Error syncing feed: ${feed.url}", error)
        }
    }
    
    private fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    
    private fun isWifiConnected(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}
