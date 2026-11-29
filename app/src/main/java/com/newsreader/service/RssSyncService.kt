package com.newsreader.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.newsreader.data.model.Feed
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.repository.NewsRepository
import com.newsreader.data.remote.FeedFetchException
import com.newsreader.data.remote.FeedUrlPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.MalformedURLException

object RssSyncService {
    internal var parser = RssParser()

    /**
     * Fetches every feed the user has, and reports what happened to each one.
     *
     * The old signature returned `Unit` and swallowed everything except the first network error, so a
     * run that reached no feeds at all was indistinguishable from one that reached all of them. Failure
     * now travels back as a value: the batch still completes (one unreachable feed must not strand the
     * feeds queued behind it), but the caller can see which feeds it lost and choose retry or failure.
     *
     * [trigger] is recorded on the result rather than acted on here. A manual refresh runs inline from
     * the Activity, not through WorkManager, so this parameter is what makes "the user asked for this"
     * survive into the result; the worker passes the trigger it read from its input data.
     */
    suspend fun syncAllFeeds(
        context: Context,
        repository: NewsRepository,
        trigger: SyncTrigger = SyncTrigger.MANUAL
    ): SyncResult =
        withContext(Dispatchers.IO) {
            if (!isNetworkAvailable(context)) {
                Log.d("RssSyncService", "No network available")
                return@withContext SyncResult.deferred(DeferredReason.NO_NETWORK, trigger)
            }

            val feeds = repository.getAllFeedsSync()
            val wifiOnly = SettingsRepository(context).wifiOnly

            if (wifiOnly && !isWifiConnected(context)) {
                Log.d("RssSyncService", "WiFi only mode and not on WiFi")
                return@withContext SyncResult.deferred(DeferredReason.WIFI_ONLY_RESTRICTED, trigger)
            }

            val inserted = mutableListOf<Long>()
            val synced = mutableListOf<FeedSyncOutcome.Synced>()
            val failures = mutableListOf<FeedSyncFailure>()
            var attempted = 0
            feeds.forEach { feed ->
                if (feed.wifiOnly && !isWifiConnected(context)) {
                    return@forEach
                }
                attempted++
                when (val outcome = syncFeed(feed, repository, context)) {
                    is FeedSyncOutcome.Synced -> {
                        inserted += outcome.insertedArticleIds
                        synced += outcome
                    }
                    is FeedSyncOutcome.Failed -> {
                        failures += outcome.failure
                        recordSyncFailure(repository, outcome.failure)
                    }
                }
            }
            SyncResult(
                insertedArticleIds = inserted,
                failures = failures,
                feedsAttempted = attempted,
                trigger = trigger,
                syncedFeeds = synced
            )
        }

    /**
     * Fetches one feed. Only cancellation escapes as an exception: a cancelled run is not a feed that
     * failed, and reporting it as one would let WorkManager burn through retries on a job the system
     * deliberately stopped.
     */
    suspend fun syncFeed(
        feed: Feed,
        repository: NewsRepository,
        context: Context
    ): FeedSyncOutcome = withContext(Dispatchers.IO) {
        val attemptedAt = System.currentTimeMillis()
        try {
            // Seed the conditional request with what the last successful fetch stored, so an unchanged
            // document comes back as a body-less 304 instead of being downloaded again.
            parser.currentValidators = FetchValidators(feed.etag, feed.lastModified)
            val (parsedFeed, articles) = parser.parseFeed(feed.url, feed.id)
            val fetch = parser.lastFetch

            if (fetch?.notModified == true) {
                // 304: the document is byte-for-byte the one we already stored. Persist only the
                // validators (a server may rotate an ETag on 304); no article, timestamp or error field
                // is written, so the last good state stays exactly as it was.
                repository.updateFeedValidators(feed.id, fetch.etag, fetch.lastModified)
                return@withContext FeedSyncOutcome.Synced(
                    insertedArticleIds = emptyList(),
                    feedId = feed.id,
                    displayName = feed.getEffectiveDisplayName(),
                    isInitialImport = false
                )
            }

            if (parsedFeed == null) {
                return@withContext FeedSyncOutcome.Failed(
                    FeedSyncFailure(
                        feedId = feed.id,
                        feedName = feed.getEffectiveDisplayName(),
                        message = "No readable feed document at this address",
                        kind = FeedSyncFailure.Kind.PERMANENT
                    )
                )
            }

            repository.withTransaction {
                val savedFeed = requireNotNull(repository.getFeedById(feed.id)) { "Feed no longer exists" }
                val isInitialImport = savedFeed.lastUpdateTime == 0L
                val insertedIds = articles.mapNotNull { article ->
                    repository.upsertArticleFromFetch(article).takeIf { it > 0L }
                }
                repository.updateFeedSyncMetadata(
                    feedId = feed.id,
                    description = parsedFeed.description,
                    lastUpdateTime = attemptedAt
                )
                // Store the validators observed by this 200 so the next request can be conditional.
                // A legacy/mocked parser that never sets lastFetch must leave the columns untouched.
                fetch?.let { repository.updateFeedValidators(feed.id, it.etag, it.lastModified) }
                FeedSyncOutcome.Synced(insertedIds, savedFeed.id, savedFeed.getEffectiveDisplayName(), isInitialImport)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: FeedFetchException) {
            Log.e("RssSyncService", "Transport error at ${FeedUrlPolicy.safeHost(feed.url)}: ${error.reason}")
            failed(feed, error.message ?: "Could not read the feed",
                if (error.retryable) FeedSyncFailure.Kind.TRANSIENT else FeedSyncFailure.Kind.PERMANENT)
        } catch (error: MalformedURLException) {
            // Retain compatibility with callers that supply a legacy parser.
            Log.e("RssSyncService", "Invalid feed address at ${FeedUrlPolicy.safeHost(feed.url)}")
            failed(feed, "That address is not a valid URL", FeedSyncFailure.Kind.PERMANENT)
        } catch (error: IOException) {
            Log.e("RssSyncService", "Network error syncing feed at ${FeedUrlPolicy.safeHost(feed.url)}")
            failed(feed, "Could not reach the feed", FeedSyncFailure.Kind.TRANSIENT)
        } catch (error: Exception) {
            Log.e("RssSyncService", "Error syncing feed at ${FeedUrlPolicy.safeHost(feed.url)}")
            failed(feed, "Could not read the feed", FeedSyncFailure.Kind.PERMANENT)
        }
    }

    /**
     * Writes the failure onto the feed row. Deliberately a separate step from [syncFeed] so that the
     * batch, the add-feed path and any later caller share one recording rule instead of each remembering
     * to stamp the column — and so a mid-write database failure cannot corrupt the sync result the
     * caller already holds.
     */
    suspend fun recordSyncFailure(repository: NewsRepository, failure: FeedSyncFailure) {
        repository.recordFeedSyncFailure(
            feedId = failure.feedId,
            attemptTime = System.currentTimeMillis(),
            error = failure.message
        )
    }

    private fun failed(
        feed: Feed,
        message: String,
        kind: FeedSyncFailure.Kind
    ): FeedSyncOutcome.Failed =
        FeedSyncOutcome.Failed(FeedSyncFailure(feed.id, feed.getEffectiveDisplayName(), message, kind))

    /**
     * `activeNetwork` is API 23 and the app supports API 21, so the legacy `NetworkInfo` query has to
     * stay: reaching for the modern one first throws `NoSuchMethodError` on the oldest devices, which
     * turns every scheduled sync into a crash rather than a skipped refresh.
     */
    internal fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val info = connectivityManager.activeNetworkInfo ?: return false
            @Suppress("DEPRECATION")
            return info.isConnected && info.isAvailable
        }
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    internal fun isWifiConnected(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            val wifi = connectivityManager.getNetworkInfo(ConnectivityManager.TYPE_WIFI) ?: return false
            @Suppress("DEPRECATION")
            return wifi.isConnected
        }
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}
