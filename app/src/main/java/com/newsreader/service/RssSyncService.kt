package com.newsreader.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.newsreader.data.model.Feed
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.repository.NewsRepository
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
            val failures = mutableListOf<FeedSyncFailure>()
            var attempted = 0
            feeds.forEach { feed ->
                if (feed.wifiOnly && !isWifiConnected(context)) {
                    return@forEach
                }
                attempted++
                when (val outcome = syncFeed(feed, repository, context)) {
                    is FeedSyncOutcome.Synced -> inserted += outcome.insertedArticleIds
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
                trigger = trigger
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
            val (parsedFeed, articles) = parser.parseFeed(feed.url, feed.id)

            if (parsedFeed == null) {
                // The server answered, so lastUpdateTime moves; the document was unusable, which is
                // reported as a permanent failure rather than passed off as an empty success.
                repository.updateFeedLastUpdate(feed.id, attemptedAt)
                return@withContext FeedSyncOutcome.Failed(
                    FeedSyncFailure(
                        feedId = feed.id,
                        feedName = feed.name,
                        message = "No readable feed document at this address",
                        kind = FeedSyncFailure.Kind.PERMANENT
                    )
                )
            }

            // Updates description and lastUpdateTime only: the feed name the user saved is never
            // replaced by the channel title found in the document. Reaching here is what clears any
            // earlier error, so a recovered feed stops advertising an old problem.
            repository.updateFeedSyncMetadata(
                feedId = feed.id,
                description = parsedFeed.description,
                lastUpdateTime = attemptedAt
            )

            val insertedIds = articles.mapNotNull { article ->
                // Upsert instead of insert-only: a known guid is refetched field by field so stale
                // content or a previously wrong date is repaired, while id/isRead/isFavorite stay
                // owned by the user. A non-positive result is a repaired row, not a new one.
                repository.upsertArticleFromFetch(article).takeIf { it > 0L }
            }

            if (insertedIds.isNotEmpty()) {
                NotificationService.showNotification(
                    context,
                    "New Articles",
                    "${insertedIds.size} new article(s) from ${feed.name}",
                    insertedIds.size
                )
            }
            FeedSyncOutcome.Synced(insertedIds)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: MalformedURLException) {
            // A saved URL that cannot be parsed will fail identically on every retry, so it must not
            // consume the exponential backoff a genuinely unreachable server would need.
            Log.e("RssSyncService", "Invalid URL for feed: ${feed.name}", error)
            failed(feed, "That address is not a valid URL", FeedSyncFailure.Kind.PERMANENT)
        } catch (error: IOException) {
            Log.e("RssSyncService", "Network error syncing feed: ${feed.name}", error)
            failed(
                feed,
                error.message?.takeIf { it.isNotBlank() } ?: "Could not reach the feed",
                FeedSyncFailure.Kind.TRANSIENT
            )
        } catch (error: Exception) {
            Log.e("RssSyncService", "Error syncing feed: ${feed.name}", error)
            failed(
                feed,
                error.message?.takeIf { it.isNotBlank() } ?: "Could not read the feed",
                FeedSyncFailure.Kind.PERMANENT
            )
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
        FeedSyncOutcome.Failed(FeedSyncFailure(feed.id, feed.name, message, kind))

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
